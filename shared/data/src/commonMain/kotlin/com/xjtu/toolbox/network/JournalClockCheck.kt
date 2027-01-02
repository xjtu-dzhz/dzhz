package com.xjtu.toolbox.network

import com.xjtu.toolbox.core.net.toolboxEngine
import com.xjtu.toolbox.util.JournalClock
import io.ktor.client.HttpClient
import io.ktor.client.request.head
import io.ktor.http.HttpHeaders
import io.ktor.http.fromHttpToGmtDate
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 向官网问一次时间，给手账用。只取响应头；没问到就照旧，不重试。
 * 手机时间差出一两年时证书会被当成过期，连不上，这时靠 [JournalClock] 里上次对好的那一刻。
 */
suspend fun checkJournalClock() {
    val engine = toolboxEngine()
    try {
        HttpClient(engine) {
            expectSuccess = false
            followRedirects = false
        }.use { client ->
            val date = withTimeoutOrNull(5_000) { client.head("https://dzhz.top/") }?.headers?.get(HttpHeaders.Date) ?: return
            JournalClock.checked(date.fromHttpToGmtDate().timestamp, Clock.System.now().toEpochMilliseconds())
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) { // 网页端连不上时抛的是 Error
    } finally {
        engine.close()
    }
}
