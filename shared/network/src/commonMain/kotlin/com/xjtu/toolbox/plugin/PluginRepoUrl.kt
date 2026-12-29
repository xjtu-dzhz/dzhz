package com.xjtu.toolbox.plugin

import com.xjtu.toolbox.network.l10n.NetworkStrings
import kotlinx.serialization.Serializable

@Serializable
enum class RepoForge(val displayName: String) {
    GITHUB("GitHub"),
    GITEE("Gitee"),
    GITCODE("GitCode"),
    GITLAB("GitLab"),
}

@Serializable
data class RepoSubscriptionTarget(
    val forge: RepoForge,
    val host: String,
    val projectPath: String,
    val canonicalUrl: String,
)

/** 解析并规范化 GitHub / Gitee / GitCode / GitLab 仓库主页 HTTPS 地址。 */
object PluginRepoUrlParser {
    private val HEX = "0123456789ABCDEF"
    private val SINGLE_LEVEL_STRIP_SEGMENTS = setOf("releases", "tree", "blob", "tags", "tag", "-")
    private val GITLAB_STRIP_SEGMENTS = setOf("releases", "tree", "blob", "tags")

    fun parseOrNull(raw: String): RepoSubscriptionTarget? = runCatching { parse(raw) }.getOrNull()

    fun parse(raw: String): RepoSubscriptionTarget {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            throw IllegalArgumentException(NetworkStrings.current.repoUrlEmpty)
        }
        if (trimmed.any { it <= ' ' || it == '\u007f' || it == '\\' }) {
            throw IllegalArgumentException(NetworkStrings.current.repoUrlInvalid)
        }

        val schemeSep = trimmed.indexOf("://")
        if (schemeSep <= 0) {
            throw IllegalArgumentException(NetworkStrings.current.repoUrlHttpsRequired)
        }
        val scheme = trimmed.substring(0, schemeSep).lowercase()
        if (scheme != "https") {
            throw IllegalArgumentException(NetworkStrings.current.repoUrlHttpsRequired)
        }

        val withoutScheme = trimmed.substring(schemeSep + 3)
        val withoutQueryOrFragment = withoutScheme.substringBefore('#').substringBefore('?')
        val slashIndex = withoutQueryOrFragment.indexOf('/')
        val authority = if (slashIndex >= 0) withoutQueryOrFragment.substring(0, slashIndex) else withoutQueryOrFragment
        val rawPath = if (slashIndex >= 0) withoutQueryOrFragment.substring(slashIndex + 1) else ""

        if (authority.isEmpty()) {
            throw IllegalArgumentException(NetworkStrings.current.repoUrlInvalid)
        }
        if ('@' in authority) {
            throw IllegalArgumentException(NetworkStrings.current.repoUrlUserinfoForbidden)
        }
        if ('[' in authority || ']' in authority) {
            throw IllegalArgumentException(NetworkStrings.current.repoUrlUnsupportedHost(authority))
        }

        val host = parseHost(authority)
        val forge = when (host) {
            "github.com" -> RepoForge.GITHUB
            "gitee.com" -> RepoForge.GITEE
            "gitcode.com" -> RepoForge.GITCODE
            "gitlab.com" -> RepoForge.GITLAB
            else -> throw IllegalArgumentException(NetworkStrings.current.repoUrlUnsupportedHost(host))
        }

