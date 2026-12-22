package com.xjtu.toolbox.browser

import android.content.ClipData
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
 * 发现整条内容就是一条校园链接，就让小岱冒个泡（不在主界面、或主界面有半屏抽屉盖着时底部弹消息条），
 * 点它直接用内置浏览器打开（external = true，带登录态）。
 *
 * 通过系统「默认打开」进入盒子时（剪贴板里往往就是刚点的那条链接）这一趟不冒提醒：
 * [suppressNextAlert] 由启动入口把刚打开的地址传进来，监听器只把剪贴板里**与它相同的那条**记为已提醒，
 * 剪贴板里是别的链接时照常提醒，免得被一次无关的启动吞掉。
 *
 * 几条规矩：
 * - 开关默认关，关着时一次也不读剪贴板；
 * - 只在前台、窗口有焦点时读（Android 10+ 后台本来就读不到，也不该在后台窥探剪贴板）；
 * - 只认「整条剪贴内容就是一条校园链接」：带协议头的、省了协议的（`jwxt.xjtu.edu.cn/...`、`jwxt.xjtu.edu.cn`）
 *   都认，省协议的按 https 补全；带别的话的分享文案、没有点的主机名、普通文字都不猜；
 * - **同一次复制只提醒一次**：记住的是「解析后的目标地址（http 升级、登录中转还原之后）+ 这次复制的时间戳」。
 *   点开、划掉、自动收起、来回切前后台都算这一次已经提醒过，不再为它弹；
 *   用户**重新复制一次**（哪怕还是同一条链接，剪贴板时间戳变了）才会再提醒。
 *   以前按「提醒过的链接永久拉黑」记的，重新复制同一条永远不会再弹，看起来就像功能坏了——所以改成按次记；
 * - 剪贴板内容只在本机比对域名，不外传；落盘的只有「提醒过的目标地址 + 时间戳」，关掉开关即清掉，
 *   该偏好文件也不参与 Android 备份与换机迁移（见 `res/xml/data_extraction_rules.xml`）。
 */
internal object ClipboardSchoolLink {
    private const val PREFS = "school_link_clipboard"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_LAST_TARGET = "last_alerted_target"
    private const val KEY_LAST_STAMP = "last_alerted_stamp"

    /** 旧版本把「提醒过的链接」永久记下来的键；升级后清掉，免得旧记录继续压着新提醒。 */
    private const val LEGACY_KEY_BUBBLED = "bubbled_links"

    /** 小岱气泡的 id：主界面气泡靠它认「这是剪贴板提醒」。 */
    const val MESSAGE_ID = "clipboard_link"

    /**
     * 开关（默认关）。用 [singletonState] 是为了让正在前台的气泡监听立刻跟着变：
     * 打开时马上检查一次剪贴板，关掉时不再检查。
     */
    var enabled by singletonState { mutableStateOf(false) }

    /** 开关是否已从磁盘读出来（[load] 跑过）。监听器靠它分清「还没读完」和「开关关着」。 */
    var loaded by singletonState { mutableStateOf(false) }
        private set

    /**
     * 通过系统「默认打开」交给盒子的那条链接（规范化后的目标地址）；null = 没有抑制。
     *
     * 只压住「剪贴板里正是刚打开的这一条」：它本来就是要打开的，不必再冒提醒，直接记为已提醒；
     * 剪贴板里若是另一条链接，不吞掉它（否则用户再也收不到那一条的提醒）。
     * 由 [com.xjtu.toolbox.main.ClipboardLinkWatcher] 消费后清掉（一次默认打开只压住这一趟）。
     */
    var suppressedTarget by singletonState { mutableStateOf<String?>(null) }
        private set

    /** 这一趟是不是系统「默认打开」进来的（有抑制目标待处理）。 */
    val suppressed: Boolean get() = suppressedTarget != null

    /**
     * 开关状态与「上次提醒」落盘的互斥锁：关掉识别要清掉盘上的目标，而监听器可能正在别的线程（IO）里写它。
     * 两边在同一把锁里做「检查开关 + 改盘」，关掉之后迟到的写入不会再把它写回来（审核 #1131）。
     */
    private val lock = Any()

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 从磁盘读一次开关状态写进 [enabled]。幂等；窗口创建时调一次，之后 Compose 里读到的就是可观察状态。 */
    fun load(context: Context) {
        val p = prefs(context)
        synchronized(lock) {
            enabled = p.getBoolean(KEY_ENABLED, false)
            // 旧版本的永久黑名单：只清一次，清完旧的同一条链接也能重新提醒
            if (p.contains(LEGACY_KEY_BUBBLED)) p.edit().remove(LEGACY_KEY_BUBBLED).apply()
            loaded = true
        }
    }

