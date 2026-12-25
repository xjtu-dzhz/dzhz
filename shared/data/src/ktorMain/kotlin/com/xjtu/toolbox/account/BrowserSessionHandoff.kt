package com.xjtu.toolbox.account

import com.xjtu.toolbox.auth.schoolBrowserCookies
import com.xjtu.toolbox.auth.venueBrowserCookies

import com.xjtu.toolbox.auth.CampusSession
import com.xjtu.toolbox.auth.XJTULogin
import com.xjtu.toolbox.auth.casUrlOrNull
import com.xjtu.toolbox.auth.isCasOrigin
import com.xjtu.toolbox.auth.isSchoolCookieHost
import com.xjtu.toolbox.auth.officialLoginCookie
import com.xjtu.toolbox.browser.keepOutOfWebView
import com.xjtu.toolbox.plugin.DOMAIN_PATTERN
import com.xjtu.toolbox.webvpn.WebVpnUrl
import io.ktor.http.Url
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow

/** 单次导航对应唯一精确目标地址；Cookie 选择与账号核对由数据源自身负责。 */
internal class BrowserSessionHandoff(
    private val destination: String,
    private val current: () -> Boolean,
    private val read: suspend () -> List<BrowserCookieInstall>,
) {
    private val consumed = MutableStateFlow(false)

    fun validFor(url: String) = url == destination && current()

    suspend fun consume(url: String): List<BrowserCookieInstall> {
        if (!consumed.compareAndSet(false, true) || !validFor(url)) return emptyList()
        return try {
            read().takeIf { validFor(url) }.orEmpty()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            emptyList()
        }
    }
}

// 不生成 toString：目标地址与 Cookie 值均可能包含会话凭据。
internal class BrowserCookieInstall private constructor(val url: String, val line: String) {
    companion object {
        fun forIssuer(url: String, line: String): BrowserCookieInstall? {
            val issuer = casUrlOrNull(url)?.takeIf { it.isCasOrigin() } ?: return null
            if (officialLoginCookie(issuer.host.lowercase()) != line.substringBefore('=')) return null
            return BrowserCookieInstall(url, line)
        }

        /**
         * 校验插件直连站点的序列化 Cookie：
         * 仅允许匹配 [allowedHosts]（含可选子域）的 HTTPS `*.xjtu.edu.cn:443` 目标，
         * 禁止导出 `login.xjtu.edu.cn` / `cas.xjtu.edu.cn` 与 `TGC`，并校验 Cookie 属性安全性。
         */
        fun forPluginSite(
            url: String,
            line: String,
            allowedHosts: Set<String>,
            allowSubdomains: Boolean = true,
        ): BrowserCookieInstall? {
            val target = validatedBrowserTarget(url) ?: return null
            val host = target.host.lowercase()
            if (host == "login.xjtu.edu.cn" || host == "cas.xjtu.edu.cn") return null
            val allowed = allowedHosts
                .map { it.trim().lowercase().removePrefix(".").removeSuffix(".") }
                .filter { it.isNotEmpty() }
                .toSet()
            if (!hostMatches(host, allowed, allowSubdomains)) return null
            return validatedCookieInstall(
                url = url,
                line = line,
                host = host,
                isAllowedDomain = { cleaned ->
                    cleaned.length <= 253 &&
                        DOMAIN_PATTERN.matches(cleaned) &&
                        isSchoolCookieHost(cleaned) &&
                        cleaned != "login.xjtu.edu.cn" &&
                        cleaned != "cas.xjtu.edu.cn" &&
                        hostMatches(cleaned, allowed, allowSubdomains)
                },
                validateHostAndCookie = { name, domainAttr, _ ->
                    name != "TGC" && !keepOutOfWebView(name, domainAttr, host)
                },
            )
        }

        private fun hostMatches(host: String, allowed: Set<String>, allowSubdomains: Boolean): Boolean =
            host in allowed || (allowSubdomains && allowed.any { host.endsWith(".$it") })

        private fun validatedCookieInstall(
            url: String,
            line: String,
            host: String,
            isAllowedDomain: (String) -> Boolean,
            validateHostAndCookie: (name: String, domainAttr: String?, secure: Boolean) -> Boolean,
        ): BrowserCookieInstall? {
            if (line.isEmpty() || line.any { it == '\r' || it == '\n' || it.isISOControl() }) return null

            val parts = line.split(';')
            val nameValue = parts.first().trim()
            val eq = nameValue.indexOf('=')
            if (eq <= 0) return null
            val name = nameValue.substring(0, eq)
            val value = nameValue.substring(eq + 1)
            if (name.length !in 1..256 || !name.all { it in '!'..'~' && it !in "()<>@,;:\\\"/[]?={}" }) return null
            if (value.length !in 1..4096 || !value.all { it in '!'..'~' && it !in ";,\\\"" }) return null

            var hasDomain = false
            var domainAttr: String? = null
            var hasPath = false
            var secure = false
            var sameSiteNone = false
            for (rawPart in parts.drop(1)) {
                val part = rawPart.trim()
                if (part.isEmpty()) continue
                val attrEq = part.indexOf('=')
                val attrName = (if (attrEq >= 0) part.substring(0, attrEq) else part).trim().lowercase()
                val attrVal = if (attrEq >= 0) part.substring(attrEq + 1).trim() else ""
                when (attrName) {
                    "domain" -> {
                        if (hasDomain) return null
                        hasDomain = true
                        val cleaned = attrVal.removePrefix(".").lowercase()
                        if (!isAllowedDomain(cleaned) || (host != cleaned && !host.endsWith(".$cleaned"))) {
                            return null
                        }
                        domainAttr = cleaned
                    }
                    "path" -> {
                        if (hasPath) return null
                        hasPath = true
                        if (!attrVal.startsWith('/') || attrVal.length > 1024 ||
                            !attrVal.all { it in '!'..'~' && it !in ";,\\\"" }
                        ) return null
                    }
                    "secure" -> {
                        if (attrEq >= 0) return null
                        secure = true
                    }
                    "httponly" -> {
                        if (attrEq >= 0) return null
                    }
                    "samesite" -> {
                        when (attrVal.lowercase()) {
                            "strict", "lax" -> Unit
                            "none" -> sameSiteNone = true
                            else -> return null
                        }
                    }
                    "max-age" -> {
                        val age = attrVal.toLongOrNull() ?: return null
                        if (age <= 0) return null
                    }
                    "expires" -> {
                        if (attrVal.isEmpty()) return null
                    }
                    "partitioned" -> return null
                    else -> return null
                }
            }
            if (sameSiteNone && !secure) return null
            if (!validateHostAndCookie(name, domainAttr, secure)) return null
            return BrowserCookieInstall(url, line)
        }
    }
}

