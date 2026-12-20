package com.xjtu.toolbox.browser

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.xjtu.toolbox.agent.ProactiveMessage
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.util.singletonState
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * 校园链接的「剪贴板识别」：和「默认打开」并列的另一条进浏览器的路。
 *
 * 默认打开靠系统把链接派给本应用；这里不依赖系统授权——盒子自己在前台看一眼剪贴板，
 * 发现整条内容就是一条校园链接，就让小岱冒个泡，点气泡直接用内置浏览器打开（external = true，带登录态）。
 *
 * 几条规矩：
 * - 开关默认关，关着时一次也不读剪贴板；
 * - 只在前台、窗口有焦点时读（Android 10+ 后台本来就读不到，也不该在后台窥探剪贴板）；
 * - 只认「整条剪贴内容就是一条校园链接」：带协议头的、省了协议的（`jwxt.xjtu.edu.cn/...`、`jwxt.xjtu.edu.cn`）
 *   都认，省协议的按 https 补全；带别的话的分享文案、没有点的主机名、普通文字都不猜；
 * - 同一条链接只冒一次：记住的是解析后的目标地址（http 升级、登录中转还原之后），
 *   点开、划掉、自动收起都算提醒过，不再为它冒泡；剪贴板换成另一条没提醒过的校园链接才重新冒泡；
 * - 剪贴板内容只在本机比对域名，不外传、不落盘。
 */
internal object ClipboardSchoolLink {
    private const val PREFS = "school_link_clipboard"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_BUBBLED = "bubbled_links"

    /** 记住最近提醒过的几条链接；超过就只留最新的一条，免得偏好文件无限长。 */
    private const val MAX_REMEMBERED = 24

    /** 小岱气泡的 id：主界面气泡靠它认「这是剪贴板提醒」。 */
    const val MESSAGE_ID = "clipboard_link"

    /**
     * 开关（默认关）。用 [singletonState] 是为了让正在前台的气泡监听立刻跟着变：
     * 打开时马上检查一次剪贴板，关掉时不再检查。
     */
    var enabled by singletonState { mutableStateOf(false) }
    private var loaded = false

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 从磁盘读一次开关状态写进 [enabled]。幂等；窗口创建时调一次，之后 Compose 里读到的就是可观察状态。 */
    fun load(context: Context) {
        enabled = prefs(context).getBoolean(KEY_ENABLED, false)
        loaded = true
    }

    /** 当前开关；还没读过盘就先读一次。Compose 里读它会跟着开关重组。 */
    fun isEnabled(context: Context): Boolean {
        if (!loaded) load(context)
        return enabled
    }

    fun setEnabled(context: Context, value: Boolean) {
        enabled = value
        loaded = true
        prefs(context).edit().putBoolean(KEY_ENABLED, value).apply()
    }

    /** 最近提醒过的链接（解析后的目标地址），按先后顺序存成一行一条。 */
    private fun recentBubbled(context: Context): List<String> =
        prefs(context).getString(KEY_BUBBLED, "").orEmpty().split('\n').filter { it.isNotEmpty() }

    /** 已经冒过泡的链接（解析后的目标地址）。 */
    fun bubbled(context: Context): Set<String> = recentBubbled(context).toSet()

    fun markBubbled(context: Context, target: String) {
        val next = (recentBubbled(context).filter { it != target } + target).takeLast(MAX_REMEMBERED)
        prefs(context).edit().putString(KEY_BUBBLED, next.joinToString("\n")).apply()
    }

    /**
     * 读一次剪贴板，返回「还没冒过泡的校园链接」；开关关着、剪贴板里不是校园链接、或同一条已经冒过，都返回 null。
     *
     * 只读不写：标记已冒泡由调用方在气泡真的挂上去时做（[markBubbled]），
     * 免得被别的气泡挡下、或小岱页不冒泡的那次也算「提醒过了」。
     * 调用方负责只在 App 处于前台、窗口有焦点时调用。
     */
    fun findNew(context: Context): String? {
        if (!isEnabled(context)) return null
        return announceableClipboardLink(readClipboardText(context), bubbled(context))
    }
}