    /** 当前开关；还没读过盘就先读一次。Compose 里读它会跟着开关重组。 */
    fun isEnabled(context: Context): Boolean {
        if (!loaded) load(context)
        return enabled
    }

    fun setEnabled(context: Context, value: Boolean) {
        synchronized(lock) {
            enabled = value
            loaded = true
            val editor = prefs(context).edit().putBoolean(KEY_ENABLED, value)
            // 关掉识别就把「上一次提醒过的目标」一并清掉：它可能带着路径 / 参数，用户关了就不该继续留在盘上
            if (!value) editor.remove(KEY_LAST_TARGET).remove(KEY_LAST_STAMP)
            editor.apply()
        }
    }

    /**
     * 系统「默认打开」把 [target] 交给盒子：这一趟不提醒剪贴板里与它相同的那条（记为已提醒）。
     * 传原始 URL 或规范化后的地址都行，这里按剪贴板识别同一套规则归一化（http 升级、登录中转还原）。
     */
    fun suppressNextAlert(target: String) {
        val normalized = clipboardSchoolLink(target) ?: target.trim().takeIf { it.isNotEmpty() }
        suppressedTarget = normalized?.let(::clipboardTargetKey)
    }

    /** 这一趟默认打开的抑制已经处理完，恢复正常检查。 */
    internal fun clearSuppressed() {
        suppressedTarget = null
    }

    /**
     * 剪贴板里这条（解析后的目标）是不是就是这次「默认打开」刚打开的那条。
     * 两边都按 [clipboardTargetKey] 归一化成「同一条链接」再比：协议统一 https、主机名小写（HTTP 启动路由里的
     * 主机是小写的，剪贴板里可能是 `JWXT.XJTU.EDU.CN`），路径与查询参数原样保留、不同路径不算同一条。
     */
    internal fun isSuppressedTarget(target: String): Boolean {
        val want = suppressedTarget ?: return false
        // 传进来的应已是解析后的目标（剪贴板识别 / 路由解析的结果）；再宽容一下原始写法（省协议、http、大写主机）
        val normalized = clipboardSchoolLink(target) ?: target
        return clipboardTargetKey(normalized) == want
    }

    /** 上一次真正提醒出去的那次复制；没提醒过返回 null。 */
    fun lastAlerted(context: Context): ClipboardLinkHit? {
        val p = prefs(context)
        val target = p.getString(KEY_LAST_TARGET, null) ?: return null
        return ClipboardLinkHit(target, p.getLong(KEY_LAST_STAMP, 0L))
    }

    /** 记下「这一次复制已经提醒过」。 */
    fun markAlerted(context: Context, hit: ClipboardLinkHit) {
        synchronized(lock) {
            // 锁内再看一次开关：关掉识别与这里写盘是互斥的，关掉之后迟到的写入不再落盘
            if (!enabled) return
            prefs(context).edit()
                .putString(KEY_LAST_TARGET, hit.target)
                .putLong(KEY_LAST_STAMP, hit.stamp)
                .apply()
        }
    }

    /**
     * 读一次剪贴板，返回「这次复制还没提醒过的校园链接」；开关关着、剪贴板里不是校园链接、
     * 或这一次复制已经提醒过，都返回 null。
     *
     * 只读不写：标记已提醒由调用方在气泡 / 消息条真的显示出去时做（[markAlerted]），
     * 免得被别的气泡挡下、或关掉开关的那次也算「提醒过了」。
     * 调用方负责只在 App 处于前台、窗口有焦点时调用。
     */
    fun findNew(context: Context): ClipboardLinkHit? {
        if (!isEnabled(context)) return null
        val snapshot = readClipboardSnapshot(context) ?: return null
        val last = lastAlerted(context)
        return announceableClipboardLink(snapshot.text, snapshot.stamp, last?.target, last?.stamp ?: 0L)
    }
}

/** 剪贴板里读到的一条文本，以及系统记的「这次复制是什么时候放的」（剪贴板时间戳）。 */
internal data class ClipboardSnapshot(val text: String, val stamp: Long)

/** 一条值得提醒的校园链接：解析后的目标地址 + 来源那次复制的剪贴板时间戳。 */
internal data class ClipboardLinkHit(val target: String, val stamp: Long)

