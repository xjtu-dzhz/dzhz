package com.xjtu.toolbox.browser

import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.view.ContextThemeWrapper
import android.webkit.WebView

/**
 * 内置 WebView 的夜间模式，跟随 App 主题热切换。
 *
 * 优先用 WebView 自带的网页变暗（algorithmic darkening）：内核画页面时直接换色，几乎不花时间。
 * 它看的是**创建时**那个 Context 的主题深浅，所以 WebView 要用 [themed] 包过的 Context 建。
 * 系统 WebView 太旧、或页面打开后才把 App 切成深色时，退回注入本地 Dark Reader（4.9.128）。
 *
 * Dark Reader 不用运行时拉 jsDelivr：校园网 / WebVPN / 无网都不可靠，也多一次外联。
 * 不用 [DarkReader.auto]：它跟系统 `prefers-color-scheme`，跟不上设置里「始终浅色 / 始终深色」。
 */
object WebViewNightMode {

    private const val ASSET = "darkreader.min.js"

    @Volatile
    private var libraryJs: String? = null

    private const val ENABLE_JS = """
        (function(){
          try {
            if (!window.DarkReader) return;
            if (DarkReader.isEnabled()) return;
            DarkReader.setFetchMethod(window.fetch);
            DarkReader.enable({brightness:100,contrast:100,sepia:0,mode:1});
          } catch (e) {}
        })();
    """

    private const val DISABLE_JS = """
        (function(){
          try {
            if (window.DarkReader) DarkReader.disable();
          } catch (e) {}
        })();
    """

    private const val HAS_JS =
        "(function(){return !!(window.DarkReader && window.DarkReader.enable);})()"

    /** 每个网站自己的选择（主机名 → 开 / 关），没选过的跟随设置里的总开关（#552）。 */
    private val sites by lazy { com.xjtu.toolbox.platform.keyValueStore("browser_dark_sites") }

    private fun hostOf(url: String?): String? =
        runCatching { Uri.parse(url.orEmpty()).host?.lowercase() }.getOrNull()?.takeIf { it.isNotBlank() }

    /** 这个网页在深色模式下要不要变暗：网站单独选过的优先，否则看总开关。 */
    fun enabledFor(url: String?): Boolean {
        val host = hostOf(url)
        val site = host?.let { sites.getString(it) }
        return when (site) {
            "on" -> true
            "off" -> false
            else -> com.xjtu.toolbox.settings.SettingsStore().browserFollowDark
        }
    }

    /** 只对当前网站生效的开关；与总开关一致时不单独记，之后改总开关它也跟着走。 */
    fun setEnabledFor(url: String?, enabled: Boolean) {
        val host = hostOf(url) ?: return
        val follow = com.xjtu.toolbox.settings.SettingsStore().browserFollowDark
        val value = if (enabled == follow) null else if (enabled) "on" else "off"
        sites.putString(host, value)
        // 文档开始脚本要在 JS 里按主机名判断，得能列出单独选过的网站
        val index = overriddenHosts().toMutableSet().apply { if (value == null) remove(host) else add(host) }
        sites.putString(INDEX_KEY, index.joinToString(",").ifEmpty { null })
    }

    private const val INDEX_KEY = "__hosts"

    private fun overriddenHosts(): List<String> =
        sites.getString(INDEX_KEY).orEmpty().split(',').filter { it.isNotBlank() }

    /** 能用自带变暗的 WebView：内核支持，且是用深色主题建的。 */
    private val nativeViews: MutableSet<WebView> = java.util.Collections.newSetFromMap(java.util.WeakHashMap())

