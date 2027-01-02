package com.xjtu.toolbox.desktop

import com.xjtu.toolbox.main.PasswordInvalidatedHost
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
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
import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.account.AccountManagerScreen
import com.xjtu.toolbox.account.DEMO_ACCOUNT_ID
import com.xjtu.toolbox.account.ProfileLogoutDialogState
import com.xjtu.toolbox.agent.AgentHost
import com.xjtu.toolbox.auth.AccountType
import com.xjtu.toolbox.auth.AuthExpiryHandler
import com.xjtu.toolbox.auth.AutoReopenGuard
import com.xjtu.toolbox.auth.LoginScreen
import com.xjtu.toolbox.auth.MfaDialogHost
import com.xjtu.toolbox.auth.siteKey
import com.xjtu.toolbox.bulletin.BulletinApi
import com.xjtu.toolbox.demo.*
import com.xjtu.toolbox.desktop.l10n.DesktopStrings
import com.xjtu.toolbox.game.board.LeaderboardHost
import com.xjtu.toolbox.main.StayOnAuthExpiry
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.platform.showBriefMessage
import com.xjtu.toolbox.platform.showFailure
import com.xjtu.toolbox.settings.SettingsScreen
import com.xjtu.toolbox.settings.SettingsStore
import com.xjtu.toolbox.shell.AdaptiveRailShell
import com.xjtu.toolbox.shell.AppCoreRouteContent
import com.xjtu.toolbox.shell.AppCoreThemeShell
import com.xjtu.toolbox.shell.ProvideBottomPadding
import com.xjtu.toolbox.shell.ShellAgentPage
import com.xjtu.toolbox.shell.ShellPageInsets
import com.xjtu.toolbox.shell.ShellPidaiSettings
import com.xjtu.toolbox.shell.ShellProactiveSource
import com.xjtu.toolbox.shell.ShellProfilePage
import com.xjtu.toolbox.ui.l10n.CommonStrings
import io.github.dzhz.ui.feedback.ThemedLoader
import io.github.dzhz.ui.theme.ThemeReveal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** 桌面外壳（窗口模式）。 */
@Composable
internal fun ToolboxDesktopApp(
    auth: DesktopAuth,
    initialTarget: DesktopTarget = desktopStartTarget(
        desktopSettings.defaultTab,
        desktopTabs(desktopSettings.bottomBar, AccountContext.activeAccountType),
    ),
    bulletinFetch: suspend (String) -> BulletinApi.FetchResult? = { BulletinApi.fetch(it) },
    agentHost: AgentHost? = null,
    readOnlyReason: String? = null,
    activationRoute: AppRoute? = null,
    onActivationConsumed: () -> Unit = {},
) {
    val options = remember { LocalDemoAccountSettings() }
    val demo = remember(options.demo) { if (options.demo) DemoScheduleHost() else null }
    val account = if (demo != null) DEMO_ACCOUNT_ID else auth.activeAccountId
    val realAccounts = rememberDesktopAccounts(auth)
    val accounts = remember(options, realAccounts) { options.accounts(realAccounts) }
    val audience = if (demo == null) AccountContext.activeAccountType else AccountType.UNDERGRADUATE
    val agentEnabled = desktopSettings.agentEnabled
    val agentTarget = DesktopTarget.App(AppRoute.Agent)
    val start = (if (demo == null) initialTarget else desktopDemoStartTarget(audience))
        .takeUnless { !agentEnabled && it == agentTarget } ?: DesktopTarget.App(AppRoute.Main)
    var target by remember(account) { mutableStateOf(start) }
    var backTarget: DesktopTarget by remember(account) { mutableStateOf(DesktopTarget.App(AppRoute.Main)) }
    val scope = rememberCoroutineScope()

    fun navigate(destination: DesktopTarget, returnTo: DesktopTarget = backTarget) {
        if (options.demo != (demo != null)) return
        if (destination == agentTarget && !desktopSettings.agentEnabled) return
        if (demo != null && destination is DesktopTarget.App &&
            !destination.route.isAvailableInDemo() &&
            !destination.route.isDesktopPluginRoute()
        ) {
            showBriefMessage(DEMO_UNAVAILABLE)
            return
        }
        target = destination
        backTarget = returnTo
    }

    LaunchedEffect(activationRoute, auth.loggedIn, demo, auth.identityChanging) {
        val route = activationRoute ?: return@LaunchedEffect
        if (demo == null && (!auth.loggedIn || auth.identityChanging)) return@LaunchedEffect
        navigate(DesktopTarget.App(route))
        onActivationConsumed()
    }
    LaunchedEffect(agentEnabled) {
        if (!agentEnabled) {
            if (target == agentTarget) target = DesktopTarget.App(AppRoute.Main)
            if (backTarget == agentTarget) backTarget = DesktopTarget.App(AppRoute.Main)
        }
    }

    val agent = if (demo == null) agentHost ?: remember(auth) { DesktopAgentHost(auth) }
    else remember(auth, demo) { DesktopAgentHost(auth, demo = demo, current = { options.demo }) }

    LaunchedEffect(auth) { DesktopNetworkWatch(undecided = { auth.accessModeUndecided }, onChanged = auth::onNetworkChanged).run() }

    val bulletins = remember { DesktopBulletins(scope, fetch = bulletinFetch) }
    LaunchedEffect(bulletins, demo) { if (demo == null) bulletins.check() }
    LaunchedEffect(bulletins, demo, account) { if (demo == null && !account.isNullOrBlank()) bulletins.followInbox() }

    var appearanceTick by remember { mutableIntStateOf(0) }
    val darkModeOverride = remember(appearanceTick) { desktopSettings.darkMode }
    SideEffect {
        (agent as? DesktopAgentHost)?.onSettingsChanged = {
            ThemeReveal.change(fromTouch = false, animate = desktopSettings.darkMode != darkModeOverride) { appearanceTick++ }
        }
    }
    var eulaAccepted by remember { mutableStateOf(desktopSettings.eulaAccepted) }
    val guestRoute = remember(auth, demo, auth.loggedIn) { mutableStateOf<AppRoute?>(null) }

    AppCoreThemeShell(
        darkModeOverride = darkModeOverride,
        dynamicColor = remember(appearanceTick) { desktopSettings.dynamicColor },
        customColorHex = remember(appearanceTick) { desktopSettings.themeSeedHex(dark = false) },
        customDarkColorHex = remember(appearanceTick) { desktopSettings.themeSeedHex(dark = true) },
        reducedEffects = remember(appearanceTick) { desktopSettings.reducedEffects },
        eulaAccepted = eulaAccepted,
        onAcceptEula = {
            desktopSettings.eulaAccepted = true
            eulaAccepted = true
        },
    ) { messageClearance ->
        Column(Modifier.fillMaxSize()) {
            readOnlyReason?.let { DesktopReadOnlyBar(it) }
            LaunchedEffect(auth, demo) { if (demo == null) auth.restore() }

            if (demo == null && auth.identityChanging) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { ThemedLoader() }
            } else if (demo == null && !auth.loggedIn) {
                DesktopGuestContent(auth, options, accounts, guestRoute) { appearanceTick++ }
            } else AccountPageScope(account to AccountContext.switchEpoch, demo != null) {
                DesktopMainShell(
                    auth = auth,
                    options = options,
                    demo = demo,
                    audience = audience,
                    appearanceTick = appearanceTick,
                    target = target,
                    backTarget = backTarget,
                    bulletins = bulletins,
                    agent = agent,
                    messageClearance = messageClearance,
                    onAppearanceChanged = { appearanceTick++ },
                    navigate = ::navigate,
                    setTarget = { target = it },
                )
            }

            if (demo == null) DesktopSessionDialogs(auth, bulletins) { navigate(DesktopTarget.App(AppRoute.Accounts)) }
        }
    }
}

