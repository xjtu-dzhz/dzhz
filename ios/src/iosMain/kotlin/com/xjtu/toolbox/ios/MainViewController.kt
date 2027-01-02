package com.xjtu.toolbox.ios

import kotlinx.cinterop.useContents
import io.github.dzhz.ui.platform.LocalWindowCornerRadiusPx
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.window.ComposeUIViewController
import com.xjtu.toolbox.mobile.KtorMobileApp
import platform.UIKit.UIViewController
import platform.WebKit.WKWebView

/** Swift 侧入口：`MainViewControllerKt.MainViewController()`（见 iosApp/iosApp/iOSApp.swift）。 */
fun MainViewController(): UIViewController = ComposeUIViewController {
    // 系统不公开屏幕圆角，全面屏按常见机型取一个相近值，带 Home 键的是直角。转场缩放时四角和屏幕接上
    val density = LocalDensity.current
    val corner by produceState(0f, density) {
        withFrameNanos {} // 窗口画出第一帧后才有安全区
        val rounded = iosKeyWindow?.safeAreaInsets?.useContents { bottom > 0.0 } == true
        value = if (rounded) with(density) { 48.dp.toPx() } else 0f
    }
    CompositionLocalProvider(LocalWindowCornerRadiusPx provides corner) {
        KtorMobileApp(
            platform = IosMobilePlatform,
            systemPaletteSeed = { null },
            bindBack = {},
        )
    }
}

/** 由 Swift 持有 WebKit 的 KVO 令牌，页面隐藏时立即解除。 */
interface IosBrowserObservation {
    fun cancel()
}

/** Swift 侧的 App 生命周期从这里进 Kotlin。都在主线程调。 */
object IosEntry {
    /** 请系统重画主屏小组件。WidgetCenter 只有 Swift 能调，启动时由 iOSApp.swift 填上。 */
    var reloadWidgets: (() -> Unit)? = null

    /** 在 Swift 中用类型安全的 key path 观察网页，避免手动配对字符串键和 KVO 上下文。 */
    var observeBrowser: ((WKWebView, IosBrowserEvents) -> IosBrowserObservation)? = null

    /** 启动时调一次，早于第一帧。后台刷新、通知的登记只有这时候做才有效。 */
    @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
    fun didFinishLaunching() {
        // 避开多列瀑布流滚动时的崩溃（#1628），原因和移除条件见安卓的 XjtuApp.onCreate
        androidx.compose.foundation.ComposeFoundationFlags.isUsingCacheWindowInStaggeredGrids = false
        com.xjtu.toolbox.ui.connectUiStore()
        IosNetwork.start()
        installIosServices()
        IosSystem.onLaunch()
    }

    /** 深链、点小组件。 */
    fun open(url: String) = IosLinks.offer(url)
}
