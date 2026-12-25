package com.xjtu.toolbox.ios

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import com.xjtu.toolbox.agent.AgentPendingPrompt
import com.xjtu.toolbox.agent.feedPidaiTouch
import com.xjtu.toolbox.auth.AuthExpiryHandler
import com.xjtu.toolbox.auth.LocalAuthExpiry
import com.xjtu.toolbox.cache.SavedPagesHost
import com.xjtu.toolbox.demo.DEMO_UNAVAILABLE
import com.xjtu.toolbox.demo.isAvailableInDemo
import com.xjtu.toolbox.nav.AgentSettingsRequest
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.nav.LocalOpenAgentSettings
import com.xjtu.toolbox.nav.XjtuDeepLink
import com.xjtu.toolbox.platform.BackHandler
import com.xjtu.toolbox.platform.elapsedRealtimeMs
import com.xjtu.toolbox.platform.showBriefMessage
import com.xjtu.toolbox.shell.AppShell
import com.xjtu.toolbox.shell.ProvideBottomPadding
import com.xjtu.toolbox.shell.ShellNavState
import com.xjtu.toolbox.shell.ShellPageHost
import com.xjtu.toolbox.shell.ShellPidaiAccessory
import com.xjtu.toolbox.shell.ShellPidaiBarBubble
import com.xjtu.toolbox.shell.ShellPidaiHost
import com.xjtu.toolbox.shell.ShellPidaiRailBubble
import com.xjtu.toolbox.shell.ShellProactiveLoop
import com.xjtu.toolbox.shell.ShellProactiveSource
import com.xjtu.toolbox.shell.ShellTarget
import com.xjtu.toolbox.shell.rememberShellPidaiStage
import com.xjtu.toolbox.ui.LocalIsWideLayout
import com.xjtu.toolbox.ui.calculateIsWideLayout
import com.xjtu.toolbox.ui.glass.glassNavStyle

/** 同一页登录失效后自动重开的冷却：重登后仍失效就停在上一页，不来回弹。 */
private const val REOPEN_COOLDOWN_MS = 30_000L

/** 登录后的主界面：底栏、页面栈、小岱。换账号时整个重建。 */
@Composable
internal fun IosMainShell(
    workspace: IosWorkspace,
    bulletins: IosBulletins,
    appearanceTick: Int,
    look: IosLook,
    onMessageClearance: (Dp) -> Unit,
) {
    val demo = workspace.demo != null
    // 要赶在第一个页面读「上次的内容」之前放好；演示账号不读也不写
    remember(workspace) {
        SavedPagesHost.open = if (demo) null else ({ owner -> iosAccountCache(owner ?: workspace.accountId) })
        workspace
    }
    val tabs = remember(appearanceTick, workspace) { iosTabs(iosSettings.bottomBar, workspace.accountType) }
    val navigator = remember(workspace) {
        IosNavigator(iosStartTarget(iosSettings.defaultTab, tabs)) { target -> iosTabs(iosSettings.bottomBar, workspace.accountType).has(target) }
    }
    LaunchedEffect(tabs) { navigator.dropMissingTabs() }
    DisposableEffect(navigator) { onDispose { navigator.clear() } }

    val open: (AppRoute) -> Unit = remember(navigator) {
        { route ->
            when {
                demo && !route.isAvailableInDemo() -> showBriefMessage(DEMO_UNAVAILABLE)
                else -> navigator.open(route)
            }
        }
    }
    BackHandler(enabled = navigator.canGoBack, onBack = navigator::back)
    IosLinkEffect(open)
    IosAccountEffects(workspace)

    val navState = ShellNavState(
        tabs = tabs,
        targetOf = { navigator.current.target.toShell() },
        onSelect = { tab -> tab.target.toIos()?.let(navigator::select) },
        returningOf = { navigator.returning },
        // 从某一格进去的子页，仍让那一格高亮
        highlightOf = { current -> if (tabs.tabs.any { it.target == current }) current else navigator.rootTarget.toShell() },
    )
    val wideLayout = calculateIsWideLayout()
    // 刘海、灵动岛、Home 指示条都在安全区里，底栏贴着底部安全区。
    // 用 systemBars 加 displayCutout 而不是 safeDrawing：后者带键盘，弹出键盘时底栏会跟着顶上来
    val safeInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    val safePadding = safeInsets.asPaddingValues()
    val bottomInset = safePadding.calculateBottomPadding()
    val topInset = safePadding.calculateTopPadding()
    val pages = rememberSaveableStateHolder()
    SideEffect { navigator.onDropped = { pages.removeState(it.id) } }
    // 两处要用同一份：戳它时回的话，来自提醒循环刚读到的内容
    val proactive = remember(workspace) { ShellProactiveSource(workspace.schedule, workspace.accountId) }
    val pidai = rememberShellPidaiStage(navState, proactive)
    if (!demo) ShellProactiveLoop(pidai, navState, proactive, workspace.accountId)

    CompositionLocalProvider(
        LocalIsWideLayout provides wideLayout,
        LocalAuthExpiry provides rememberAuthExpiry(navigator),
        LocalOpenAgentSettings provides {
            AgentSettingsRequest.request()
            open(AppRoute.Agent)
        },
    ) {
        Box(Modifier.fillMaxSize().feedPidaiTouch(followMouse = false)) {
            AppShell(
                nav = navState,
                pageHost = ShellPageHost.CURRENT_ONLY,
                glassStyle = glassNavStyle(look.navBarStyle, wideLayout),
                bottomInset = bottomInset,
                // 顶部不交给外壳：打开的功能页自带顶栏，会自己让开状态栏，外壳再让就空两份
                contentWindowInsets = safeInsets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
                barAccessory = { form -> ShellPidaiAccessory(pidai, navState, form, demo) { open(AppRoute.Agent) } },
                barBubble = { ShellPidaiBarBubble(pidai, navState, it, open) },
                railOverlay = { ShellPidaiRailBubble(pidai, navState, it, open) },
                barAnchor = pidai.dockAnchor,
                page = { opened, insets ->
                    DisposableEffect(insets.messageClearance) {
                        onMessageClearance(insets.messageClearance)
                        onDispose { onMessageClearance(0.dp) }
                    }
                    val target = opened.target.toIos() ?: return@AppShell
                    val entry = remember(target) { navigator.entryFor(target) }
                    DisposableEffect(entry) {
                        onDispose {
                            if (!navigator.holds(entry)) {
                                entry.viewModelStore.clear()
                                pages.removeState(entry.id)
                            }
                        }
                    }
                    val context = remember(workspace, insets.bottomBarReserve, topInset) {
                        IosPageContext(workspace, bulletins, insets.bottomBarReserve, topInset, navigator::back, open) { navigator.open(IosTarget.Profile) }
                    }
                    CompositionLocalProvider(LocalViewModelStoreOwner provides entry) {
                        pages.SaveableStateProvider(entry.id) {
                            when (target) {
                                is IosTarget.App -> insets.ProvideBottomPadding(target.route) { IosPage(context, target.route) }
                                IosTarget.Profile -> IosProfileScreen(context)
                            }
                        }
                    }
                },
            )
            ShellPidaiHost(pidai, navState, demo, open = open) { navigate ->
                val context = remember(workspace, navigate) { IosPageContext(workspace, bulletins, 0.dp, 0.dp, {}, navigate) {} }
                IosAgentPage(context)
            }
        }
    }
}

