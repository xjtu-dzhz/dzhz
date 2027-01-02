package com.xjtu.toolbox.web

import com.xjtu.toolbox.settings.loadChangelog
import com.xjtu.toolbox.settings.ChangelogEntry
import androidx.compose.runtime.produceState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.account.ProfileLogoutDialogState
import com.xjtu.toolbox.account.l10n.AccountStrings
import com.xjtu.toolbox.core.net.ApiMode
import com.xjtu.toolbox.demo.*
import com.xjtu.toolbox.error.FriendlyError
import com.xjtu.toolbox.legal.EulaScreen
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.nav.appRouteOf
import com.xjtu.toolbox.platform.BriefMessages
import com.xjtu.toolbox.platform.showBriefMessage
import com.xjtu.toolbox.platform.showFailure
import com.xjtu.toolbox.settings.SettingsHost
import com.xjtu.toolbox.settings.SettingsScreen
import com.xjtu.toolbox.settings.SettingsStore
import com.xjtu.toolbox.shell.AdaptiveRailShell
import com.xjtu.toolbox.shell.AppCoreRouteContent
import com.xjtu.toolbox.shell.ProvideBottomPadding
import com.xjtu.toolbox.shell.ShellNavState
import com.xjtu.toolbox.shell.ShellProactiveSource
import com.xjtu.toolbox.shell.ShellProfilePage
import com.xjtu.toolbox.shell.ShellTarget
import com.xjtu.toolbox.ui.components.LocalReportToPidaiEnabled
import com.xjtu.toolbox.ui.show
import com.xjtu.toolbox.web.l10n.WebStrings
import io.github.dzhz.ui.adaptive.LocalIsWideLayout
import io.github.dzhz.ui.adaptive.calculateIsWideLayout
import io.github.dzhz.ui.overlay.BannerHost
import io.github.dzhz.ui.overlay.BannerState
import io.ktor.client.HttpClient
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Web 外壳：共享壳 + `:core` 的屏。 */
@Composable
fun ToolboxWebApp(onAppearanceChanged: () -> Unit = {}) {
    val options = remember { LocalDemoAccountSettings() }
    val demo = remember(options.demo) { if (options.demo) DemoScheduleHost() else null }
    var guestRoute by remember(demo) { mutableStateOf<AppRoute?>(null) }
    var openServeAfterDemo by remember { mutableStateOf(false) }
    var serveAuthorized by remember { mutableStateOf(false) }
    val client = remember { toolboxWebClient() }
    val session = remember { WebGithubSession(client) }
    val serveSession = remember { WebServeSession(client, serveToken) }
    if (demo == null) WebMfaHost(serveSession)
    val backendState = rememberWebBackend(client, serveSession)
    val mode = backendState.mode
    val shellSettings = remember { SettingsStore() }
    val agentEnabled = shellSettings.agentEnabled
    val agentTarget = WebTarget.App(AppRoute.Agent)
    var firstSession by remember { mutableStateOf(true) }
    var target: WebTarget by remember(demo) {
        val start = when {
            demo == null && openServeAfterDemo && mode == ApiMode.SERVE -> WebTarget.Serve
            firstSession -> initialWebTarget()
            else -> webStartTarget(SettingsStore().defaultTab)
        }
        val allowed = (demo == null || isDemoTargetAvailable(start)) && (agentEnabled || start != agentTarget)
        mutableStateOf(if (allowed) start else WebTarget.App(AppRoute.Main))
    }
    SideEffect {
        firstSession = false
        if (demo == null) openServeAfterDemo = false
    }
    fun canNavigate(destination: WebTarget): Boolean {
        if (options.demo != (demo != null)) return false
        if (destination == agentTarget && !shellSettings.agentEnabled) return false
        if (demo != null && !isDemoTargetAvailable(destination)) {
            showBriefMessage(DEMO_UNAVAILABLE)
            return false
        }
        return true
    }
    val navigate = WebRouteHistory(target, demo, ::canNavigate) { target = it }
    val archiveActions = remember { WebArchiveActions() }
    val banner = remember { BannerState() }
    val messageClearance = remember { mutableStateOf(0.dp) }
    val scope = rememberCoroutineScope()
    var afterLogin by remember(demo) { mutableStateOf<WebTarget>(WebTarget.App(AppRoute.Schedule)) }
    LaunchedEffect(agentEnabled) {
        if (!agentEnabled && target == agentTarget) navigate(WebTarget.App(AppRoute.Main))
    }
    var shellTick by remember { mutableIntStateOf(0) }
    val notifyShellAppearance = {
        shellTick++
        onAppearanceChanged()
    }
    DisposableEffect(Unit) {
        BriefMessages.sink = { brief -> scope.launch { banner.show(brief) } }
        onDispose { BriefMessages.sink = null }
    }
    DisposableEffect(mode, demo) {
        WebAuthEvents.onUnauthorized = {
            serveAuthorized = false
            if (!options.demo && mode == ApiMode.SERVE && target != WebTarget.Serve) {
                afterLogin = target
                target = WebTarget.Serve
                showBriefMessage(WebStrings.current.appReloginRequired)
            }
        }
        onDispose { WebAuthEvents.onUnauthorized = null }
    }
    val checkingSession = demo == null || target == WebTarget.App(AppRoute.Accounts)
    LaunchedEffect(mode, demo, checkingSession) {
        if (!checkingSession || mode != ApiMode.SERVE) return@LaunchedEffect
        val revision = serveSession.tokenRevision
        val authorized = serveSession.sessionState().isSuccess
        if (options.demo != (demo != null) || revision != serveSession.tokenRevision) return@LaunchedEffect
        serveAuthorized = authorized
        if (demo == null && !serveAuthorized) {
            afterLogin = target
            target = WebTarget.Serve
        }
    }

    var eulaAccepted by remember { mutableStateOf(shellSettings.eulaAccepted) }
    if (!eulaAccepted) {
        EulaScreen(onAccept = {
            shellSettings.eulaAccepted = true
            eulaAccepted = true
        })
        return
    }

    val backend = mode
    val forced = if (backend == null) false else backendState.developerOptions
    var guestSettingsFromAccounts by remember(demo) { mutableStateOf(false) }
    val openGuestSettings = {
        guestSettingsFromAccounts = guestRoute == AppRoute.Accounts
        guestRoute = AppRoute.Settings
    }
    val openGuestAccounts = { guestRoute = AppRoute.Accounts }
    val closeGuest = {
        guestRoute = if (guestRoute == AppRoute.Settings && guestSettingsFromAccounts) AppRoute.Accounts else null
    }
    val guestDataPrivacySection: (@Composable () -> Unit)? =
        if (backend != null && demo == null && !(backend == ApiMode.SERVE && !serveAuthorized)) {
            { WebDataPrivacySection(archiveActions, allowCredentials = false) }
        } else null
    val guestSettings = rememberGuestSettingsHost(
        version = WebStrings.current.archiveAppVersion,
        onAppearanceChanged = notifyShellAppearance,
        dataPrivacySection = guestDataPrivacySection,
    )
    val accountsState = rememberWebAccounts(
        client, backend, options, serveAuthorized,
        guestRoute == AppRoute.Accounts || target == WebTarget.App(AppRoute.Accounts) || target == WebTarget.Profile,
    )
    val webOptions = remember(options, backend, accountsState.real) {
        object : DemoAccountSettings by options {
            private fun clearScheduleAfterDemo(wasSelected: Boolean) {
                if (wasSelected && backend != ApiMode.CAMPUS_API) clearServeAccountCaches()
            }

            override fun leave(): Boolean {
                clearScheduleAfterDemo(options.demo)
                return options.leave()
            }

            override fun remove(): Boolean {
                val wasSelected = options.demo
                if (!options.remove()) return false
                clearScheduleAfterDemo(wasSelected)
                if (wasSelected && backend == ApiMode.SERVE && accountsState.real?.activeAccountId == null) {
                    openServeAfterDemo = true
                }
                return true
            }
        }
    }
    if (demo == null && (guestRoute != null || backend == null)) {
        WebLocalPage(
            guestRoute, accountsState, shellSettings,
            guestSettings.withDeveloperOptions(options, forced),
            backendState, banner, openGuestSettings, openGuestAccounts, closeGuest,
        )
        return
    }
    val pageMode = backend ?: ApiMode.SERVE
    val visibleRouteIds = remember(pageMode, demo, agentEnabled) {
        val routes = WebSupport.visibleRouteIds(pageMode == ApiMode.SERVE, demo != null)
        if (agentEnabled) routes else routes - AppRoute.Agent.id
    }
    val changelog by produceState(emptyList<ChangelogEntry>()) { value = loadChangelog() }
    val settingsHost = remember(guestSettings, pageMode, serveAuthorized, forced, options, demo, client, changelog) {
        val host = if (demo == null && pageMode == ApiMode.SERVE && !serveAuthorized) guestSettings
        else WebSettingsHost(
            notifyShellAppearance,
            archiveActions,
            serveMode = pageMode == ApiMode.SERVE,
            apiClient = client.takeIf { demo == null },
            demo = demo != null,
            changelog = changelog,
        )
        host.withDeveloperOptions(options, forced).let { if (demo != null) it.withDemoCapabilities() else it }
    }

    val navState = ShellNavState(
        tabs = webTabs(serveMode = agentEnabled && pageMode != ApiMode.CAMPUS_API),
        target = target.toShell(),
        onSelect = { tab -> tab.target.toWeb()?.let(navigate) },
    )
    Box(Modifier.fillMaxSize()) {
        val sessionKey = demo ?: accountsState.real?.activeAccountId
        AccountPageScope(sessionKey, demo != null) {
            val agent = rememberWebAgent(client, demo != null, serveIdentityGeneration)
            val source = remember(client, pageMode, serveIdentityGeneration) {
                ShellProactiveSource(WebScheduleHost(client, pageMode), null)
            }
            val hasPidai = agentEnabled && pageMode == ApiMode.SERVE && (demo != null || serveAuthorized) &&
                (target is WebTarget.App || target == WebTarget.Services || target == WebTarget.Profile)
            AdaptiveRailShell(
                nav = navState,
                sideOnRight = remember(shellTick) { shellSettings.wideNavigationOnRight },
                demo = demo != null,
                messageClearance = messageClearance,
                onOpenRoute = { navigate(WebTarget.App(it)) },
                requestAgentSettings = pageMode == ApiMode.SERVE,
                extraLocals = arrayOf(LocalReportToPidaiEnabled provides false),
                proactiveSource = if (hasPidai) source else null,
                proactiveAccount = serveIdentityGeneration,
                runProactiveLoop = demo == null,
                agentSessions = { agent.session.sessions },
                agentOverlay = { open ->
                    WebAgentScreen(agent, onNavigate = { (it as? WebTarget.App)?.let { to -> open(to.route) } }, demo = demo != null)
                },
            ) { opened, insets ->
                when (val t = opened.target) {
                    is ShellTarget.App -> insets.ProvideBottomPadding(t.route) {
                        // 每次重组都是新对象，不能拿来当键，否则数据源跟着重建
                        val accountsNow by rememberUpdatedState(accountsState)
                        val ports = remember(client, pageMode, serveAuthorized, demo, visibleRouteIds, session, agent, shellSettings, settingsHost, webOptions, navigate) {
                            WebAppCorePorts(
                                client = client,
                                mode = pageMode,
                                serveAuthorized = serveAuthorized,
                                demo = demo,
                                visibleRouteIds = visibleRouteIds,
                                session = session,
                                agent = agent,
                                accountsPage = {
                                    accountsNow.Content(
                                        onBack = { navigate(WebTarget.Profile) },
                                        onOpenSettings = { navigate(WebTarget.App(AppRoute.Settings)) },
                                        selection = webOptions,
                                    )
                                },
                                settingsPage = { SettingsScreen(shellSettings, settingsHost, onBack = { navigate(WebTarget.Profile) }) },
                                onNavigateTarget = navigate,
                            )
                        }
                        AppCoreRouteContent(t.route, insets, ports)
                    }
                    ShellTarget.AllPages -> insets.ProvideBottomPadding(null) {
                        WebServicesScreen(serveMode = pageMode == ApiMode.SERVE, visibleRouteIds = visibleRouteIds, onNavigate = navigate)
                    }
                    is ShellTarget.Custom -> insets.ProvideBottomPadding(null) {
                        WebCustomPage(
                            id = t.id,
                            settings = shellSettings,
                            serveMode = pageMode == ApiMode.SERVE,
                            serveAuthorized = serveAuthorized,
                            accounts = accountsState,
                            demo = demo?.student,
                            feedbackSource = remember(client, pageMode, demo) {
                                if (demo == null && pageMode == ApiMode.SERVE) com.xjtu.toolbox.core.net.CampusFeedbackApi(client, API_BASE, pageMode) else null
                            },
                            bottomPadding = insets.bottomBarReserve,
                            visibleRouteIds = visibleRouteIds,
                            onNavigate = navigate,
                            onLogout = {
                                if (demo != null) {
                                    if (!webOptions.leave()) showFailure(AccountStrings.current.demoSaveFailed)
                                } else {
                                    scope.launch {
                                        val result = serveSession.logout()
                                        if (result.isSuccess) {
                                            serveAuthorized = false
                                            clearServeAccountCaches()
                                            navigate(WebTarget.Serve)
                                        } else {
                                            showFailure(
                                                FriendlyError.of(
                                                    result.exceptionOrNull() ?: IllegalStateException(),
                                                    AccountStrings.current.profileUnifiedLogout,
                                                ),
                                            )
                                        }
                                    }
                                }
                            },
                            servePage = {
                                WebServeSessionScreen(
                                    session = serveSession,
                                    onOpenSettings = openGuestSettings,
                                    onOpenAccounts = openGuestAccounts,
                                    onAuthorizationChanged = { serveAuthorized = it },
                                    onBack = {
                                        navigate(afterLogin)
                                        afterLogin = WebTarget.App(AppRoute.Schedule)
                                    },
                                )
                            },
                        )
                    }
                }
            }
        }
        BannerHost(banner, bottomPadding = messageClearance.value + 24.dp)
    }
}

