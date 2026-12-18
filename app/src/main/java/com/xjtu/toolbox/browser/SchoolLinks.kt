package com.xjtu.toolbox.browser

import android.content.Context
import android.content.Intent
import android.content.pm.verify.domain.DomainVerificationManager
import android.net.Uri
import android.provider.Settings
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.platform.showBriefMessage
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * 学校链接接管（#1056）的判定与系统交互，全部收在这一个文件里，纯逻辑部分可直接单测。
 *
 * 背景：Android 12 起应用可以在清单里声明要接管的 https 域名，由用户在系统「打开支持的链接」里批准；
 * 学校网站不放 `assetlinks.json`，所以清单刻意不写 `autoVerify`，只能手动批准。这里负责：
 * 1. 学校域名白名单（自动登录、cookie 注入、链接入口都只认它）；
 * 2. 读系统给本应用的域名授权状态（`DomainVerificationManager`）；
 * 3. 跳系统设置的 Intent 链（三星 One UI 的已知崩溃绕行）；
 * 4. 内置浏览器加载失败时的错误文案。
 */

/** 学校根域名。子域（jwxt、ywtb、library……）都挂在它下面。 */
internal const val SCHOOL_ROOT = "xjtu.edu.cn"

/**
 * 体育场馆系统部署在独立 IP 上，不在 `xjtu.edu.cn` 下（见 VenueLogin.BASE_URL）。
 * 场馆预订页自己发起的「先过统一认证、再落到支付页」是应用内受控流程，白名单单独放行这一台主机。
 */
internal const val VENUE_BROWSER_HOST = "202.117.17.144"

/** 系统「按域名管理链接」的设置页。没有公开常量，只能写字面量（Android 12+ 可用）。 */
internal const val ACTION_MANAGE_DOMAIN_URLS = "android.settings.MANAGE_DOMAIN_URLS"

/**
 * [host] 是否在学校域名白名单里：`xjtu.edu.cn` 本身或它的任意子域（大小写不敏感，容忍末尾的根点）。
 * 只做字符串后缀判定，`xjtu.edu.cn.evil.com`、`notxjtu.edu.cn`、`evilxjtu.edu.cn` 一概不认。
 */
internal fun isSchoolHost(host: String?): Boolean {
    val h = host?.trim()?.lowercase()?.removeSuffix(".") ?: return false
    if (h.isEmpty()) return false
    return h == SCHOOL_ROOT || h.endsWith(".$SCHOOL_ROOT")
}

/**
 * 系统交进来的 https 学校链接 → 内置浏览器路由；不是学校链接返回 null。
 *
 * 只认 `https`、不带用户信息、主机在学校白名单里。**不解析路径**：路径、查询串、锚点整条原样交给 WebView，
 * 学校系统自己认不认得由它的页面决定，App 不做「无法识别路径」的兜底 UI。
 */
internal fun schoolLinkTarget(raw: String?): AppRoute.Browser? {
    val text = raw?.trim().orEmpty()
    if (text.isEmpty()) return null
    val url = text.toHttpUrlOrNull() ?: return null
    if (url.scheme != "https") return null
    if (url.username.isNotEmpty() || url.password.isNotEmpty()) return null
    if (!isSchoolHost(url.host)) return null
    // external：这是从系统 / 粘贴进来的外部入口，不走 dzpz 的登录门禁，直接 WebView.loadUrl
    return AppRoute.Browser(text, external = true)
}

/**
 * 场馆预订的内置浏览器流程：统一认证入口（学校域名）→ 场馆 IP 上的支付页；
 * 或者直接落在场馆 IP 上的页面。只有这两种才把场馆会话的 cookie 注入 WebView。
 */
internal fun isVenueBrowserFlow(host: String?, destinationHost: String?): Boolean =
    host == VENUE_BROWSER_HOST || (destinationHost == VENUE_BROWSER_HOST && isSchoolHost(host))

/**
 * 内置浏览器把 App 的 cookie 注入 WebView 时允许使用的主机名列表。
 *
 * [restrictToSchool] 为 true 时（普通内置浏览器、学校链接入口）只放行学校域名白名单与场馆 IP：
 * 自动登录（TGC 等 cookie 注入）绝不能被任意网址触发。插件页声明的关联站点、体育乐跑等受控页
 * 有自己的白名单与会话流程，传 false 保持原样。
 */
