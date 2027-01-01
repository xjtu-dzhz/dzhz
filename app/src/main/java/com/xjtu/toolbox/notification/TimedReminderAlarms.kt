package com.xjtu.toolbox.notification

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.xjtu.toolbox.XjtuApp
import com.xjtu.toolbox.account.AccountStore
import com.xjtu.toolbox.data.DataCache
import com.xjtu.toolbox.dev.DemoOptions
import com.xjtu.toolbox.util.RequestCodes
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/**
 * [TimedReminders]（场馆快开始、校车快发车）和 [ExamReminders]（考试）在安卓上的叫醒和通知，做法同 [StudySeatReminders]：
 * 闹钟管准时，WorkManager 兜底；[sync] 一次只跑一个，两边都到时一条也只发一次。
 */
internal object TimedReminderAlarms {
    private const val UNIQUE = "timed_reminder"

    fun requestSync(context: Context): Job {
        val app = context.applicationContext as XjtuApp
        return app.applicationScope.launch { sync(app) }
    }

    /** 可以随便调：收掉别的账号的，到点的发掉，再按最近的一条重排。 */
    @Synchronized
    fun sync(context: Context) {
        runCatching {
            if (DemoOptions.isActive()) return cancelWakeup(context)
            val account = AccountStore().activeAccountId()
            ReminderNotifier.cancelTimedExcept(context, account)
            BusRepeatWorker.sync(context, account)
            if (account == null || !ReminderNotifier.canPost(context)) return cancelWakeup(context)
            TimedReminders.deliver(account) { ReminderNotifier.notifyTimed(context, account, it) }
            // 考试出错不连累校车、场馆
            val exam = runCatching { syncExams(context, account) }
                .onFailure { Log.w("TimedReminder", "考试提醒排期失败", it) }.getOrNull() // l10n-ignore
            val at = listOfNotNull(TimedReminders.nextAt(account), exam).minOrNull() ?: return cancelWakeup(context)
            scheduleIdleWakeup(context, at, alarmIntent(context))
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE, ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<TimedReminderWorker>()
                    .setInitialDelay((at - System.currentTimeMillis()).coerceAtLeast(0L), TimeUnit.MILLISECONDS)
                    .build(),
            )
        }.onFailure { Log.w("TimedReminder", "到点提醒排期失败", it) } // l10n-ignore
    }

    /** 到点的响一次，已经在通知栏里的悄悄换成此刻的文字，改期、取消的撤掉。返回考试下次该醒的时刻。 */
    private fun syncExams(context: Context, account: String): Long? {
        if (!ReminderStore.isEnabled(ReminderKind.SCHEDULE)) {
            ReminderNotifier.cancelExamsExcept(context, emptyList())
            return null
        }
        val now = System.currentTimeMillis()
        val exams = ExamReminders(account)
        exams.refresh(DataCache(context, account), now)
        val notices = exams.notices(now)
        ReminderNotifier.cancelExamsExcept(context, notices)
        for (notice in notices) {
            if (notice.due.isEmpty()) ReminderNotifier.updateExam(context, account, notice)
            else if (ReminderNotifier.notifyExam(context, account, notice)) exams.delivered(notice, now)
        }
        return exams.nextAt(now)
    }

    private fun cancelWakeup(context: Context) {
        context.getSystemService(AlarmManager::class.java)?.cancel(alarmIntent(context))
        WorkManager.getInstance(context).cancelUniqueWork(UNIQUE)
    }

    private fun alarmIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, RequestCodes.TIMED_REMINDER_ALARM, Intent(context, TimedReminderReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

class TimedReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        TimedReminderAlarms.sync(applicationContext)
        return Result.success()
    }
}

/** 到点的闹钟；重启、换包后由 [XjtuApp] 启动时重排。 */
class TimedReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        TimedReminderAlarms.requestSync(context).invokeOnCompletion { pending.finish() }
    }
}
