package com.xjtu.toolbox.sports

import android.app.Application
import android.os.Looper
import android.webkit.CookieManager
import com.xjtu.toolbox.util.WebViewAccountStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
class SportsWebStorageTest {
    @Test fun newPagesWaitForAllQueuedAccountCookieClearCallbacks() {
        val cookies = CookieManager.getInstance()
        cookies.setCookie(SPORTS_RUN_WEB_ORIGIN, "synthetic=old-account; Path=/; Secure")
        WebViewAccountStorage.clear()
        WebViewAccountStorage.clear()
        var ready = false
        val job = CoroutineScope(Dispatchers.Main).launch {
            WebViewAccountStorage.awaitReady()
            ready = true
        }
        assertTrue(WebViewAccountStorage.isClearing)
        assertFalse(ready)
        for (attempt in 0 until 500) {
            shadowOf(Looper.getMainLooper()).idle()
            if (ready) break
            Thread.sleep(5)
        }
        try {
            assertTrue(ready)
            assertFalse(WebViewAccountStorage.isClearing)
            assertNull(cookies.getCookie(SPORTS_RUN_WEB_ORIGIN))
        } finally { job.cancel() }
    }
}
