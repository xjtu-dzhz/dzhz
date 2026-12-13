package com.xjtu.toolbox.notification

import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.os.PowerManager
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
class AutoDndSchedulerTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val nm: NotificationManager get() = requireNotNull(context.getSystemService(NotificationManager::class.java))
    private val prefs get() = context.getSharedPreferences("auto_dnd", Context.MODE_PRIVATE)

    @Before
    fun grantDndAccess() {
        shadowOf(nm).setNotificationPolicyAccessGranted(true)
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
    }

    @Test
    fun newFocusRequestCanStartAfterAnOrphanedSession() {
        prefs.edit()
            .putStringSet("owners", emptySet())
            .putBoolean("applied", true)
            .putBoolean("switched", true)
            .putInt("saved_filter", NotificationManager.INTERRUPTION_FILTER_ALL)
            .commit()

        AutoDndScheduler.setPluginTimerActive(context, true)
        assertEquals(NotificationManager.INTERRUPTION_FILTER_PRIORITY, nm.currentInterruptionFilter)
        AutoDndScheduler.setPluginTimerActive(context, false)
        assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, nm.currentInterruptionFilter)
    }

    @Test
    fun releasingLastRequestWithoutPermissionClearsOldSession() {
        AutoDndScheduler.setPluginTimerActive(context, true)
        shadowOf(nm).setNotificationPolicyAccessGranted(false)

        AutoDndScheduler.setPluginTimerActive(context, false)
        assertEquals(false, prefs.getBoolean("applied", false))

        shadowOf(nm).setNotificationPolicyAccessGranted(true)
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        AutoDndScheduler.setPluginTimerActive(context, true)
        assertEquals(NotificationManager.INTERRUPTION_FILTER_PRIORITY, nm.currentInterruptionFilter)
    }

    @Test
    fun leavingFocusKeepsClassOrLibraryDndActive() {
        AutoDndScheduler.setEnabled(context, true)
        val power = requireNotNull(context.getSystemService(PowerManager::class.java))
        shadowOf(power).setIsInteractive(false)
        val now = 0L // 校园时间 08:00
        prefs.edit().putBoolean("library_inside", true).putLong("library_confirmed_at", now).commit()
        assertEquals(now + AutoDndScheduler.LIBRARY_STALE_MS, AutoDndScheduler.apply(context, emptyList(), now))
        AutoDndScheduler.setPluginTimerActive(context, true)

        AutoDndScheduler.setPluginTimerActive(context, false)
        assertEquals(NotificationManager.INTERRUPTION_FILTER_PRIORITY, nm.currentInterruptionFilter)

        AutoDndScheduler.setEnabled(context, false)
        assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, nm.currentInterruptionFilter)
    }

    @Test
    fun legacyScheduleMarkKeepsFocusDndActiveWhenScheduleEndsFirst() {
        prefs.edit()
            .putBoolean("applied", true)
            .putInt("saved_filter", NotificationManager.INTERRUPTION_FILTER_ALL)
            .commit()
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
        AutoDndScheduler.setPluginTimerActive(context, true)

        AutoDndScheduler.restore(context)
        assertEquals(NotificationManager.INTERRUPTION_FILTER_PRIORITY, nm.currentInterruptionFilter)

        AutoDndScheduler.setPluginTimerActive(context, false)
        assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, nm.currentInterruptionFilter)
    }

    @Test
    fun preexistingDndFilterSurvivesFocusAndRest() {
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_NONE)
        AutoDndScheduler.setPluginTimerActive(context, true)
        assertEquals(NotificationManager.INTERRUPTION_FILTER_NONE, nm.currentInterruptionFilter)

        AutoDndScheduler.setPluginTimerActive(context, false)
        assertEquals(NotificationManager.INTERRUPTION_FILTER_NONE, nm.currentInterruptionFilter)
    }
}
