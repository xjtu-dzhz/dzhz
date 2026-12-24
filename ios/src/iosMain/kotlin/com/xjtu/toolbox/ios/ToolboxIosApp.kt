package com.xjtu.toolbox.ios

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.demo.AccountPageScope
import com.xjtu.toolbox.auth.AuthExpiryHandler
import com.xjtu.toolbox.auth.LocalAuthExpiry
import com.xjtu.toolbox.legal.EulaScreen
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.platform.BriefMessages
import com.xjtu.toolbox.platform.showBriefMessage
import com.xjtu.toolbox.settings.SettingsScreen
import com.xjtu.toolbox.shell.AppShell
import com.xjtu.toolbox.shell.ProvideBottomPadding
import com.xjtu.toolbox.shell.ShellNavState
import com.xjtu.toolbox.shell.ShellPageHost
import com.xjtu.toolbox.shell.ShellTarget
import com.xjtu.toolbox.ui.LocalIsWideLayout
import com.xjtu.toolbox.ui.calculateIsWideLayout
import com.xjtu.toolbox.ui.glass.glassNavStyle
import com.xjtu.toolbox.ui.theme.XJTUToolBoxTheme
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState

/** 登录状态要活得比任何一屏长（Compose 重建、切页都不能掉）：进程一份。 */
private val auth: IosAuth by lazy { IosAuth() }

/** iOS 外壳。结构照 `ToolboxDesktopApp`，去掉演示账号、公告、小岱与深链；取数与登录走 `:server`（serve 模式）。 */
@Composable
internal fun ToolboxIosApp() {
    // lifecycle-viewmodel-compose 在 iOS 上没有 Activity：自己给 ViewModelStoreOwner（同桌面）
    val owner = remember { object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() } }
    CompositionLocalProvider(LocalViewModelStoreOwner provides owner) { IosRoot(auth) }
}

@Composable
private fun IosRoot(auth: IosAuth) {
    val scope = rememberCoroutineScope()
    val accountId = auth.activeAccountId
    var appearanceTick by remember { mutableIntStateOf(0) }
    val start = remember(accountId) {
        iosStartTarget(iosSettings.defaultTab, iosTabs(iosSettings.bottomBar, AccountContext.activeAccountType))
    }
    var target by remember(accountId) { mutableStateOf(start) }
    var backTarget: IosTarget by remember(accountId) { mutableStateOf(IosTarget.App(AppRoute.Main)) }

    fun navigate(destination: IosTarget, returnTo: IosTarget = backTarget) {
        target = destination
        backTarget = returnTo
    }

    val darkModeOverride = remember(appearanceTick) { iosSettings.darkMode }
    val dynamicColor = remember(appearanceTick) { iosSettings.dynamicColor }
    val navBarStyle = remember(appearanceTick) { iosSettings.navBarStyle }
    val customColorHex = remember(appearanceTick) { iosSettings.themeSeedHex(dark = false) }
    val customDarkColorHex = remember(appearanceTick) { iosSettings.themeSeedHex(dark = true) }

    XJTUToolBoxTheme(
        useHomeWallpaperSeed = true,
        darkModeOverride = darkModeOverride,
        dynamicColor = dynamicColor,
        customColorHex = customColorHex,
        customDarkColorHex = customDarkColorHex,
    ) {
        // 共享屏的 showBriefMessage 落到这里（没挂时只 NSLog，用户看不到）
        val snackbar = remember { SnackbarHostState() }
        // 短提示要让开底栏；没有底栏的页（协议、登录）是 0
        var messageClearance by remember { mutableStateOf(0.dp) }
        DisposableEffect(snackbar) {
            BriefMessages.sink = { message -> scope.launch { snackbar.showSnackbar(message) } }
            onDispose { BriefMessages.sink = null }
        }
        var eulaAccepted by remember { mutableStateOf(iosSettings.eulaAccepted) }
        val guestRoute = remember { mutableStateOf<AppRoute?>(null) }
        // 不拦主界面：没登录、连不上服务器也照样进首页（首页只读本机缓存），登录页从「我的」打开
        var loginOpen by remember { mutableStateOf(false) }
        // 登录成功就收起登录页
        LaunchedEffect(auth.loggedIn) { if (auth.loggedIn) loginOpen = false }

        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                // 冷启动：填过服务器就问一次它有没有会话
                LaunchedEffect(auth) { auth.restore() }
                // 业务接口回 401：服务端的会话没了。不再整屏踢回登录页，只提示一次，登录入口在「我的」
                DisposableEffect(auth) {
                    IosAuthEvents.onUnauthorized = {
                        if (auth.loggedIn) showBriefMessage("登录已失效，到「我的」里重新登录")
                        auth.onUnauthorized()
                    }
                    onDispose { IosAuthEvents.onUnauthorized = null }
                }

                when {
                    !eulaAccepted -> EulaScreen(onAccept = {
                        iosSettings.eulaAccepted = true
                        eulaAccepted = true
                    })
                    loginOpen && !auth.loggedIn -> IosGuestContent(
                        auth, guestRoute,
                        onAppearanceChanged = { appearanceTick++ },
                        onClose = { loginOpen = false },
                    )
                    else -> AccountPageScope(accountId, false) {
                        IosMainShell(
                            auth, appearanceTick, navBarStyle, target, backTarget,
                            onAppearanceChanged = { appearanceTick++ },
                            navigate = ::navigate,
                            setTarget = { target = it },
                            onOpenLogin = { loginOpen = true },
                            onMessageClearance = { messageClearance = it },
                        )
                    }
                }
            }
            SnackbarHost(snackbar, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = messageClearance))
        }
    }
}

