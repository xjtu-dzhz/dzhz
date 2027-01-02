package com.xjtu.toolbox.usage

import android.app.AppOpsManager
import android.app.KeyguardManager
import android.app.usage.UsageEvents.Event
import android.app.usage.UsageStatsManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Process
import android.provider.Settings
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.account.restoreIfNeeded
import com.xjtu.toolbox.dev.DemoOptions
import com.xjtu.toolbox.util.PhoneRest
import com.xjtu.toolbox.util.PhoneRestSource
import com.xjtu.toolbox.util.ScreenChange
import com.xjtu.toolbox.util.ScreenMoment
import java.util.concurrent.TimeUnit

/** 从系统的使用记录里取亮屏、熄屏、上锁和解锁的时刻，应用名一概不读。 */
class AndroidPhoneRest(private val context: Context) : PhoneRestSource {
    override val installedAtMs: Long by lazy { context.packageManager.getPackageInfo(context.packageName, 0).firstInstallTime }

    override fun allowed(): Boolean = context.getSystemService(AppOpsManager::class.java)
        .unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName) == AppOpsManager.MODE_ALLOWED

    override fun openSettings() {
        val list = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(Intent(list).setData(Uri.parse("package:${context.packageName}")))
        } catch (_: ActivityNotFoundException) {
            // 有的系统不能直接到本应用那一页，打开列表让用户自己找
            runCatching { context.startActivity(list) }
        }
    }

    override fun hasLock(): Boolean = context.getSystemService(KeyguardManager::class.java).isDeviceSecure

    override fun moments(fromMs: Long): List<ScreenMoment> {
        val events = context.getSystemService(UsageStatsManager::class.java).queryEvents(fromMs, System.currentTimeMillis()) ?: return emptyList()
        val event = Event()
        return buildList {
            while (events.hasNextEvent() && events.getNextEvent(event)) {
                val change = when (event.eventType) {
                    Event.SCREEN_INTERACTIVE -> ScreenChange.ON
                    Event.SCREEN_NON_INTERACTIVE -> ScreenChange.OFF
                    Event.KEYGUARD_SHOWN -> ScreenChange.LOCKED
                    Event.KEYGUARD_HIDDEN -> ScreenChange.UNLOCKED
                    Event.DEVICE_SHUTDOWN, Event.DEVICE_STARTUP -> ScreenChange.POWER
                    else -> continue
                }
                add(ScreenMoment(event.timeStamp, change))
            }
        }
    }

    override fun switched(on: Boolean) = PhoneRestWorker.sync(context, on)
}

/** 几天不开盒子时也要取：系统的记录只留几天。只读本机，不联网。 */
class PhoneRestWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (!DemoOptions.isActive()) {
            AccountContext.restoreIfNeeded()
            PhoneRest.take(AccountContext.activeAccountId)
        }
        return Result.success()
    }

    companion object {
        private const val UNIQUE = "phone_rest"

        fun sync(context: Context, on: Boolean) {
            val work = WorkManager.getInstance(context)
            if (!on) work.cancelUniqueWork(UNIQUE)
            else work.enqueueUniquePeriodicWork(
                UNIQUE, ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<PhoneRestWorker>(1, TimeUnit.DAYS).build(),
            )
        }
    }
}