internal fun browserCookieDomains(domains: List<String>, restrictToSchool: Boolean): List<String> {
    val normalized = domains.map { it.trim().lowercase().removeSuffix(".") }.filter { it.isNotEmpty() }
    val allowed = if (restrictToSchool) normalized.filter { isSchoolHost(it) || it == VENUE_BROWSER_HOST } else normalized
    return allowed.distinct()
}

/** 「学校链接」页输入框的解析结果。 */
sealed interface SchoolLinkInput {
    /** 可以交给内置浏览器打开的完整地址。 */
    data class Open(val url: String) : SchoolLinkInput

    /** 不能打开：给用户看的原因。 */
    data class Invalid(val message: String) : SchoolLinkInput
}

private const val INVALID_URL_MESSAGE = "这不是一个有效的网址，请检查后重试"
private const val NOT_SCHOOL_MESSAGE = "只支持 xjtu.edu.cn 的学校链接（含子域名）"
private const val NOT_HTTPS_MESSAGE = "只支持 https 开头的学校链接"

/**
 * 解析「学校链接」页输入框里的内容：粘贴的完整网址，或省了 `https://` 的主机名（如 `jwxt.xjtu.edu.cn/`）。
 * 只放行 https、主机在学校白名单里、不带用户信息的地址（与清单接管的口径一致）；其他一律说明原因，不替用户去搜网页。
 */
internal fun parseSchoolLinkInput(raw: String): SchoolLinkInput {
    val text = raw.trim()
    if (text.isEmpty()) return SchoolLinkInput.Invalid("请先粘贴或输入学校链接")
    // 中间带空白说明不是一条链接（粘贴了带标题的分享文本也算），不猜
    if (text.any { it.isWhitespace() }) return SchoolLinkInput.Invalid(INVALID_URL_MESSAGE)
    val candidate = if (text.contains("://")) text else "https://$text"
    val url = candidate.toHttpUrlOrNull() ?: return SchoolLinkInput.Invalid(INVALID_URL_MESSAGE)
    if (url.scheme != "https") return SchoolLinkInput.Invalid(NOT_HTTPS_MESSAGE)
    if (url.username.isNotEmpty() || url.password.isNotEmpty()) return SchoolLinkInput.Invalid(INVALID_URL_MESSAGE)
    if (!isSchoolHost(url.host)) return SchoolLinkInput.Invalid(NOT_SCHOOL_MESSAGE)
    return SchoolLinkInput.Open(candidate)
}

/** `DomainVerificationUserState` 里单个域名的状态值（与系统常量一致，写成字面量便于纯 JVM 单测）。 */
internal object SchoolDomainState {
    const val NONE = 0
    const val SELECTED = 1
    const val VERIFIED = 2
}

/** 本应用对学校域名的接管状态。 */
enum class SchoolLinksStatus {
    /** 已生效：系统会把学校链接交给本应用。 */
    ACTIVE,

    /** 部分生效：声明的主机里只有一部分获准。 */
    PARTIAL,

    /** 没生效：系统没允许，或链接被别的应用接管。 */
    INACTIVE,

    /** 读不到系统状态（系统实现差异 / 单元测试环境）。 */
    UNKNOWN,
}

/**
 * 状态卡用的摘要。[approvedHosts] / [totalHosts] 只统计学校域名那几条声明。
 */
data class SchoolLinksSummary(
    val status: SchoolLinksStatus,
    val approvedHosts: Int = 0,
    val totalHosts: Int = 0,
) {
    /** 没生效或部分生效时，要明确提示「可能被其他应用占用」，不能只摆一个灰掉的开关。 */
    val showOccupiedHint: Boolean
        get() = status == SchoolLinksStatus.INACTIVE || status == SchoolLinksStatus.PARTIAL
}

/** 清单里声明的学校主机条数：根域 `xjtu.edu.cn` + 通配 `*.xjtu.edu.cn`。 */
internal const val SCHOOL_LINK_HOST_COUNT = 2