/**
 * #1131 二轮审核：系统默认打开派来的地址（路由解析后）与剪贴板里识别出的目标，可能只差主机名大小写
 * （`https://jwxt.xjtu.edu.cn/…` vs `https://JWXT.XJTU.EDU.CN/…`）或 http/https 写法；
 * 这里是「同一条链接」的比较键：协议统一 https、主机名小写（HttpUrl 规范）、去掉默认端口，路径 / 查询 / 锚点原样保留。
 * 浏览器的页面地址不经过它（仍然打开原写法），只有抑制与防重复提醒的比较用它；解析不出时退回原串，不做模糊匹配。
 */
internal fun clipboardTargetKey(target: String): String {
    val url = target.toHttpUrlOrNull() ?: return target
    return url.newBuilder().scheme("https").build().toString()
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
    // 协议头只看开头：省略了协议的链接，查询串里完全可能带着 `service=https://…` 这样的 `://`，
    // 不能因为正文中间出现 `://` 就当成已带协议头。开头是别的 scheme（xjtu://、ftp://、javascript:…）由
    // parseSchoolLinkInput 统一拒绝（返回 Invalid → 这里得到 null）。
    return (parseSchoolLinkInput(text) as? SchoolLinkInput.Open)?.url
}

/**
 * 这次读到的剪贴板内容该不该提醒：是校园链接，且不是「上一次已经提醒过的那一次复制」。
 *
 * 判据是 [stamp]（系统剪贴板时间戳）：同一次复制反复回前台看，时间戳不变 → 不再提醒；
 * 用户重新复制一次同一条链接，时间戳变了 → 再提醒。个别 ROM 时间戳拿不到（恒为 0）时，
 * 退化成「同一条链接只提醒一次」，至少不会在同一次复制上反复弹。
 * 纯函数，时间与磁盘都不碰，单测直接对着它断言。
 */
internal fun announceableClipboardLink(
    raw: String?,
    stamp: Long,
    lastTarget: String?,
    lastStamp: Long,
): ClipboardLinkHit? {
    val target = clipboardSchoolLink(raw) ?: return null
    // 时间戳相同就是同一次复制；拿不到时间戳（恒为 0）时退化成按比较键「同一条链接只提醒一次」
    if (lastTarget != null && stamp == lastStamp && clipboardTargetKey(target) == clipboardTargetKey(lastTarget)) return null
    return ClipboardLinkHit(target, stamp)
}

/**
 * 读剪贴板里第一条非空文本，连同系统记的剪贴板时间戳；读不到（后台无焦点、空剪贴板、厂商限制）返回 null，绝不抛。
 * 密码管理器等标了敏感的内容（EXTRA_IS_SENSITIVE）一律不碰：**先只看元数据**（[ClipDescription]，不含正文），
 * 标了敏感就直接返回，连 `primaryClip` 都不取；取回后再核一次敏感标记——两次调用之间剪贴板可能被换掉。
 */
internal fun readClipboardSnapshot(context: Context): ClipboardSnapshot? = runCatching {
    val manager = context.applicationContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
    readClipboardSnapshot(describe = { manager.primaryClipDescription }, fetch = { manager.primaryClip })
}.getOrNull()

/**
 * [readClipboardSnapshot] 的核心：先取描述（元数据）判断敏感，再取内容，并对取回的内容再核一次。
 * 拆出来是为了单测能直接验证「敏感时根本不调 fetch」。
 */
internal fun readClipboardSnapshot(describe: () -> ClipDescription?, fetch: () -> ClipData?): ClipboardSnapshot? = runCatching {
    val described = describe() ?: return null
    if (described.isSensitiveClip()) return null
    val clip = fetch() ?: return null
    // 两次调用之间剪贴板可能被换成敏感内容：对真正取回来的这一份再核一次
    if (clip.description.isSensitiveClip()) return null
    val text = (0 until clip.itemCount).asSequence()
        .mapNotNull { runCatching { clip.getItemAt(it).text?.toString() }.getOrNull() }
        .firstOrNull { it.isNotBlank() } ?: return null
    val stamp = runCatching { clip.description?.timestamp ?: 0L }.getOrDefault(0L)
    ClipboardSnapshot(text, stamp)
}.getOrNull()

/** 读敏感标记单独兜底：个别 ROM 的 extras 取不到时不能把整次读取一起废掉（取不到按不敏感处理）。 */
private fun ClipDescription?.isSensitiveClip(): Boolean = runCatching {
    this?.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE, false) == true
}.getOrDefault(false)

/** 只要文本的便捷读法（诊断 / 单测用）。 */
internal fun readClipboardText(context: Context): String? = readClipboardSnapshot(context)?.text