@Composable
private fun WebCustomPage(
    id: String,
    settings: SettingsStore,
    serveMode: Boolean,
    serveAuthorized: Boolean,
    accounts: WebAccountPages,
    demo: DemoStudent?,
    feedbackSource: com.xjtu.toolbox.feedback.FeedbackSource?,
    bottomPadding: Dp,
    visibleRouteIds: Set<String>,
    onNavigate: (WebTarget) -> Unit,
    onLogout: () -> Unit,
    servePage: @Composable () -> Unit,
) {
    when (id) {
        WebRoutes.PROBE -> ProbeScreen()
        WebRoutes.EULA -> EulaScreen(onAccept = { onNavigate(webStartTarget(settings.defaultTab)) })
        WebRoutes.SERVE -> servePage()
        WebRoutes.SERVICES -> WebServicesScreen(serveMode, onNavigate, visibleRouteIds)
        WebRoutes.PROFILE -> {
            val accountStrings = AccountStrings.current
            val available = accounts.available?.takeIf { serveMode && serveAuthorized }
            val activeId = demo?.studentId ?: available?.activeAccountId.orEmpty()
            val isLoggedIn = demo != null || activeId.isNotEmpty()
            val accountCount = (available?.accountList()?.size ?: 0) + if (demo != null) 1 else 0
            val displayName = demo?.name ?: activeId.ifEmpty { accountStrings.appName }
            val heroSubtitle = if (isLoggedIn) {
                listOfNotNull(
                    activeId.takeIf { it != displayName },
                    demo?.major?.takeIf { it.isNotBlank() },
                ).joinToString("\n")
            } else if (serveMode) {
                accountStrings.heroLoginPrompt
            } else {
                accountStrings.profileOpenSettings
            }
            val heroTags = if (demo != null) {
                listOfNotNull(
                    demo.academy.takeIf { it.isNotBlank() },
                    demo.className.takeIf { it.isNotBlank() },
                )
            } else emptyList()
            val logout = if (demo != null) accountStrings.profileExitDemo else accountStrings.profileUnifiedLogout
            val canLogout = isLoggedIn && (demo != null || (serveMode && serveAuthorized))
            ShellProfilePage(
                isLoggedIn = isLoggedIn,
                name = displayName,
                subtitle = heroSubtitle,
                tags = heroTags,
                onNavigate = { route -> onNavigate(WebTarget.App(route)) },
                onHeroClick = {
                    val route = if (demo != null || serveMode) AppRoute.Accounts else AppRoute.Settings
                    onNavigate(WebTarget.App(route))
                },
                accountCount = accountCount,
                showAccounts = demo != null || serveMode,
                showDownloads = demo == null && serveMode,
                showPlugins = false,
                showTips = true,
                showFeedback = demo != null || serveMode,
                newFeedbackReplies = com.xjtu.toolbox.feedback.rememberNewFeedbackReplies(feedbackSource),
                showCommunity = demo == null,
                showSettings = true,
                showSponsor = false,
                logoutLabel = if (canLogout) logout else null,
                logoutDialog = ProfileLogoutDialogState(
                    title = if (demo != null) accountStrings.profileExitDemoTitle else accountStrings.profileUnifiedLogoutConfirmTitle,
                    summary = if (demo != null) accountStrings.profileExitDemoSummary else accountStrings.profileUnifiedLogoutConfirmBody,
                    confirmLabel = logout,
                    danger = true,
                ),
                onLogoutClick = if (canLogout) onLogout else null,
                bottomPadding = bottomPadding,
            )
        }
        else -> WebUnavailableScreen(title = WebStrings.current.pageUnavailableTitle, why = WebStrings.current.pageUnavailableWhy(id))
    }
}

