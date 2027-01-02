package com.xjtu.toolbox.notification

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.account.AccountStore
import com.xjtu.toolbox.auth.LoginType
import com.xjtu.toolbox.auth.StaleSessionOperation
import com.xjtu.toolbox.auth.withSessionGuard
import com.xjtu.toolbox.dev.DemoOptions
import com.xjtu.toolbox.library.AppLibrarySession
import com.xjtu.toolbox.library.LibraryApi
import com.xjtu.toolbox.library.LibrarySeatStore
import com.xjtu.toolbox.library.MyBookingInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

private const val TAG = "LibraryReminder"

/**
 * 到点了去问一次图书馆：那件必须做的事做了没有。
 *
 * **必须现查，不能凭 App 自己记的状态判断**：学生完全可能走到闸机前刷卡签到，
 * 这件事 App 一无所知。只有 `getMyBooking` 现在还把「入馆签到」列为可做操作，
 * 才说明真的还没签。做过了就悄悄退出，一条通知也不发。
 */
class LibraryReminderWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        if (!ReminderStore.isEnabled(ReminderKind.LIBRARY)) return Result.success()

        val action = inputData.getString(KEY_ACTION) ?: return Result.success()
        val attempt = inputData.getInt(KEY_ATTEMPT, 1)

        val owner = AccountStore().activeAccountId() ?: return Result.success()
        if (inputData.getString(KEY_ACCOUNT)?.let { it != owner } == true) return Result.success()
        val generation = DemoOptions.generation
        if (DemoOptions.isActive()) return Result.retry()

        val settled = try {
            withContext(Dispatchers.IO + com.xjtu.toolbox.auth.SilentReAuth()) { checkBooking(owner, generation, action, attempt) }
        } catch (_: StaleSessionOperation) {
            return if (generation != DemoOptions.generation) Result.retry() else Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 座位有硬截止时间，过了就没意义：重试几次还不行就放弃，不无限重试
            if (runAttemptCount >= LibraryReminderPlan.MAX_ERROR_RETRIES) {
                Log.w(TAG, "查预约连续失败，放弃这一次提醒：${e.message}") // l10n-ignore
                return Result.success()
            }
            Log.w(TAG, "查预约失败，稍后重试：${e.message}") // l10n-ignore
            return Result.retry()
        }
        return if (!settled || generation != DemoOptions.generation) Result.retry() else Result.success()
    }

    /** 查一次并按结果提醒。查询期间别处已有更晚的结果时返回 false，要重查。 */
    private suspend fun checkBooking(owner: String, generation: Long, action: String, attempt: Int): Boolean {
        HeadlessSessions.manager() ?: return true
        val current = DemoOptions.captureNormalSession()
        fun ownsCheck() = current() && generation == DemoOptions.generation && AccountContext.activeAccountId == owner
        var settled = true
        withSessionGuard(::ownsCheck) {
            val site = HeadlessSessions.site(LoginType.LIBRARY) ?: return@withSessionGuard
            val fetchedAtMs = System.currentTimeMillis()
            val booking = LibraryApi(AppLibrarySession(site)).fetchMyBooking().getOrThrow()
            DemoOptions.publishIfCurrent(generation) {
                if (!ownsCheck()) return@publishIfCurrent
                val reading = readingFor(applicationContext, AccountContext.suffixFor(owner), booking, fetchedAtMs, runAttemptCount)
                if (reading == null) settled = false else remind(reading, action, attempt, owner)
            }
        }
        return settled
    }

    private fun remind(reading: Reading, action: String, attempt: Int, owner: String) {
        val app = applicationContext
        val suffix = AccountContext.suffixFor(owner)
        // 顺带告诉自动勿扰：到点一查发现已经在闸机签过到（「使用中」）就该开了，离馆了就该关
        if (reading.fresh) com.xjtu.toolbox.library.LibraryStatus.publishPresence(app, reading.booking, owner)
        val pending = LibraryReminderPlan.pendingAction(action, reading.actions)
        if (pending == null) {
            ReminderNotifier.cancelLibrary(app)
            if (com.xjtu.toolbox.library.LibraryCountdownRules.kindOf(reading.status, reading.actions) == null) {
                LibrarySeatStore.saveTimer(app, null, suffix)
                if (owner == AccountContext.activeAccountId) {
                    LibraryCountdownNotifier.cancel(app)
                    com.xjtu.toolbox.home.HomeSignals.bumpStatsVersion()
                }
            }
            return
        }
        ReminderNotifier.notifyLibrary(app, owner, pending, reading.seat)
        // 还没办就按公共规则排下一次（同一条通知原地更新）；恢复只补发通知，没有下一次
        LibraryReminderPlan.followUp(action, attempt)?.let { LibraryReminderScheduler.scheduleNext(app, it, owner) }
    }

    /** 按哪份预约提醒。[fresh] 是这次查到的，[booking] 只有它才有。 */
    internal class Reading(
        val seat: String?,
        val status: String?,
        val actions: Set<String>,
        val fresh: Boolean,
        val booking: MyBookingInfo? = null,
    )

    companion object {
        /**
         * 查询期间用户又操作过、或别处已有更晚的结果时，这次查到的不作数，返回 null 重查一次：
         * 提醒是按唯一任务排的，这里就此结束的话，没有别人会补上。
         * 重查的次数用完，就照本机记下的那份提醒，它比这次查到的新。
         */
        internal fun readingFor(
            context: Context, suffix: String, booking: MyBookingInfo?, fetchedAtMs: Long, runAttempt: Int,
        ): Reading? = when {
            LibrarySeatStore.accepts(context, fetchedAtMs, suffix) ->
                Reading(booking?.seatId, booking?.statusText, booking?.actionUrls?.keys.orEmpty(), fresh = true, booking)
            runAttempt < LibraryReminderPlan.MAX_ERROR_RETRIES -> null
            else -> LibrarySeatStore.load(context, suffix).let { saved ->
                Reading(saved?.seat, saved?.status, saved?.actions.orEmpty().toSet(), fresh = false)
            }
        }

        const val KEY_ACTION = "action"
        const val KEY_ACCOUNT = "library_reminder_account"
        const val KEY_ATTEMPT = "attempt"
    }
}

