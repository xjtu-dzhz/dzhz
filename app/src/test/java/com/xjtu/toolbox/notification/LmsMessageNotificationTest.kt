package com.xjtu.toolbox.notification

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import com.xjtu.toolbox.MainActivity
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.nav.appRouteOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
class LmsMessageNotificationTest {
    @Test fun differentGroupsRetainTheirOwnTapTarget() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        AppNotificationChannels.ensureChannels(app)
        val targets = mapOf(
            "homework" to AppRoute.Lms(7, 42),
            "exam" to AppRoute.Lms(7, -42),
            "bulletin" to AppRoute.Lms(bulletinId = 42),
        )
        targets.forEach { (group, route) ->
            assertTrue(ReminderNotifier.notifyLmsMessages(app, group, group, listOf("提醒"), route))
        }
        // 全部发布后再解析，才能检测 FLAG_UPDATE_CURRENT 覆盖其他组的 extras。
        val active = checkNotNull(app.getSystemService(NotificationManager::class.java)).activeNotifications
        targets.forEach { (group, route) ->
            val notification = active.single { it.notification.channelId == AppNotificationChannels.lmsChannel(group) }.notification
            val intent = shadowOf(notification.contentIntent).savedIntent
            assertTrue(MainActivity.isInternalLaunchIntent(intent))
            val id = checkNotNull(intent.getStringExtra(MainActivity.EXTRA_LAUNCH_ROUTE))
            assertEquals(route, appRouteOf(id))
        }
    }
}
