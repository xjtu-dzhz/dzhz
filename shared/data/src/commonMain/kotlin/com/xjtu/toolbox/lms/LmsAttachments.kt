package com.xjtu.toolbox.lms

import kotlinx.io.IOException
import com.xjtu.toolbox.shared.data.l10n.SharedDataStrings
import com.xjtu.toolbox.auth.AccountSwitchedException
import com.xjtu.toolbox.util.safeStringOrNull
import io.ktor.http.Url
import io.ktor.http.URLProtocol
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject

/** 下载与图片预览优先走原始 blob 地址，再回退到附件 URL。 */
internal fun lmsUploadContentUrl(
    upload: LmsUpload,
    allowPreview: Boolean,
    baseUrl: String = LMS_SITE_URL,
): String? {
    if (upload.downloadUrl.isNotBlank()) return upload.downloadUrl
    if (upload.id > 0) return "$baseUrl/${LmsPath.BLOB.path(upload.id)}"
    if (upload.attachmentUrl.isNotBlank()) return upload.attachmentUrl
    return upload.previewUrl.takeIf { allowPreview && it.isNotBlank() }
}

/** 按原始上传文件名将批注附件链接补充到已有提交记录。 */
internal suspend fun LmsSubmissionListResponse.withMarkedAttachments(
    request: suspend (submissionId: Int) -> JsonObject?,
): LmsSubmissionListResponse = copy(list = list.map { item ->
    if (item.uploads.isEmpty()) return@map item
    val data = fetchMarkedData(item.id, request) ?: return@map item
    val nameToUrl = extractMarkedUrlMap(data)
    if (nameToUrl.isEmpty()) item else item.copy(uploads = item.uploads.map { upload ->
        nameToUrl[upload.name.lowercase()]?.let { upload.copy(attachmentUrl = it) } ?: upload
    })
})

private suspend fun fetchMarkedData(
    submissionId: Int,
    request: suspend (submissionId: Int) -> JsonObject?,
): JsonObject? = try {
    request(submissionId)
} catch (cancel: CancellationException) {
    throw cancel
} catch (switched: AccountSwitchedException) {
    throw switched
} catch (_: Exception) {
    null
}

private fun extractMarkedUrlMap(data: JsonObject): Map<String, String> = buildMap {
    data["rules"].safeArray().forEach { node ->
        val rule = node.safeObject() ?: return@forEach
        val name = (rule["origin_upload_name"].safeStringOrNull()
            ?: rule["origin_name"].safeStringOrNull()
            ?: rule["name"].safeStringOrNull())?.trim()
        val url = (rule["marked_attachment_url"].safeStringOrNull()
            ?: rule["attachment_url"].safeStringOrNull()
            ?: rule["url"].safeStringOrNull())?.trim()
        if (!name.isNullOrEmpty() && !url.isNullOrEmpty()) put(name.lowercase(), url)
    }
}

private val mimePattern = Regex("[a-zA-Z0-9!#$&^_.+*-]+/[a-zA-Z0-9!#$&^_.+*-]+")

/**
 * 附件的类型，顺带核对收到的是不是附件本身：文件不在了、要重新登录时学堂也会回 200 的网页，存下来只会打不开，这时抛出。
 * [prefix] 是正文开头的一段。
 */
internal fun lmsAttachmentMime(name: String, expectedMime: String, contentType: String?, prefix: ByteArray): String {
    val requested = expectedMime.substringBefore(';').trim().lowercase().takeIf(mimePattern::matches)
    val received = contentType?.substringBefore(';')?.trim()?.lowercase()?.takeIf(mimePattern::matches)
    val html = requested == "text/html" || name.substringAfterLast('.').lowercase() in setOf("html", "htm")
    val preview = prefix.decodeToString(endIndex = minOf(256, prefix.size)).trimStart('\uFEFF', ' ', '\r', '\n', '\t')
    if (!html && (received == "text/html" || preview.startsWith("<!doctype html", true) || preview.startsWith("<html", true))) {
        throw IOException(SharedDataStrings.current.lmsAttachmentMissing)
    }
    return requested ?: received ?: "application/octet-stream"
}

/** 仅思源学堂同源图片携带登录态，其余内联图片统一走匿名通道。 */
internal suspend fun readLmsInlineImage(
    raw: String,
    authenticated: suspend (String) -> ByteArray?,
    anonymous: suspend (String) -> ByteArray?,
): ByteArray? {
    val target = parseSafeImageUrl(raw) ?: return null
    return try {
        if (target.host.equals(LMS_SITE_HOST, ignoreCase = true)) authenticated(target.toString())
        else anonymous(target.toString())
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (switched: AccountSwitchedException) {
        throw switched
    } catch (_: Exception) {
        null
    }
}

private fun parseSafeImageUrl(raw: String): Url? {
    if (raw.any { it <= ' ' || it.isISOControl() || it == '\\' }) return null
    val absolute = when {
        raw.startsWith("//") -> return null
        raw.startsWith("/") -> LMS_SITE_URL + raw
        raw.startsWith("https://", ignoreCase = true) -> raw
        // 老课件里的校内图片还写着 http，学校的站点都有 https
        raw.startsWith("http://", ignoreCase = true) && isCampusImage(raw) -> "https" + raw.substring("http".length)
        else -> return null
    }
    val target = runCatching { Url(absolute) }.getOrNull() ?: return null
    val valid = target.protocol == URLProtocol.HTTPS &&
        target.port == 443 &&
        target.host.isNotBlank() &&
        target.user == null &&
        target.password == null
    return target.takeIf { valid }
}

private fun isCampusImage(raw: String): Boolean {
    val host = runCatching { Url(raw) }.getOrNull()?.takeIf { it.port == 80 }?.host?.lowercase() ?: return false
    return host == "xjtu.edu.cn" || host.endsWith(".xjtu.edu.cn")
}
