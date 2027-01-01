package com.xjtu.toolbox.main

import android.app.Application
import com.xjtu.toolbox.data.CredentialStore
import com.xjtu.toolbox.platform.initAndroidPlatform
import com.xjtu.toolbox.platform.initDataPlatform
import com.xjtu.toolbox.update.AppUpdateInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class LaunchNoticesTest {

    private fun createNotices(): LaunchNotices {
        val context = RuntimeEnvironment.getApplication()
        initAndroidPlatform(context)
        initDataPlatform(context)
        return LaunchNotices(context, CredentialStore(context), CoroutineScope(SupervisorJob()))
    }

    @Test
    fun checkOnceExecutesActionOnlyOnce() = runTest {
        val notices = createNotices()

        var count = 0
        notices.checkOnce { count++ }
        notices.checkOnce { count++ }
        assertEquals(1, count)
    }

    @Test
    fun checkOnceResetsLatchWhenCancelledAndRethrows() = runTest {
        val notices = createNotices()

        var cancelled = false
        try {
            notices.checkOnce { throw CancellationException("cancelled") }
        } catch (_: CancellationException) {
            cancelled = true
        }
        assertTrue(cancelled)

        var count = 0
        notices.checkOnce { count++ }
        notices.checkOnce { count++ }
        assertEquals(1, count)
    }

    private val day = LocalDate(2027, 1, 2)
    private fun update(version: String) = AppUpdateInfo(version, "", "", "", channelLabel = "")

    @Test
    fun postponedUpdateComesBackAfterThreeAndSevenDaysThenStops() {
        val notices = createNotices()
        val update = update("99.0.1")
        fun after(days: Int) = day.plus(days, DateTimeUnit.DAY)

        assertTrue(notices.offer(update, day))
        notices.dismissAutoUpdate(day)
        assertFalse(notices.offer(update, day))
        assertFalse(notices.offer(update, after(2)))
        assertTrue(notices.offer(update, after(3)))
        notices.dismissAutoUpdate(after(3))
        notices.pendingUpdate = update
        assertNotNull("稍后提醒的，首页更新条留着", notices.heroNotice())
        assertTrue(notices.offer(update, after(10)))
        assertTrue(notices.isLastReminder)
        notices.dismissAutoUpdate(after(10))
        assertFalse(notices.offer(update, after(100)))
        assertNull("不再提醒的一起收掉", notices.heroNotice())
    }

    @Test
    fun nothingElseIsAskedWhileTheLaunchCheckIsOpen() {
        val notices = createNotices()
        assertFalse("还没查完", notices.settled)
    }

    @Test
    fun closingAnUpdateOpenedByTheUserIsNotAPostponement() {
        val notices = createNotices()
        val update = update("99.0.2")
        notices.pendingUpdate = update
        notices.openUpdate(null)
        assertEquals(update, notices.autoUpdate)
        notices.dismissAutoUpdate(day)
        assertTrue(notices.offer(update, day))
    }

    @Test
    fun installingAnotherVersionForgetsPostponements() {
        val notices = createNotices()
        val update = update("99.0.3")
        notices.offer(update, day)
        notices.dismissAutoUpdate(day)
        CredentialStore(RuntimeEnvironment.getApplication()).lastRunVersion = "0.0.1"
        notices.noteVersion()
        assertTrue(notices.offer(update, day))
    }

    @Test
    fun reconcileInboxForAccountRunsWithoutDialog() = runTest {
        val notices = createNotices()

        notices.bulletins.reconcileInboxForAccount()
        assertNull(notices.bulletins.dialog)
    }
}
