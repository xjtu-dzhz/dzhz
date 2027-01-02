// l10n-ignore-file
package com.xjtu.toolbox.agent

import com.xjtu.toolbox.auth.checkSessionGuard
import com.xjtu.toolbox.core.net.toolboxEngine
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.prepareGet
import io.ktor.client.request.preparePost
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.URLProtocol
import io.ktor.http.Url
import io.ktor.http.contentLength
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.http.parseUrl
import io.ktor.utils.io.readRemaining
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlinx.io.readByteArray

/** 会话标题的 Ktor 实现，规则见 [AgentTitleRules]。只发往 HTTPS，不跟随重定向，限制回应大小；换了账号时结果作废。 */
object KtorAgentTitleGen {

    private const val MAX_RESPONSE_BYTES = 1L * 1024 * 1024

    private val defaultClient by lazy {
        HttpClient(toolboxEngine()) {
            expectSuccess = false
            followRedirects = false
            install(HttpTimeout) {
                connectTimeoutMillis = 15_000
                socketTimeoutMillis = 20_000
                requestTimeoutMillis = 25_000
            }
        }
    }

    suspend fun generate(
        config: AgentConfig,
        userMsg: String,
        assistantMsg: String,
        client: HttpClient = defaultClient,
        current: () -> Boolean = { true },
    ): String? = withContext(Dispatchers.IO) {
        val key = cleanApiKey(config.apiKey) ?: return@withContext null
        val base = endpoint(config) ?: return@withContext null
        val title = AgentTitleRules.generate(config, userMsg, assistantMsg) { path, body ->
            if (!current()) throw ToolApiRefused("stale")
            checkSessionGuard()
            client.preparePost("$base/$path") {
                bearerAuth(key)
                contentType(ContentType.Application.Json)
                setBody(body)
            }.execute { it.readToolReply(MAX_RESPONSE_BYTES) }.also { checkSessionGuard() }
        }
        title?.takeIf { current() }
    }

    private fun endpoint(config: AgentConfig): String? {
        if (config.provider == AgentConfig.PROVIDER_CUSTOM && config.baseUrl.isBlank()) return null
        val base = config.endpointBase()
        return base.takeUnless { raw -> raw.any { it.isWhitespace() || it in "@?#\\" } }?.let(::httpsToolBase)
    }
}

private val IPV4_HOST = Regex("""^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$""")
private val NUMERIC_HOST = Regex("""^(?:\d+|0x[0-9a-f]+)$""")

/** 校验内联 Markdown 图片地址：仅允许公网 HTTPS，拒绝凭据、片段、回环及内网字面量。 */
internal fun safeHttpsImageUrl(raw: String): Url? {
    if (!hasValidHttpsImagePrefix(raw)) return null
    val parsed = parseUrl(raw) ?: return null
    if (!hasValidHttpsImageComponents(parsed)) return null
    val host = parsed.host.trim().trimEnd('.').lowercase()
    if (!isAllowedImageHost(host)) return null
    if (isBlockedImageIpv4(host)) return null
    return parsed
}

private fun hasValidHttpsImagePrefix(raw: String): Boolean =
    raw.isNotBlank() &&
        raw.length <= 4096 &&
        raw.none { it.isISOControl() || it.isWhitespace() || it == '\\' } &&
        raw.startsWith("https://", ignoreCase = true)

private fun hasValidHttpsImageComponents(parsed: Url): Boolean =
    parsed.protocol == URLProtocol.HTTPS &&
        parsed.user.isNullOrEmpty() &&
        parsed.password.isNullOrEmpty() &&
        parsed.fragment.isEmpty()

private fun isAllowedImageHost(host: String): Boolean {
    if (host.isEmpty() || '.' !in host || '[' in host || ']' in host) return false
    if (host == "localhost" || host.endsWith(".localhost") || host.endsWith(".local") || host.endsWith(".internal")) {
        return false
    }
    return !NUMERIC_HOST.matches(host)
}

private fun isBlockedImageIpv4(host: String): Boolean {
    val match = IPV4_HOST.matchEntire(host) ?: return false
    val octets = match.groupValues.drop(1).map { it.toIntOrNull() ?: return true }
    if (octets.any { it !in 0..255 }) return true
    return KtorAgentWebPolicy.isNonPublicIpLiteral(host)
}

/**
 * 通过无重定向、具备出口 IP 校验策略的 Ktor 客户端安全拉取 HTTPS 远程图片字节；超限或异常返回 null。
 *
 * 调用方须在 [client] 上禁用重定向并实施连接层公网地址限制；若同时传入 [resolveHost]，
 * 本函数还会在发请求前校验域名解析出的全部 IP 均为公网地址。
 */
internal suspend fun fetchSafeHttpsImageBytes(
    url: String,
    client: HttpClient,
    maxBytes: Long = 8L * 1024 * 1024,
    current: () -> Boolean = { true },
    resolveHost: (suspend (host: String) -> List<String>)? = null,
): ByteArray? {
    if (!current() || maxBytes <= 0) return null
    val target = safeHttpsImageUrl(url) ?: return null
    if (!resolvesToPublicIps(target.host, resolveHost)) return null
    return try {
        client.prepareGet(target).execute { resp -> readImageBytes(resp, maxBytes, current) }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}

private suspend fun resolvesToPublicIps(
    rawHost: String,
    resolveHost: (suspend (host: String) -> List<String>)?,
): Boolean {
    resolveHost ?: return true
    val host = rawHost.trim().trimEnd('.').lowercase()
    val ips = try {
        resolveHost(host)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        return false
    }
    return ips.isNotEmpty() && ips.none(KtorAgentWebPolicy::isNonPublicIpLiteral)
}

private suspend fun readImageBytes(
    resp: io.ktor.client.statement.HttpResponse,
    maxBytes: Long,
    current: () -> Boolean,
): ByteArray? {
    if (!current() || !resp.status.isSuccess()) return null
    val contentLength = resp.contentLength()
    if (contentLength != null && contentLength > maxBytes) return null
    val mime = resp.headers[HttpHeaders.ContentType]?.substringBefore(';')?.trim()?.lowercase()
    if (!isAllowedImageMime(mime)) return null
    val bytes = resp.bodyAsChannel().readRemaining(maxBytes + 1).readByteArray()
    return if (!current() || bytes.isEmpty() || bytes.size.toLong() > maxBytes) null else bytes
}

private fun isAllowedImageMime(mime: String?): Boolean =
    mime.isNullOrEmpty() || mime.startsWith("image/") || mime == "application/octet-stream"
