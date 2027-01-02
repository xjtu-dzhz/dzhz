package com.xjtu.toolbox.card

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

private const val CARD_REFRESH_MS = 60_000L

/** 常规前台事件在一分钟内合并。刚付款则只等满五秒，不丢掉这次刷新。 */
fun cardRefreshDelay(now: Long, last: Long, afterPayment: Boolean): Long? = when {
    last <= 0L || last > now || now - last >= CARD_REFRESH_MS -> 0L
    afterPayment -> (5_000L - (now - last)).coerceAtLeast(0L)
    else -> null
}

/** 每个窗口、账号独立节流。只有能发请求时才记一次，失败时也避免频繁重试。 */
class CardForegroundRefresh {
    private var lastAttempt = 0L
    var paymentPending = false
        private set

    fun paymentOpened() { paymentPending = true }

    suspend fun tryRefresh(now: Long, refresh: suspend (afterPayment: Boolean) -> Unit) {
        val afterPayment = paymentPending
        val wait = cardRefreshDelay(now, lastAttempt, afterPayment) ?: return
        delay(wait)
        val previous = lastAttempt
        lastAttempt = now + wait
        try {
            refresh(afterPayment)
        } catch (e: CancellationException) {
            // 窗口暂停或路由切换会中断尚未完成的请求，恢复前台时仍可重试。
            lastAttempt = previous
            throw e
        }
        paymentPending = false
    }
}

/** 一直停在看得到余额的页面上时，每隔这么久再查一次：期间也会发生消费。 */
const val CARD_VISIBLE_REFRESH_MS = 5 * 60_000L
