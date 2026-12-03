package com.xjtu.toolbox.sports

import android.app.Application
import android.os.Looper
import android.webkit.CookieManager
import com.xjtu.toolbox.util.WebViewClearBarrier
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
    private fun until(check: () -> Boolean) {
        repeat(500) {
            shadowOf(Looper.getMainLooper()).idle()
            if (check()) return
            Thread.sleep(5)
        }
        assertTrue(check())
    }

    @Test fun cookieDeletionAloneDoesNotReleaseTheBarrierAndQueuedClearsAreSerialized() {
        val cookies = CookieManager.getInstance()
        cookies.setCookie(SPORTS_RUN_WEB_ORIGIN, "synthetic=old-account; Path=/; Secure")
        val storageCallbacks = mutableListOf<(Result<Unit>) -> Unit>()
        val barrier = WebViewClearBarrier { complete ->
            cookies.removeAllCookies { storageCallbacks.add(complete) }
        }
        barrier.clear()
        barrier.clear()
        var ready = false
        val job = CoroutineScope(Dispatchers.Main).launch { barrier.awaitReady(); ready = true }
        try {
            until { storageCallbacks.size == 1 }
            assertNull(cookies.getCookie(SPORTS_RUN_WEB_ORIGIN))
            assertTrue(barrier.isClearing)
            assertFalse(ready)
            storageCallbacks[0](Result.success(Unit))
            until { storageCallbacks.size == 2 }
            assertFalse(ready)
            storageCallbacks[1](Result.success(Unit))
            until { ready }
            assertFalse(barrier.isClearing)
        } finally { job.cancel() }
    }

    @Test fun retryCreatesAFreshClearAndWaitsForItsSuccessfulCompletion() {
        val callbacks = mutableListOf<(Result<Unit>) -> Unit>()
        val barrier = WebViewClearBarrier { callbacks.add(it) }
        barrier.clear()
        callbacks.single()(Result.failure(IllegalStateException("synthetic deletion failure")))
        var ready = false
        val job = CoroutineScope(Dispatchers.Main).launch { barrier.awaitReady(); ready = true }
        try {
            until { callbacks.size == 2 }
            assertFalse(ready)
            assertTrue(barrier.isClearing)
            callbacks[1](Result.success(Unit))
            until { ready }
        } finally { job.cancel() }
    }
}
