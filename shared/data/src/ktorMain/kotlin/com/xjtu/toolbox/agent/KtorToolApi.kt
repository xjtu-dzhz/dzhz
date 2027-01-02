package com.xjtu.toolbox.agent

import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.URLProtocol
import io.ktor.http.contentLength
import io.ktor.http.parseUrl
import io.ktor.utils.io.readRemaining
import kotlinx.io.readByteArray

// DeepSeek 工具接口（联网搜索、文字识别）共用的检查。

internal fun cleanApiKey(raw: String): String? = raw.trim().takeIf { it.isNotBlank() && it.none(Char::isISOControl) }

/** 去掉末尾斜杠的 HTTPS 地址；带账号、片段或不是 HTTPS 时为 null。 */
internal fun httpsToolBase(raw: String): String? {
    val base = raw.trim().trimEnd('/')
    val url = parseUrl(base) ?: return null
    val invalid = url.protocol != URLProtocol.HTTPS || url.host.isBlank() ||
        !url.user.isNullOrEmpty() || !url.password.isNullOrEmpty() || url.fragment.isNotEmpty()
    return base.takeUnless { invalid }
}

/** 读整个回应，超过 [limit] 字节就拒绝。 */
internal suspend fun HttpResponse.readToolReply(limit: Long): ToolApiReply {
    contentLength()?.let { if (it > limit) throw ToolApiRefused("response_too_large") }
    val bytes = bodyAsChannel().readRemaining(limit + 1).readByteArray()
    if (bytes.size > limit) throw ToolApiRefused("response_too_large")
    return ToolApiReply(status.value, bytes.decodeToString())
}
