// l10n-ignore-file
package com.xjtu.toolbox.agent

import com.xjtu.toolbox.agent.AgentOcrClient.Result
import com.xjtu.toolbox.util.AppJson
import com.xjtu.toolbox.util.arr
import com.xjtu.toolbox.util.obj
import com.xjtu.toolbox.util.safeStringOrNull
import com.xjtu.toolbox.util.stringValue
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/**
 * DeepSeek 独立 OCR（`/v1/tools/ocr`）：文件进、逐页文字出，与联网搜索共用 Key，1.5 元/千页。
 * 接受 PDF、DOC/DOCX、PPT/PPTX 和图片；Word、PPT 无图时服务端直接抽字。
 * 合并、重试和解析各端同一份，平台只负责上传。
 */
internal object DeepSeekOcrProtocol {
    private const val ATTEMPTS = 3

    /** 版面识别页带 `<｜ref｜>类型<｜/ref｜><｜box｜>[[坐标]]<｜/box｜>` 标记，只留文字。 */
    private val MARKUP = Regex("""<｜ref｜>.*?<｜/ref｜>|<｜box｜>.*?<｜/box｜>|<｜/?[a-z_]+｜>""")

    /**
     * 服务端会偶发把整页返回成空串且照样 stop（2026-11 实测），所以有空页就整份重识别，
     * 按页取首个非空结果，最多 [ATTEMPTS] 次。真空白页也会多跑这几次，调用方宜按单页送。
     */
    suspend fun recognize(once: suspend () -> Result): Result {
        var merged: MutableList<String>? = null
        var lastFailure: Result.Failed? = null
        repeat(ATTEMPTS) {
            when (val r = once()) {
                is Result.Failed -> lastFailure = r
                is Result.Ok -> {
                    val pages = merged?.also { m -> r.pages.forEachIndexed { i, t -> if (i < m.size && m[i].isBlank()) m[i] = t } }
                        ?: r.pages.toMutableList().also { merged = it }
                    if (pages.none { it.isBlank() }) return Result.Ok(pages)
                }
            }
            lastFailure?.takeUnless(::retryable)?.let { return it }
        }
        return merged?.let { Result.Ok(it) } ?: lastFailure ?: Result.Failed("network")
    }

    private fun retryable(failure: Result.Failed): Boolean =
        failure.reason in setOf("timeout", "rate_limited", "network") || failure.reason.startsWith("server_")

    fun parse(reply: ToolApiReply): Result {
        // 识别期间服务端发换行保活，正文前可能有空白
        val json = runCatching { AppJson.parseToJsonElement(reply.body.trim()).jsonObject }.getOrNull()
        val message = json?.obj("error")?.get("message")?.stringValue
        if (!reply.ok) return Result.Failed(reasonOf(reply.code, message))
        if (json == null) return Result.Failed("bad_response")
        if (message != null) return Result.Failed(message)
        val pages = json.arr("pages")?.takeIf { it.isNotEmpty() && it.all { page -> page is JsonObject } } ?: return Result.Failed("bad_response")
        return Result.Ok(pages.map { clean(it.jsonObject["text"].safeStringOrNull().orEmpty()) })
    }

    private fun clean(text: String): String = text.replace(MARKUP, "").lines().joinToString("\n") { it.trim() }.trim()

    private fun reasonOf(code: Int, message: String?): String = when (code) {
        401 -> "api_key_invalid"
        402 -> "insufficient_balance"
        408, 504 -> "timeout"
        413 -> "file_too_large"
        429 -> "rate_limited"
        in 500..599 -> "server_$code"
        else -> message?.takeIf { it.isNotBlank() } ?: "http_$code"
    }
}
