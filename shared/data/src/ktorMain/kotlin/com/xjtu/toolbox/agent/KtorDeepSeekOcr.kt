// l10n-ignore-file
package com.xjtu.toolbox.agent

import com.xjtu.toolbox.core.net.toolboxEngine
import io.ktor.client.HttpClient
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.network.sockets.SocketTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.forms.formData
import io.ktor.client.request.preparePost
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext

/** 云端文字识别的 Ktor 实现，规则见 [DeepSeekOcrProtocol]。只发往 HTTPS，限制回应大小；换了账号时在途的请求作废。 */
class KtorDeepSeekOcr(
    private val apiKey: String,
    private val baseUrl: String = AgentConfig.DEEPSEEK_BASE_URL,
    private val client: HttpClient = defaultClient,
    private val current: () -> Boolean = { true },
) : AgentOcrClient {

    override suspend fun recognize(fileName: String, bytes: ByteArray): AgentOcrClient.Result =
        DeepSeekOcrProtocol.recognize { once(fileName, bytes) }

    private suspend fun once(fileName: String, bytes: ByteArray): AgentOcrClient.Result = withContext(Dispatchers.IO) {
        requireCurrent()
        val key = cleanApiKey(apiKey) ?: return@withContext AgentOcrClient.Result.Failed("api_key_missing")
        val base = httpsToolBase(baseUrl) ?: return@withContext AgentOcrClient.Result.Failed("invalid_base_url")
        try {
            client.preparePost("$base/v1/tools/ocr") {
                bearerAuth(key)
                setBody(buildMultipart(sanitizeFileName(fileName), bytes))
            }.execute { resp ->
                requireCurrent()
                DeepSeekOcrProtocol.parse(resp.readToolReply(MAX_RESPONSE_BYTES)).also { requireCurrent() }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ToolApiRefused) {
            AgentOcrClient.Result.Failed(e.reason)
        } catch (e: Exception) {
            AgentOcrClient.Result.Failed(if (isTimeout(e)) "timeout" else "network")
        }
    }

    // 文档要求 purpose 在 file 之前
    private fun buildMultipart(safeName: String, bytes: ByteArray): MultiPartFormDataContent =
        MultiPartFormDataContent(
            formData {
                append("purpose", "text_recognition")
                append(
                    "file",
                    bytes,
                    Headers.build {
                        append(HttpHeaders.ContentType, ContentType.Application.OctetStream.toString())
                        append(HttpHeaders.ContentDisposition, "form-data; name=\"file\"; filename=\"$safeName\"")
                    },
                )
            },
        )

    private fun isTimeout(e: Exception): Boolean =
        e is HttpRequestTimeoutException ||
            e is ConnectTimeoutException ||
            e is SocketTimeoutException ||
            e.message?.let { it.contains("timeout", ignoreCase = true) || it.contains("timed out", ignoreCase = true) } == true

    private fun sanitizeFileName(raw: String): String =
        raw.replace(UNSAFE_FILENAME_RE, "_").trim().ifBlank { "document" }

    private fun requireCurrent() {
        if (!current()) throw CancellationException("账号已切换")
    }

    companion object {
        private const val MAX_RESPONSE_BYTES = 8L * 1024 * 1024
        private val UNSAFE_FILENAME_RE = Regex("""[\r\n"\\]""")

        private val defaultClient by lazy {
            HttpClient(toolboxEngine()) {
                expectSuccess = false
                followRedirects = false
                install(HttpTimeout) {
                    connectTimeoutMillis = 10_000
                    socketTimeoutMillis = 60_000
                    requestTimeoutMillis = 190_000
                }
            }
        }
    }
}
