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

internal class WebViewCleanupUnsupportedException(message: String) : IllegalStateException(message)

/** Each attempt waits for the previous clear and publishes completion only after all storage callbacks. */
internal class WebViewClearBarrier(
    private val timeoutMillis: Long = 15_000,
    private val start: ((Result<Unit>) -> Unit) -> Unit,
) {
    @Volatile private var pending: CompletableDeferred<Unit>? = null
    @Volatile private var currentFailure: Throwable? = null
    private var latestIntent: () -> Unit = {}
    private var latestSuccess: () -> Unit = {}
    val isClearing: Boolean get() = pending?.isCompleted == false
    val hasAttempt: Boolean get() = pending != null
    val failure: Throwable? get() = currentFailure

    @Synchronized fun clear(beforePublish: () -> Unit = {}, onLatestSuccess: () -> Unit = {}) {
        // Persist and publish under the same lock as completion, so an older callback cannot erase new intent.
        beforePublish()
        latestIntent = beforePublish
        latestSuccess = onLatestSuccess
        currentFailure = null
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
                        } catch (error: Exception) {
                            if (pending === completion) currentFailure = error
                            completion.completeExceptionally(error)
                        }
                    }
                }
            } catch (error: Exception) {
                if (pending === completion) currentFailure = error
                completion.completeExceptionally(error)
            }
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

    /**
     * General browsing may continue after the legacy clear when this provider cannot confirm WebStorage deletion.
     * Authenticated Campus Sports pages keep [requireConfirmed] true and stay fail-closed.
     */
    suspend fun awaitReady(requireConfirmed: Boolean = true): Boolean {
        while (true) {
            var retry = false
            synchronized(this) {
                val failure = barrier.failure
                if (failure is WebViewCleanupUnsupportedException) {
                    if (!requireConfirmed) return false
                    throw failure
                }
                if (!barrier.hasAttempt && intent.getBoolean("required", true)) {
                    clear()
                    retry = true
                } else if (failure != null) {
                    // A completed callback failure is no longer running; only an explicit retry starts a new clear.
                    clear()
                    retry = true
                }
            }
            if (!retry) break
        }
        try {
            barrier.awaitReady()
            return true
        } catch (error: WebViewCleanupUnsupportedException) {
            if (!requireConfirmed) return false
            throw error
        }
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
                            throw WebViewCleanupUnsupportedException(
                                "当前 Android 系统 WebView 不支持确认存储清理完成，请更新系统 WebView 后重试。",
                            )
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
    suspend fun awaitReady(context: Context, requireConfirmed: Boolean = true): Boolean =
        guard(context).awaitReady(requireConfirmed)
}
