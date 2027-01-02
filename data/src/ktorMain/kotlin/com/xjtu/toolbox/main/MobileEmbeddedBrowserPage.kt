package com.xjtu.toolbox.main

import androidx.compose.ui.geometry.Rect
import com.xjtu.toolbox.webvpn.WebVpnCodec

/** 内嵌浏览器页面契约（由宿主平台视图实现）。 */
interface MobileEmbeddedBrowserPage {
    val url: String
    val title: String
    val progress: Float?
    val desktop: Boolean
    val siteDark: Boolean
    val canUseVpn: Boolean
    val publicEntry: String?
    val parent: MobileEmbeddedBrowserPage? get() = null
    val hasParent: Boolean get() = parent != null
    var menuOpen: Boolean
    val failure: String?
    var bounds: Rect
    val attempt: Int
    val requestedLink: String?
    val actionLocation: String

    fun current(): Boolean
    suspend fun show(): Boolean
    fun takeLink(): String?
    fun updateArea(darkTheme: Boolean)
    fun actionUrl(vpn: WebVpnCodec): String?
    fun shareTitle(url: String): String
    fun retry()
    fun load(url: String) {}
    fun back(): Boolean = false
    fun hidden() {}

    /** 不会再回到这一页了。 */
    fun release() {}

    /** 打不开时交给系统浏览器的地址；没有能交出去的是 null。 */
    fun failureUrl(vpn: WebVpnCodec): String? = actionUrl(vpn)

    /** 打不开时可以改走 WebVPN 的地址。 */
    val failureVpnUrl: String? get() = null

    /** 打不开时还能不能重试。 */
    val canRetry: Boolean get() = true
    fun toggleDesktop()
    fun toggleDark()
}