@Composable
private fun IosMainShell(
    auth: IosAuth,
    appearanceTick: Int,
    navBarStyle: String,
    target: IosTarget,
    backTarget: IosTarget,
    onAppearanceChanged: () -> Unit,
    navigate: (IosTarget, IosTarget) -> Unit,
    setTarget: (IosTarget) -> Unit,
    onOpenLogin: () -> Unit,
    onMessageClearance: (Dp) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val authExpiry = rememberIosAuthExpiry(auth)
    val audience = AccountContext.activeAccountType
    val tabs = remember(appearanceTick, audience) { iosTabs(iosSettings.bottomBar, audience) }
    val navState = ShellNavState(
        tabs = tabs,
        target = target.toShell(),
        onSelect = { tab -> tab.target.toIos()?.let { navigate(it, IosTarget.App(AppRoute.Main)) } },
        // 从「我的」进去的子页，仍让那一格高亮
        highlightOf = { current ->
            val subPage = current is ShellTarget.App && current.route != AppRoute.Main
            if (subPage && backTarget == IosTarget.Profile) backTarget.toShell() else current
        },
    )
    val wideLayout = calculateIsWideLayout()
    // 刘海 / 灵动岛 / Home 指示条：交给 Compose 的 safeDrawing，底栏贴着底部安全区
    // 待在真机上确认 bottomInset 与 contentWindowInsets 的取法（对照 AppNavigation 在 Android 上怎么给的）
    val safeInsets = WindowInsets.safeDrawing
    val bottomInset = safeInsets.asPaddingValues().calculateBottomPadding()
    CompositionLocalProvider(
        LocalIsWideLayout provides wideLayout,
        LocalAuthExpiry provides authExpiry,
    ) {
        AppShell(
            nav = navState,
            // 路由表式导航：只画当前这一页，不做「进过的 tab 常驻」
            pageHost = ShellPageHost.CURRENT_ONLY,
            glassStyle = glassNavStyle(navBarStyle, wideLayout),
            bottomInset = bottomInset,
            contentWindowInsets = safeInsets,
            page = { opened, insets ->
                DisposableEffect(insets.messageClearance) {
                    onMessageClearance(insets.messageClearance)
                    onDispose { onMessageClearance(0.dp) }
                }
                when (val destination = opened.target.toIos()) {
                    is IosTarget.App -> insets.ProvideBottomPadding(destination.route) {
                        IosPage(
                            auth = auth,
                            route = destination.route,
                            bottomPadding = insets.bottomBarReserve,
                            onAppearanceChanged = onAppearanceChanged,
                            onBack = { setTarget(backTarget) },
                            onNavigate = { navigate(it, backTarget) },
                        )
                    }
                    IosTarget.Profile -> IosProfileScreen(
                        auth = auth,
                        bottomPadding = insets.bottomBarReserve,
                        onNavigate = { navigate(IosTarget.App(it), IosTarget.Profile) },
                        onLogout = { scope.launch { auth.logout() } },
                        onLogin = onOpenLogin,
                    )
                    null -> Unit
                }
            },
        )
    }
}

/**
 * 页面判定登录失效：serve 模式下学校的会话在服务端，本端能做的只有回登录页重新登录
 *（服务端那一侧会按落盘凭据重登，要短信验证时登录页会弹出来）。
 */
@Composable
private fun rememberIosAuthExpiry(auth: IosAuth): AuthExpiryHandler = remember(auth) {
    AuthExpiryHandler { _, onBack ->
        onBack()
        auth.onUnauthorized()
    }
}

/** 登录页（从「我的」打开）：连接服务器并登录，以及从登录页能进的设置与账号管理。 */
@Composable
private fun IosGuestContent(
    auth: IosAuth,
    route: androidx.compose.runtime.MutableState<AppRoute?>,
    onAppearanceChanged: () -> Unit,
    onClose: () -> Unit,
) {
    var guestSettingsFromAccounts by remember { mutableStateOf(false) }
    var guestRoute by route
    val back = {
        guestRoute = if (guestRoute == AppRoute.Settings && guestSettingsFromAccounts) AppRoute.Accounts else null
    }
    when (guestRoute) {
        AppRoute.Settings -> SettingsScreen(
            iosSettings,
            remember { IosSettingsHost(notifyAppearanceChanged = onAppearanceChanged) },
            onBack = back,
        )
        AppRoute.Accounts -> IosAccountsScreen(
            auth,
            onOpenSettings = { guestSettingsFromAccounts = true; guestRoute = AppRoute.Settings },
            onBack = back,
        )
        else -> IosServeLoginScreen(
            auth = auth,
            onBack = onClose,
            onOpenSettings = { guestSettingsFromAccounts = false; guestRoute = AppRoute.Settings },
            onOpenAccounts = { guestRoute = AppRoute.Accounts },
        )
    }
}