        val projectSegments = parseProjectPath(forge, rawPath)
        val projectPath = projectSegments.joinToString("/")
        return RepoSubscriptionTarget(
            forge = forge,
            host = host,
            projectPath = projectPath,
            canonicalUrl = "https://$host/$projectPath",
        )
    }

    /** 纯 Kotlin RFC 3986 UTF-8 字节百分号编码（用于 GitLab project path）。 */
    fun percentEncodePath(path: String): String {
        val bytes = path.encodeToByteArray()
        val out = StringBuilder(bytes.size * 2)
        for (rawByte in bytes) {
            val b = rawByte.toInt() and 0xFF
            val isUnreserved = b in 'A'.code..'Z'.code ||
                b in 'a'.code..'z'.code ||
                b in '0'.code..'9'.code ||
                b == '-'.code || b == '.'.code || b == '_'.code || b == '~'.code
            if (isUnreserved) {
                out.append(b.toChar())
            } else {
                out.append('%')
                out.append(HEX[b ushr 4])
                out.append(HEX[b and 0x0F])
            }
        }
        return out.toString()
    }

    private fun parseHost(authority: String): String {
        val colon = authority.indexOf(':')
        if (colon < 0) return authority.lowercase()
        val hostPart = authority.substring(0, colon).lowercase()
        val portPart = authority.substring(colon + 1)
        if (hostPart.isEmpty() || portPart.isEmpty() || !portPart.all { it in '0'..'9' }) {
            throw IllegalArgumentException(NetworkStrings.current.repoUrlInvalid)
        }
        val port = portPart.toIntOrNull()
            ?: throw IllegalArgumentException(NetworkStrings.current.repoUrlInvalid)
        if (port != 443) {
            throw IllegalArgumentException(NetworkStrings.current.repoUrlUnsupportedHost(authority))
        }
        return hostPart
    }

    private fun parseProjectPath(forge: RepoForge, rawPath: String): List<String> {
        val trimmedPath = rawPath.trim('/')
        if (trimmedPath.isEmpty()) {
            throw IllegalArgumentException(NetworkStrings.current.repoUrlInvalidPath)
        }
        val rawSegments = trimmedPath.split('/')
        validateRawPathSegments(rawSegments)

        val sliced = sliceProjectSegments(forge, rawSegments)
        if (sliced.size < 2) {
            throw IllegalArgumentException(NetworkStrings.current.repoUrlInvalidPath)
        }
        return normalizeProjectSegments(sliced)
    }

    private fun validateRawPathSegments(rawSegments: List<String>) {
        for (segment in rawSegments) {
            if (segment.isEmpty() || segment == "." || segment == "..") {
                throw IllegalArgumentException(NetworkStrings.current.repoUrlInvalidPath)
            }
            val lower = segment.lowercase()
            if (lower.contains("%2e") || lower.contains("%2f") || lower.contains("%5c")) {
                throw IllegalArgumentException(NetworkStrings.current.repoUrlInvalidPath)
            }
        }
    }

    private fun sliceProjectSegments(forge: RepoForge, rawSegments: List<String>): List<String> {
        if (forge == RepoForge.GITLAB) {
            return sliceGitLabSegments(rawSegments)
        }
        if (rawSegments.size < 2) {
            throw IllegalArgumentException(NetworkStrings.current.repoUrlInvalidPath)
        }
        if (rawSegments.size > 2 && rawSegments[2].lowercase() !in SINGLE_LEVEL_STRIP_SEGMENTS) {
            throw IllegalArgumentException(NetworkStrings.current.repoUrlInvalidPath)
        }
        return rawSegments.subList(0, 2)
    }

    private fun sliceGitLabSegments(rawSegments: List<String>): List<String> {
        val dashIndex = rawSegments.indexOf("-")
        if (dashIndex in 0..1) {
            throw IllegalArgumentException(NetworkStrings.current.repoUrlInvalidPath)
        }
        if (dashIndex >= 2) {
            return rawSegments.subList(0, dashIndex)
        }
        val suffixIndex = rawSegments.indexOfFirst { it.lowercase() in GITLAB_STRIP_SEGMENTS }
        return if (suffixIndex >= 2) rawSegments.subList(0, suffixIndex) else rawSegments
    }

    private fun normalizeProjectSegments(sliced: List<String>): List<String> {
        val normalized = sliced.toMutableList()
        val last = normalized.last()
        if (last.endsWith(".git", ignoreCase = true)) {
            val stripped = last.dropLast(4)
            if (stripped.isEmpty() || stripped == "." || stripped == "..") {
                throw IllegalArgumentException(NetworkStrings.current.repoUrlInvalidPath)
            }
            normalized[normalized.lastIndex] = stripped
        }
        for (segment in normalized) {
            if (!isSafeSegment(segment)) {
                throw IllegalArgumentException(NetworkStrings.current.repoUrlInvalidPath)
            }
        }
        return normalized
    }

    private fun isSafeSegment(segment: String): Boolean {
        if (segment.isEmpty() || segment == "." || segment == "..") return false
        return segment.all {
            it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == '.' || it == '_' || it == '-'
        }
    }
}
