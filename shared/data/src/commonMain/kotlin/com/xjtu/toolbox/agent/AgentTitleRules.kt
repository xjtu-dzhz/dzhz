// l10n-ignore-file
package com.xjtu.toolbox.agent

import com.xjtu.toolbox.util.AppJson
import com.xjtu.toolbox.util.arr
import com.xjtu.toolbox.util.isNull
import com.xjtu.toolbox.util.obj
import com.xjtu.toolbox.util.stringValue
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/**
 * 仿 opencode：首条消息发出时（或首轮结束后）用一次轻量 LLM 调用，把对话概括成 ≤8 字的会话标题。
 * 长度靠提示词约束；`max_tokens` 只是思考没关掉时的兜底额度，不管长度；超长的最后由 [sanitizeAgentTitle] 截断。
 * 失败返回 null（调用方退回首条消息截断）。请求内容和解析各端同一份，平台只负责发请求。
 *
 * 要点：
 * 1. 显式禁掉思考。DeepSeek 侧 thinking **默认是开的**，必须显式传 `thinking:{"type":"disabled"}` 才关得掉；
 *    走中转的用户 provider 填的是 custom，所以默认就发，只在 400（后端不认这个字段）时去掉参数重试一次。
 * 2. **不读 `reasoning_content`。** 推理模型的 content 未产出时，回退会把思考链原文当标题存下来。
 *    拿不到 content 就返回 null，调用方退回「首条用户消息截断」，那个结果永远比思考链好。
 * 3. 输出还要过一遍 [looksLikeMeta]：「用户询问…」这类**转述请求**一律判废。
 * 4. 接口格式跟着对话走（#427）：Responses 走 `/responses`，先带 `reasoning.effort = low` 试，
 *    非推理模型 400 就去掉重试，且不设输出上限（推理 token 也算在上限里）。Chat 上 OpenAI 的推理模型不认
 *    `max_tokens`、也不接受自定义 temperature，所以改发 `max_completion_tokens`、不发 temperature。
 * 5. 已知的 OpenAI 系型号（[OpenAiReasoningCaps]）直接发它认的最低档，一次请求就完事。最低档还要思考
 *    （low / minimal）时不设输出上限。OpenAI 官方上降级重试只留给表里没有的型号；自定义端点即便型号已知，
 *    400 时也去掉参数再试一次（中转常不认推理参数）。
 */
internal object AgentTitleRules {

