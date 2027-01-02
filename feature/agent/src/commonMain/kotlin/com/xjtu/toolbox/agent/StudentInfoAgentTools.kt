// l10n-ignore-file (LLM agent tool schema & result text)
package com.xjtu.toolbox.agent

import com.xjtu.toolbox.profile.StudentFieldLevel
import com.xjtu.toolbox.profile.StudentInfoDoc
import com.xjtu.toolbox.profile.StudentInfoField
import com.xjtu.toolbox.profile.StudentInfoPrivacy
import com.xjtu.toolbox.util.AppJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Shared KMP student profile agent tool (`student_info`, #721):
 * - [StudentFieldLevel.PUBLIC]: returned directly;
 * - [StudentFieldLevel.PERSONAL]: requires per-request user confirmation via [confirm] before returning,
 *   and registers plaintext->masked pairs in [StudentInfoMasking] so session archives never persist raw values;
 * Everything else is dropped when the record is parsed (see [StudentInfoPrivacy]) and cannot be requested.
 */
class SharedStudentInfoAgentTools(
    /** Fetches the student info doc live (personal fields are never cached on disk). */
    private val fetch: suspend () -> StudentInfoDoc?,
    /** Per-request confirmation callback for personal-level fields; false = declined. */
    private val confirm: suspend (fields: List<String>) -> Boolean,
) : AgentTools {

    private val description: String =
        "读取用户的学生基本信息（来自学校学工系统），只有这些字段：" +
            "公开：${StudentInfoPrivacy.publicCaptions.joinToString("、")}，可直接返回；" +
            "个人：${StudentInfoPrivacy.personalCaptions.joinToString("、")}，每次读取都要用户在弹窗里同意。" +
            "证件、家庭、户籍等其他信息应用不读取。"

    override val toolDefinitions: String by lazy {
        val def = buildJsonObject {
            put("type", "function")
            put("function", buildJsonObject {
                put("name", TOOL)
                put("description", description)
                put("parameters", buildJsonObject {
                    put("type", "object")
                    put("properties", buildJsonObject {
                        put("fields", buildJsonObject {
                            put("type", "array")
                            put("items", buildJsonObject { put("type", "string") })
                            put("description", "要读的字段名列表，用上面列出的名字，如 [\"学院\",\"手机号\"]。")
                        })
                    })
                    put("required", JsonArray(listOf(JsonPrimitive("fields"))))
                })
            })
        }
        AppJson.encodeToString(JsonArray.serializer(), JsonArray(listOf(def)))
    }

    override fun rateLimitKeyOf(toolName: String): String? = if (toolName == TOOL) "ss_profile" else null

    override suspend fun execute(name: String, argsJson: String): String {
        if (name != TOOL) return ToolReply.notFound("tool", name)
        val requested = runCatching {
            AppJson.parseToJsonElement(argsJson).jsonObject["fields"]?.jsonArray
                ?.mapNotNull { it.jsonPrimitive.contentOrNull?.trim()?.takeIf(String::isNotEmpty) }
                .orEmpty()
        }.getOrDefault(emptyList())
        if (requested.isEmpty()) return ToolReply.missing("fields")

        val doc = fetch() ?: return ToolReply.failed(TOOL, "profile_unavailable")
        val matched = linkedSetOf<StudentInfoField>()
        val missing = mutableListOf<String>()
        for (q in requested) {
            // Exact match first, so "姓名" never hits "导师姓名". A longer query such as "父亲姓名" must not fall back to "姓名".
            val name = StudentInfoPrivacy.nameOf(q)
            val hits = doc.fields.filter { it.caption == name || it.code.equals(q, ignoreCase = true) }
                .ifEmpty { doc.fields.filter { name in it.caption } }
            if (hits.isEmpty()) missing += q else matched += hits
        }
        val public = matched.filter { it.level == StudentFieldLevel.PUBLIC }
        val personal = matched.filter { it.level == StudentFieldLevel.PERSONAL }

        if (personal.isNotEmpty()) {
            if (!confirm(personal.map { it.caption })) {
                return "user_declined: true; note: 用户拒绝了读取这些个人信息；未执行。不要自行重试。"
            }
        }

        return buildString {
            (public + personal).forEach { field ->
                append("${field.caption}：${field.value}\n")
                if (field.level == StudentFieldLevel.PERSONAL) {
                    StudentInfoMasking.record(field.value, StudentInfoPrivacy.maskValue(field.value), field.caption)
                }
            }
            if (personal.isNotEmpty()) {
                append("note: 以上${personal.size}项是个人级字段，本次读取已经用户确认。\n")
            }
            if (missing.isNotEmpty()) {
                append("missing: ${missing.joinToString("、")}; note: 学校没有登记，或应用不读取这类信息。\n")
            }
        }.trim()
    }

    companion object {
        const val TOOL = "student_info"
    }
}
