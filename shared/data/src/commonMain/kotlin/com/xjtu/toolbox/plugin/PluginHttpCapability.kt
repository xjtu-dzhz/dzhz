package com.xjtu.toolbox.plugin

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Normalized HTTPS request passed to a host-supplied HTTP transport delegate. */
data class PluginHttpRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val body: String? = null,
    val maxResponseBytes: Int = PluginHttpCapability.MAX_TEXT_RESPONSE_BYTES,
    val followRedirects: Boolean = false,
)

/** Raw HTTP response returned by a host-supplied HTTP transport delegate. */
data class PluginHttpResponse(
    val status: Int,
    val headers: Map<String, String> = emptyMap(),
    val bodyBytes: ByteArray = ByteArray(0),
    val mimeType: String = "application/octet-stream",
)

/**
 * Pure-`commonMain` validation and execution guard for `cap.http`, `cap.bg_download`, and
 * `cap.http_wifi_bind`.
 *
 * Delegates actual socket I/O to a platform transport lambda so `:shared:data` stays compatible
 * across JVM, Android, iOS, Desktop, HarmonyOS, and Web without introducing Ktor/OkHttp in
 * `commonMain`.
 */
object PluginHttpCapability {
    const val MAX_TEXT_RESPONSE_BYTES: Int = 2 * 1024 * 1024
    const val MAX_BLOB_RESPONSE_BYTES: Int = 16 * 1024 * 1024
    const val MAX_HEADER_COUNT: Int = 32

    val ALLOWED_METHODS: Set<String> = setOf("GET", "POST", "PUT", "DELETE", "PATCH", "HEAD")
    private val BODYLESS_METHODS: Set<String> = setOf("GET", "HEAD")
    val FORBIDDEN_HEADERS: Set<String> = setOf(
        "cookie",
        "host",
        "content-length",
        "transfer-encoding",
    )

    private val RANGE_PATTERN = Regex("^bytes=(\\d*)-(\\d*)$")
    private val SCHEME_PATTERN = Regex("^[A-Za-z][A-Za-z0-9+.-]*:")

    /** Parsed minimal HTTPS URL metadata (pure Kotlin, no `java.net.*`). */
    internal data class ParsedHttpsUrl(val host: String, val normalizedUrl: String)

    /** Validates every allowlist pattern in [domains]; returns an error reason or `null` if valid. */
    fun validateHttpDomains(domains: Set<String>): String? {
        for (raw in domains) {
            val pattern = raw.trim().lowercase()
            if (pattern.isEmpty()) return "empty_domain"
            val hostPart = if (pattern.startsWith("*.")) pattern.removePrefix("*.") else pattern
            if (!DOMAIN_PATTERN.matches(hostPart)) return "invalid_domain:$raw"
        }
        return null
    }

    /** Returns true if [host] matches an exact domain or `*.example.com` entry in [allowedDomains]. */
    fun isHostAllowed(host: String, allowedDomains: Set<String>): Boolean {
        val h = host.trim().lowercase()
        if (!DOMAIN_PATTERN.matches(h)) return false
        for (raw in allowedDomains) {
            val pattern = raw.trim().lowercase()
            if (pattern.startsWith("*.")) {
                val suffix = pattern.removePrefix("*.")
                if (DOMAIN_PATTERN.matches(suffix) && h.endsWith(".$suffix") && h.length > suffix.length + 1) {
                    return true
                }
            } else if (DOMAIN_PATTERN.matches(pattern) && h == pattern) {
                return true
            }
        }
        return false
    }

    /** Parses an `https://` URL with no userinfo, control chars, or backslashes. */
    internal fun parseHttpsUrl(rawUrl: String): ParsedHttpsUrl? {
        val url = rawUrl.trim()
        if (url.length <= 8) return null
        if (url.any { it.isISOControl() || it.isWhitespace() || it == '\\' }) return null
        if (!url.substring(0, 8).equals("https://", ignoreCase = true)) return null
        val rest = url.substring(8)
        val authorityEnd = rest.indexOfFirst { it == '/' || it == '?' || it == '#' }
            .let { if (it < 0) rest.length else it }
        val authority = rest.substring(0, authorityEnd)
        if (authority.isEmpty() || '@' in authority || '%' in authority || '[' in authority || ']' in authority) {
            return null
        }
        val colon = authority.indexOf(':')
        val host = if (colon >= 0) {
            if (authority.indexOf(':', colon + 1) >= 0) return null
            val portStr = authority.substring(colon + 1)
            val port = portStr.toIntOrNull()
            if (portStr.isEmpty() || portStr.any { !it.isDigit() } || port == null || port !in 1..65535) {
                return null
            }
            authority.substring(0, colon).lowercase()
        } else {
            authority.lowercase()
        }
        if (!DOMAIN_PATTERN.matches(host)) return null
        val suffix = rest.substring(authorityEnd)
        return ParsedHttpsUrl(host = host, normalizedUrl = "https://$authority$suffix")
    }

