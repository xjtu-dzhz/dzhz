package com.xjtu.toolbox.agent

import android.app.KeyguardManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents.Event
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.view.Display
import android.view.Gravity
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.xjtu.toolbox.R
import com.xjtu.toolbox.notification.AppNotificationChannels
import com.xjtu.toolbox.platform.showBriefMessage
import com.xjtu.toolbox.ui.theme.XJTUToolBoxTheme
import com.xjtu.toolbox.util.RequestCodes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 只由前台设置页启动。进程结束即结束本次督学，不开机自启。 */
class StudyReminderService : Service(), SavedStateRegistryOwner {
    override val lifecycle = LifecycleRegistry(this)
    private val registry = SavedStateRegistryController.create(this)
    override val savedStateRegistry get() = registry.savedStateRegistry
    private var bubble: ComposeView? = null

    override fun onCreate() {
        super.onCreate()
        registry.performRestore(null)
        lifecycle.currentState = Lifecycle.State.RESUMED
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null || intent.action == STOP) {
            stopSelf()
        } else if (!running) {
            val targets = studyTargets()
            if (targets.isEmpty() || studyAccess() != StudyAccess.READY) {
                stopSelf()
                return START_NOT_STICKY
            }
            lifecycleScope.launch {
                try {
                    startNotification()
                    running = true
                    monitor(StudyReminder(targets))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: RuntimeException) {
                    showBriefMessage("督学已停止，请检查悬浮窗、使用情况访问和通知权限")
                } finally {
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun startNotification() {
        val stop = PendingIntent.getService(
            this, RequestCodes.STUDY_STOP, Intent(this, javaClass).setAction(STOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, AppNotificationChannels.CHANNEL_STUDY)
            .setSmallIcon(R.drawable.ic_notification_app)
            .setContentTitle("小岱正在督学")
            .setContentText("正在本机查看前台应用，点此停止")
            .setContentIntent(stop)
            .setDeleteIntent(stop)
            .setSilent(true)
            .setOngoing(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, 3213, notification, type)
    }

    private fun unlocked() = getSystemService(PowerManager::class.java)?.isInteractive == true &&
        getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == false

    private suspend fun monitor(reminder: StudyReminder) {
        val usage = getSystemService(UsageStatsManager::class.java) ?: return
        // 两次查询之间也可能锁屏再解锁。收到广播立即移走气泡，并从解锁时刻重新计时。
        var since: Long? = if (unlocked()) System.currentTimeMillis() else null
        val screen = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                since = if (intent.action != Intent.ACTION_SCREEN_OFF && unlocked()) System.currentTimeMillis() else null
                reminder.clearForeground()
                hideBubble()
            }
        }
        val filter = IntentFilter(Intent.ACTION_SCREEN_OFF).apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        ContextCompat.registerReceiver(this, screen, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        try {
            while (studyAccess() == StudyAccess.READY) {
                val now = System.currentTimeMillis()
                val from = since
                if (!unlocked()) {
                    since = null
                    reminder.clearForeground()
                } else if (from == null || now - from !in 0L..30_000L) {
                    // 首次解锁、校时或长时间挂起都不补查。
                    since = now
                    reminder.clearForeground()
                } else if (now > from) {
                    val events = withContext(Dispatchers.IO) { usage.queryEvents(from, now) }
                    // 等待系统返回时发生了锁屏，丢弃整批并保留广播更新的起点。
                    if (from != since || !unlocked()) continue
                    since = now
                    if (events == null) reminder.clearForeground()
                    val event = Event()
                    while (events?.hasNextEvent() == true && events.getNextEvent(event)) {
                        when (event.eventType) {
                            Event.ACTIVITY_RESUMED -> reminder.resumed(event.packageName)
                            Event.ACTIVITY_PAUSED -> reminder.paused(event.packageName)
                            Event.SCREEN_NON_INTERACTIVE, Event.KEYGUARD_SHOWN -> reminder.clearForeground()
                        }
                    }
                }
                val message = reminder.message(SystemClock.elapsedRealtime())
                if (message == null) hideBubble()
                else if (bubble == null) showBubble(message, reminder)
                // 平时每十秒查一次，气泡在场时加快，以便离开应用就收起。
                delay(if (bubble == null) 10_000L else 1_000L)
            }
        } finally {
            unregisterReceiver(screen)
        }
    }

    private fun showBubble(message: String, reminder: StudyReminder) {
        val display = getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY) ?: return
        val window = createDisplayContext(display).createWindowContext(LayoutParams.TYPE_APPLICATION_OVERLAY, null)
        val manager = window.getSystemService(WindowManager::class.java) ?: return
        val params = LayoutParams(
            LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, LayoutParams.TYPE_APPLICATION_OVERLAY,
            LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            y = (window.resources.displayMetrics.density * 96).toInt()
        }
        val view = ComposeView(window).apply {
            setViewTreeLifecycleOwner(this@StudyReminderService)
            setViewTreeSavedStateRegistryOwner(this@StudyReminderService)
            setContent {
                XJTUToolBoxTheme(applySystemBars = false) {
                    StudyBubble(message) {
                        reminder.dismiss()
                        hideBubble()
                    }
                }
            }
        }
        manager.addView(view, params)
        bubble = view
        view.translationX = 48 * window.resources.displayMetrics.density
        view.animate().translationX(0f).setDuration(250).start()
    }

    private fun hideBubble() {
        val view = bubble ?: return
        bubble = null
        view.animate().cancel()
        try {
            view.context.getSystemService(WindowManager::class.java)?.removeView(view)
        } catch (_: IllegalArgumentException) {
            // 系统撤回悬浮窗权限时，窗口可能已经被移除。
            view.disposeComposition()
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) = stopSelf()

    override fun onDestroy() {
        running = false
        lifecycle.currentState = Lifecycle.State.DESTROYED
        hideBubble()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    companion object {
        private const val STOP = "study.stop"
        var running by mutableStateOf(false)
            private set
    }
}
