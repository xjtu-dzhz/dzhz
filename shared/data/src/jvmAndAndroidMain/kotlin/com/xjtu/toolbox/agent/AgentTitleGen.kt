package com.xjtu.toolbox.agent

import com.xjtu.toolbox.auth.checkSessionGuard
import com.xjtu.toolbox.network.HttpClients
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** 会话标题的 OkHttp 实现，规则见 [AgentTitleRules]。 */
object AgentTitleGen {

    private val json = "application/json; charset=utf-8".toMediaType()
    private val client = HttpClients.base.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    suspend fun generate(config: AgentConfig, userMsg: String, assistantMsg: String): String? =
        withContext(Dispatchers.IO) {
            if (config.apiKey.isBlank()) return@withContext null
            AgentTitleRules.generate(config, userMsg, assistantMsg) { path, body ->
                checkSessionGuard()
                client.newCall(
                    Request.Builder()
                        .url("${config.endpointBase()}/$path")
                        .header("Authorization", "Bearer ${config.apiKey}")
                        .post(body.toRequestBody(json))
                        .build()
                ).execute().use { ToolApiReply(it.code, it.body.string()) }
            }
        }
}
