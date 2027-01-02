// l10n-ignore-file
package com.xjtu.toolbox.notification

import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpMethod
import io.ktor.http.Url
import io.ktor.utils.io.readRemaining
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.io.readByteArray

/** 调用方传入禁用重定向的公共客户端，绝不复用校园登录会话。 */
class KtorNoticePages(private val public: HttpClient) : NoticePages {
    private val limit = Semaphore(4)

    override suspend fun page(url: String): String = try {
        limit.withPermit {
            val domain = Url(url).host
            fetchThroughChallenge(
                url,
                // 带参数的是翻页和检索，不存在就是出错；列表本身不存在才换备选路径
                get = { request(url, siteHeaders(domain), body = null, allowMissing = "?" !in url) },
                submit = { endpoint, body -> submitChallenge(endpoint, body, referer = url) },
            )
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (blocked: NoticeSiteBlocked) {
        throw blocked
    } catch (failure: Exception) {
        currentCoroutineContext().ensureActive()
        throw NoticeSiteBlocked("通知来源暂时取不到", failure)
    }

    override suspend fun submit(request: OaNoticeRequest): String =
        limit.withPermit { request(request.url, request.headers, request.form, allowMissing = false) }.also {
            check(!isSiteChallenge(it)) { "通知来源需要网站验证" }
        }

    private fun siteHeaders(domain: String) =
        mapOf("User-Agent" to NOTICE_USER_AGENT) + listOfNotNull(SiteClientIds.cookie(domain)?.let { "Cookie" to it })

    private suspend fun submitChallenge(endpoint: String, body: String, referer: String): String? = try {
        request(
            endpoint,
            mapOf(
                "User-Agent" to NOTICE_USER_AGENT, "Referer" to referer, "X-Requested-With" to "XMLHttpRequest",
                "Content-Type" to "application/json; charset=utf-8",
            ),
            body, allowMissing = false,
        )
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: IllegalStateException) {
        null // HTTP 状态不对：当成这一次没过，由公共流程重试
    }

    private suspend fun request(url: String, headers: Map<String, String>, body: String?, allowMissing: Boolean): String =
        public.prepareRequest(url) {
            headers.forEach { (name, value) -> header(name, value) }
            if (body != null) {
                method = HttpMethod.Post
                setBody(body)
            }
        }.execute { response ->
            if (response.status.value == 404 && allowMissing) return@execute ""
            check(response.status.value == 200)
            val bytes = response.bodyAsChannel().readRemaining(MAX_BYTES + 1).readByteArray()
            check(bytes.isNotEmpty() && bytes.size <= MAX_BYTES)
            bytes.decodeToString()
        }

    private companion object {
        const val MAX_BYTES = 8L * 1024 * 1024
    }
}
