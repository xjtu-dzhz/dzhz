package com.xjtu.toolbox.home

import androidx.compose.runtime.Composable
import com.xjtu.toolbox.auth.AppLoginState
import com.xjtu.toolbox.bulletin.Bulletin
import com.xjtu.toolbox.main.HomeTabFrame
import com.xjtu.toolbox.nav.AppRoute

/** 首页在 `:app` 的接线：取数在 [rememberAppHome]，界面在公共层的 [MobileHomeTab]。 */
@Composable
internal fun HomeTab(
    loginState: AppLoginState,
    frame: HomeTabFrame,
    demo: com.xjtu.toolbox.demo.DemoScheduleHost? = null,
    isRestoring: Boolean = false,
    /** 打开某个功能，登录拦截等由 [com.xjtu.toolbox.main.AppRouter.open] 处理。 */
    onNavigate: (AppRoute) -> Unit,
    /** 这一页在底栏上（点了切 tab）。 */
    onBar: (AppRoute) -> Boolean = { false },
    onNavigateToProfile: () -> Unit = {},
    onNavigateToCourses: () -> Unit = {},
    showQuickActions: Boolean = true,
    /** 预览包（beta/dev）的版本 Badge 开关（外观 | 频道 Badge）；stable 包没有 Badge，开关也不显示。 */
    showChannelBadge: Boolean = false,
    bulletins: List<Bulletin> = emptyList(),
    onBulletinTap: (Bulletin) -> Unit = {},
    onBulletinDismiss: (Bulletin) -> Unit = {},
) {
    val home = rememberAppHome(
        loginState = loginState,
        demo = demo,
        isRestoring = isRestoring,
        showQuickActions = showQuickActions,
        showChannelBadge = showChannelBadge,
        bulletinItems = bulletins,
        onNavigate = onNavigate,
        onBar = onBar,
        onNavigateToProfile = onNavigateToProfile,
        onNavigateToCourses = onNavigateToCourses,
        onBulletinTap = onBulletinTap,
        onBulletinDismiss = onBulletinDismiss,
    )
    MobileHomeTab(home.host, home.showSettingsSheet, frame)
}
