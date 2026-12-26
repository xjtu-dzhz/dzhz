package com.xjtu.toolbox.agent

import android.app.Application
import android.app.Service
import android.content.Intent
import androidx.lifecycle.Lifecycle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class StudyReminderServiceTest {
    @Test fun missingAccessNeverStartsForegroundOrRestarts() {
        val app = RuntimeEnvironment.getApplication()
        app.getSharedPreferences("pidai_study", android.content.Context.MODE_PRIVATE).edit()
            .putStringSet("targets", setOf("example.game")).apply()
        val controller = Robolectric.buildService(StudyReminderService::class.java).create()
        val service = controller.get()
        try {
            assertEquals(Service.START_NOT_STICKY, service.onStartCommand(Intent(), 0, 1))
            assertFalse(StudyReminderService.running)
            assertNull(shadowOf(service).lastForegroundNotification)
        } finally {
            controller.destroy()
        }
        assertEquals(Lifecycle.State.DESTROYED, service.lifecycle.currentState)
    }
}
