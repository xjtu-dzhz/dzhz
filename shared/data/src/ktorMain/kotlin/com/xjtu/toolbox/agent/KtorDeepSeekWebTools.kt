package com.xjtu.toolbox.agent

import com.xjtu.toolbox.core.net.toolboxEngine
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.preparePost
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext

/**
 * 联网搜索与读网页的 Ktor 实现，规则见 [DeepSeekWebToolLayer]。只发往 HTTPS，不读内网地址，限制回应大小；
 * [current] 返回 false（换了账号）时在途的请求作废。
 */
class KtorDeepSeekWebTools(
    apiKey: String,
    localFetch: (suspend (url: String) -> String?)? = null,
    baseUrl: String = AgentConfig.DEEPSEEK_BASE_URL,
    client: HttpClient = defaultClient,
    current: () -> Boolean = { true },
    own: () -> OwnIdentity = { OwnIdentity() },
) : AgentTools by DeepSeekWebToolLayer(
    localFetch = localFetch,
    own = own,
    refuse = { url -> KtorAgentWebPolicy.BLOCKED_MESSAGE.takeUnless { KtorAgentWebPolicy.isPublicHttpUrl(url) } },
    send = { endpoint, body -> post(client, apiKey, baseUrl, endpoint, body, current) },
) {
    private companion object {
        const val MAX_RESPONSE_BYTES = 2L * 1024 * 1024

        val defaultClient by lazy {
            HttpClient(toolboxEngine()) {
                expectSuccess = false
                followRedirects = false
                install(HttpTimeout) {
                    connectTimeoutMillis = 10_000
                    socketTimeoutMillis = 30_000
                    requestTimeoutMillis = 40_000
                }
            }
        }

        suspend fun post(
            client: HttpClient, apiKey: String, baseUrl: String, endpoint: String, body: String, current: () -> Boolean,
        ): ToolApiReply = withContext(Dispatchers.IO) {
            fun requireCurrent() { if (!current()) throw CancellationException("账号已切换") } // l10n-ignore
            requireCurrent()
            val key = cleanApiKey(apiKey) ?: throw ToolApiRefused("api_key_missing")
            val base = httpsToolBase(baseUrl) ?: throw ToolApiRefused("invalid_base_url")
            client.preparePost("$base/v1/tools/$endpoint") {
                bearerAuth(key)
                contentType(ContentType.Application.Json)
                setBody(body)
            }.execute { response ->
                requireCurrent()
                response.readToolReply(MAX_RESPONSE_BYTES).also { requireCurrent() }
            }
        }
    }
}
