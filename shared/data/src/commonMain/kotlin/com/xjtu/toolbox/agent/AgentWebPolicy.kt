// l10n-ignore-file
package com.xjtu.toolbox.agent

import com.xjtu.toolbox.html.dom.HtmlDom
import com.xjtu.toolbox.html.dom.HtmlElement
import com.xjtu.toolbox.html.dom.HtmlText
import com.xjtu.toolbox.util.collapseWhitespace
import io.ktor.http.HttpStatusCode
import io.ktor.http.URLBuilder
import io.ktor.http.URLProtocol
import io.ktor.http.Url
import io.ktor.http.encodedPath
import io.ktor.http.parseQueryString
import io.ktor.http.parseUrl

/**
 * 小岱读网页的规则：哪些地址能访问、跳转怎么走、搜狗和公众号链接怎么认、正文怎么取、是不是撞上了验证页。
 *
 * 安卓另在建连时检查真实 IP（`AgentWeb`），地址那几条用它自己的，其余和各端一样用这里的。
 */
object AgentWebPolicy {

    const val HTML_READ_BYTES = 8L * 1024 * 1024
    const val MARKDOWN_CHARS = 16_000
    const val MAX_REDIRECTS = 5
    const val MAX_URL_LENGTH = 8_192
    const val BLOCKED_MESSAGE = "拒绝访问非公开 HTTP(S) 地址"

    private val BINARY_TYPES = listOf(
        "application/pdf", "application/zip", "application/gzip", "application/octet-stream",
        "application/x-rar", "application/msword", "application/vnd.",
        "image/", "audio/", "video/", "font/",
    )

    private val SCHEME_PREFIX = Regex("""^[a-zA-Z][a-zA-Z0-9+.-]*:""")
    private val HEX_PART = Regex("""^0[xX][0-9a-fA-F]*$""")
    private val DIGIT_PART = Regex("""^[0-9]+$""")
    private val REDIRECT_STATUSES = setOf(
        HttpStatusCode.MovedPermanently.value,
        HttpStatusCode.Found.value,
        HttpStatusCode.SeeOther.value,
        HttpStatusCode.TemporaryRedirect.value,
        HttpStatusCode.PermanentRedirect.value,
    )

    /** Parse and validate [raw] as a public HTTP(S) URL (literal IP and hostname rules only). */
    fun parsePublicHttpUrl(raw: String): Url? {
        val trimmed = raw.trim()
        if (!hasPublicHttpUrlShape(trimmed)) return null
        val parsed = parseUrl(trimmed) ?: return null
        return parsed.takeIf(::isAllowedParsedHttpUrl)
    }

    private fun hasPublicHttpUrlShape(trimmed: String): Boolean {
        if (trimmed.isEmpty() || trimmed.length > MAX_URL_LENGTH) return false
        if (trimmed.any { it.isISOControl() || it.isWhitespace() || it == '\\' }) return false
        if (!trimmed.startsWith("http://", ignoreCase = true) && !trimmed.startsWith("https://", ignoreCase = true)) {
            return false
        }
        val afterScheme = trimmed.substringAfter("://", "")
        val authority = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        if (authority.isEmpty() || '@' in authority || '%' in authority) return false
        val rawHost = extractHostFromAuthority(authority) ?: return false
        return !isBlockedHost(rawHost)
    }

    private fun isAllowedParsedHttpUrl(parsed: Url): Boolean {
        val http = parsed.protocol == URLProtocol.HTTP || parsed.protocol == URLProtocol.HTTPS
        val noCreds = parsed.user.isNullOrEmpty() && parsed.password.isNullOrEmpty()
        val host = parsed.host
        return http && noCreds && host.isNotBlank() && '%' !in host && !isBlockedHost(host)
    }

    fun isPublicHttpUrl(raw: String): Boolean = parsePublicHttpUrl(raw) != null

