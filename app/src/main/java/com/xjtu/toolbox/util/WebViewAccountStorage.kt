package com.xjtu.toolbox.util

import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebStorage
import kotlinx.coroutines.CompletableDeferred

/** Publish the barrier before the account identity changes; new WebViews await cookie deletion. */
internal object WebViewAccountStorage {
    @Volatile private var pending: CompletableDeferred<Unit>? = null
    val isClearing: Boolean get() = pending?.isCompleted == false

    @Synchronized fun clear() {
        val previous = pending
        val completion = CompletableDeferred<Unit>()
        pending = completion
        fun begin() {
            Handler(Looper.getMainLooper()).post {
                try {
                    CookieManager.getInstance().removeAllCookies {
                        runCatching {
                            CookieManager.getInstance().flush()
                            WebStorage.getInstance().deleteAllData()
                        }.fold({ completion.complete(Unit) }, { completion.completeExceptionally(it) })
                    }
                } catch (error: Exception) {
                    completion.completeExceptionally(error)
                }
            }
        }
        if (previous == null) begin() else previous.invokeOnCompletion { begin() }
    }

    suspend fun awaitReady() {
        while (true) {
            val current = pending ?: return
            current.await()
            if (current === pending) return
        }
    }
}
