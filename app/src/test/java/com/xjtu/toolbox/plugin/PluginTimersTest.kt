package com.xjtu.toolbox.plugin

import android.app.Application
import android.app.NotificationManager
import android.content.Context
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
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
class PluginTimersTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val nm get() = requireNotNull(context.getSystemService(NotificationManager::class.java))
    private val record = PluginRecord(
        id = "test.timer",
        versionCode = 1,
        versionName = "1.0",
        root = "test.timer/1",
        apk = "plugin.apk",
        installedAt = 1L,
        manifest = PluginManifest(id = "test.timer", name = "Test timer", type = "dex", versionCode = 1),
    )

    @Before
    fun enableDnd() {
        shadowOf(nm).setNotificationPolicyAccessGranted(true)
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        PluginRegistry.apkFile(context, record).also {
            it.parentFile?.mkdirs()
            it.writeBytes(byteArrayOf())
        }
    }

    @Test
    fun takesDueTimerOnceAfterReopenAndReleasesDndBeforeCallback() {
        val now = System.currentTimeMillis()
        val timers = PluginTimers(context)
        assertFalse(timers.schedule(record, now, focusDnd = true))
        assertTrue(timers.schedule(record, now + 60_000L, focusDnd = true))
        assertTrue(timers.reconcile(listOf(record), consumeDue = false).isEmpty())
        assertEquals(NotificationManager.INTERRUPTION_FILTER_PRIORITY, nm.currentInterruptionFilter)

        val reopened = PluginTimers(context)
        val due = reopened.reconcile(listOf(record), consumeDue = true, now = now + 60_000L)
        assertEquals(now + 60_000L, due.single().endsAtMs)
        assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, nm.currentInterruptionFilter)
        assertTrue(reopened.reconcile(listOf(record), consumeDue = true, now = now + 60_000L).isEmpty())
    }

    @Test
    fun replacementInheritsNeitherTimerNorDnd() {
        val timers = PluginTimers(context)
        assertTrue(timers.schedule(record, System.currentTimeMillis() + 60_000L, focusDnd = true))
        timers.reconcile(listOf(record), consumeDue = false)
        assertEquals(NotificationManager.INTERRUPTION_FILTER_PRIORITY, nm.currentInterruptionFilter)

        val replacement = record.copy(installedAt = 2L)
        timers.reconcile(listOf(replacement), consumeDue = false)
        assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, nm.currentInterruptionFilter)
        val due = timers.reconcile(listOf(replacement), consumeDue = true, now = System.currentTimeMillis() + 120_000L)
        assertTrue(due.isEmpty())
    }

    @Test
    fun disablingTimerPluginDoesNotClearAnotherPluginsDnd() {
        val another = record.copy(id = "test.another", manifest = record.manifest.copy(id = "test.another"))
        val timers = PluginTimers(context)
        val end = System.currentTimeMillis() + 60_000L
        assertTrue(timers.schedule(record, end, focusDnd = true))
        assertTrue(timers.schedule(another, end, focusDnd = true))

        timers.reconcile(listOf(record.copy(enabled = false), another), consumeDue = false)
        assertEquals(NotificationManager.INTERRUPTION_FILTER_PRIORITY, nm.currentInterruptionFilter)
        assertTrue(timers.cancel(another.id))
        timers.reconcile(listOf(another), consumeDue = false)
        assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, nm.currentInterruptionFilter)
    }
}
