package com.xjtu.toolbox.auth

import androidx.compose.runtime.staticCompositionLocalOf
import com.xjtu.toolbox.nav.AppRoute

/**
 * 会话失效的处理端口（能力缝）—— 屏幕捕获到「登录态已失效」后请求宿主做该做的事。
 * 需要登录的子页外面套着 `StayOnAuthExpiry`（`:core`）：留在原地重登，不调 `onBack`。
 */
fun interface AuthExpiryHandler {
    fun onAuthExpired(route: AppRoute, onBack: () -> Unit)

    /** 同上；[hasContent] = 页面手上还有能看的内容（上次存下的也算），重登期间和登不上时都要留着。 */
    fun onAuthExpired(route: AppRoute, hasContent: Boolean, onBack: () -> Unit) = onAuthExpired(route, onBack)

    /**
     * 不离开页面，重新登录 [route] 的站点，登上了返回 true。
     * 只有一部分内容需要登录的页面自己调；默认不支持，页面直接显示原因和重试。
     */
    suspend fun relogin(route: AppRoute): Boolean = false
}

/** 默认实现 = 直接退回上一页。 */
val LocalAuthExpiry = staticCompositionLocalOf<AuthExpiryHandler> {
    AuthExpiryHandler { _, onBack -> onBack() }
}
