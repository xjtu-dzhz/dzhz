package com.xjtu.toolbox.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.ProvidedValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.agent.AgentSession
import com.xjtu.toolbox.agent.ProactiveSource
import com.xjtu.toolbox.agent.feedPidaiTouch
import com.xjtu.toolbox.auth.AuthExpiryHandler
import com.xjtu.toolbox.auth.LocalAuthExpiry
import com.xjtu.toolbox.feedback.PageChangeReport
import com.xjtu.toolbox.legal.EulaScreen
import com.xjtu.toolbox.nav.AgentSettingsRequest
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.nav.LocalOpenAgentSettings
import com.xjtu.toolbox.nav.LocalReportPageChange
import com.xjtu.toolbox.platform.BriefMessages
import com.xjtu.toolbox.ui.show
import com.xjtu.toolbox.ui.theme.XJTUToolBoxTheme
import io.github.dzhz.ui.adaptive.LocalIsWideLayout
import io.github.dzhz.ui.adaptive.calculateIsWideLayout
import io.github.dzhz.ui.glass.GlassWindow
import io.github.dzhz.ui.glass.glassBarSupported
import io.github.dzhz.ui.overlay.BannerHost
import io.github.dzhz.ui.overlay.BannerState
import kotlinx.coroutines.launch

/**
 * Shared theme, glass window, brief-message banner host, and EULA gate for
 * adaptive-rail shells (Desktop and Web).
 */
@Composable
fun AppCoreThemeShell(
    darkModeOverride: String,
    dynamicColor: Boolean,
    customColorHex: String,
    customDarkColorHex: String,
    reducedEffects: Boolean,
    eulaAccepted: Boolean,
    onAcceptEula: () -> Unit,
    useHomeWallpaperSeed: Boolean = true,
    content: @Composable (messageClearance: MutableState<Dp>) -> Unit,
) {
    XJTUToolBoxTheme(
        useHomeWallpaperSeed = useHomeWallpaperSeed,
        darkModeOverride = darkModeOverride,
        dynamicColor = dynamicColor,
        customColorHex = customColorHex,
        customDarkColorHex = customDarkColorHex,
    ) {
        GlassWindow(glass = glassBarSupported, reducedEffects = reducedEffects) {
            val banner = remember { BannerState() }
            val messageClearance = remember { mutableStateOf(0.dp) }
            val scope = rememberCoroutineScope()
            DisposableEffect(banner) {
                BriefMessages.sink = { brief -> scope.launch { banner.show(brief) } }
                onDispose { BriefMessages.sink = null }
            }
            Box(Modifier.fillMaxSize()) {
                if (!eulaAccepted) {
                    EulaScreen(onAccept = onAcceptEula)
                } else {
                    content(messageClearance)
                }
                BannerHost(banner, bottomPadding = messageClearance.value + 24.dp)
            }
        }
    }
}

/**
 * Shared adaptive navigation shell (bottom capsule bar <-> side rail) for
 * route-table hosts (Desktop and Web) using [ShellPageHost.CURRENT_ONLY].
 */
@Composable
fun AdaptiveRailShell(
    nav: ShellNavState,
    sideOnRight: Boolean,
    demo: Boolean,
    messageClearance: MutableState<Dp>,
    onOpenRoute: (AppRoute) -> Unit,
    requestAgentSettings: Boolean = true,
    authExpiry: AuthExpiryHandler? = null,
    extraLocals: Array<ProvidedValue<*>> = emptyArray(),
    proactiveSource: ProactiveSource? = null,
    proactiveAccount: Any? = null,
    runProactiveLoop: Boolean = !demo,
    /** 小岱的全部对话，见 [ShellPidaiHost]。 */
    agentSessions: () -> List<AgentSession> = { emptyList() },
    agentOverlay: (@Composable (onNavigate: (AppRoute) -> Unit) -> Unit)? = null,
    page: @Composable (ShellPage, ShellPageInsets) -> Unit,
) {
    val wideLayout = calculateIsWideLayout()
    val locals = buildList {
        add(LocalIsWideLayout provides wideLayout)
        if (authExpiry != null) add(LocalAuthExpiry provides authExpiry)
        add(
            LocalOpenAgentSettings provides {
                if (requestAgentSettings) AgentSettingsRequest.request()
                onOpenRoute(AppRoute.Agent)
            },
        )
        add(
            LocalReportPageChange provides { page, detail ->
                PageChangeReport.request(page, detail)
                onOpenRoute(AppRoute.Feedback)
            },
        )
        addAll(extraLocals)
    }.toTypedArray()

    CompositionLocalProvider(*locals) {
        val pidai = if (proactiveSource != null) rememberShellPidaiStage(nav, proactiveSource) else null
        if (pidai != null && proactiveSource != null && runProactiveLoop) {
            ShellProactiveLoop(pidai, nav, proactiveSource, proactiveAccount)
        }
        val modifier = Modifier.fillMaxSize()
        Box(if (pidai != null) modifier.feedPidaiTouch(followMouse = true) else modifier) {
            AppShell(
                nav = nav,
                barAccessory = if (pidai == null) null else { form ->
                    ShellPidaiAccessory(pidai, nav, form, demo) { onOpenRoute(AppRoute.Agent) }
                },
                barBubble = { if (pidai != null) ShellPidaiBarBubble(pidai, nav, it, onOpenRoute) },
                sideOverlay = { if (pidai != null) ShellPidaiSideBubble(pidai, nav, it, onOpenRoute) },
                barAnchor = pidai?.dockAnchor,
                pageHost = ShellPageHost.CURRENT_ONLY,
                glassStyle = glassBarSupported,
                sideOnRight = sideOnRight,
                bottomInset = 0.dp,
                contentWindowInsets = WindowInsets(0),
                page = { opened, insets ->
                    DisposableEffect(insets.messageClearance) {
                        messageClearance.value = insets.messageClearance
                        onDispose { messageClearance.value = 0.dp }
                    }
                    page(opened, insets)
                },
            )
            if (pidai != null && agentOverlay != null) {
                ShellPidaiHost(pidai, nav, demo, open = onOpenRoute, sessions = agentSessions, chat = agentOverlay)
            }
        }
    }
}