private fun desktopDemoStartTarget(audience: AccountType): DesktopTarget =
    desktopStartTarget(desktopSettings.defaultTab, desktopTabs(desktopSettings.bottomBar, audience))
        .takeIf { it !is DesktopTarget.App || it.route.isAvailableInDemo() } ?: DesktopTarget.App(AppRoute.Main)

@Composable
private fun DesktopSessionDialogs(auth: DesktopAuth, bulletins: DesktopBulletins, onUpdatePassword: () -> Unit) {
    MfaDialogHost(auth.sessionManager)
    LeaderboardHost()
    bulletins.launch.Dialog()
    // 没登录时是登录页输错，登录页自己会报
    if (auth.loggedIn) PasswordInvalidatedHost(auth.sessionManager.passwordInvalidatedSite, onUpdatePassword)
}

@Composable
private fun DesktopMainShell(
    auth: DesktopAuth,
    options: DemoAccountSettings,
    demo: DemoScheduleHost?,
    audience: AccountType,
    appearanceTick: Int,
    target: DesktopTarget,
    backTarget: DesktopTarget,
    bulletins: DesktopBulletins,
    agent: AgentHost,
    messageClearance: MutableState<Dp>,
    onAppearanceChanged: () -> Unit,
    navigate: (DesktopTarget, DesktopTarget) -> Unit,
    setTarget: (DesktopTarget) -> Unit,
) {
    val reopenExpired = rememberDesktopAuthExpiry(auth) { setTarget(DesktopTarget.App(it)) }
    val authExpiry = remember(auth, reopenExpired) { DesktopAuthExpiry(auth, reopenExpired) }
    val agentEnabled = desktopSettings.agentEnabled
    val tabs = remember(appearanceTick, audience, agentEnabled) {
        desktopTabs(desktopSettings.bottomBar, audience, agentEnabled)
    }
    val navState = desktopNavState(tabs, target, backTarget) { navigate(it, DesktopTarget.App(AppRoute.Main)) }
    val account = AccountContext.activeAccountId
    val source = remember(auth, account) { ShellProactiveSource(DesktopScheduleHost(auth), account) }

    AdaptiveRailShell(
        nav = navState,
        sideOnRight = remember(appearanceTick) { SettingsStore().wideNavigationOnRight },
        demo = demo != null,
        messageClearance = messageClearance,
        onOpenRoute = { navigate(DesktopTarget.App(it), backTarget) },
        authExpiry = authExpiry,
        proactiveSource = if (agentEnabled) source else null,
        proactiveAccount = account,
        runProactiveLoop = demo == null,
        agentSessions = { agent.sessions().list() },
        agentOverlay = { open -> DesktopAgentScreen(agent, demo != null, 0.dp) { (it as? DesktopTarget.App)?.let { to -> open(to.route) } } },
    ) { opened, insets ->
        DesktopShellPage(
            destination = opened.target.toDesktop(),
            insets = insets,
            auth = auth,
            options = options,
            demo = demo,
            bulletins = bulletins,
            agent = agent,
            onAppearanceChanged = onAppearanceChanged,
            onBack = { setTarget(backTarget) },
            onNavigate = { navigate(it, backTarget) },
            onProfileNavigate = { navigate(DesktopTarget.App(it), DesktopTarget.Profile) },
        )
    }
}

