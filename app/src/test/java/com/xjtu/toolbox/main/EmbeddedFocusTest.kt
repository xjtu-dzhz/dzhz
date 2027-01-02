package com.xjtu.toolbox.main

import android.app.Activity
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import com.xjtu.toolbox.testing.ComposeTestApplication
import java.time.Duration
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

/** 返回时收走网页的焦点：退场期间不许再拿回来，页面退到一半又被打开的，之后要能重新点进输入框。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = ComposeTestApplication::class)
@LooperMode(LooperMode.Mode.PAUSED)
class EmbeddedFocusTest {
    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val root = FrameLayout(activity)
    private val web = View(activity).apply {
        isFocusable = true
        isFocusableInTouchMode = true
    }

    private fun leavePage() {
        root.addView(web, 100, 100)
        activity.setContentView(root)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(web.requestFocus())
        dropEmbeddedFocus(root)
        assertFalse(web.hasFocus())
        assertFalse("退场途中不能再拿到焦点", web.requestFocus())
    }

    private fun settle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(FOCUS_RESTORE_MS))

    @Test fun `页面又被打开后，网页能重新获得焦点`() {
        leavePage()
        settle()
        assertTrue(web.isFocusableInTouchMode)
        assertTrue(web.requestFocus())
    }

    @Test fun `已经移除的网页不恢复`() {
        leavePage()
        root.removeView(web)
        settle()
        assertFalse(web.isFocusable)
    }
}