@Composable
private fun WebRouteHistory(
    target: WebTarget,
    demo: DemoScheduleHost?,
    canNavigate: (WebTarget) -> Boolean,
    onNavigate: (WebTarget) -> Unit,
): (WebTarget) -> Unit {
    var poppedTarget by remember { mutableStateOf<WebTarget?>(null) }
    var currentIndex by remember { mutableIntStateOf(-1) }
    var syncedTarget by remember { mutableStateOf<WebTarget?>(null) }
    var restoring by remember { mutableStateOf(false) }
    var queuedTarget by remember(demo) { mutableStateOf<WebTarget?>(null) }
    val allowed by rememberUpdatedState(canNavigate)
    val navigate by rememberUpdatedState(onNavigate)
    val currentTarget by rememberUpdatedState(target)
    LaunchedEffect(restoring, demo) {
        if (restoring) {
            delay(1_000)
            val hadQueuedNavigation = queuedTarget != null
            queuedTarget = null
            syncedTarget = currentTarget
            poppedTarget = null
            restoring = false
            if (hadQueuedNavigation) showFailure(WebStrings.current.appHistoryRestoreFailed)
        }
    }
    LaunchedEffect(target, restoring) {
        if (restoring) return@LaunchedEffect
        if (syncedTarget != null && currentIndex >= 0 && browserRouteIndex() != currentIndex) return@LaunchedEffect
        when {
            syncedTarget == null -> browserReplaceRoute(target.routeParam())
            poppedTarget == target -> poppedTarget = null
            syncedTarget == target -> return@LaunchedEffect
            else -> {
                poppedTarget = null
                browserPushRoute(target.routeParam())
            }
        }
        syncedTarget = target
        currentIndex = browserRouteIndex()
    }
    DisposableEffect(demo) {
        browserListenPopState { raw, index ->
            if (restoring && index == currentIndex) {
                restoring = false
                val queued = queuedTarget
                queuedTarget = null
                if (queued != null && allowed(queued)) navigate(queued)
                return@browserListenPopState
            }
            val popped = webTargetOf(raw.ifEmpty { null })
            if (allowed(popped)) {
                restoring = false
                queuedTarget = null
                currentIndex = index
                syncedTarget = popped
                poppedTarget = popped.takeUnless { it == currentTarget }
                navigate(popped)
            } else if (!restoring && index >= 0 && currentIndex >= 0 && index != currentIndex) {
                restoring = true
                browserGo(currentIndex - index)
            }
        }
        onDispose { browserListenPopState(null) }
    }
    return { destination ->
        if (allowed(destination)) {
            if (restoring) queuedTarget = destination else navigate(destination)
        }
    }
}

