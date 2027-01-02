package com.xjtu.toolbox.agent

import com.xjtu.toolbox.util.AppJson
import kotlinx.serialization.json.*

/** 单条 Chat Completions SSE 数据行；工具执行与重试策略交由调用方负责。 */
class ChatCompletionFrame private constructor(
    val done: Boolean = false,
    /** 服务商报的错，没写原因是空串；不是错误帧是 null。 */
    val error: String? = null,
    val errorCode: String? = null,
    val totalTokens: Long? = null,
    val finishReason: String? = null,
    val content: String? = null,
    val reasoning: String? = null,
    val toolCalls: JsonArray? = null,
) {
    companion object {
        private fun JsonObject.text(key: String) =
            (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotEmpty() }

        fun parse(line: String): ChatCompletionFrame? {
            if (!line.startsWith("data:")) return null
            val data = line.substring(5).trim()
            if (data == "[DONE]") return ChatCompletionFrame(done = true)
            if (data.isEmpty()) return null
            val event = AppJson.parseToJsonElement(data).jsonObject
            val error = event["error"]
            if (error != null && error != JsonNull) {
                val obj = error as? JsonObject
                val message = (error as? JsonPrimitive)?.content ?: obj?.text("message")
                val code = (obj?.get("code") as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                return ChatCompletionFrame(error = message.orEmpty(), errorCode = code)
            }
            // usage 可能在 finish_reason 之后随空 choices 数组单独到达。
            val usage = event["usage"] as? JsonObject
            val choice = (event["choices"] as? JsonArray)?.firstOrNull() as? JsonObject
            val delta = choice?.get("delta") as? JsonObject
            return ChatCompletionFrame(
                totalTokens = (usage?.get("total_tokens") as? JsonPrimitive)?.longOrNull,
                finishReason = choice?.text("finish_reason"),
                content = delta?.text("content"),
                reasoning = delta?.text("reasoning_content") ?: delta?.text("reasoning"),
                toolCalls = delta?.get("tool_calls") as? JsonArray,
            )
        }
    }
}