    /**
     * Validate [raw] against static SSRF rules and, if [resolveHost] is provided and the host is a domain name,
     * verify every resolved IP address is public.
     */
    suspend fun requirePublicHttpUrl(
        raw: String,
        resolveHost: (suspend (host: String) -> List<String>)? = null,
    ): Url {
        val parsed = parsePublicHttpUrl(raw) ?: throw IllegalArgumentException(BLOCKED_MESSAGE)
        if (resolveHost != null) {
            val host = normalizeHost(parsed.host) ?: throw IllegalArgumentException(BLOCKED_MESSAGE)
            if (!isIpLiteral(host)) {
                val resolved = resolveHost(host)
                if (resolved.isEmpty() || resolved.any { isNonPublicIpLiteral(it) }) {
                    throw IllegalArgumentException(BLOCKED_MESSAGE)
                }
            }
        }
        return parsed
    }

    /** Return true if [host] is empty, local/internal, malformed, or a non-public IP literal. */
    fun isBlockedHost(host: String): Boolean {
        val raw = host.trim()
        if (raw.isEmpty() || '%' in raw || raw.any { it.isISOControl() || it.isWhitespace() || it in "/\\?#@ " }) {
            return true
        }
        val hasOpenBracket = raw.startsWith('[')
        val hasCloseBracket = raw.endsWith(']')
        if (hasOpenBracket != hasCloseBracket) return true
        val unbracketed = if (hasOpenBracket) raw.substring(1, raw.length - 1) else raw
        if ('[' in unbracketed || ']' in unbracketed) return true

        val normalized = normalizeHost(unbracketed) ?: return true
        if (normalized == "localhost" ||
            normalized.endsWith(".localhost") ||
            normalized.endsWith(".local") ||
            normalized.endsWith(".internal")
        ) return true

        if (':' in normalized) {
            val v6 = parseIpv6Bytes(normalized) ?: return true
            return isNonPublicIpv6(v6)
        }

        val ipv4Check = classifyIpv4Literal(normalized)
        when (ipv4Check) {
            is Ipv4Check.Valid -> return isNonPublicIpv4(ipv4Check.bytes)
            Ipv4Check.InvalidLiteral -> return true
            Ipv4Check.NotIpLiteral -> Unit
        }

        // Single-label non-IPv6 hosts cannot be public Internet sites.
        if ('.' !in normalized || normalized.startsWith('.') || normalized.contains("..")) return true
        return false
    }