private class WebBackendState {
    var mode by mutableStateOf<ApiMode?>(null)
    var developerOptions by mutableStateOf<Boolean?>(null)
    var failed by mutableStateOf(false)
    var attempt by mutableIntStateOf(0)
}

@Composable
private fun rememberWebBackend(client: HttpClient, session: WebServeSession): WebBackendState {
    val state = remember(client) { WebBackendState() }
    LaunchedEffect(state.attempt) {
        if (state.mode != null) return@LaunchedEffect
        if (state.attempt == 0) {
            browserSearchParam("token")?.let {
                session.setToken(it)
                browserStripTokenParam()
            }
        }
        state.failed = false
        val mode = withTimeoutOrNull(BACKEND_DETECT_TIMEOUT_MS) { detectApiMode(client) }
        state.failed = mode == null
        if (mode == ApiMode.SERVE) {
            state.developerOptions = withTimeoutOrNull(BACKEND_DETECT_TIMEOUT_MS) {
                readBackendStatus(client)?.get("developerOptions").toString() == "true"
            } == true
        }
        state.mode = mode
    }
    return state
}

@Composable
private fun WebLocalPage(
    route: AppRoute?,
    accounts: WebAccountPages,
    settings: SettingsStore,
    settingsHost: SettingsHost,
    backend: WebBackendState,
    banner: BannerState,
    onOpenSettings: () -> Unit,
    onOpenAccounts: () -> Unit,
    onBack: () -> Unit,
) {
    CompositionLocalProvider(LocalIsWideLayout provides calculateIsWideLayout()) {
        Box(Modifier.fillMaxSize()) {
            when {
                route == AppRoute.Settings -> SettingsScreen(settings, settingsHost, onOpenAccounts = onOpenAccounts, onBack = onBack)
                route == AppRoute.Accounts -> accounts.Content(onBack, onOpenSettings)
                else -> WebConnectionScreen(backend.failed, onRetry = { backend.attempt++ }, onOpenSettings, onOpenAccounts)
            }
            BannerHost(banner, bottomPadding = 24.dp)
        }
    }
}