private class DesktopAuthExpiry(private val auth: DesktopAuth, reopen: AuthExpiryHandler) : AuthExpiryHandler by reopen {
    override suspend fun relogin(route: AppRoute): Boolean {
        val site = route.loginType?.siteKey() ?: return false
        auth.sessionManager.getSiteOrNull(site)?.invalidateLogin()
        return try {
            auth.ensureSession(site)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }
}

@Composable
private fun DesktopShellPage(
    destination: DesktopTarget?,
    insets: ShellPageInsets,
    auth: DesktopAuth,
    options: DemoAccountSettings,
    demo: DemoScheduleHost?,
    bulletins: DesktopBulletins,
    agent: AgentHost,
    onAppearanceChanged: () -> Unit,
    onBack: () -> Unit,
    onNavigate: (DesktopTarget) -> Unit,
    onProfileNavigate: (AppRoute) -> Unit,
) {
    when (destination) {
        is DesktopTarget.App -> insets.ProvideBottomPadding(destination.route) {
            val route = destination.route
            val ports = remember(auth, options, demo, bulletins, agent, onAppearanceChanged, onBack, onNavigate) {
                DesktopAppCorePorts(
                    auth = auth,
                    options = options,
                    demo = demo,
                    bulletins = bulletins,
                    agentHost = agent,
                    onAppearanceChanged = onAppearanceChanged,
                    onBack = onBack,
                    onNavigateTarget = onNavigate,
                )
            }
            val content: @Composable () -> Unit = { AppCoreRouteContent(route, insets, ports) }
            if (demo != null || route.loginType == null) content()
            else StayOnAuthExpiry(route, outlivesPage = true, content = content)
        }
        DesktopTarget.Profile -> {
            val demoStudent = demo?.student
            val accountId = demoStudent?.studentId ?: auth.activeAccountId.orEmpty()
            val account = remember(accountId) { if (demoStudent == null) auth.accountStore.get(accountId) else null }
            val accountCount = remember(accountId, demoStudent) { auth.accountStore.list().size + if (demoStudent != null) 1 else 0 }
            val name = demoStudent?.name ?: account?.nickname?.takeIf { it.isNotBlank() } ?: accountId
            val strings = DesktopStrings.current
            val common = CommonStrings.current
            ShellProfilePage(
                isLoggedIn = accountId.isNotEmpty(),
                name = name,
                subtitle = listOfNotNull(
                    accountId.takeIf { it != name },
                    demoStudent?.major?.takeIf { it.isNotBlank() } ?: demoStudent?.department ?: account?.accountType?.displayName,
                ).joinToString("\n"),
                tags = if (demoStudent != null) {
                    listOfNotNull(
                        demoStudent.academy.takeIf { it.isNotBlank() },
                        demoStudent.className.takeIf { it.isNotBlank() },
                    )
                } else emptyList(),
                onNavigate = onProfileNavigate,
                accountCount = accountCount,
                showDownloads = true,
                showPlugins = true,
                pluginsTitle = strings.routePlugins,
                pluginsSubtitle = strings.profilePluginsSummary,
                showTips = true,
                showFeedback = true,
                newFeedbackReplies = com.xjtu.toolbox.feedback.rememberNewFeedbackReplies(com.xjtu.toolbox.feedback.AppFeedbackSource.takeIf { demoStudent == null }),
                showCommunity = true,
                showSettings = true,
                showSponsor = demoStudent == null,
                logoutLabel = strings.profileLogoutItem,
                logoutDialog = ProfileLogoutDialogState(
                    title = strings.profileLogoutTitle,
                    summary = if (demoStudent != null) strings.profileLogoutDemoSummary else strings.profileLogoutSummary,
                    confirmLabel = strings.profileLogoutConfirm,
                    cancelLabel = common.cancel,
                    danger = true,
                ),
                onLogoutClick = {
                    if (demo == null) auth.accountTransactionScope.launch { auth.logout() }
                    else if (!options.leave()) showFailure(DesktopStrings.current.saveFailedRetry)
                },
                bottomPadding = insets.bottomBarReserve,
            )
        }
        null -> Unit
    }
}

@Composable
private fun rememberDesktopAuthExpiry(auth: DesktopAuth, reopen: (AppRoute) -> Unit): AuthExpiryHandler {
    var retryRoute by remember { mutableStateOf<AppRoute?>(null) }
    val guard = remember { AutoReopenGuard() }
    val authExpiry = remember(auth) {
        AuthExpiryHandler { route, onBack ->
            val decision = guard.decide(route.id, System.currentTimeMillis())
            if (decision != AutoReopenGuard.Decision.DUPLICATE) {
                route.loginType?.let { auth.sessionManager.getSiteOrNull(it.siteKey())?.invalidateLogin() }
            }
            onBack()
            if (decision == AutoReopenGuard.Decision.REOPEN) retryRoute = route
        }
    }
    com.xjtu.toolbox.main.ReopenAfterExit(retryRoute) { route ->
        retryRoute = null
        reopen(route)
    }
    return authExpiry
}

@Composable
private fun DesktopGuestContent(
    auth: DesktopAuth,
    options: DemoAccountSettings,
    accounts: com.xjtu.toolbox.account.AccountsController,
    route: MutableState<AppRoute?>,
    onAppearanceChanged: () -> Unit,
) {
    var guestSettingsFromAccounts by remember { mutableStateOf(false) }
    var guestRoute by route
    val scope = rememberCoroutineScope()
    val back = {
        guestRoute = if (guestRoute == AppRoute.Settings && guestSettingsFromAccounts) AppRoute.Accounts else null
    }
    when (guestRoute) {
        AppRoute.Settings -> SettingsScreen(
            desktopSettings,
            rememberGuestSettingsHost(
                "v${DesktopBuildConfig.VERSION_NAME} (desktop)",
                onAppearanceChanged,
                dataPrivacySection = { DesktopDataPrivacySection(allowCredentials = false, onRestored = onAppearanceChanged) },
            ).withDeveloperOptions(options),
            onBack = back,
        )
        AppRoute.Accounts -> AccountManagerScreen(
            accounts,
            auth.activeAccountId,
            accountsRevision = options.added,
            onOpenSettings = { guestSettingsFromAccounts = true; guestRoute = AppRoute.Settings },
            onBack = back,
        )
        else -> {
            val strings = DesktopStrings.current
            LoginScreen(
                title = strings.appTitle,
                username = auth.username,
                onUsernameChange = { auth.username = it; auth.onLoginInputChanged() },
                password = auth.password,
                onPasswordChange = { auth.password = it; auth.onLoginInputChanged() },
                state = auth.loginState,
                onSubmit = { scope.launch { auth.login() } },
                passwordHint = strings.loginPasswordHint,
                accountType = auth.loginAccountType,
                onAccountTypeChange = { auth.loginAccountType = it },
                onOpenSettings = { guestSettingsFromAccounts = false; guestRoute = AppRoute.Settings },
                onOpenAccounts = { guestRoute = AppRoute.Accounts },
            )
        }
    }
}

@Composable
internal fun DesktopAgentScreen(host: AgentHost, demo: Boolean, bottomPadding: Dp, onNavigate: (DesktopTarget) -> Unit) {
    ShellAgentPage(
        host = host,
        imagePicker = rememberDesktopAgentImagePicker(host.accountId.takeIf { it.isNotBlank() }),
        extraBottomPadding = bottomPadding,
        onNavigate = { route -> onNavigate(DesktopTarget.App(route)) },
        appearanceSection = if (demo) null else ({ ShellPidaiSettings() }),
    )
}
