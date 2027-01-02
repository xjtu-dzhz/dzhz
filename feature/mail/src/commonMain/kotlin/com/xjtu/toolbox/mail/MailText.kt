package com.xjtu.toolbox.mail

import com.xjtu.toolbox.mail.l10n.MailStrings
import com.xjtu.toolbox.mail.l10n.MailStringsTable
import com.xjtu.toolbox.util.campusClockText
import com.xjtu.toolbox.util.campusDateTimeOf
import com.xjtu.toolbox.util.todayOnCampus
import io.github.xjtudzhz.email.coremail.MailFolder
import io.github.xjtudzhz.email.coremail.MailFolderRole
import io.github.xjtudzhz.email.coremail.MailSummary
import io.github.xjtudzhz.email.mime.MailAddress
import kotlinx.datetime.LocalDate
import kotlinx.datetime.number
import kotlin.time.Instant

internal val MailAddress.label: String get() = name?.takeIf { it.isNotBlank() } ?: address

/** 名字可以随便写，正文页把真实地址一起写出来，免得被冒名的骗到。 */
internal val MailAddress.full: String get() = if (name.isNullOrBlank()) address else "$name <$address>"

internal fun MailSummary.who(sent: Boolean): String =
    (if (sent) to else from).joinToString("、") { it.label } // l10n-ignore

internal fun MailFolder.title(strings: MailStringsTable = MailStrings.current): String = when (role) {
    MailFolderRole.Inbox -> strings.folderInbox
    MailFolderRole.Sent -> strings.folderSent
    MailFolderRole.Drafts -> strings.folderDrafts
    MailFolderRole.Trash -> strings.folderTrash
    MailFolderRole.Junk -> strings.folderJunk
    MailFolderRole.Custom -> name
}

/** 列表里的时间：今天写钟点，今年写月日，更早的写年月日。 */
internal fun mailListTime(at: Instant?, today: LocalDate = todayOnCampus()): String {
    val ms = at?.toEpochMilliseconds() ?: return ""
    val date = campusDateTimeOf(ms).date
    return when {
        date == today -> campusClockText(ms)
        date.year == today.year -> "${date.month.number}-${date.day}"
        else -> "${date.year}-${date.month.number}-${date.day}"
    }
}

internal fun mailFullTime(at: Instant?): String {
    val ms = at?.toEpochMilliseconds() ?: return ""
    return "${campusDateTimeOf(ms).date} ${campusClockText(ms)}"
}

internal fun sizeText(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    else -> "${bytes / (1024 * 1024)}.${bytes % (1024 * 1024) * 10 / (1024 * 1024)} MB"
}

/** 收件人一栏：逗号、分号、空格、换行都能隔开。第二项是认不出的那几段。 */
internal fun splitRecipients(text: String, valid: (String) -> Boolean): Pair<List<MailAddress>, List<String>> {
    val parts = text.split(',', ';', '，', '；', '、', ' ', '\n', '\t').map { it.trim().trim('<', '>') }.filter { it.isNotEmpty() } // l10n-ignore
    val (good, bad) = parts.distinctBy { it.lowercase() }.partition(valid)
    return good.map { MailAddress(it) } to bad
}

private val CID_SOURCE = Regex("""(src\s*=\s*["']?)cid:""", RegexOption.IGNORE_CASE)

/**
 * 图片按地址缓存，而两封信里的内嵌图可能都叫 `cid:logo`，所以地址里带上是哪封信。
 */
internal fun scopeInlineImages(html: String, scope: String): String = CID_SOURCE.replace(html) { "${it.groupValues[1]}cid:$scope/" }

/** 正文里有没有要联网才能看的图片。 */
internal fun hasRemoteImages(html: String): Boolean = REMOTE_IMAGE.containsMatchIn(html)

internal fun withoutRemoteImages(html: String): String = REMOTE_IMAGE.replace(html, "")

private val REMOTE_IMAGE = Regex("""<img\b[^>]*\bsrc\s*=\s*["']?\s*(https?:)?//[^>]*>""", RegexOption.IGNORE_CASE)

/** 按文件头认图片类型，认不出返回 null。 */
internal fun imageType(bytes: ByteArray): Pair<String, String>? {
    fun at(i: Int) = bytes.getOrElse(i) { 0 }.toInt() and 0xFF
    return when {
        at(0) == 0xFF && at(1) == 0xD8 -> "jpg" to "image/jpeg"
        at(0) == 0x89 && at(1) == 0x50 -> "png" to "image/png"
        at(0) == 0x47 && at(1) == 0x49 -> "gif" to "image/gif"
        at(0) == 0x52 && at(8) == 0x57 && at(9) == 0x45 -> "webp" to "image/webp"
        at(4) == 0x66 && at(5) == 0x74 && at(6) == 0x79 && at(7) == 0x70 -> "heic" to "image/heic"
        else -> null
    }
}

internal fun isWebUrl(url: String): Boolean =
    url.startsWith("https://", ignoreCase = true) || url.startsWith("http://", ignoreCase = true)

/** `mailto:` 链接里的地址；不是这种链接返回 null。抄送、正文这些参数不带进来，免得被人预先填好内容。 */
internal fun mailtoAddress(url: String): String? =
    if (!url.startsWith("mailto:", ignoreCase = true)) null else url.substring("mailto:".length).substringBefore('?').replace("%40", "@")