/** 剪贴板提醒气泡 / 消息条的开头：后面跟「域名 + …」，让用户一眼看出是哪条链接（不露路径和参数）。 */
internal const val CLIPBOARD_LINK_PROMPT = "剪贴板校园链接"

/**
 * 气泡 / 消息条里显示的链接摘要：只显示域名，后面跟「…」。
 * 域名取解析后目标地址的主机（小写、去掉末尾根点）；拿不到主机时退回整条地址。
 * 例：`https://jwxt.xjtu.edu.cn/cjcx?xq=1#top` → `jwxt.xjtu.edu.cn…`
 */
internal fun clipboardLinkDisplay(target: String): String {
    val host = target.toHttpUrlOrNull()?.host?.lowercase()?.removeSuffix(".")?.takeIf { it.isNotEmpty() }
    return (host ?: target) + "…"
}

/** 气泡文案：`剪贴板校园链接：jwxt.xjtu.edu.cn…`。 */
internal fun clipboardLinkBubbleText(target: String): String = "$CLIPBOARD_LINK_PROMPT：${clipboardLinkDisplay(target)}"

/**
 * 剪贴板里发现校园链接时小岱冒的气泡：点一下直接用内置浏览器打开。
 *
 * [AppRoute.Browser.external] 为 true，打开方式与系统「默认打开」、页面粘贴入口一致：
 * 不走电子凭证平台的登录门禁，按学校域名白名单注入统一认证登录态。
 */
internal fun clipboardLinkMessage(target: String): ProactiveMessage = ProactiveMessage(
    id = ClipboardSchoolLink.MESSAGE_ID,
    text = clipboardLinkBubbleText(target),
    // 域名 + … 在窄屏上可能占两行：允许两行完整显示，不截成半截域名
    fullReveal = true,
    openRoute = AppRoute.Browser(target, external = true),
)

/**
 * 剪贴板文本 → 可以打开的校园链接；不是一条校园链接返回 null。
 *
 * 只认「整条文本就是一条校园链接」：
 * - 带协议头的：`https://…`、`http://…`（http 升级 https）；
 * - 省了协议的：`jwxt.xjtu.edu.cn`、`jwxt.xjtu.edu.cn/cjcx?xq=1`、`xjtu.edu.cn`（按 https 补全）；
 * - 带别的话的分享文案（中间有空白）、没有点的主机名、`xjtu://` / `ftp://` / `javascript:` 等非 http(s) 协议不认。
 * 与「校园链接」页输入框同一套解析：http 升级 https、登录中转页还原成原始校务地址、主机只认 xjtu.edu.cn 及子域名。
 */
internal fun clipboardSchoolLink(raw: String?): String? {
    val text = raw?.trim().orEmpty()
    if (text.isEmpty() || text.any { it.isWhitespace() }) return null
    val lower = text.lowercase()
    // 带别的协议头（xjtu://、ftp://、javascript:…）一律不认；没有协议头的才按省略了 https:// 处理
    if ("://" in text && !lower.startsWith("http://") && !lower.startsWith("https://")) return null
    return (parseSchoolLinkInput(text) as? SchoolLinkInput.Open)?.url
}

/**
 * 这次读到的剪贴板文本该不该冒泡：是校园链接，且解析后的目标地址还没提醒过。
 * 纯函数，时间与磁盘都不碰，单测直接对着它断言。
 */
internal fun announceableClipboardLink(raw: String?, alreadyBubbled: Set<String>): String? =
    clipboardSchoolLink(raw)?.takeIf { it !in alreadyBubbled }

/**
 * 读剪贴板里第一条非空文本；读不到（后台无焦点、空剪贴板、厂商限制）返回 null，绝不抛。
 * 密码管理器等标了敏感的内容（EXTRA_IS_SENSITIVE）一律不碰。
 */
internal fun readClipboardText(context: Context): String? = runCatching {
    val manager = context.applicationContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
    val clip = manager.primaryClip ?: return null
    if (clip.description?.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE, false) == true) return null
    (0 until clip.itemCount).asSequence()
        .mapNotNull { clip.getItemAt(it).text?.toString() }
        .firstOrNull { it.isNotBlank() }
}.getOrNull()
