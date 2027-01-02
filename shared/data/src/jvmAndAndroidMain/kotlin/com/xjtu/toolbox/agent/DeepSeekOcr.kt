package com.xjtu.toolbox.agent

import com.xjtu.toolbox.agent.AgentOcrClient.Result
import com.xjtu.toolbox.network.HttpClients
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** 云端文字识别的 OkHttp 实现，规则见 [DeepSeekOcrProtocol]。 */
class DeepSeekOcr(
    private val apiKey: String,
    private val baseUrl: String = AgentConfig.DEEPSEEK_BASE_URL,
) : AgentOcrClient {

    override suspend fun recognize(fileName: String, bytes: ByteArray): Result =
        DeepSeekOcrProtocol.recognize { once(fileName, bytes) }

    private suspend fun once(fileName: String, bytes: ByteArray): Result = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) return@withContext Result.Failed("api_key_missing")
        // 文档要求 purpose 在 file 之前
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("purpose", "text_recognition")
            .addFormDataPart("file", fileName, bytes.toRequestBody(OCTET))
            .build()
        try {
            client.newCall(
                Request.Builder().url("$baseUrl/v1/tools/ocr").header("Authorization", "Bearer $apiKey").post(body).build()
            ).execute().use { DeepSeekOcrProtocol.parse(ToolApiReply(it.code, it.body.string())) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: java.io.InterruptedIOException) {
            Result.Failed("timeout")
        } catch (_: Exception) {
            Result.Failed("network")
        }
    }

    private companion object {
        val OCTET = "application/octet-stream".toMediaType()

        val client by lazy {
            HttpClients.base.newBuilder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .callTimeout(190, TimeUnit.SECONDS)
                .build()
        }
    }
}