/**
 * 按当前预约状态排 / 撤图书馆提醒。
 *
 * 入口只有一个：页面每次拿到新的「我的预约」就调一次 [sync]。预约、换座、
 * 中途离开、签到完成全都会经过那里，不必在每个动作后各挂一段排程逻辑。
 */
object LibraryReminderScheduler {

    private const val UNIQUE_CHECK_IN = "library_check_in"
    private const val UNIQUE_RETURN = "library_return"
    private const val WORK_TAG = "library_reminders"

    fun sync(context: Context, booking: MyBookingInfo?, owner: String? = AccountStore().activeAccountId()) {
        val app = context.applicationContext
        val wm = WorkManager.getInstance(app)
        if (!ReminderStore.isEnabled(ReminderKind.LIBRARY)) {
            wm.cancelAllWorkByTag(WORK_TAG)
            wm.cancelUniqueWork(UNIQUE_CHECK_IN)
            wm.cancelUniqueWork(UNIQUE_RETURN)
            ReminderNotifier.cancelLibrary(app)
            return
        }

        if (owner == null || owner != AccountStore().activeAccountId()) return
        val checkInWork = "$UNIQUE_CHECK_IN:$owner"
        val returnWork = "$UNIQUE_RETURN:$owner"
        // 什么时候叫、叫几次都在 LibraryReminderPlan，这里只管交给 WorkManager
        val first = LibraryReminderPlan.initial(booking).associateBy { it.action }
        // #203：已无待签项，撤掉提醒
        if (first.isEmpty()) ReminderNotifier.cancelLibrary(app)
        // KEEP 而不是 REPLACE：签到、暂离的时限从那一刻起算，页面每刷新一次就把
        // 倒计时重置一次，等于永远叫不响。
        val checkIn = first[LibraryReminderPlan.CHECK_IN]
        if (checkIn != null) {
            wm.enqueueUniqueWork(checkInWork, ExistingWorkPolicy.KEEP, request(checkIn, owner))
        } else {
            wm.cancelUniqueWork(checkInWork)
            wm.cancelUniqueWork("$checkInWork:last")
        }
        val returning = first[LibraryReminderPlan.RETURN]
        if (returning != null) {
            wm.enqueueUniqueWork(returnWork, ExistingWorkPolicy.KEEP, request(returning, owner))
        } else {
            wm.cancelUniqueWork(returnWork)
        }
    }

    /** 单独的唯一任务，不碰签到 / 返座那两条的 KEEP 倒计时。 */
    internal fun scheduleRestore(context: Context, owner: String) {
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            "library_restore:$owner",
            ExistingWorkPolicy.REPLACE,
            request(LibraryReminderPlan.Check(LibraryReminderPlan.RESTORE, 1, 0), owner),
        )
    }

    /** 提醒过一次仍没办，接着排下一次。签到的最后一次另占一个任务，不碰第一次的 KEEP。 */
    internal fun scheduleNext(context: Context, next: LibraryReminderPlan.Check, owner: String) {
        val wm = WorkManager.getInstance(context.applicationContext)
        if (next.action == LibraryReminderPlan.CHECK_IN) {
            wm.enqueueUniqueWork("$UNIQUE_CHECK_IN:$owner:last", ExistingWorkPolicy.KEEP, request(next, owner))
        } else {
            wm.enqueueUniqueWork("$UNIQUE_RETURN:$owner", ExistingWorkPolicy.REPLACE, request(next, owner))
        }
    }

    private fun request(check: LibraryReminderPlan.Check, owner: String) =
        OneTimeWorkRequestBuilder<LibraryReminderWorker>()
            .addTag(WORK_TAG)
            .setInitialDelay(check.delayMinutes, TimeUnit.MINUTES)
            .setBackoffCriteria(BackoffPolicy.LINEAR, LibraryReminderPlan.BACKOFF_SECONDS, TimeUnit.SECONDS)
            .setInputData(
                Data.Builder()
                    .putString(LibraryReminderWorker.KEY_ACTION, check.action)
                    .putInt(LibraryReminderWorker.KEY_ATTEMPT, check.attempt)
                    .putString(LibraryReminderWorker.KEY_ACCOUNT, owner)
                    .build()
            )
            // 只要网络，不要 batteryNotLow：座位是有硬截止时间的，
            // 低电量时推迟半小时等于这条提醒作废。
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .build()
}
