package com.xjtu.toolbox.notification

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import com.xjtu.toolbox.account.Account
import com.xjtu.toolbox.account.AccountStore
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.platform.initAndroidPlatform
import com.xjtu.toolbox.platform.initDataPlatform
import kotlinx.datetime.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ExamNotificationTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val owner = "exam-notice-a"
    private val shown get() = app.getSystemService(NotificationManager::class.java).activeNotifications.toList()

    @Before fun setUp() {
        initAndroidPlatform(app)
        initDataPlatform(app)
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        AppNotificationChannels.ensureChannels(app)
        AccountStore().upsert(Account(owner, "synthetic-pw"), setActive = true)
    }

    @After fun tearDown() {
        AccountStore().list().forEach { AccountStore().remove(it.accountId) }
    }

    private fun notice(text: String, day: Int = 22) = ExamReminderPlan.Notice(
        LocalDate(2026, 12, day), ReminderMessage(ReminderMessage.EXAM, "9:00 考试：高等数学", text, AppRoute.Schedule),
        until = System.currentTimeMillis() + 3_600_000L, due = setOf("x"),
    )

    private fun alertsOnce(notification: Notification) = notification.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0

    @Test fun `同一天只占一条，换文字不响，到开考由系统撤掉`() {
        assertTrue(ReminderNotifier.notifyExam(app, owner, notice("1 小时内")))
        assertFalse(alertsOnce(shown.single().notification))
        ReminderNotifier.updateExam(app, owner, notice("半小时内"))
        val updated = shown.single().notification
        assertEquals("半小时内", updated.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertTrue(alertsOnce(updated))
        assertTrue(updated.timeoutAfter in 1L..3_600_000L)
    }

    @Test fun `用户划掉后换文字不再放回去，取消的和换账号的撤掉`() {
        ReminderNotifier.updateExam(app, owner, notice("半小时内"))
        assertTrue(shown.isEmpty())

        ReminderNotifier.notifyExam(app, owner, notice("1 天内"))
        ReminderNotifier.notifyExam(app, owner, notice("3 天内", day = 24))
        ReminderNotifier.cancelExamsExcept(app, listOf(notice("3 天内", day = 24)))
        assertEquals("3 天内", shown.single().notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        ReminderNotifier.cancelTimedExcept(app, "exam-notice-b")
        assertTrue(shown.isEmpty())
    }
}
