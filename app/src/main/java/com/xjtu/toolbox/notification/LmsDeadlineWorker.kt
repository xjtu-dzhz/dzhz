package com.xjtu.toolbox.notification

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * 后台盯思源学堂的作业截止时间：判定在共享的 [ReminderChecks.lms]，这里只管排程。
 *
 * 一轮只拉一次学校待办（见 [com.xjtu.toolbox.lms.LmsDueCollector]），所以每小时一次，截止前能及时提醒。
 * 关掉这条提醒后 Worker 不跑，待办改由首页刷新一天一更。
 */
class LmsDeadlineWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = try {
        withContext(Dispatchers.IO + com.xjtu.toolbox.auth.SilentReAuth()) { com.xjtu.toolbox.dev.DemoOptions.normalOperation { ReminderChecks(AndroidReminderHost(applicationContext)).lms() } }
        Result.success()
    } catch (_: com.xjtu.toolbox.auth.StaleSessionOperation) {
        Result.success()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w("LmsDeadline", "本轮检查失败：${e.message}") // l10n-ignore
        Result.retry()
    }
}

object LmsDeadlineScheduler {
    private const val UNIQUE = "lms_deadline"

    fun apply(context: Context) {
        val app = context.applicationContext
        val wm = WorkManager.getInstance(app)
        val messages = ReminderStore.isEnabled(ReminderKind.LMS_MESSAGE)
        if (!messages && !ReminderStore.isEnabled(ReminderKind.LMS) || !HeadlessSessions.hasAccount()) {
            wm.cancelUniqueWork(UNIQUE)
            return
        }

        val request = PeriodicWorkRequestBuilder<LmsDeadlineWorker>(
            // 新消息要及时；截止提前两天就提醒，只开它时和课表、校园卡一样 4 小时一轮
            if (messages) 1 else 4, TimeUnit.HOURS,
            if (messages) 15 else 60, TimeUnit.MINUTES,
        )
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .setRequiresBatteryNotLow(true)
                    .setRequiresStorageNotLow(true)
                    .build()
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.MINUTES)
            .build()
        wm.enqueueUniquePeriodicWork(UNIQUE, ExistingPeriodicWorkPolicy.UPDATE, request)
    }
}
