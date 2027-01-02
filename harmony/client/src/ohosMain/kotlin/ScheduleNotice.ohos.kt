package com.xjtu.toolbox.harmony

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.xjtu.toolbox.notification.DynamicSchedulePreferences
import com.xjtu.toolbox.platform.showBriefMessage
import com.xjtu.toolbox.settings.DynamicScheduleControls

internal class ScheduleNotifications {
    private val preferences = DynamicSchedulePreferences()
    val controls = DynamicScheduleControls(
        enabled = preferences.enabled,
        walkHint = preferences.walkHint,
        saveEnabled = { preferences.enabled = it },
        saveWalkHint = { preferences.walkHint = it },
    )
    var access by mutableStateOf("")
        private set

    // 系统设置可能以面板形式返回，没有新的 ON_RESUME。即便状态相同也要重新检查一次。
    var settingsRevision by mutableStateOf(0L)
        private set

    suspend fun requestPermission(): Boolean? {
        val result = try {
            Host.call("scheduleNoticePermission", "")
        } catch (_: HostError) {
            showBriefMessage("无法申请通知权限，请稍后重试")
            return null
        }
        if (result.isEmpty()) return null
        access = result
        // Discard any status query started before the permission prompt returned.
        settingsRevision++
        return when (result) {
            "enabled" -> true
            "disabled" -> false
            else -> null
        }
    }

    suspend fun refreshAccess(): Boolean {
        val revision = settingsRevision
        val result = try {
            Host.call("scheduleNoticeStatus", "")
        } catch (_: HostError) {
            "disabled"
        }
        if (revision == settingsRevision) access = result
        return access == "enabled"
    }

    suspend fun openSettings() {
        try {
            val result = Host.call("scheduleNoticeSettings", "")
            if (result.isNotEmpty()) {
                access = result
                settingsRevision++
            }
        } catch (_: HostError) {
            showBriefMessage("无法打开系统设置，请在应用信息中调整")
        }
    }

    suspend fun openSceneSettings() {
        try {
            Host.call("openSceneSettings", "")
        } catch (_: HostError) {
            showBriefMessage("无法打开系统情景模式设置，请手动前往设置 → 情景模式")
        }
    }

    /** 返回系统收下的那些时刻；没收下的留给后台检查补发。 */
    suspend fun syncProxyReminders(
        events: List<ScheduleProxyReminderPlan.ScheduleProxyEvent>,
        nowMs: Long,
        enabled: Boolean,
        current: (() -> Boolean)?,
    ): Set<Long> {
        val guardedEnqueue: ((() -> Unit) -> Unit)? = if (current == null) null else { enqueue ->
            mobileAccounts.withIdentityLock { if (current()) enqueue() }
        }
        val planned = if (enabled) ScheduleProxyReminderPlan.planProxyReminders(events, nowMs) else emptyList()
        return try {
            val result = Host.call(
                "scheduleProxyReminderSync", "", ScheduleProxyReminderPlan.encodeProxyReminders(planned), enqueueWith = guardedEnqueue,
            )
            if (ScheduleProxyReminderPlan.acceptedAll(result)) planned.mapTo(HashSet()) { it.deadlineMs } else emptySet()
        } catch (_: HostError) {
            // Transient failures retry on next foreground or schedule revision without dropping live timers.
            emptySet()
        }
    }
}