    /** Validates and executes an HTTPS request, returning a protocol JSON envelope string. */
    suspend fun execute(
        pluginId: String,
        allowedDomains: Set<String>,
        method: String,
        url: String,
        headers: Map<String, String>,
        body: String?,
        responseToBlob: Boolean,
        fileName: String,
        blobCache: PluginBlobCache,
        transport: suspend (PluginHttpRequest) -> PluginHttpResponse,
    ): String {
        val parsed = parseHttpsUrl(url) ?: return errorJson("bad_url")
        if (!isHostAllowed(parsed.host, allowedDomains)) return errorJson("domain_not_allowed")

        val methodUpper = method.trim().uppercase()
        if (methodUpper !in ALLOWED_METHODS) return errorJson("bad_method")
        if (body != null && methodUpper in BODYLESS_METHODS) return errorJson("bad_request")

        val normalizedHeaders = validateHeaders(headers) ?: return errorJson("bad_headers")
        val limit = if (responseToBlob) MAX_BLOB_RESPONSE_BYTES else MAX_TEXT_RESPONSE_BYTES
        val request = PluginHttpRequest(
            method = methodUpper,
            url = parsed.normalizedUrl,
            headers = normalizedHeaders,
            body = body,
            maxResponseBytes = limit,
            followRedirects = false,
        )
        val response = try {
            transport(request)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            return errorJson("network_error")
        }

        if (response.status in 300..399) {
            val location = response.headers.entries
                .firstOrNull { it.key.equals("location", ignoreCase = true) }
                ?.value
                ?.trim()
            if (!location.isNullOrEmpty() && isDisallowedRedirect(location, allowedDomains)) {
                return errorJson("redirect_not_allowed")
            }
        }

        val responseHeadersJson = buildJsonObject {
            for ((k, v) in response.headers) {
                put(k, v)
            }
        }

        if (response.bodyBytes.size > limit) {
            return errorJson("response_too_large")
        }

        return if (responseToBlob) {
            val mime = response.mimeType.ifBlank {
                response.headers.entries
                    .firstOrNull { it.key.equals("content-type", ignoreCase = true) }
                    ?.value
                    ?.substringBefore(';')
                    ?.trim()
                    .orEmpty()
                    .ifBlank { "application/octet-stream" }
            }
            val stat = try {
                blobCache.put(pluginId, response.bodyBytes, mimeType = mime, name = fileName)
            } catch (_: IllegalArgumentException) {
                return errorJson("quota_exceeded")
            }
            buildJsonObject {
                put("ok", true)
                put("status", response.status)
                put("headers", responseHeadersJson)
                put("blobId", stat.blobId)
                put("size", stat.size)
                put("mimeType", stat.mimeType)
            }.toString()
        } else {
            buildJsonObject {
                put("ok", true)
                put("status", response.status)
                put("headers", responseHeadersJson)
                put("body", response.bodyBytes.decodeToString())
            }.toString()
        }
    }

    private fun validateHeaders(headers: Map<String, String>): Map<String, String>? {
        if (headers.size > MAX_HEADER_COUNT) return null
        val out = LinkedHashMap<String, String>(headers.size)
        for ((rawName, rawValue) in headers) {
            val name = rawName.trim()
            if (name.isEmpty()) return null
            if (name.any { it.isISOControl() || it.isWhitespace() || it == ':' }) return null
            if (rawValue.any { it == '\r' || it == '\n' || it == '\u0000' }) return null
            val lower = name.lowercase()
            if (lower in FORBIDDEN_HEADERS || lower.startsWith("proxy-")) return null
            if (lower == "range" && !isValidRangeHeader(rawValue.trim())) return null
            out[name] = rawValue
        }
        return out
    }

    private fun isValidRangeHeader(value: String): Boolean {
        val match = RANGE_PATTERN.matchEntire(value) ?: return false
        val startStr = match.groupValues[1]
        val endStr = match.groupValues[2]
        if (startStr.isEmpty() && endStr.isEmpty()) return false
        val start = startStr.takeIf { it.isNotEmpty() }?.toLongOrNull()
        val end = endStr.takeIf { it.isNotEmpty() }?.toLongOrNull()
        if (startStr.isNotEmpty() && start == null) return false
        if (endStr.isNotEmpty() && end == null) return false
        if (start != null && end != null && start > end) return false
        return true
    }

    private fun isDisallowedRedirect(location: String, allowedDomains: Set<String>): Boolean {
        if (location.startsWith("//")) {
            val target = parseHttpsUrl("https:$location") ?: return true
            return !isHostAllowed(target.host, allowedDomains)
        }
        if (SCHEME_PATTERN.containsMatchIn(location)) {
            val target = parseHttpsUrl(location) ?: return true
            return !isHostAllowed(target.host, allowedDomains)
        }
        return false
    }

    private fun errorJson(reason: String): String = buildJsonObject {
        put("ok", false)
        put("error", reason)
    }.toString()
}
