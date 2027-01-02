// l10n-ignore-file
package com.xjtu.toolbox.agent

import com.xjtu.toolbox.util.AppJson
import com.xjtu.toolbox.util.arr
import com.xjtu.toolbox.util.collapseWhitespace
import com.xjtu.toolbox.util.obj
import com.xjtu.toolbox.util.safeStringOrNull
import com.xjtu.toolbox.util.stringValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/** DeepSeek 工具接口的一次回应：状态码和正文。 */
internal class ToolApiReply(val code: Int, val body: String) {
    val ok: Boolean get() = code in 200..299
}

/** 请求没发出去（缺 Key、地址不对、回应过大）：[reason] 直接交给模型，不重试。 */
internal class ToolApiRefused(val reason: String) : Exception(reason)

/**
 * `web_search` / `web_fetch`：DeepSeek 官方的 Search / Fetch API（`/v1/tools/search`、`/v1/tools/fetch`），
 * 与聊天共用同一个 API Key。工具说明、结果排版、错误原因和重试各端同一份，平台只负责发请求（[send]）。
 *
 * @param localFetch 端上自己能读得更好的地址（公众号文章）。返回 null 表示不归它管，走 DeepSeek。
 * @param refuse 不许读的地址返回原因，可以读返回 null。
 * @param own 本人是谁，网址里带了这些就先问（见 [pageApproval]）。
 */
