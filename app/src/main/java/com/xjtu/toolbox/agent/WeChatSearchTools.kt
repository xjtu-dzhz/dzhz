// l10n-ignore-file (LLM agent tool schema & result text)
package com.xjtu.toolbox.agent

import com.xjtu.toolbox.network.APP_UA
import com.xjtu.toolbox.network.HttpClients
import com.xjtu.toolbox.util.AppJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.util.concurrent.TimeUnit

/**
 * `wechat_search`：搜狗微信搜公众号文章。DeepSeek 搜索覆盖不到公众号，这一档留在端上。
 *
 * 结果链接是搜狗跳转链，DeepSeek Fetch 读不了，所以 [readArticle] 交给 [DeepSeekWebTools] 的 `localFetch`：
 * 搜狗跳转链和 `mp.weixin.qq.com` 由这里用微信 UA 读，其余地址走 DeepSeek。
 */
internal class WeChatSearchTools : AgentTools {

    override val toolDefinitions: String get() = SogouWechat.toolDefinitions

    override fun rateLimitKeyOf(toolName: String): String? = "wechat"

    override fun isExternalSource(toolName: String): Boolean = toolName == SogouWechat.TOOL_NAME

    /** 无状态的只读请求，可以和别的查询同时跑。 */
    override fun runsInParallel(toolName: String): Boolean = toolName == SogouWechat.TOOL_NAME

    override suspend fun execute(name: String, argsJson: String): String {
        if (name != SogouWechat.TOOL_NAME) return ToolReply.notFound("tool", name)
        val args = runCatching { AppJson.parseToJsonElement(argsJson.ifBlank { "{}" }).jsonObject }
            .getOrDefault(JsonObject(emptyMap()))
        return search(args.argStr("query").orEmpty().trim(), args.argInt("limit") ?: 8)
    }

    /** 匿名 cookie 只在内存里，不和学校站点的登录态混在一起。 */
    private val client by lazy {
        PublicNetwork.applyPublicNetworkPolicy(HttpClients.base.newBuilder())
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .cookieJar(com.xjtu.toolbox.network.InMemoryCookieJar())
            .addInterceptor { chain ->
                val request = chain.request()
                PublicNetwork.requirePublicHttpUrl(request.url.toString())
                val b = request.newBuilder()
                    .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.6")
                if (request.header("Referer").isNullOrBlank()) b.header("Referer", SogouWechat.HOME)
                val response = chain.proceed(b.build())
                PublicNetwork.requirePublicHttpUrl(response.request.url.toString())
                response
            }
            .build()
    }

    private class Page(val finalUrl: String, val html: String)

    private fun get(url: String, userAgent: String): Page? = runCatching {
        client.newCall(
            okhttp3.Request.Builder().url(url)
                .header("User-Agent", userAgent)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .get().build()
        ).execute().use { resp ->
            if (!resp.isSuccessful) return@use null
            if (AgentWebPolicy.isBinaryContentType(resp.header("Content-Type"))) return@use null
            val bytes = resp.body.source().let { src ->
                src.request(AgentWebPolicy.HTML_READ_BYTES)
                src.buffer.let { buf -> buf.readByteArray(minOf(buf.size, AgentWebPolicy.HTML_READ_BYTES)) }
            }
            if (bytes.isEmpty()) null else Page(resp.request.url.toString(), String(bytes, Charsets.UTF_8))
        }
    }.getOrNull()

    private suspend fun search(query: String, limit: Int): String = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext ToolReply.missing("query")
        val want = limit.coerceIn(1, SogouWechat.MAX_RESULTS)
        try {
            // 先进首页拿一份 cookie，再搜；PC 版没结果时退手机版
            get(SogouWechat.HOME, SogouWechat.SEARCH_UA)
            val rows = SogouWechat.searchUrls(query).firstNotNullOfOrNull { url ->
                get(url, SogouWechat.SEARCH_UA)
                    ?.takeUnless { AgentWebPolicy.looksLikeCaptcha(it.html) }
                    ?.let { SogouWechat.parseResults(it.html, want, it.finalUrl) }
                    ?.takeIf { it.isNotEmpty() }
            }.orEmpty()
            SogouWechat.render(query, rows)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            ToolReply.failed(SogouWechat.TOOL_NAME, e.message)
        }
    }

    /** 搜狗跳转链与公众号文章：用微信 UA 读，返回工具结果；别的地址返回 null 交给 DeepSeek。 */
    suspend fun readArticle(url: String): String? {
        if (!AgentWebPolicy.isSogouJumpUrl(url) && !AgentWebPolicy.isWeChatUrl(url)) return null
        return withContext(Dispatchers.IO) {
            try {
                PublicNetwork.requirePublicHttpUrl(url)
                var page = get(AgentWebPolicy.withSogouClickParams(url), SogouWechat.WECHAT_UA)
                if ((page == null || isBlocked(page)) && AgentWebPolicy.isSogouJumpUrl(url)) {
                    page = get(AgentWebPolicy.withSogouClickParams(url, extraOffset = 28), SogouWechat.WECHAT_UA) ?: get(url, APP_UA)
                }
                if (page == null || isBlocked(page)) return@withContext ToolReply.failed("web_fetch", "wechat_blocked")
                SogouWechat.renderArticle(
                    AgentWebPolicy.extractTitle(page.html), page.finalUrl, AgentWeb.htmlToMarkdown(page.html, page.finalUrl),
                )
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                ToolReply.failed("web_fetch", e.message)
            }
        }
    }

    private fun isBlocked(page: Page) = AgentWebPolicy.looksLikeCaptcha(page.html) || AgentWebPolicy.looksLikeWeChatBlock(page.html)
}