internal enum class BrowserLoginScope(val forceGateway: Boolean = false) {
    TARGET_ONLY, SCHOOL_LINK, DIRECTORY_TAP, VENUE_ORDER(forceGateway = true)
}

internal suspend fun CampusSession.browserCookieInstalls(
    destination: String,
    scope: BrowserLoginScope,
): List<BrowserCookieInstall> {
    val target = validatedBrowserTarget(destination) ?: return emptyList()
    return when {
        scope == BrowserLoginScope.SCHOOL_LINK && target.host == WebVpnUrl.INSTITUTION ->
            schoolCookieInstalls(destination)
        scope == BrowserLoginScope.VENUE_ORDER ->
            venueBrowserCookies(destination).mapNotNull { BrowserCookieInstall.forIssuer(destination, it) }
        scope == BrowserLoginScope.DIRECTORY_TAP ->
            directoryCookieInstalls(destination, target)
        else ->
            standardCookieInstalls(destination, target, scope)
    }
}

private fun validatedBrowserTarget(destination: String): Url? {
    if (!destination.startsWith("https://")) return null
    if (destination.any { it.isWhitespace() || it.isISOControl() || it == '\\' }) return null
    val target = casUrlOrNull(destination)?.takeIf { it.isCasOrigin() } ?: return null
    val authority = destination.drop(8).takeWhile { it !in "/?#" }.lowercase()
    return target.takeIf { authority == it.host || authority == "${it.host}:443" }
}

private suspend fun CampusSession.schoolCookieInstalls(destination: String): List<BrowserCookieInstall> {
    val issuer = destination.substringBefore('#')
    return schoolBrowserCookies(destination).mapNotNull { BrowserCookieInstall.forIssuer(issuer, it) }
}

private suspend fun CampusSession.directoryCookieInstalls(
    destination: String,
    target: Url,
): List<BrowserCookieInstall> {
    try {
        prepareBrowserSso()
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        // 统一认证刷新失败不会使独立的网关登录态失效。
        return officialBrowserCookies(destination).mapNotNull { BrowserCookieInstall.forIssuer(destination, it) }
    }
    return standardCookieInstalls(destination, target, BrowserLoginScope.DIRECTORY_TAP)
}

private suspend fun CampusSession.standardCookieInstalls(
    destination: String,
    target: Url,
    scope: BrowserLoginScope,
): List<BrowserCookieInstall> {
    val pages = mutableListOf(destination)
    if (scope != BrowserLoginScope.TARGET_ONLY) {
        // 认证服务只接收其自身域名的票据，绝不把票据附着到业务页面地址。
        for (host in listOf(XJTULogin.CAS_HOST, "cas.xjtu.edu.cn")) {
            if (host != target.host) pages += "https://$host/cas/login"
        }
    }
    return pages.flatMap { page ->
        officialBrowserCookies(page).mapNotNull { line -> BrowserCookieInstall.forIssuer(page, line) }
    }
}
