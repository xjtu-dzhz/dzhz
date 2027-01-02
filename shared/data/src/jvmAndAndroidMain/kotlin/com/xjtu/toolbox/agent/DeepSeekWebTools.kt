package com.xjtu.toolbox.agent

import com.xjtu.toolbox.network.HttpClients
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** 联网搜索与读网页的 OkHttp 实现，规则见 [DeepSeekWebToolLayer]。各端用 [CompositeAgentTools] 把它并进自己的工具层。 */
class DeepSeekWebTools(
    apiKey: String,
    localFetch: (suspend (url: String) -> String?)? = null,
    baseUrl: String = AgentConfig.DEEPSEEK_BASE_URL,
    own: () -> OwnIdentity = { OwnIdentity() },
) : AgentTools by DeepSeekWebToolLayer(localFetch, own, send = { endpoint, body -> post(apiKey, "$baseUrl/v1/tools/$endpoint", body) }) {

    private companion object {
        val JSON = "application/json".toMediaType()

        val client by lazy {
            HttpClients.base.newBuilder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .callTimeout(40, TimeUnit.SECONDS)
                .build()
        }

        suspend fun post(apiKey: String, url: String, body: String): ToolApiReply = withContext(Dispatchers.IO) {
            if (apiKey.isBlank()) throw ToolApiRefused("api_key_missing")
            client.newCall(
                Request.Builder().url(url).header("Authorization", "Bearer $apiKey").post(body.toRequestBody(JSON)).build(),
            ).execute().use { ToolApiReply(it.code, it.body.string()) }
        }
    }
}