    private fun nativeSupported(): Boolean =
        androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.ALGORITHMIC_DARKENING)

    /** 建 WebView 用的 Context：深浅跟 App 主题（设置里可以固定深色 / 浅色），不跟系统。 */
    fun themed(context: Context, dark: Boolean): Context = ContextThemeWrapper(
        context,
        if (dark) android.R.style.Theme_DeviceDefault_NoActionBar else android.R.style.Theme_DeviceDefault_Light_NoActionBar,
    )

    /** WebView 建好后、加载第一个网址之前调：登记能不能用自带变暗，并按首个网址先设好。 */
    fun attach(view: WebView, url: String?, dark: Boolean) {
        if (dark && nativeSupported()) nativeViews.add(view)
        prepare(view, url, dark)
    }

    private fun setNative(view: WebView, want: Boolean): Boolean {
        if (view !in nativeViews) return false
        androidx.webkit.WebSettingsCompat.setAlgorithmicDarkeningAllowed(view.settings, want)
        return true
    }

    private val earlyScripts = java.util.WeakHashMap<WebView, androidx.webkit.ScriptHandler>()

    /**
     * 页面一开始就变暗（#953）：把 Dark Reader 登记成「文档开始脚本」，在网页自己的内容画出来之前启用，
     * 不再等 onPageFinished 才注入、先白一下。要不要变暗（总开关、各网站的选择、登录 / 验证码页例外）
     * 写进脚本里按当前网址判断；App 深浅或网站选择一变就重新登记。不支持的 WebView 什么都不做，
     * 仍走 [apply] 的加载完再注入，并由 [prepare] 先把底色铺成深色。
     */
    fun installEarly(view: WebView, dark: Boolean) {
        if (!androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT)) return
        earlyScripts.remove(view)?.remove()
        if (!dark || view in nativeViews) return
        val follow = com.xjtu.toolbox.settings.SettingsStore().browserFollowDark
        val hosts = overriddenHosts()
        fun list(v: String) = hosts.filter { sites.getString(it) == v }.joinToString(",", "[", "]") { "\"${it.replace("\"", "")}\"" }
        val js = """
            (function(){
              try {
                var h = (location.hostname || '').toLowerCase();
                var u = (location.href || '').toLowerCase();
                if (!h || u === 'about:blank') return;
                if (['login.xjtu.edu.cn','cas.xjtu.edu.cn','identity1.xjtu.edu.cn','org.xjtu.edu.cn'].indexOf(h) >= 0) return;
                if (u.indexOf('captcha') >= 0 || u.indexOf('geetest') >= 0) return;
                var on = ${list("on")}, off = ${list("off")};
                var want = on.indexOf(h) >= 0 ? true : off.indexOf(h) >= 0 ? false : $follow;
                if (!want) return;
                if (!window.DarkReader) {
                  ${library(view)}
                }
                DarkReader.setFetchMethod(window.fetch);
                DarkReader.enable({brightness:100,contrast:100,sepia:0,mode:1});
              } catch (e) {}
            })();
        """.trimIndent()
        earlyScripts[view] = androidx.webkit.WebViewCompat.addDocumentStartJavaScript(view, js, setOf("*"))
    }

    /** 页面开始加载时先把 WebView 底色铺好：要变暗的网页不先露一下白底。 */
    fun prepare(view: WebView, url: String?, dark: Boolean) {
        val want = dark && enabledFor(url) && !shouldSkip(url)
        view.setBackgroundColor(if (want) Color.parseColor("#181A1B") else Color.WHITE)
        setNative(view, want)
    }

    /** [dark] 是 App 此刻是否深色；真正变不变暗还要看网站选择与登录页例外。 */
    fun apply(view: WebView, dark: Boolean) {
        val want = dark && enabledFor(view.url) && !shouldSkip(view.url)
        view.setBackgroundColor(if (want) Color.parseColor("#181A1B") else Color.WHITE)
        if (setNative(view, want)) return
        val toggle = if (want) ENABLE_JS else DISABLE_JS
        view.evaluateJavascript(HAS_JS) { loaded ->
            if (loaded == "true") {
                view.evaluateJavascript(toggle, null)
            } else if (want) {
                view.evaluateJavascript(library(view)) {
                    view.evaluateJavascript(ENABLE_JS, null)
                }
            }
        }
    }

    private fun library(view: WebView): String {
        libraryJs?.let { return it }
        val text = view.context.assets.open(ASSET).bufferedReader().use { it.readText() }
        libraryJs = text
        return text
    }

    /** 登录 / 验证码页反色会毁掉二维码和识别图，保持原站浅色。 */
    fun shouldSkip(url: String?): Boolean {
        val raw = url.orEmpty()
        if (raw.isBlank() || raw == "about:blank") return true
        val host = runCatching { Uri.parse(raw).host.orEmpty().lowercase() }.getOrDefault("")
        // `identity1` 是统一认证的 broker 中间站：lms-h5 这类新站点先跳到它、再由它转 CAS，
        // 一路都是登录页（含扫码图），一并按浅色原样显示。
        if (host == "login.xjtu.edu.cn" || host == "cas.xjtu.edu.cn" ||
            host == "identity1.xjtu.edu.cn" || host == "org.xjtu.edu.cn"
        ) {
            return true
        }
        val lower = raw.lowercase()
        return "captcha" in lower || "geetest" in lower
    }
}
