package com.xjtu.toolbox.dev

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.xjtu.toolbox.demo.DemoScheduleHost

internal object DemoOptions {
    const val LAUNCH_ID = "developer-options"
    private const val FILE = "developer_options"
    private data class State(val enabled: Boolean, val demo: Boolean)
    @Volatile private var restored = false
    @Volatile var schedule: DemoScheduleHost? = null
        private set
    private var state by mutableStateOf(State(false, false))
    @Volatile var generation: Long = 0
        private set
    @Volatile var modeToken: String = "initial"
        private set
    var openDeveloperPage by mutableStateOf(false)

    val enabled get() = state.enabled
    val demo get() = state.demo
    fun isActive() = schedule != null

    @Synchronized
    fun captureNormalSession(): () -> Boolean {
        val expected = generation
        val epoch = com.xjtu.toolbox.account.AccountContext.switchEpoch
        return {
            !isActive() && generation == expected && com.xjtu.toolbox.account.AccountContext.switchEpoch == epoch
        }
    }

    suspend fun <T> normalOperation(block: suspend () -> T): T =
        com.xjtu.toolbox.auth.withSessionGuard(captureNormalSession(), block)

    @Synchronized
    fun restore(context: Context) {
        if (restored) return
        val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val enabled = prefs.getBoolean("enabled", false)
        val demo = enabled && prefs.getBoolean("demo", false)
        modeToken = prefs.getString("mode_token", null) ?: "initial"
        schedule = if (demo) DemoScheduleHost() else null
        state = State(enabled, demo)
        restored = true
    }

    fun unlock(context: Context): Boolean = save(context, State(true, state.demo))
    fun enter(context: Context): Boolean = state.enabled && save(context, State(true, true))
    fun exit(context: Context): Boolean = save(context, State(state.enabled, false))
    fun disable(context: Context): Boolean = save(context, State(false, false))

    @Synchronized
    private fun save(context: Context, next: State): Boolean {
        val previous = state
        val nextToken = if (previous.demo != next.demo) java.util.UUID.randomUUID().toString() else modeToken
        if (!context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
                .putBoolean("enabled", next.enabled).putBoolean("demo", next.demo)
                .putString("mode_token", nextToken).commit()
        ) return false
        if (previous.demo != next.demo) {
            schedule = if (next.demo) DemoScheduleHost() else null
            modeToken = nextToken
            generation++
        }
        state = next
        if (previous.demo != next.demo) {
            val app = context.applicationContext
            com.xjtu.toolbox.plugin.PluginOverlay.close()
            com.xjtu.toolbox.notification.DynamicScheduleScheduler.cancel(app)
            if (next.demo) {
                com.xjtu.toolbox.widget.AttendanceWidgetSync.clearQuerying(app)
                com.xjtu.toolbox.notification.ReminderNotifier.clearForDemo(app)
            }
            refreshWidgets(app)
            com.xjtu.toolbox.notification.DynamicScheduleScheduler.requestRefresh(app)
        }
        return true
    }

    @Synchronized
    fun publishIfCurrent(expected: Long, publish: () -> Unit) {
        if (generation == expected) publish()
    }

    fun refreshWidgets(context: Context, redrawOnly: Boolean = false) {
        com.xjtu.toolbox.widget.ScheduleWidgetUpdater.requestUpdate(context, resetToToday = false, refreshSmartWidget = false)
        com.xjtu.toolbox.widget.CampusCardWidgetUpdater.requestUpdate(context, refreshSmartWidget = false)
        com.xjtu.toolbox.widget.TodoWidgetUpdater.requestUpdate(context)
        com.xjtu.toolbox.widget.SmartWidgetUpdater.requestUpdate(context, redrawOnly = redrawOnly)
    }
}
