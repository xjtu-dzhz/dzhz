package com.xjtu.toolbox.util

import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.webkit.WebStorageCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.CompletableDeferred

/** Each attempt waits for the previous clear and publishes completion only after all storage callbacks. */
internal class WebViewClearBarrier(private val start: ((Result<Unit>) -> Unit) -> Unit) {
    @Volatile private var pending: CompletableDeferred<Unit>? = null
    val isClearing: Boolean get() = pending?.isCompleted == false

    @Synchronized fun clear() {
        val previous = pending
        val completion = CompletableDeferred<Unit>()
        pending = completion
        fun begin() {
            try {
                start { result ->
                    result.fold({ completion.complete(Unit) }, { completion.completeExceptionally(it) })
                }
            } catch (error: Exception) { completion.completeExceptionally(error) }
        }
        if (previous == null) begin() else previous.invokeOnCompletion { begin() }
    }

    suspend fun awaitReady() {
        // A new entry/retry gets a new attempt; never release the barrier by ignoring a failure.
        synchronized(this) { if (pending?.isCancelled == true) clear() }
        while (true) {
            val current = pending ?: return
            current.await()
            if (current === pending) return
        }
    }
}

/** Publish before identity changes. The callback-less framework deletion cannot release this barrier. */
internal object WebViewAccountStorage {
    private val barrier = WebViewClearBarrier { complete ->
        Handler(Looper.getMainLooper()).post {
            try {
                CookieManager.getInstance().removeAllCookies {
                    try {
                        CookieManager.getInstance().flush()
                        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA)) {
                            WebStorage.getInstance().deleteAllData()
                            error("当前 Android 系统 WebView 不支持确认存储清理完成，请更新后重试。")
                        }
                        WebStorageCompat.deleteBrowsingData(WebStorage.getInstance()) { complete(Result.success(Unit)) }
                    } catch (error: Exception) { complete(Result.failure(error)) }
                }
            } catch (error: Exception) { complete(Result.failure(error)) }
        }
    }
    val isClearing: Boolean get() = barrier.isClearing
    fun clear() = barrier.clear()
    suspend fun awaitReady() = barrier.awaitReady()
}
