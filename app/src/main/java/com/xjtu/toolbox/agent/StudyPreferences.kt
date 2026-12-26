package com.xjtu.toolbox.agent

import android.app.AppOpsManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Process
import android.provider.Settings
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.xjtu.toolbox.notification.AppNotificationChannels
import com.xjtu.toolbox.platform.showBriefMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val TARGETS = "targets"
private val Context.studyPrefs get() = getSharedPreferences("pidai_study", Context.MODE_PRIVATE)

internal fun Context.studyTargets(): Set<String> = studyPrefs.getStringSet(TARGETS, null).orEmpty()

internal fun Context.studyAccess(): StudyAccess {
    val notifications = getSystemService(NotificationManager::class.java)
    if (notifications?.areNotificationsEnabled() != true ||
        notifications.getNotificationChannel(AppNotificationChannels.CHANNEL_STUDY)?.importance == NotificationManager.IMPORTANCE_NONE
    ) return StudyAccess.NOTIFICATIONS
    val mode = getSystemService(AppOpsManager::class.java)?.unsafeCheckOpNoThrow(
        AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName,
    )
    if (mode != AppOpsManager.MODE_ALLOWED) return StudyAccess.USAGE
    if (!Settings.canDrawOverlays(this)) return StudyAccess.OVERLAY
    return StudyAccess.READY
}

@Composable
internal fun StudyPreferences() {
    val context = LocalContext.current
    var selected by remember { mutableStateOf(context.studyTargets()) }
    val running = StudyReminderService.running
    var access by remember(running, selected) {
        mutableStateOf(if (selected.isEmpty()) StudyAccess.READY else context.studyAccess())
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        selected = context.studyTargets()
        if (selected.isNotEmpty()) access = context.studyAccess()
    }
    StudyReminderPanel(
        running, access, selected,
        loadApps = {
            withContext(Dispatchers.IO) {
                val pm = context.packageManager
                val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                val apps = runCatching {
                    pm.queryIntentActivities(intent, 0).mapNotNull {
                        val id = it.activityInfo.packageName
                        if (id == context.packageName) null else StudyApp(id, it.loadLabel(pm).toString())
                    }
                }.getOrDefault(emptyList())
                // 卸载后仍可从选择里移除。
                (apps + selected.map { StudyApp(it, it) }).distinctBy { it.id }
                    .sortedWith(compareBy({ it.id !in selected }, { it.name }))
            }
        },
        saveSelection = {
            context.studyPrefs.edit().putStringSet(TARGETS, it).apply()
            selected = it
        },
        onAction = {
            val service = Intent(context, StudyReminderService::class.java)
            runCatching {
                if (running) context.stopService(service)
                else when (context.studyAccess()) {
                    StudyAccess.NOTIFICATIONS -> {
                        val manager = context.getSystemService(NotificationManager::class.java)
                        val settings = if (manager?.areNotificationsEnabled() == true) {
                            Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_CHANNEL_ID, AppNotificationChannels.CHANNEL_STUDY)
                        } else Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        context.startActivity(settings.putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                    }
                    StudyAccess.USAGE -> context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                    StudyAccess.OVERLAY -> context.startActivity(
                        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")),
                    )
                    StudyAccess.READY -> context.startService(service)
                }
            }.onFailure { showBriefMessage("操作失败，请检查系统权限设置") }
        },
    )
}
