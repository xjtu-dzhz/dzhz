package com.xjtu.toolbox.util

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.webkit.WebStorageCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/** Each attempt waits for the previous clear and publishes completion only after all storage callbacks. */
internal class WebViewClearBarrier(
    private val timeoutMillis: Long = 15_000,
    private val start: ((Result<Unit>) -> Unit) -> Unit,
) {
    @Volatile private var pending: CompletableDeferred<Unit>? = null
    private var latestIntent: () -> Unit = {}
    private var latestSuccess: () -> Unit = {}
    val isClearing: Boolean get() = pending?.isCompleted == false
    val hasAttempt: Boolean get() = pending != null

    @Synchronized fun clear(beforePublish: () -> Unit = {}, onLatestSuccess: () -> Unit = {}) {
        // Persist and publish under the same lock as completion, so an older callback cannot erase new intent.
        beforePublish()
        latestIntent = beforePublish
        latestSuccess = onLatestSuccess
        val previous = pending
        val completion = CompletableDeferred<Unit>()
        pending = completion
        fun begin() {
            try {
                start { result ->
                    synchronized(this) {
                        try {
                            result.getOrThrow()
                            if (pending === completion) onLatestSuccess()
                            completion.complete(Unit)
                        } catch (error: Exception) { completion.completeExceptionally(error) }
                    }
                }
            } catch (error: Exception) { completion.completeExceptionally(error) }
        }
        if (previous == null) begin() else previous.invokeOnCompletion { begin() }
    }

    suspend fun awaitReady() {
        // A new entry/retry gets a new attempt; never release the barrier by ignoring a failure.
        synchronized(this) { if (pending?.isCancelled == true) clear(latestIntent, latestSuccess) }
        while (true) {
            val current = pending ?: return
            // A timed-out caller must not start a second deletion while the first may still be running.
            check(withTimeoutOrNull(timeoutMillis) { current.await(); true } == true) {
                "网页会话清理超时，请稍后重试或更新系统 WebView。"
            }
            if (current === pending) return
        }
    }
}

internal class WebViewStorageGuard(
    private val intent: SharedPreferences,
    private val barrier: WebViewClearBarrier,
) {
    @Synchronized fun clear() {
        barrier.clear(beforePublish = {
            check(intent.edit().putBoolean("required", true).commit()) { "无法保存网页会话清理状态" }
        }) {
            check(intent.edit().putBoolean("required", false).commit()) { "无法确认网页会话清理状态" }
        }
    }

    suspend fun awaitReady() {
        synchronized(this) {
            if (!barrier.hasAttempt && intent.getBoolean("required", true)) clear()
        }
        barrier.awaitReady()
    }
}

/** Publish before identity changes. The callback-less framework deletion cannot release this barrier. */
internal object WebViewAccountStorage {
    private var guard: WebViewStorageGuard? = null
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
    @Synchronized private fun guard(context: Context): WebViewStorageGuard =
        guard ?: WebViewStorageGuard(
            context.applicationContext.getSharedPreferences("webview_cleanup", Context.MODE_PRIVATE), barrier,
        ).also { guard = it }
    fun clear(context: Context) = guard(context).clear()
    suspend fun awaitReady(context: Context) = guard(context).awaitReady()
}