/** 系统返回的 host 键是否是本应用声明的学校主机（通配键 `*.xjtu.edu.cn` 也认）。 */
internal fun isSchoolLinkHostKey(key: String): Boolean = isSchoolHost(key.removePrefix("*."))

/**
 * 把系统的 `isLinkHandlingAllowed` 与 `hostToStateMap` 归纳成页面状态。
 *
 * 口径：只有 `SELECTED`（用户手动选的本应用）或 `VERIFIED`（自动验证通过）算获准；`NONE` 不算。
 * `isLinkHandlingAllowed == false`（应用级总开关关了）时即使某个域名记着选中也不算生效。
 * 只统计学校主机；map 为空但总开关开着 = 还没启用（或读不到逐域状态），按未生效提示。
 */
internal fun summarizeSchoolLinks(
    linkHandlingAllowed: Boolean?,
    hostStates: Map<String, Int>?,
): SchoolLinksSummary {
    if (linkHandlingAllowed == null || hostStates == null) return SchoolLinksSummary(SchoolLinksStatus.UNKNOWN)
    val school = hostStates.filterKeys(::isSchoolLinkHostKey)
    val total = school.size.takeIf { it > 0 } ?: SCHOOL_LINK_HOST_COUNT
    val approved = school.values.count { it == SchoolDomainState.SELECTED || it == SchoolDomainState.VERIFIED }
    val status = when {
        !linkHandlingAllowed || approved == 0 -> SchoolLinksStatus.INACTIVE
        approved >= total -> SchoolLinksStatus.ACTIVE
        else -> SchoolLinksStatus.PARTIAL
    }
    return SchoolLinksSummary(status, approved, total)
}

/** 页面状态卡用的文案。 */
data class SchoolLinksCopy(
    val title: String,
    val detail: String,
    val actionLabel: String,
)

/** 学校域名被别的应用占用（或开关打不开、列表里找不到本应用）时的明确指引（#1056 要求原样出现）。 */
internal const val SCHOOL_LINKS_OCCUPIED_HINT = "需先在系统设置中关闭其他应用的『打开支持的链接』，再回来启用本应用"
internal const val SCHOOL_LINKS_OCCUPIED_TITLE = "开关打不开，或列表里没有岱宗盒子？"
internal const val SCHOOL_LINKS_OCCUPIED_BODY =
    "学校域名可能被其他应用占用了（比如系统浏览器，或另一个也声明接管链接的浏览器）。$SCHOOL_LINKS_OCCUPIED_HINT。"

internal fun schoolLinksCopy(summary: SchoolLinksSummary): SchoolLinksCopy = when (summary.status) {
    SchoolLinksStatus.ACTIVE -> SchoolLinksCopy(
        title = "已设为默认打开方式",
        detail = "现在点 xjtu.edu.cn 的学校链接，系统会直接交给岱宗盒子的内置浏览器打开。",
        actionLabel = "查看系统设置",
    )
    SchoolLinksStatus.PARTIAL -> SchoolLinksCopy(
        title = "已部分开启（${summary.approvedHosts}/${summary.totalHosts}）",
        detail = "部分学校链接已经交给岱宗盒子，还有一部分没有生效。如果个别链接仍跳到别的应用，$SCHOOL_LINKS_OCCUPIED_HINT。",
        actionLabel = "去系统设置开启全部",
    )
    SchoolLinksStatus.INACTIVE -> SchoolLinksCopy(
        title = "还没设为默认打开",
        detail = "系统目前没把学校链接交给岱宗盒子，或者本应用的「打开支持的链接」是关闭的。" +
            "如果开关打不开，或列表里找不到本应用，学校域名可能被其他应用占用了：$SCHOOL_LINKS_OCCUPIED_HINT。",
        actionLabel = "去系统设置开启",
    )
    SchoolLinksStatus.UNKNOWN -> SchoolLinksCopy(
        title = "读不到系统授权状态",
        detail = "这台手机暂时读不到域名授权情况。可以到系统设置的「打开支持的链接」里查看，或者直接在下面粘贴学校链接打开。",
        actionLabel = "去系统设置查看",
    )
}

/**
 * 读系统此刻给本应用的域名授权状态（Android 12+ `DomainVerificationManager`）。
 * 任何异常（厂商没实现、权限限制）都当作「读不到」，不崩、不瞎猜。
 */
