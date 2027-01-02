// l10n-ignore-file
package com.xjtu.toolbox.agent

import com.xjtu.toolbox.core.net.toolboxEngine
import com.xjtu.toolbox.network.APP_UA
import com.xjtu.toolbox.util.AppJson
import com.xjtu.toolbox.util.safeStringOrNull
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.cookies.AcceptAllCookiesStorage
import io.ktor.client.plugins.cookies.CookiesStorage
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.Cookie
import io.ktor.http.HttpHeaders
import io.ktor.http.Url
import io.ktor.http.encodedPath
import io.ktor.http.isSuccess
import io.ktor.http.renderCookieHeader
import io.ktor.http.setCookie
import io.ktor.utils.io.readRemaining
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlinx.io.readByteArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/**
 * Pure-KMP `wechat_search` implementation using Sogou WeChat search and an isolated in-memory cookie jar.
 *
 * Callers passing a custom [client] must configure `followRedirects = false` (and no shared cookie plugin),
 * because redirects are followed manually with per-hop SSRF validation.
 */
class KtorWechatSearch(
    private val client: HttpClient = defaultClient,
    private val resolveHost: (suspend (host: String) -> List<String>)? = null,
    private val current: () -> Boolean = { true },
    private val cookieStorage: CookiesStorage = AcceptAllCookiesStorage(),
) : AgentTools {

    override val toolDefinitions: String get() = SogouWechat.toolDefinitions

    override fun rateLimitKeyOf(toolName: String): String? = if (toolName == SogouWechat.TOOL_NAME) "wechat" else null

    override fun isExternalSource(toolName: String): Boolean = toolName == SogouWechat.TOOL_NAME

    override fun runsInParallel(toolName: String): Boolean = toolName == SogouWechat.TOOL_NAME

    override fun approvalFor(toolName: String, argsJson: String, context: ToolCallContext): ToolApproval? {
        if (toolName != SogouWechat.TOOL_NAME || !context.tainted) return null
        val query = runCatching { AppJson.parseToJsonElement(argsJson).jsonObject["query"].safeStringOrNull() }
            .getOrNull().orEmpty()
        return ToolApproval("允许小岱搜索公众号文章？", "搜索：$query", ToolApproval.Kind.OUTBOUND)
    }

    override suspend fun execute(name: String, argsJson: String): String {
        if (name != SogouWechat.TOOL_NAME) return ToolReply.notFound("tool", name)
        val args = runCatching { AppJson.parseToJsonElement(argsJson.ifBlank { "{}" }).jsonObject }
            .getOrDefault(JsonObject(emptyMap()))
        return search(
            query = args["query"].safeStringOrNull().orEmpty().trim(),
            limit = args["limit"].safeStringOrNull()?.toDoubleOrNull()?.toInt() ?: 8,
        )
    }

    /**
     * Read Sogou jump links and `mp.weixin.qq.com` articles with WeChat UA.
     * Returns `null` for non-Sogou/non-WeChat URLs so [KtorDeepSeekWebTools] can delegate them to DeepSeek Fetch.
     */
    suspend fun readArticle(url: String): String? {
        if (!AgentWebPolicy.isSogouJumpUrl(url) && !AgentWebPolicy.isWeChatUrl(url)) return null
        return withContext(Dispatchers.IO) {
            try {
                requireCurrent()
                AgentWebPolicy.requirePublicHttpUrl(url, resolveHost)
                when (val result = fetchArticlePage(url)) {
                    is FetchResult.Blocked -> ToolReply.failed("web_fetch", result.reason)
                    is FetchResult.Failed -> ToolReply.failed("web_fetch", result.reason)
                    is FetchResult.Ok -> renderArticle(result.page)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ToolReply.failed("web_fetch", e.message)
            }
        }
    }

    private suspend fun fetchArticlePage(url: String): FetchResult {
        val first = get(AgentWebPolicy.withSogouClickParams(url), SogouWechat.WECHAT_UA)
        if (first is FetchResult.Ok || first is FetchResult.Blocked) return first
        if (first is FetchResult.Failed && first.reason == "captcha_or_blocked") return first
        if (!AgentWebPolicy.isSogouJumpUrl(url)) return first
        val second = get(AgentWebPolicy.withSogouClickParams(url, extraOffset = 28), SogouWechat.WECHAT_UA)
        return if (second is FetchResult.Ok || second is FetchResult.Blocked) second else get(url, APP_UA)
    }

    private fun renderArticle(page: Page): String {
        if (AgentWebPolicy.looksLikeCaptcha(page.html)) {
            return ToolReply.failed("web_fetch", "captcha_or_blocked")
        }
        if (AgentWebPolicy.looksLikeWeChatBlock(page.html)) {
            return ToolReply.failed("web_fetch", "wechat_blocked")
        }
        return SogouWechat.renderArticle(
            AgentWebPolicy.extractTitle(page.html), page.finalUrl, AgentWebPolicy.extractArticleText(page.html, page.finalUrl),
        )
    }

    private suspend fun search(query: String, limit: Int): String = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext ToolReply.missing("query")
        val want = limit.coerceIn(1, SogouWechat.MAX_RESULTS)
        try {
            requireCurrent()
            // Visit homepage once to seed isolated session cookies.
            val home = get(SogouWechat.HOME, SogouWechat.SEARCH_UA)
            if (home is FetchResult.Blocked) return@withContext ToolReply.failed(SogouWechat.TOOL_NAME, home.reason)

            var rows: List<SogouWechat.Row> = emptyList()
            for (url in SogouWechat.searchUrls(query)) {
                val res = get(url, SogouWechat.SEARCH_UA)
                when (res) {
                    is FetchResult.Blocked -> return@withContext ToolReply.failed(SogouWechat.TOOL_NAME, res.reason)
                    is FetchResult.Ok -> {
                        if (AgentWebPolicy.looksLikeCaptcha(res.page.html)) {
                            return@withContext ToolReply.failed(SogouWechat.TOOL_NAME, "captcha_or_blocked")
                        }
                        val parsed = SogouWechat.parseResults(res.page.html, want, res.page.finalUrl)
                        if (parsed.isNotEmpty()) {
                            rows = parsed
                            break
                        }
                    }
                    is FetchResult.Failed -> Unit
                }
            }
            SogouWechat.render(query, rows)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ToolReply.failed(SogouWechat.TOOL_NAME, e.message)
        }
    }

    private class Page(val finalUrl: String, val html: String)

    private sealed interface FetchResult {
        class Ok(val page: Page) : FetchResult
        class Blocked(val reason: String) : FetchResult
        class Failed(val reason: String) : FetchResult
    }

    private suspend fun get(initialUrl: String, userAgent: String): FetchResult {
        var currentUrl = initialUrl
        for (hop in 0..AgentWebPolicy.MAX_REDIRECTS) {
            requireCurrent()
            val target = resolvePublicHop(currentUrl) ?: return FetchResult.Blocked(AgentWebPolicy.BLOCKED_MESSAGE)
            when (val outcome = executeGetHop(currentUrl, target, userAgent, hop)) {
                is Step.Redirect -> currentUrl = outcome.nextUrl
                is Step.Done -> return outcome.result
            }
        }
        return FetchResult.Failed("too_many_redirects")
    }

    private suspend fun resolvePublicHop(url: String): Url? = try {
        AgentWebPolicy.requirePublicHttpUrl(url, resolveHost)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private suspend fun executeGetHop(currentUrl: String, target: Url, userAgent: String, hop: Int): Step {
        val cookies = cookieStorage.get(target)
        return client.prepareGet(target) {
            header(HttpHeaders.UserAgent, userAgent)
            header(HttpHeaders.Accept, "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            header(HttpHeaders.AcceptLanguage, "zh-CN,zh;q=0.9,en;q=0.6")
            header(HttpHeaders.Referrer, SogouWechat.HOME)
            if (cookies.isNotEmpty()) {
                header(HttpHeaders.Cookie, cookies.joinToString("; ") { renderCookieHeader(it) })
            }
        }.execute { resp -> readGetStep(resp, currentUrl, target, hop) }
    }

    private suspend fun readGetStep(
        resp: io.ktor.client.statement.HttpResponse,
        currentUrl: String,
        target: Url,
        hop: Int,
    ): Step {
        requireCurrent()
        storeCookies(target, resp.setCookie())
        val status = resp.status.value
        if (AgentWebPolicy.isRedirectStatus(status)) {
            if (hop == AgentWebPolicy.MAX_REDIRECTS) {
                return Step.Done(FetchResult.Failed("too_many_redirects"))
            }
            val location = resp.headers[HttpHeaders.Location].orEmpty()
            val nextUrl = AgentWebPolicy.resolveHttpUrl(currentUrl, location)
                ?: return Step.Done(FetchResult.Blocked(AgentWebPolicy.BLOCKED_MESSAGE))
            return Step.Redirect(nextUrl)
        }
        if (!resp.status.isSuccess()) return Step.Done(FetchResult.Failed("http_$status"))
        if (AgentWebPolicy.isBinaryContentType(resp.headers[HttpHeaders.ContentType])) {
            return Step.Done(FetchResult.Failed("binary_content"))
        }
        val bytes = resp.bodyAsChannel().readRemaining(AgentWebPolicy.HTML_READ_BYTES).readByteArray()
        requireCurrent()
        return if (bytes.isEmpty()) Step.Done(FetchResult.Failed("empty_body"))
        else Step.Done(FetchResult.Ok(Page(currentUrl, bytes.decodeToString())))
    }

    private sealed interface Step {
        class Redirect(val nextUrl: String) : Step
        class Done(val result: FetchResult) : Step
    }

    private suspend fun storeCookies(requestUrl: Url, setCookies: List<Cookie>) {
        val host = requestUrl.host.lowercase().trimEnd('.')
        for (rawCookie in setCookies) {
            if (rawCookie.name.isBlank() || rawCookie.value.length > MAX_COOKIE_VALUE_LENGTH) continue
            if (!isCookieDomainAllowed(host, rawCookie.domain)) continue
            val defaultPath = requestUrl.encodedPath.substringBeforeLast('/').ifEmpty { "/" }
            val normalizedCookie = rawCookie.copy(
                domain = rawCookie.domain?.takeIf { it.isNotBlank() } ?: requestUrl.host,
                path = rawCookie.path?.takeIf { it.startsWith('/') } ?: defaultPath,
            )
            cookieStorage.addCookie(requestUrl, normalizedCookie)
        }
    }

    private fun isCookieDomainAllowed(requestHost: String, cookieDomain: String?): Boolean {
        val domain = cookieDomain?.trim()?.trimStart('.')?.trimEnd('.')?.lowercase().orEmpty()
        if (domain.isEmpty()) return true
        if ('.' !in domain) return false
        return requestHost == domain || requestHost.endsWith(".$domain")
    }

    private fun requireCurrent() {
        if (!current()) throw CancellationException("账号已切换")
    }

    companion object {
        private const val MAX_COOKIE_VALUE_LENGTH = 4_096

        private val defaultClient by lazy {
            HttpClient(toolboxEngine()) {
                expectSuccess = false
                followRedirects = false
                install(HttpTimeout) {
                    connectTimeoutMillis = 6_000
                    socketTimeoutMillis = 10_000
                    requestTimeoutMillis = 15_000
                }
            }
        }
    }
}
