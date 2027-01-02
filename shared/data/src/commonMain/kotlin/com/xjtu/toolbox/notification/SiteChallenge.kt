// l10n-ignore-file
package com.xjtu.toolbox.notification

import com.xjtu.toolbox.html.dom.HtmlDom
import com.xjtu.toolbox.platform.Log
import com.xjtu.toolbox.platform.synchronizedBlock
import com.xjtu.toolbox.util.booleanValue
import com.xjtu.toolbox.util.safeParseJsonObject
import com.xjtu.toolbox.util.stringValue
import io.ktor.http.Url
import kotlin.time.Clock

/*
 * 学校站群（博达 CMS）的人机验证：页面给一道算式，算出来换一个 client_id，之后按域名放行一天。
 * 求解和重试各端共用，各端只管发请求。
 */

private const val TAG = "SiteChallenge"

/** 通过验证后拿到的 client_id：域名 -> (client_id, 取得时刻)。服务端 Max-Age=86400，这里同样按 1 天过期。 */
internal object SiteClientIds {
    private const val TTL_MS = 24 * 60 * 60 * 1000L
    private val lock = Any()
    private val values = HashMap<String, Pair<String, Long>>()

    private fun now() = Clock.System.now().toEpochMilliseconds()

    operator fun get(domain: String): String? = synchronizedBlock(lock) {
        val (id, at) = values[domain] ?: return@synchronizedBlock null
        if (now() - at <= TTL_MS) id else null.also { values.remove(domain) }
    }

    fun put(domain: String, id: String) { synchronizedBlock(lock) { values[domain] = id to now() } }

    fun remove(domain: String) { synchronizedBlock(lock) { values.remove(domain) } }

    /** 请求 [domain] 时要带的 Cookie；还没过验证时为 null。 */
    fun cookie(domain: String): String? = get(domain)?.let { "client_id=$it" }
}

/**
 * 挑战页解析结果。
 * [requiresHash] 为 true 表示新版页面（给 a/b/operator，需自算 answer 并附 hash）；
 * false 表示旧版（页面直接给 answer）。
 */
private data class WebsiteChallenge(
    val challengeId: String,
    val answer: Int?,
    val requiresHash: Boolean
)

private val CHALLENGE_ID_RE = Regex("""\b(?:var|let|const)?\s*challengeId\s*=\s*['"]([^'"]+)['"]""")
private val CHALLENGE_ANSWER_RE = Regex("""\b(?:var|let|const)?\s*answer\s*=\s*(-?\d+)\b""")
private val CHALLENGE_A_RE = Regex("""\b(?:var|let|const)?\s*a\s*=\s*(-?\d+)\b""")
private val CHALLENGE_B_RE = Regex("""\b(?:var|let|const)?\s*b\s*=\s*(-?\d+)\b""")
private val CHALLENGE_OP_RE = Regex("""\b(?:var|let|const)?\s*operator\s*=\s*['"]([+\-*])['"]""")

/**
 * 复现挑战页里的 simpleHash：`hash = ((hash << 5) - hash) + charCode`，即 hash*31+c，
 * 每轮按 JS 位运算截断为 32 位有符号，最后取绝对值。
 * Kotlin 的 Int 本身就是 32 位有符号，溢出行为与 JS 的 `hash & hash` 一致，直接算即可。
 * Kotlin String 按 UTF-16 code unit 遍历，与 JS charCodeAt 语义相同。
 */
internal fun javascriptSimpleHash(value: String): Long {
    var hash = 0
    for (c in value) hash = hash * 31 + c.code
    return kotlin.math.abs(hash.toLong())
}

/** 从挑战页 HTML 中解析挑战参数；不是挑战页则返回 null。 */
private fun extractChallenge(html: String): WebsiteChallenge? {
    if (html.isEmpty()) return null
    val scripts = HtmlDom.parseWithScriptData(html).elements()
        .filter { it.tag == "script" }.mapNotNull { it.scriptData?.takeIf(String::isNotBlank) }.toList()
    for (script in scripts) {
        val id = CHALLENGE_ID_RE.find(script)?.groupValues?.get(1) ?: continue

        // 新版：页面给算式，自己算。只允许 + - * 三种，不执行站点返回的 JS。
        val a = CHALLENGE_A_RE.find(script)?.groupValues?.get(1)?.toIntOrNull()
        val b = CHALLENGE_B_RE.find(script)?.groupValues?.get(1)?.toIntOrNull()
        val op = CHALLENGE_OP_RE.find(script)?.groupValues?.get(1)
        if (a != null && b != null && op != null) {
            val answer = when (op) {
                "+" -> a + b
                "-" -> a - b
                else -> a * b
            }
            return WebsiteChallenge(id, answer, requiresHash = true)
        }

        // 旧版：answer 可能在另一个 script 标签里，所以要扫全部脚本。
        for (candidate in scripts) {
            val ans = CHALLENGE_ANSWER_RE.find(candidate)?.groupValues?.get(1)?.toIntOrNull()
            if (ans != null) return WebsiteChallenge(id, ans, requiresHash = false)
        }
        return WebsiteChallenge(id, null, requiresHash = false)
    }
    return null
}