    /** Check an IP literal string returned by DNS resolution. Fails closed on unparseable values. */
    fun isNonPublicIpLiteral(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || '%' in trimmed) return true
        val hasOpen = trimmed.startsWith('[')
        val hasClose = trimmed.endsWith(']')
        if (hasOpen != hasClose) return true
        val unbracketed = if (hasOpen) trimmed.substring(1, trimmed.length - 1) else trimmed
        if ('[' in unbracketed || ']' in unbracketed) return true
        if (':' in unbracketed) {
            val v6 = parseIpv6Bytes(unbracketed) ?: return true
            return isNonPublicIpv6(v6)
        }
        val v4 = (classifyIpv4Literal(unbracketed.trimEnd('.')) as? Ipv4Check.Valid)?.bytes ?: return true
        return isNonPublicIpv4(v4)
    }

    fun isRedirectStatus(statusCode: Int): Boolean = statusCode in REDIRECT_STATUSES

    /** Resolve a redirect `Location` or relative href against [baseUrl], rejecting non-HTTP(S) schemes. */
    fun resolveHttpUrl(baseUrl: String, location: String): String? {
        val loc = location.trim()
        if (loc.isEmpty() || loc.length > MAX_URL_LENGTH) return null
        if (loc.any { it.isISOControl() || it.isWhitespace() || it == '\\' }) return null
        if (loc.startsWith("#")) return null
        val base = parseUrl(baseUrl) ?: return null
        if (base.protocol != URLProtocol.HTTP && base.protocol != URLProtocol.HTTPS) return null

        val candidate = when {
            loc.startsWith("http://", ignoreCase = true) || loc.startsWith("https://", ignoreCase = true) -> loc
            loc.startsWith("//") -> "${base.protocol.name}:$loc"
            SCHEME_PREFIX.containsMatchIn(loc) -> return null
            loc.startsWith("?") -> {
                val queryPart = loc.substring(1).substringBefore('#')
                URLBuilder(base).apply {
                    encodedParameters.clear()
                    fragment = ""
                    if (queryPart.isNotEmpty()) {
                        encodedParameters.appendAll(parseQueryString(queryPart, decode = false))
                    }
                }.buildString()
            }
            loc.startsWith("/") -> {
                val pathPart = loc.substringBefore('?').substringBefore('#')
                val queryPart = loc.substringAfter('?', "").substringBefore('#')
                URLBuilder(base).apply {
                    encodedParameters.clear()
                    fragment = ""
                    encodedPath = normalizePath(pathPart)
                    if (queryPart.isNotEmpty()) {
                        encodedParameters.appendAll(parseQueryString(queryPart, decode = false))
                    }
                }.buildString()
            }
            else -> {
                val baseDir = base.encodedPath.let { p ->
                    val slash = p.lastIndexOf('/')
                    if (slash >= 0) p.substring(0, slash + 1) else "/"
                }
                val pathPart = loc.substringBefore('?').substringBefore('#')
                val queryPart = loc.substringAfter('?', "").substringBefore('#')
                URLBuilder(base).apply {
                    encodedParameters.clear()
                    fragment = ""
                    encodedPath = normalizePath(baseDir + pathPart)
                    if (queryPart.isNotEmpty()) {
                        encodedParameters.appendAll(parseQueryString(queryPart, decode = false))
                    }
                }.buildString()
            }
        }
        return candidate
    }

    fun isBinaryContentType(contentType: String?): Boolean {
        val t = contentType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        if (t.isEmpty()) return false
        if (t.startsWith("text/")) return false
        if (t.contains("html") || t.contains("xml") || t.contains("json") || t.contains("javascript") || t.contains("rss")) {
            return false
        }
        return BINARY_TYPES.any { t.startsWith(it) }
    }

    fun looksLikeCaptcha(body: String): Boolean {
        val t = body.lowercase()
        return t.contains("captcha") ||
            t.contains("geetest") ||
            t.contains("recaptcha") ||
            t.contains("antispider") ||
            t.contains("sg_anti") ||
            t.contains("验证码") ||
            t.contains("滑动验证") ||
            t.contains("请完成验证") ||
            t.contains("访问过于频繁") ||
            t.contains("unusual traffic") ||
            (t.contains("enable javascript") && t.contains("challenge"))
    }

    fun looksLikeWeChatBlock(html: String): Boolean {
        val t = html.lowercase()
        if (t.contains("环境异常") || t.contains("请在微信客户端打开链接") || t.contains("该内容已被发布者删除")) {
            return true
        }
        if (!t.contains("js_content") && !t.contains("rich_media")) return false
        val text = findArticleContainer(HtmlDom.parseDocument(html))?.text()?.trim().orEmpty()
        return text.length < 40
    }

    fun isWeChatUrl(raw: String): Boolean {
        val host = parseUrl(raw.trim())?.host?.trimEnd('.')?.lowercase().orEmpty()
        return host == "mp.weixin.qq.com"
    }

    fun isSogouJumpUrl(raw: String): Boolean {
        val parsed = parseUrl(raw.trim()) ?: return false
        val host = parsed.host.trimEnd('.').lowercase()
        if (host != "sogou.com" && !host.endsWith(".sogou.com")) return false
        val path = parsed.encodedPath.lowercase()
        val query = parsed.encodedQuery
        return path.contains("/link") || query.contains("url=")
    }

    /**
     * Sogou WeChat result links append `k`/`h` on normal click navigation (WechatSogou #235).
     */
    fun withSogouClickParams(url: String, k: Int? = null, extraOffset: Int = 15): String {
        if (url.contains("&k=") || !url.contains("url=")) return url
        val a = url.indexOf("url=")
        val b = (k ?: (1..100).random()).coerceIn(1, 100)
        val idx = a + extraOffset + b
        if (idx !in url.indices) return url
        return "$url&k=$b&h=${url[idx]}"
    }

    fun truncateMarkdown(content: String, maxLength: Int = MARKDOWN_CHARS): String {
        if (content.length <= maxLength) return content
        return content.take(maxLength) +
            "\n..._This content has been truncated to stay below $maxLength characters_...\n"
    }

    /** Extract the article title from HTML `<title>` (or `#activity-name` / `.rich_media_title` fallback). */
    fun extractTitle(html: String): String {
        val doc = HtmlDom.parseDocument(html)
        doc.selectFirst("title")?.text()?.collapseWhitespace()?.takeIf { it.isNotBlank() }?.let { return it }
        doc.elements().firstOrNull {
            it.attr("id") == "activity-name" || it.hasClass("rich_media_title")
        }?.text()?.collapseWhitespace()?.takeIf { it.isNotBlank() }?.let { return it }
        return ""
    }

    /**
     * Pure-Kotlin HTML-to-readable-text/markdown extractor.
     * Prefers `#js_content`, `#page-content`, or `.rich_media_content` when it contains at least 40 chars of text.
     */
    fun extractArticleText(html: String, baseUrl: String = ""): String {
        val doc = HtmlDom.parseDocument(html)
        val wechat = findArticleContainer(doc)
        val text = if (wechat != null && wechat.text().trim().length >= 40) {
            renderReadableText(wechat, baseUrl, WECHAT_SKIP_TAGS)
        } else {
            val body = doc.selectFirst("body") ?: doc
            renderReadableText(body, baseUrl, PAGE_SKIP_TAGS)
        }
        return normalizeLines(text)
    }

    private fun findArticleContainer(doc: HtmlElement): HtmlElement? = doc.elements().firstOrNull {
        it.attr("id") == "js_content" || it.attr("id") == "page-content" || it.hasClass("rich_media_content")
    }

    private fun renderReadableText(root: HtmlElement, baseUrl: String, skipTags: Set<String>): String = buildString {
        appendReadable(root, baseUrl, skipTags, insidePre = false)
    }

    private fun StringBuilder.appendReadable(
        element: HtmlElement,
        baseUrl: String,
        skipTags: Set<String>,
        insidePre: Boolean,
    ) {
        val preserve = insidePre || element.tag == "pre"
        for (child in element.childNodes()) {
            when (child) {
                is HtmlText -> appendReadableText(child, preserve)
                is HtmlElement -> if (child.tag !in skipTags) {
                    appendReadableElement(child, baseUrl, skipTags, preserve)
                }
            }
        }
    }

    private fun StringBuilder.appendReadableText(child: HtmlText, preserve: Boolean) {
        if (preserve) {
            append(child.wholeText.replace("\u200B", "").replace("\u00AD", ""))
        } else {
            appendNormalizedInline(child.wholeText)
        }
    }

    private fun StringBuilder.appendReadableElement(
        child: HtmlElement,
        baseUrl: String,
        skipTags: Set<String>,
        preserve: Boolean,
    ) {
        when (val tag = child.tag) {
            "br" -> append('\n')
            "tr" -> appendTableRow(child, baseUrl, skipTags, preserve)
            "td", "th" -> {
                if (isNotEmpty() && !endsWith('\n') && !endsWith(" | ")) append(" | ")
                appendReadable(child, baseUrl, skipTags, preserve)
            }
            "li" -> {
                ensureLineBreak()
                append("- ")
                appendReadable(child, baseUrl, skipTags, preserve)
                ensureLineBreak()
            }
            "a" -> appendLink(child, baseUrl, skipTags, preserve)
            else -> if (tag in HEADING_TAGS || tag in BLOCK_TAGS) {
                ensureParagraphBreak()
                appendReadable(child, baseUrl, skipTags, preserve)
                ensureParagraphBreak()
            } else {
                appendReadable(child, baseUrl, skipTags, preserve)
            }
        }
    }

    private fun StringBuilder.appendTableRow(
        row: HtmlElement,
        baseUrl: String,
        skipTags: Set<String>,
        preserve: Boolean,
    ) {
        ensureLineBreak()
        val cells = row.childNodes().filterIsInstance<HtmlElement>()
            .filter { (it.tag == "td" || it.tag == "th") && it.tag !in skipTags }
        if (cells.isEmpty()) {
            appendReadable(row, baseUrl, skipTags, preserve)
            ensureLineBreak()
            return
        }
        cells.forEachIndexed { index, cell ->
            if (index > 0) append(" | ")
            val text = buildString { appendReadable(cell, baseUrl, skipTags, preserve) }.collapseWhitespace()
            append(text)
        }
        ensureLineBreak()
    }

    private fun StringBuilder.appendLink(
        child: HtmlElement,
        baseUrl: String,
        skipTags: Set<String>,
        preserve: Boolean,
    ) {
        val label = buildString { appendReadable(child, baseUrl, skipTags, preserve) }.collapseWhitespace()
        if (label.isEmpty()) return
        val rawHref = child.attr("href").trim()
        val resolved = resolveLinkHref(baseUrl, rawHref)
        if (resolved != null && isPublicHttpUrl(resolved) && resolved != label) {
            append("[$label]($resolved)")
        } else {
            append(label)
        }
    }

    private fun resolveLinkHref(baseUrl: String, rawHref: String): String? {
        if (baseUrl.isNotBlank() && rawHref.isNotEmpty()) return resolveHttpUrl(baseUrl, rawHref)
        val http = rawHref.startsWith("http://", ignoreCase = true) || rawHref.startsWith("https://", ignoreCase = true)
        return rawHref.takeIf { http }
    }

    private fun StringBuilder.appendNormalizedInline(raw: String) {
        for (ch in raw) {
            when {
                ch == '\u200B' || ch == '\u00AD' -> Unit
                ch == '\u00A0' || ch.isWhitespace() -> {
                    if (isNotEmpty() && last() != ' ' && last() != '\n') append(' ')
                }
                else -> append(ch)
            }
        }
    }

    private fun StringBuilder.ensureLineBreak() {
        while (isNotEmpty() && last() == ' ') deleteAt(length - 1)
        if (isNotEmpty() && last() != '\n') append('\n')
    }

    private fun StringBuilder.ensureParagraphBreak() {
        while (isNotEmpty() && last() == ' ') deleteAt(length - 1)
        if (isEmpty()) return
        if (!endsWith("\n\n")) {
            if (last() != '\n') append('\n')
            append('\n')
        }
    }

    private fun normalizeLines(raw: String): String =
        raw.lineSequence()
            .map { it.trim() }
            .joinToString("\n")
            .replace(MULTI_NEWLINE, "\n\n")
            .trim()

    private fun extractHostFromAuthority(authority: String): String? {
        if (authority.startsWith('[')) {
            val end = authority.indexOf(']')
            if (end < 0) return null
            val rest = authority.substring(end + 1)
            if (rest.isNotEmpty() && !rest.startsWith(':')) return null
            if (rest.startsWith(':') && rest.drop(1).let { it.isEmpty() || it.any { c -> c !in '0'..'9' } }) return null
            return authority.substring(0, end + 1)
        }
        val colonCount = authority.count { it == ':' }
        if (colonCount > 1) return null
        if (colonCount == 1) {
            val host = authority.substringBefore(':')
            val port = authority.substringAfter(':')
            if (port.isEmpty() || port.any { it !in '0'..'9' }) return null
            return host.ifEmpty { null }
        }
        return authority
    }

    private fun normalizeHost(unbracketed: String): String? {
        val stripped = unbracketed.lowercase().trimEnd('.')
        return stripped.ifEmpty { null }
    }

    private fun isIpLiteral(normalizedHost: String): Boolean {
        if (':' in normalizedHost) return parseIpv6Bytes(normalizedHost) != null
        return classifyIpv4Literal(normalizedHost) is Ipv4Check.Valid
    }

    private sealed interface Ipv4Check {
        class Valid(val bytes: ByteArray) : Ipv4Check
        data object InvalidLiteral : Ipv4Check
        data object NotIpLiteral : Ipv4Check
    }

    /**
     * Parse decimal, octal, hex, and abbreviated inet_aton-style IPv4 literals.
     * Any host whose labels are all numeric/hex-like but fail strict parsing returns [Ipv4Check.InvalidLiteral].
     */
    private fun classifyIpv4Literal(host: String): Ipv4Check {
        val parts = host.split('.')
        if (parts.isEmpty()) return Ipv4Check.InvalidLiteral
        if (parts.any { it.isEmpty() }) return Ipv4Check.InvalidLiteral
        val allNumericLike = parts.all { HEX_PART.matches(it) || DIGIT_PART.matches(it) }
        if (!allNumericLike) return Ipv4Check.NotIpLiteral
        if (parts.size > 4) return Ipv4Check.InvalidLiteral

        val values = LongArray(parts.size)
        for (i in parts.indices) {
            val parsed = parseInetAtonPart(parts[i]) ?: return Ipv4Check.InvalidLiteral
            values[i] = parsed
        }
        for (i in 0 until parts.size - 1) {
            if (values[i] !in 0L..255L) return Ipv4Check.InvalidLiteral
        }
        val lastMax = when (parts.size) {
            1 -> 0xFFFFFFFFL
            2 -> 0xFFFFFFL
            3 -> 0xFFFFL
            else -> 0xFFL
        }
        val lastVal = values.last()
        if (lastVal !in 0L..lastMax) return Ipv4Check.InvalidLiteral

        val combined = when (parts.size) {
            1 -> lastVal
            2 -> (values[0] shl 24) or lastVal
            3 -> (values[0] shl 24) or (values[1] shl 16) or lastVal
            else -> (values[0] shl 24) or (values[1] shl 16) or (values[2] shl 8) or lastVal
        }
        return Ipv4Check.Valid(
            byteArrayOf(
                ((combined shr 24) and 0xFFL).toByte(),
                ((combined shr 16) and 0xFFL).toByte(),
                ((combined shr 8) and 0xFFL).toByte(),
                (combined and 0xFFL).toByte(),
            ),
        )
    }

    private fun parseInetAtonPart(part: String): Long? = when {
        part.startsWith("0x", ignoreCase = true) -> {
            val hex = part.substring(2)
            if (hex.isEmpty() || hex.length > 8) null else hex.toLongOrNull(16)
        }
        part.length > 1 && part[0] == '0' -> {
            if (part.any { it !in '0'..'7' } || part.length > 12) null else part.toLongOrNull(8)
        }
        else -> {
            if (part.length > 10) null else part.toLongOrNull(10)
        }
    }

    private fun parseStrictDottedIpv4(text: String): ByteArray? {
        val parts = text.split('.')
        if (parts.size != 4) return null
        val out = ByteArray(4)
        for (i in 0..3) {
            val p = parts[i]
            if (p.isEmpty() || (p.length > 1 && p[0] == '0') || p.any { it !in '0'..'9' }) return null
            val n = p.toIntOrNull() ?: return null
            if (n !in 0..255) return null
            out[i] = n.toByte()
        }
        return out
    }

    internal fun parseIpv6Bytes(raw: String): ByteArray? {
        val text = raw.lowercase()
        if (text.isEmpty() || '%' in text) return null
        val halves = text.split("::")
        if (halves.size > 2) return null

        val left = if (halves[0].isEmpty()) emptyList() else halves[0].split(':')
        val right = if (halves.size == 2 && halves[1].isNotEmpty()) halves[1].split(':') else emptyList()

        val leftWords = parseHextets(left, allowTrailingIpv4 = halves.size == 1) ?: return null
        val rightWords = if (halves.size == 2) {
            parseHextets(right, allowTrailingIpv4 = true) ?: return null
        } else {
            emptyList()
        }

        val words = if (halves.size == 2) {
            val missing = 8 - leftWords.size - rightWords.size
            if (missing < 1) return null
            leftWords + List(missing) { 0 } + rightWords
        } else {
            if (leftWords.size != 8) return null
            leftWords
        }

        val bytes = ByteArray(16)
        for (i in 0..7) {
            bytes[i * 2] = ((words[i] shr 8) and 0xFF).toByte()
            bytes[i * 2 + 1] = (words[i] and 0xFF).toByte()
        }
        return bytes
    }

    private fun parseHextets(parts: List<String>, allowTrailingIpv4: Boolean): List<Int>? {
        val out = ArrayList<Int>(parts.size + 1)
        for ((index, part) in parts.withIndex()) {
            if (part.isEmpty()) return null
            if ('.' in part) {
                if (!allowTrailingIpv4 || index != parts.lastIndex) return null
                val v4 = parseStrictDottedIpv4(part) ?: return null
                out += ((v4[0].toInt() and 0xFF) shl 8) or (v4[1].toInt() and 0xFF)
                out += ((v4[2].toInt() and 0xFF) shl 8) or (v4[3].toInt() and 0xFF)
            } else {
                if (part.length > 4 || part.any { it !in '0'..'9' && it !in 'a'..'f' }) return null
                out += part.toInt(16)
            }
        }
        return out
    }

    private fun isNonPublicIpv4(b: ByteArray): Boolean {
        val a = b[0].toInt() and 0xFF
        val c = b[1].toInt() and 0xFF
        val d = b[2].toInt() and 0xFF
        return isSpecialIpv4FirstOctet(a) || isPrivateOrCarrierIpv4(a, c) || isReservedIpv4Prefix(a, c, d)
    }

    private fun isSpecialIpv4FirstOctet(a: Int): Boolean =
        a == 0 || a == 10 || a == 127 || a >= 224

    private fun isPrivateOrCarrierIpv4(a: Int, c: Int): Boolean =
        a == 100 && c in 64..127 ||
            a == 169 && c == 254 ||
            a == 172 && c in 16..31 ||
            a == 192 && c == 168

    private fun isReservedIpv4Prefix(a: Int, c: Int, d: Int): Boolean =
        a == 192 && c == 0 && (d == 0 || d == 2) ||
            a == 198 && (c == 18 || c == 19) ||
            a == 198 && c == 51 && d == 100 ||
            a == 203 && c == 0 && d == 113

    private fun isNonPublicIpv6(b: ByteArray): Boolean {
        val b0 = b[0].toInt() and 0xFF
        val b1 = b[1].toInt() and 0xFF
        if (isUnspecifiedOrLoopbackIpv6(b)) return true
        if (isScopedOrDocIpv6(b, b0, b1)) return true
        return isEmbeddedIpv4NonPublic(b, b0, b1)
    }

    private fun isUnspecifiedOrLoopbackIpv6(b: ByteArray): Boolean =
        (0 until 15).all { b[it] == 0.toByte() } && (b[15] == 0.toByte() || b[15] == 1.toByte())

    private fun isScopedOrDocIpv6(b: ByteArray, b0: Int, b1: Int): Boolean {
        val b2 = b[2].toInt() and 0xFF
        val b3 = b[3].toInt() and 0xFF
        return b0 and 0xFE == 0xFC ||
            b0 == 0xFE && b1 and 0xC0 == 0x80 ||
            b0 == 0xFF ||
            b0 == 0x20 && b1 == 0x01 && b2 == 0x0D && b3 == 0xB8
    }

    private fun isEmbeddedIpv4NonPublic(b: ByteArray, b0: Int, b1: Int): Boolean {
        if ((0 until 10).all { b[it] == 0.toByte() } && isMappedOrCompatPrefix(b)) {
            return isNonPublicIpv4(b.copyOfRange(12, 16))
        }
        val b2 = b[2].toInt() and 0xFF
        val b3 = b[3].toInt() and 0xFF
        if (b0 == 0x00 && b1 == 0x64 && b2 == 0xFF && b3 == 0x9B && (4 until 12).all { b[it] == 0.toByte() }) {
            return isNonPublicIpv4(b.copyOfRange(12, 16))
        }
        return b0 == 0x20 && b1 == 0x02 && isNonPublicIpv4(b.copyOfRange(2, 6))
    }

    private fun isMappedOrCompatPrefix(b: ByteArray): Boolean {
        val b10 = b[10].toInt() and 0xFF
        val b11 = b[11].toInt() and 0xFF
        return b10 == 0xFF && b11 == 0xFF || b10 == 0 && b11 == 0
    }

    private fun normalizePath(path: String): String {
        val absolute = path.startsWith('/')
        val trailingSlash = path.endsWith('/') && path.length > 1
        val resolved = ArrayDeque<String>()
        for (segment in path.split('/')) {
            when (segment) {
                "", "." -> Unit
                ".." -> if (resolved.isNotEmpty()) resolved.removeLast()
                else -> resolved.addLast(segment)
            }
        }
        val joined = resolved.joinToString("/")
        return buildString {
            if (absolute || joined.isEmpty()) append('/')
            append(joined)
            if (trailingSlash && joined.isNotEmpty()) append('/')
        }
    }

    private val MULTI_NEWLINE = Regex("""\n{3,}""")
    private val HEADING_TAGS = setOf("h1", "h2", "h3", "h4", "h5", "h6")
    private val BLOCK_TAGS = setOf(
        "p", "div", "section", "article", "blockquote", "pre", "ul", "ol", "table", "tr", "hr", "figure", "figcaption",
    )
    private val WECHAT_SKIP_TAGS = setOf("script", "style", "noscript", "iframe", "svg")
    private val PAGE_SKIP_TAGS = setOf("script", "style", "nav", "footer", "header", "noscript", "iframe", "svg")
}