private const val BACKEND_DETECT_TIMEOUT_MS = 10_000L

internal fun webStartTarget(defaultTab: String): WebTarget =
    when (SettingsStore.normalizeDefaultTab(defaultTab)) {
        SettingsStore.TAB_KEY_HOME -> WebTarget.App(AppRoute.Main)
        SettingsStore.TAB_KEY_AGENT -> WebTarget.App(AppRoute.Agent)
        SettingsStore.TAB_KEY_SERVICES -> WebTarget.Services
        SettingsStore.TAB_KEY_PROFILE -> WebTarget.Profile
        else -> WebTarget.App(AppRoute.Schedule)
    }

internal fun initialWebTarget(): WebTarget = webTargetOf(browserRouteParam())

internal fun webTargetOf(raw: String?): WebTarget = when (raw) {
    null -> webStartTarget(SettingsStore().defaultTab)
    WebRoutes.PROBE -> WebTarget.Probe
    WebRoutes.EULA -> WebTarget.Eula
    WebRoutes.SERVE -> WebTarget.Serve
    WebRoutes.SERVICES -> WebTarget.Services
    WebRoutes.PROFILE -> WebTarget.Profile
    else -> when (val route = appRouteOf(raw)) {
        null, is AppRoute.Browser -> WebTarget.App(AppRoute.Schedule)
        else -> WebTarget.App(route)
    }
}

private fun isDemoTargetAvailable(target: WebTarget): Boolean = when (target) {
    is WebTarget.App -> target.route.isAvailableInDemo()
    WebTarget.Profile, WebTarget.Services -> true
    else -> false
}

internal fun WebTarget.routeParam(): String = when (this) {
    is WebTarget.App -> route.id
    WebTarget.Probe -> WebRoutes.PROBE
    WebTarget.Eula -> WebRoutes.EULA
    WebTarget.Serve -> WebRoutes.SERVE
    WebTarget.Services -> WebRoutes.SERVICES
    WebTarget.Profile -> WebRoutes.PROFILE
}