private fun buildChallengeBody(challenge: WebsiteChallenge): String {
    val answer = challenge.answer
    return if (challenge.requiresHash) {
        val hash = javascriptSimpleHash("${challenge.challengeId}$answer${NOTICE_USER_AGENT.take(10)}")
        """{"challenge_id":"${challenge.challengeId}","answer":$answer,""" +
            """"browser_info":{"userAgent":"$NOTICE_USER_AGENT","language":"zh-CN","platform":"Win32",""" +
            """"screen":{"width":1920,"height":1080,"colorDepth":24},""" +
            """"timezoneOffset":-480,"hasTouchEvents":false},"hash":$hash}"""
    } else {
        """{"challenge_id":"${challenge.challengeId}","answer":$answer,""" +
            """"browser_info":{"cookieEnabled":true,"deviceMemory":8,"hardwareConcurrency":4,""" +
            """"language":"zh-CN","platform":"Win32","timezone":"Asia/Shanghai","userAgent":"$NOTICE_USER_AGENT"}}"""
    }
}

/** 人机验证没过。验证按域名放行，所以同一站别的页面这时也取不到。 */
internal class SiteChallengeException(message: String) : NoticeSiteBlocked(message)

internal fun isSiteChallenge(html: String) = "dynamic_challenge" in html

/**
 * 取站群里的一个页面，必要时通过站点的人机验证；过不去就抛 [SiteChallengeException]，验证页不能当成正文交出去。
 *
 * 兼容两版挑战页：旧版直接给 `answer`；新版给 `a`/`b`/`operator` 要自己算，并附 `hash`
 * 与新结构的 `browser_info`。通过后 `client_id` 存进 [SiteClientIds]，后续请求直接带上。
 *
 * [get] 取一次页面，要带上 [SiteClientIds.cookie]；[submit] 把 JSON 提交到给定地址，返回响应正文，HTTP 失败返回 null。
 * 写成内联是因为安卓、桌面是阻塞调用，iOS、鸿蒙是挂起调用。
 */
internal inline fun fetchThroughChallenge(
    url: String,
    get: () -> String,
    submit: (endpoint: String, body: String) -> String?,
): String {
    val site = Url(url)
    val domain = site.host
    var html = get()
    if (!isSiteChallenge(html)) return html

    // 缓存的 client_id 已失效（否则不会再收到挑战页），清掉避免后续复用
    SiteClientIds.remove(domain)

    // 服务端偶发 Invalid challenge，重试一轮；每轮都要重新取页面，challengeId 是一次性的
    for (attempt in 0 until 2) {
        if (attempt > 0) {
            html = get()
            if (!isSiteChallenge(html)) return html
        }
        val body = solveSiteChallenge(html) ?: throw SiteChallengeException("challenge page not recognized for $url")
        val clientId = submit("${site.protocol.name}://$domain/dynamic_challenge", body)?.let { clientIdOf(it, url) }
        if (clientId != null) {
            SiteClientIds.put(domain, clientId)
            html = get()
            if (!isSiteChallenge(html)) return html
        }
    }
    throw SiteChallengeException("challenge failed after retry for $url")
}

/** 算出挑战页要提交的内容；认不出来返回 null。 */
internal fun solveSiteChallenge(html: String): String? = extractChallenge(html)?.takeIf { it.answer != null }?.let(::buildChallengeBody)

/**
 * 提交结果里的 client_id。服务端偶发返回 `{"success":false,"message":"Invalid challenge"}`
 * （浏览器里也会遇到，刷新即可），这时返回 null，由调用方重试。
 */
internal fun clientIdOf(response: String, url: String): String? {
    val json = runCatching { response.safeParseJsonObject() }.getOrNull() ?: run {
        Log.w(TAG, "challenge response not JSON for $url")
        return null
    }
    if (json["success"]?.booleanValue != true) {
        Log.w(TAG, "challenge rejected for $url: ${json["message"]?.stringValue}")
        return null
    }
    return json["client_id"]?.stringValue?.takeIf { it.isNotBlank() }
}