internal class DeepSeekWebToolLayer(
    private val localFetch: (suspend (url: String) -> String?)?,
    private val own: () -> OwnIdentity,
    private val refuse: (url: String) -> String? = { null },
    private val send: suspend (endpoint: String, body: String) -> ToolApiReply,
) : AgentTools {

    override val toolDefinitions: String by lazy {
        JsonArray(
            listOf(
                tool(
                    "web_search",
                    "联网搜索，返回标题、URL、来源、日期、摘要。",
                    params(
                        "query" to prop(
                            "string",
                            "关键词，最长 128 字。支持 site:（多个用 OR）、-site:、\"精确短语\"、-排除词、after:/before:（年或日期）。学校官网是 xjtu.edu.cn。",
                        ),
                        "limit" to prop("integer", "条数，默认 8，上限 $MAX_RESULTS。"),
                        required = listOf("query"),
                    ),
                ),
                tool(
                    "web_fetch",
                    "读取网页正文，转 Markdown，约一万字。",
                    params("url" to prop("string", "http(s) URL。"), required = listOf("url")),
                ),
            ),
        ).toString()
    }

    override fun rateLimitKeyOf(toolName: String): String? = if (toolName in NAMES) "deepseek_web" else null

    override fun isExternalSource(toolName: String): Boolean = toolName in NAMES

    override fun runsInParallel(toolName: String): Boolean = toolName in NAMES

    override fun approvalFor(toolName: String, argsJson: String, context: ToolCallContext): ToolApproval? {
        if (toolName != "web_fetch") return null
        val args = runCatching { AppJson.parseToJsonElement(argsJson.ifBlank { "{}" }).jsonObject }.getOrNull() ?: return null
        return pageApproval(args["url"].safeStringOrNull().orEmpty().trim(), own())
    }

    override suspend fun execute(name: String, argsJson: String): String {
        val args = runCatching { AppJson.parseToJsonElement(argsJson.ifBlank { "{}" }).jsonObject }
            .getOrDefault(JsonObject(emptyMap()))
        return when (name) {
            "web_search" -> search(
                query = args["query"].safeStringOrNull().orEmpty().trim(),
                limit = args["limit"].safeStringOrNull()?.toDoubleOrNull()?.toInt() ?: 8,
            )
            "web_fetch" -> fetch(args["url"].safeStringOrNull().orEmpty().trim())
            else -> ToolReply.notFound("tool", name)
        }
    }

    private suspend fun search(query: String, limit: Int): String {
        if (query.isBlank()) return ToolReply.missing("query")
        if (query.length > MAX_QUERY) return ToolReply.outOfRange("query", "1-$MAX_QUERY chars")
        val body = buildJsonObject {
            put("query", query)
            put("count", limit.coerceIn(1, MAX_RESULTS))
        }
        val json = when (val r = post("search", body)) {
            is Outcome.Ok -> r.json
            is Outcome.Failed -> return ToolReply.failed("web_search", r.reason)
        }
        val results = json.arr("results").orEmpty().mapNotNull { runCatching { it.jsonObject }.getOrNull() }
        if (results.isEmpty()) return ToolReply.empty("query: $query")
        return buildString {
            append("「$query」｜${results.size} 条\n")
            results.forEachIndexed { i, r ->
                append("[${i + 1}] ${r.str("title")}｜${r.str("url")}")
                r.str("site_name").takeIf { it.isNotBlank() }?.let { append("｜$it") }
                r.str("date").takeIf { it.isNotBlank() }?.let { append("｜${it.take(10)}") }
                r.str("summary").ifBlank { r.str("snippet") }.collapseWhitespace()
                    .takeIf { it.isNotBlank() }?.let { append("｜${it.take(SUMMARY_CHARS)}") }
                append("\n")
            }
        }
    }

    private suspend fun fetch(url: String): String {
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            return ToolReply.badFormat("url", "http(s)://…")
        }
        refuse(url)?.let { return ToolReply.failed("web_fetch", it) }
        localFetch?.invoke(url)?.let { return it }
        val json = when (val r = post("fetch", buildJsonObject { put("url", url) })) {
            is Outcome.Ok -> r.json
            is Outcome.Failed -> return ToolReply.failed("web_fetch", r.reason)
        }
        val content = json.str("content")
        if (content.isBlank()) return ToolReply.empty("url: $url")
        return buildString {
            json.str("title").takeIf { it.isNotBlank() }?.let { append("标题：$it\n") }
            append("URL：$url\n\n正文：\n")
            append(content.take(MAX_CONTENT_CHARS))
        }
    }

    private sealed interface Outcome {
        class Ok(val json: JsonObject) : Outcome
        class Failed(val reason: String) : Outcome
    }

    /** 408、429、5xx 按文档等一下重试一次；其余错误直接把原因交给模型。 */
    private suspend fun post(endpoint: String, body: JsonObject): Outcome {
        val first = once(endpoint, body)
        val retry = (first as? Outcome.Failed)?.reason?.let { reason -> RETRYABLE.any(reason::startsWith) } == true
        if (!retry) return first
        delay(RETRY_DELAY_MS)
        return once(endpoint, body)
    }

    private suspend fun once(endpoint: String, body: JsonObject): Outcome = try {
        val reply = send(endpoint, body.toString())
        if (reply.ok) Outcome.Ok(AppJson.parseToJsonElement(reply.body).jsonObject)
        else Outcome.Failed(reasonOf(reply.code, runCatching {
            AppJson.parseToJsonElement(reply.body).jsonObject.obj("error")?.get("message")?.stringValue
        }.getOrNull()))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Outcome.Failed(e.message ?: "network")
    }

    private fun reasonOf(code: Int, message: String?): String = when (code) {
        401 -> "api_key_invalid"
        402 -> "insufficient_balance"
        403 -> "refused_by_policy"
        404 -> "no_usable_content"
        408, 504 -> "timeout"
        429 -> "rate_limited"
        in 500..599 -> "server_$code"
        else -> message?.takeIf { it.isNotBlank() } ?: "http_$code"
    }

    private fun JsonObject.str(key: String): String = this[key].safeStringOrNull().orEmpty()

    private fun prop(type: String, description: String) = buildJsonObject {
        put("type", type)
        put("description", description)
    }

    private fun params(vararg props: Pair<String, JsonObject>, required: List<String>) = buildJsonObject {
        put("type", "object")
        put("properties", buildJsonObject { props.forEach { (k, v) -> put(k, v) } })
        put("required", JsonArray(required.map { JsonPrimitive(it) }))
    }

    private fun tool(name: String, description: String, params: JsonObject) = buildJsonObject {
        put("type", "function")
        put("function", buildJsonObject {
            put("name", name)
            put("description", description)
            put("parameters", params)
        })
    }

    private companion object {
        val NAMES = listOf("web_search", "web_fetch")
        val RETRYABLE = listOf("rate_limited", "server_", "timeout")
        const val MAX_RESULTS = 20
        const val MAX_QUERY = 128
        const val SUMMARY_CHARS = 300
        const val MAX_CONTENT_CHARS = 20_000
        const val RETRY_DELAY_MS = 1_000L
    }
}