internal fun readSchoolLinksSummary(context: Context): SchoolLinksSummary {
    val state = runCatching {
        val manager = context.getSystemService(DomainVerificationManager::class.java) ?: return@runCatching null
        manager.getDomainVerificationUserState(context.packageName)
    }.getOrNull() ?: return summarizeSchoolLinks(null, null)
    return summarizeSchoolLinks(state.isLinkHandlingAllowed, state.hostToStateMap)
}

internal fun isSamsungManufacturer(manufacturer: String?): Boolean =
    manufacturer?.trim().equals("samsung", ignoreCase = true)

/**
 * 进系统设置的候选 Intent 链，按顺序尝试，第一个能拉起的就用。
 *
 * - 非三星：`ACTION_APP_OPEN_BY_DEFAULT_SETTINGS` 带 `package:`，直达本应用的「打开支持的链接」；
 * - 三星（One UI 4 / Android 12 起已知问题）：那个 Action 会直接把设置弄崩，**根本不尝试**，改走
 *   `MANAGE_DOMAIN_URLS`（按域名管理链接）；
 * - 再不行退回应用详情页，至少让用户能自己找到入口。
 *
 * 全部带 `FLAG_ACTIVITY_NEW_TASK`：调用方可能是非 Activity 的 Context。
 */
internal fun appLinksSettingsIntents(packageName: String, manufacturer: String?): List<Intent> {
    val byDefault = Intent(Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS, Uri.parse("package:$packageName"))
    val domainUrls = Intent(ACTION_MANAGE_DOMAIN_URLS)
    val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
    val chain = if (isSamsungManufacturer(manufacturer)) listOf(domainUrls, details) else listOf(byDefault, domainUrls, details)
    return chain.map { it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
}

/** 打开系统设置；整条链都拉不起来时给一句明确的去处。 */
internal fun openAppLinksSettings(
    context: Context,
    manufacturer: String? = android.os.Build.MANUFACTURER,
): Boolean {
    for (intent in appLinksSettingsIntents(context.packageName, manufacturer)) {
        if (runCatching { context.startActivity(intent) }.isSuccess) return true
    }
    showBriefMessage("无法打开系统设置，请到系统设置 → 应用 → 岱宗盒子 → 打开支持的链接里手动开启")
    return false
}

/**
 * 内置浏览器主框架加载失败时的错误页文案；null = 不当作错误。
 *
 * 子框架（iframe、统计脚本）失败不影响整页，不弹错误页。`onReceivedError(WebResourceRequest, WebResourceError)`
 * 给的 `errorCode` 是 Chromium 的 net error（见 WebResourceError.getErrorCode 的说明）：`ERR_ABORTED = -3`
 * 是页面自己 stopLoading 或被新跳转顶掉，属于正常过程。只对 net error 里有明确含义、不会和
 * WebViewClient 旧常量（-1…-16）撞车的码给具体原因，其余统一一句「网页打不开，请检查网络后重试」。
 */
internal fun browserLoadErrorMessage(isMainFrame: Boolean, errorCode: Int): String? {
    if (!isMainFrame) return null
    return when (errorCode) {
        -3 -> null // net::ERR_ABORTED：被新导航顶掉或主动停止
        -7, -118 -> "网页打不开：连接超时，请检查网络后重试。"
        -107 -> "网页打不开：安全连接（HTTPS）失败。"
        -20 -> "网页打不开：已被系统或管理员拦截。"
        -100, -101, -102, -103, -104 -> "网页打不开：连不上服务器，请检查网络后重试。"
        -105 -> "网页打不开：找不到服务器，请检查网址或网络连接后重试。"
        -106 -> "网页打不开：网络已断开，请检查网络连接后重试。"
        -109 -> "网页打不开：无法访问该地址，请检查网络后重试。"
        in -299..-200 -> "网页打不开：网站的安全证书有问题，暂时无法安全连接。"
        -301, -302 -> "网页打不开：不支持或无效的链接。"
        -310 -> "网页打不开：页面重定向次数过多。"
        else -> "网页打不开，请检查网络后重试。"
    }
}
