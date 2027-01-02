package com.xjtu.toolbox.notification

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.xjtu.toolbox.XjtuApp
import com.xjtu.toolbox.account.AccountStore
import com.xjtu.toolbox.attendance.AttendanceApi
import com.xjtu.toolbox.auth.StaleSessionOperation
import com.xjtu.toolbox.data.DataCache
import com.xjtu.toolbox.dev.DemoOptions
import com.xjtu.toolbox.platform.Log
import com.xjtu.toolbox.schedule.HolidayApi
import com.xjtu.toolbox.schedule.LocalAgenda
import com.xjtu.toolbox.schedule.ScheduleCache
import com.xjtu.toolbox.util.RequestCodes
import com.xjtu.toolbox.util.nowOnCampus
import com.xjtu.toolbox.widget.AttendanceCheck
import com.xjtu.toolbox.widget.AttendanceWidgetSync
import com.xjtu.toolbox.widget.ScheduleCards
import com.xjtu.toolbox.widget.smart.SwipeReminderRules
import com.xjtu.toolbox.widget.smart.SwipeReminderRules.Block
import com.xjtu.toolbox.widget.smart.SwipeReminderRules.Verdict
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import java.util.concurrent.TimeUnit

private const val TAG = "SwipeReminder"

/**
 * 下课前刷卡提醒的安卓这一侧：排唤醒、登录、发通知，流程在 [SwipeReminderRound]。
 *
 * 平时只读本机课表，把唤醒排到今天下一门课的下课前 10 分钟；今天没有了就排到明天零点过后重算。
 * 和上课提醒一样用精确闹钟，另有一个 WorkManager 任务兜底（部分国产系统清后台会连带清闹钟）。
 * 没放智能小组件也能用，查询和小组件走同一个 [AttendanceCheck]。
 */
internal object SwipeReminders {
    private const val UNIQUE = "swipe_reminder"
    private val lock = Mutex()

    private class Plan(val account: String, val blocks: List<Block>) {
        val round = SwipeReminderRound(account)
    }

    fun requestSync(context: Context): Job {
        val app = context.applicationContext as XjtuApp
        return app.applicationScope.launch(Dispatchers.IO) { sync(app) }
    }

    /** 重排唤醒，不联网。[fromWorker]：在自己的任务里排下一个，不能顶掉（取消）正在跑的自己。 */
    fun sync(context: Context, fromWorker: Boolean = false) {
        runCatching {
            // 没有通知权限也不排：问了学校也发不出去，还会把这节课记成提醒过。给了权限后下次重排再接上
            if (!ReminderStore.isEnabled(ReminderKind.SWIPE) || DemoOptions.isActive() || !HeadlessSessions.hasAccount() ||
                !ReminderNotifier.canPost(context)
            ) {
                context.getSystemService(AlarmManager::class.java)?.cancel(alarmIntent(context))
                WorkManager.getInstance(context).cancelUniqueWork(UNIQUE)
                return
            }
            val plan = plan(context, nowOnCampus().date)
            // 没有账号或课表时也排到明天再看一眼
            val at = (plan?.round ?: SwipeReminderRound("")).nextAskAt(plan?.blocks.orEmpty())
            schedule(context, at, fromWorker)
        }.onFailure { Log.w(TAG, "排期失败", it) } // l10n-ignore
    }

    private fun schedule(context: Context, at: Long, fromWorker: Boolean) {
        val delay = at - System.currentTimeMillis()
        val request = OneTimeWorkRequestBuilder<SwipeReminderWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .apply {
                // 到点了的加急跑：下课前只有十分钟，按普通任务排可能被省电推过去。加急的不能带延迟
                if (delay > 0) setInitialDelay(delay, TimeUnit.MILLISECONDS)
                else setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            }
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            UNIQUE, if (fromWorker) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.REPLACE, request,
        )
        val alarm = alarmIntent(context)
        if (delay > 0) scheduleIdleWakeup(context, at, alarm)
        else context.getSystemService(AlarmManager::class.java)?.cancel(alarm)
    }

    private fun alarmIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, RequestCodes.SWIPE_REMINDER_ALARM, Intent(context, SwipeReminderReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** 当前账号今天要看的课；没有账号或没同步过课表为 null。 */
    private fun plan(context: Context, today: LocalDate): Plan? {
        val account = AccountStore().activeAccountId() ?: return null
        val agenda = LocalAgenda.load(context) ?: return null
        val exams = ScheduleCache.readExams(DataCache(context, account), agenda.termCode).orEmpty()
        return Plan(account, SwipeReminderRules.blocksOn(agenda, today, ScheduleCards.examsToWidgetCourses(exams, today, nowOnCampus())))
    }

    suspend fun check(context: Context) = lock.withLock {
        if (!ReminderStore.isEnabled(ReminderKind.SWIPE) || DemoOptions.isActive() || !ReminderNotifier.canPost(context)) return@withLock
        val plan = withContext(Dispatchers.IO) { plan(context, nowOnCampus().date) } ?: return@withLock
        try {
            plan.round.check(
                plan.blocks,
                isCurrent = { AccountStore().activeAccountId() == plan.account && ReminderStore.isEnabled(ReminderKind.SWIPE) },
                ask = { ask(context, plan, it) },
                remind = { block ->
                    val (title, text) = SwipeReminderRules.text(block)
                    ReminderNotifier.notifySwipe(context, title, text)
                    true
                },
            )
        } catch (_: StaleSessionOperation) {
            // 中途切了账号：这一轮作废
        }
    }

    private suspend fun ask(context: Context, plan: Plan, block: Block): Verdict = withContext(Dispatchers.IO) {
        // 小组件已经查到刷上了，不再问
        val swipedAt = AttendanceWidgetSync.todaySwipe(context, block.date, plan.account)?.minuteOfDay
        plan.round.knownVerdict(block, swipedAt) { HolidayApi.getHolidayDates(DataCache(context, plan.account)).keys }
            ?.let { return@withContext it }

        // 记上这次尝试：没问到时小组件的自动补查也跟着歇五分钟，不接着再问
        AttendanceWidgetSync.recordAttempt(context, System.currentTimeMillis())
        val outcome = AttendanceCheck(context, requestTime = Long.MAX_VALUE).run(DemoOptions.generation, plan.account)
        val site = outcome.site ?: return@withContext Verdict.UNKNOWN
        DemoOptions.normalOperation { plan.round.schoolVerdict(block, AttendanceApi(site), outcome.streams) }
    }
}

class SwipeReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        try {
            SwipeReminders.check(applicationContext)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 出错也要往下排，不然后面的课就都不提醒了
            Log.w(TAG, "本轮检查失败", e) // l10n-ignore
        }
        SwipeReminders.sync(applicationContext, fromWorker = true)
        return Result.success()
    }
}

/** 到点的闹钟：重排时发现有课到点了，会立刻加急去问。 */
class SwipeReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        SwipeReminders.requestSync(context).invokeOnCompletion { pending.finish() }
    }
}