    /** @param send 把请求体发到接口地址下的这个路径，网络不通时抛异常。 */
    suspend fun generate(
        config: AgentConfig,
        userMsg: String,
        assistantMsg: String,
        send: suspend (path: String, body: String) -> ToolApiReply,
    ): String? = try {
        val floor = OpenAiReasoningCaps.floorOf(config)
        val responses = config.effectiveApiFormat == AgentConfig.API_RESPONSES
        val path = if (responses) "responses" else "chat/completions"
        val question = "【用户】${userMsg.take(300)}" +
            // 刚发出还没有回复时只给问题
            assistantMsg.takeIf { it.isNotBlank() }?.let { "\n【助手】${it.take(300)}" }.orEmpty()
        val plain = if (responses) responsesBody(config, question) else chatBody(config, question)
        val quiet = when {
            responses -> responsesOptions(if (floor == null) "low" else floor.wire)
            floor != null -> knownChatOptions(floor)
            else -> chatOptions(openAi = config.provider == AgentConfig.PROVIDER_OPENAI)
        }
        var reply = send(path, JsonObject(plain + quiet).toString())
        // 400 基本就是「这个后端不认那几个字段」。其余失败重试也没用：开着思考、额度会被思维链吃光
        if (reply.code == 400 && (floor == null || config.provider != AgentConfig.PROVIDER_OPENAI)) {
            reply = send(path, plain.toString())
        }
        if (reply.ok) cleanTitle(if (responses) responsesText(reply.body) else chatText(reply.body)) else null
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private fun chatBody(config: AgentConfig, question: String) = buildJsonObject {
        put("model", config.effectiveModel)
        put("messages", buildJsonArray {
            add(buildJsonObject { put("role", "system"); put("content", SYSTEM_PROMPT) })
            add(buildJsonObject { put("role", "user"); put("content", question) })
        })
    }

    private fun responsesBody(config: AgentConfig, question: String) = buildJsonObject {
        put("model", config.effectiveModel)
        put("instructions", SYSTEM_PROMPT)
        put("input", question)
        put("store", false)
    }

    private fun responsesOptions(effort: String?) = buildJsonObject {
        effort?.let { put("reasoning", buildJsonObject { put("effort", it) }) }
    }

    private fun knownChatOptions(floor: OpenAiReasoningCaps.Floor) = buildJsonObject {
        floor.wire?.let { put("reasoning_effort", it) }
        if (floor == OpenAiReasoningCaps.Floor.NONE || floor == OpenAiReasoningCaps.Floor.NOT_REASONING) {
            put("max_completion_tokens", 64)
        }
    }

    /** thinking 是 DeepSeek 侧的开关，reasoning_effort=none 是 OpenAI 兼容侧的写法。额度给 64，正常一定写得完标题。 */
    private fun chatOptions(openAi: Boolean) = buildJsonObject {
        if (openAi) {
            put("max_completion_tokens", 64)
        } else {
            put("temperature", 0.3)
            put("max_tokens", 64)
            put("thinking", buildJsonObject { put("type", "disabled") })
        }
        put("reasoning_effort", "none")
    }

    // 光说「概括主题」不够：模型的默认倾向是**转述这次请求**，那是摘要不是标题。
    // 所以既要正面给出「名词短语」的形状，也要反面点名禁掉主语开头，再给两个例子对齐。
    private const val SYSTEM_PROMPT =
        "为对话起标题：一个不超过 8 个字的名词短语，写主题，不转述提问。\n" +
            "不以「用户」「助手」「关于」「如何」开头，不含「询问」「想让我」这类动作词；只输出标题，不加标点。\n" +
            "例：问这周有没有考试 → 本周考试；帮我把实验加进日程 → 实验日程"

    /** Responses 的 `output` 里只取 `message` 条目的 `output_text`；`reasoning` 条目是摘要，不是答案。 */
    private fun responsesText(body: String): String =
        AppJson.parseToJsonElement(body).jsonObject.arr("output").orEmpty()
            .filterIsInstance<JsonObject>()
            .filter { it["type"]?.stringValue == "message" }
            .flatMap { it.arr("content").orEmpty() }
            .filterIsInstance<JsonObject>()
            .filter { it["type"]?.stringValue == "output_text" }
            .joinToString("") { it["text"]?.stringValue.orEmpty() }

    private fun chatText(body: String): String? =
        AppJson.parseToJsonElement(body).jsonObject.arr("choices")?.firstOrNull()?.jsonObject
            ?.obj("message")?.get("content")?.takeIf { !it.isNull }?.stringValue

    private fun cleanTitle(content: String?): String? {
        // 推理模型偶尔把最终答案跟在思考后面并用换行分隔，取最后一行非空文本。
        val lastLine = content?.lines()?.lastOrNull { it.isNotBlank() }?.trim() ?: return null
        return lastLine
            .trim('"', '\u201c', '\u201d', '\u300c', '\u300d', '\u300a', '\u300b', '。', '.', ' ')
            .takeIf { it.isNotBlank() && !looksLikeMeta(it) }
            ?.let { sanitizeAgentTitle(it, "", AGENT_TITLE_MAX_CHARS) }
            ?.takeIf { it.isNotBlank() }
    }

    /** 是「转述这次请求」而不是「对话主题」。命中就整条判废，宁可退回首条用户消息截断。 */
    private fun looksLikeMeta(title: String): Boolean =
        META_PREFIXES.any(title::startsWith) || META_WORDS.any { it in title }

    private val META_PREFIXES = listOf("用户", "助手", "这段对话", "该对话", "本次对话", "根据", "以下是", "标题")
    private val META_WORDS = listOf("想让我", "询问", "生成标题", "这轮对话", "概括", "总结如下")
}