/** 页面发现登录失效：退回上一页，再重新打开它，进门时重登一次。冷却期内只退不重开。 */
@Composable
private fun rememberAuthExpiry(navigator: IosNavigator): AuthExpiryHandler {
    var reopen by remember(navigator) { mutableStateOf<AppRoute?>(null) }
    val lastAt = remember(navigator) { mutableMapOf<String, Long>() }
    LaunchedEffect(reopen) {
        val route = reopen ?: return@LaunchedEffect
        reopen = null
        // 先让上一页落两帧，旧页面和它的 ViewModel 拆干净了再开新的
        withFrameNanos { }
        withFrameNanos { }
        navigator.forget(route)
        navigator.open(route)
    }
    return remember(navigator) {
        AuthExpiryHandler { route, onBack ->
            onBack()
            val now = elapsedRealtimeMs()
            if (now - (lastAt[route.id] ?: -REOPEN_COOLDOWN_MS) >= REOPEN_COOLDOWN_MS) {
                lastAt[route.id] = now
                reopen = route
            }
        }
    }
}

/** 深链、点通知、点小组件进来的目标：主界面在了才处理，一条只处理一次。 */
@Composable
private fun IosLinkEffect(open: (AppRoute) -> Unit) {
    val pending by IosLinks.pending.collectAsState()
    LaunchedEffect(pending) {
        val url = pending ?: return@LaunchedEffect
        IosLinks.consume(url)
        val link = XjtuDeepLink.parse(url)
        if (link == null) {
            showBriefMessage("无法识别该链接")
            return@LaunchedEffect
        }
        // 只预填，不自动发送
        link.prompt?.let { AgentPendingPrompt.set(it, draftOnly = true) }
        open(link.route)
    }
}

/** 账号就绪后的静默作业：更新昵称与身份、重排提醒、刷新小组件。全都不弹登录、不报错。 */
@Composable
private fun IosAccountEffects(workspace: IosWorkspace) {
    val session = workspace.session
    LaunchedEffect(session) { session?.refreshIdentity() }
    val revision by IosSignals.scheduleRevision.collectAsState()
    LaunchedEffect(workspace, revision) { IosSystem.sync(workspace) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(workspace, lifecycle) {
        if (workspace.demo == null) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { IosAutoSync.runIfDue(workspace) }
    }
}
