package com.xjtu.toolbox.sports

import com.xjtu.toolbox.account.timetable

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.account.KtorSports
import com.xjtu.toolbox.agent.PidaiHideOrb
import com.xjtu.toolbox.auth.LocalAuthExpiry
import com.xjtu.toolbox.auth.LoginType
import com.xjtu.toolbox.data.l10n.DataStrings
import com.xjtu.toolbox.error.FriendlyError
import com.xjtu.toolbox.error.SessionExpiredFailure
import com.xjtu.toolbox.fitness.SportsRunWeb
import com.xjtu.toolbox.home.HomeStatStore
import com.xjtu.toolbox.liveview.CampusLiveActivityPolicy
import com.xjtu.toolbox.mobile.KtorCampusLiveActivity
import com.xjtu.toolbox.mobile.KtorNoDemoPage
import com.xjtu.toolbox.mobile.KtorPageBox
import com.xjtu.toolbox.mobile.KtorPageContext
import com.xjtu.toolbox.mobile.KtorSiteGate
import com.xjtu.toolbox.mobile.KtorWorkspace
import com.xjtu.toolbox.mobile.rememberKtorPlugins
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.platform.showFailure
import com.xjtu.toolbox.plugin.VerifiedWebUiScript
import com.xjtu.toolbox.ui.components.LocalDeviceCapabilities
import com.xjtu.toolbox.ui.l10n.CommonStrings
import io.github.dzhz.ui.controls.AppIconButton
import io.github.dzhz.ui.controls.Icon
import io.github.dzhz.ui.controls.PillButton
import io.github.dzhz.ui.controls.Tag
import io.github.dzhz.ui.controls.Text
import io.github.dzhz.ui.feedback.ErrorState
import io.github.dzhz.ui.feedback.LoadingState
import io.github.dzhz.ui.lists.SwitchPreference
import io.github.dzhz.ui.overlay.DialogButtons
import io.github.dzhz.ui.overlay.RoundDialog
import io.github.dzhz.ui.platform.BackHandler
import io.github.dzhz.ui.surface.SolidCard
import io.github.dzhz.ui.theme.DzhzTheme
import io.github.dzhz.ui.theme.LocalIsDarkTheme
import io.github.dzhz.ui.theme.SemanticColors
import kotlin.math.abs
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

private val OLED_UNLOCK_DRAG_DP = 120.dp

/** iOS、鸿蒙的校园体育：页面在公共层，这里接数据和办理记录。实时乐跑的防误触黑屏、后台定位和实况窗只有鸿蒙用到。 */
@Composable
internal fun KtorCampusSportsPage(context: KtorPageContext) {
    if (context.isDemo) return KtorNoDemoPage(DataStrings.current.ktorSportsTitleHome, context)
    KtorSiteGate(context, LoginType.FITNESS) { workspace ->
        KtorCampusSportsContent(context, workspace)
    }
}

@Composable
private fun KtorCampusSportsContent(
    context: KtorPageContext,
    workspace: KtorWorkspace,
) {
    val sports = remember(workspace) { KtorSports(workspace.accounts, workspace.epoch) }
    val plugins = rememberKtorPlugins(context)
    val dataStrings = DataStrings.current
    val commonStrings = CommonStrings.current
    val page = remember(workspace) {
        MobileFitnessPage(
            account = workspace.accountId,
            epoch = workspace.epoch,
            cache = workspace.cache,
            teaching = { workspace.accounts.timetable(workspace.epoch, interactive = false) },
            current = workspace::isCurrent,
            navigate = context.open,
            publish = { HomeStatStore(workspace.cache).push(AppRoute.Fitness, it) },
        )
    }
    var bgBridgeEnabled by remember(workspace) { mutableStateOf(workspace.platform.sportsBgLocationBridgeEnabled()) }
    var confirmEnableBgBridge by remember { mutableStateOf(false) }
    val disableBgBridge = {
        workspace.platform.setSportsBgLocationBridgeEnabled(false)
        bgBridgeEnabled = false
    }
    val liveRun = workspace.platform.supportsLiveSportsRun && LocalDeviceCapabilities.current.showMobileFitnessRun

    CampusSportsPages(
        source = sports.sports,
        fitnessSource = sports.fitness,
        accountKey = page.accountKey,
        // 与原来存办理记录的名字相同，没核对完的接着能用
        writeStore = remember(workspace) { SportsWriteStore(KeyValueSportsWriteJournal(workspace.accountId)) },
        onBack = context.back,
        onOpenWeb = page::openWeb,
        onScoreLoaded = page::scoreLoaded,
        loadTermStart = page.calendar::start,
        enrollYear = { runCatching { workspace.platform.enrollYearOf(workspace.epoch, workspace.accountId) }.getOrNull() },
        liveRun = if (!liveRun) null else ({ onClose ->
            KtorSportsRunEntry(workspace, sports, context, onClose) { entry ->
                KtorSportsRunView(
                    workspace = workspace,
                    entry = entry,
                    readWebUi = { runCatching { plugins.readSportsRunUi() }.getOrNull() },
                    bgBridgeEnabled = bgBridgeEnabled,
                    onRequestEnableBgBridge = { confirmEnableBgBridge = true },
                    onDisableBgBridge = disableBgBridge,
                    onOpenWebFallback = { page.openWeb(SportsRunWeb.ORIGIN) },
                    onClose = onClose,
                )
            }
        }),
        liveRunOptions = if (!liveRun) null else ({
            SolidCard(Modifier.fillMaxWidth()) {
                SwitchPreference(
                    title = dataStrings.ktorSportsBgBridgeTitle,
                    summary = if (bgBridgeEnabled) dataStrings.ktorSportsBgBridgeOn else dataStrings.ktorSportsBgBridgeOff,
                    checked = bgBridgeEnabled,
                    onCheckedChange = { enabled -> if (enabled) confirmEnableBgBridge = true else disableBgBridge() },
                    startAction = {
                        Icon(
                            Icons.Outlined.LocationOn,
                            contentDescription = null,
                            tint = if (bgBridgeEnabled) DzhzTheme.colors.accent else DzhzTheme.colors.muted,
                        )
                    },
                )
            }
        }),
    )

    // ── 实验性后台定位桥确认对话框（HarmonyOS 特有） ──
    RoundDialog(
        show = confirmEnableBgBridge,
        title = dataStrings.ktorSportsBgBridgeDialogTitle,
        summary = dataStrings.ktorSportsBgBridgeDialogBody,
        onDismissRequest = { confirmEnableBgBridge = false },
    ) {
        DialogButtons(
            confirm = dataStrings.ktorSportsBgBridgeConfirm,
            onConfirm = {
                confirmEnableBgBridge = false
                workspace.platform.setSportsBgLocationBridgeEnabled(true)
                bgBridgeEnabled = true
            },
            cancel = commonStrings.cancel,
            onCancel = { confirmEnableBgBridge = false },
        )
    }
}

/** 先向学校取开跑的网页地址，取不到就提示并退回。 */
@Composable
private fun KtorSportsRunEntry(
    workspace: KtorWorkspace,
    sports: KtorSports,
    context: KtorPageContext,
    onClose: (Boolean) -> Unit,
    content: @Composable (entry: String) -> Unit,
) {
    val strings = DataStrings.current
    val authExpiry = LocalAuthExpiry.current
    var entry by remember(workspace) { mutableStateOf<String?>(null) }
    LaunchedEffect(workspace) {
        try {
            sports.runEntry(workspace.accountId).fold(
                onSuccess = { entry = it },
                onFailure = { failure ->
                    showFailure(failure.message ?: strings.ktorActionFailedRetry)
                    onClose(false)
                },
            )
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            onClose(false)
            if (failure is SessionExpiredFailure) authExpiry.onAuthExpired(AppRoute.Fitness, context.back)
            else showFailure(FriendlyError.of(failure, strings.ktorSportsStartRunAction))
        }
    }
    val ready = entry
    if (ready != null) content(ready)
    else KtorPageBox { LoadingState(strings.ktorSportsRunPreparing, Modifier.fillMaxSize()) }
}

// ── Live Run Embedded WebView (HarmonyOS OLED cover + bg bridge + LiveView + PidaiHideOrb) ──

@Composable
private fun KtorSportsRunView(
    workspace: KtorWorkspace,
    entry: String,
    readWebUi: suspend () -> VerifiedWebUiScript?,
    bgBridgeEnabled: Boolean,
    onRequestEnableBgBridge: () -> Unit,
    onDisableBgBridge: () -> Unit,
    onOpenWebFallback: () -> Unit,
    onClose: (Boolean) -> Unit,
) {
    // 跑步时隐藏小岱悬浮球，避免遮挡地图与操作按钮
    PidaiHideOrb()

    val dark = LocalIsDarkTheme.current
    val colors = DzhzTheme.colors
    val s = DataStrings.current
    val commonStrings = CommonStrings.current
    val themeSnapshot by rememberUpdatedState(
        SportsRunThemeColors(
            bgArgb = colors.card.toArgb(),
            fgArgb = colors.ink.toArgb(),
            primaryArgb = colors.accent.toArgb(),
            dark = dark,
        ),
    )

    var webUiLoaded by remember(entry) { mutableStateOf(false) }
    var webUi by remember(entry) { mutableStateOf<VerifiedWebUiScript?>(null) }
    LaunchedEffect(entry) {
        webUi = readWebUi()
        webUiLoaded = true
    }

    if (!webUiLoaded) {
        KtorPageBox {
            LoadingState(s.ktorSportsRunPreparing, Modifier.fillMaxSize())
        }
        return
    }

    val controller = remember(workspace, entry, webUi) {
        workspace.platform.browser.createSportsRunController(
            entry = entry,
            epoch = workspace.epoch,
            accountId = workspace.accountId,
            webUi = webUi,
            themeSnapshot = { themeSnapshot },
            onClose = onClose,
        ).also {
            it.bgLocationBridge = bgBridgeEnabled
        }
    }

    var darkCover by remember(controller) { mutableStateOf(false) }
    var dragDistancePx by remember(controller) { mutableFloatStateOf(0f) }
    val unlockDragPx = with(LocalDensity.current) { OLED_UNLOCK_DRAG_DP.toPx() }
    if (!workspace.isCurrent()) {
        KtorPageBox {
            ErrorState(message = s.ktorAccountSwitched, onRetry = null, modifier = Modifier.fillMaxSize())
        }
        return
    }
    val runTime = remember(controller) { RunTime() }

    LaunchedEffect(controller, bgBridgeEnabled) {
        controller.bgLocationBridge = bgBridgeEnabled
        controller.updateArea(dark)
    }
    LaunchedEffect(controller, darkCover, dark) {
        controller.darkCover = darkCover
        controller.updateArea(dark)
    }
    LaunchedEffect(controller, dark, colors) {
        controller.syncPageScript()
    }
    LaunchedEffect(controller, controller.attempt, controller.bounds.isEmpty) {
        if (!controller.bounds.isEmpty) {
            val ready = controller.show()
            if (!ready) return@LaunchedEffect
        }
    }
    val running = controller.running
    LaunchedEffect(controller, running) {
        runTime.transition(running)
        if (!runTime.started) return@LaunchedEffect
        while (workspace.isCurrent()) {
            KtorCampusLiveActivity.setActiveRun(
                workspace.accountId,
                CampusLiveActivityPolicy.Snapshot.SportsRun(
                    elapsedSeconds = runTime.seconds(),
                    distanceText = s.ktorSportsRunLiveTiming,
                    paused = !running,
                ),
            )
            if (!running) break
            delay(5_000L)
        }
    }
    DisposableEffect(controller) {
        onDispose {
            controller.darkCover = false
            controller.dismissLeave()
            controller.leave()
            KtorCampusLiveActivity.setActiveRun(workspace.accountId, null)
        }
    }

    BackHandler(enabled = true) {
        if (!darkCover) controller.guardedBack()
    }

    Box(Modifier.fillMaxSize().background(colors.page)) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth()
                    .background(colors.card)
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                AppIconButton(onClick = controller::guardedBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = commonStrings.back)
                }
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            s.ktorSportsDirRun,
                            style = DzhzTheme.type.body,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (controller.running) {
                            Tag(text = s.ktorSportsRunActiveTag, color = SemanticColors.current.success.foreground)
                        }
                    }
                    if (bgBridgeEnabled) {
                        Text(
                            s.ktorSportsBgBridgeEnabledHint,
                            style = DzhzTheme.type.note,
                            color = colors.accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                AppIconButton(
                    onClick = {
                        darkCover = true
                        dragDistancePx = 0f
                    },
                ) {
                    Icon(Icons.Filled.DarkMode, contentDescription = s.ktorSportsOledCoverDesc)
                }
                AppIconButton(
                    onClick = {
                        if (bgBridgeEnabled) onDisableBgBridge() else onRequestEnableBgBridge()
                    },
                ) {
                    Icon(
                        Icons.Outlined.LocationOn,
                        contentDescription = s.ktorSportsBgBridgeTitle,
                        tint = if (bgBridgeEnabled) colors.accent else colors.muted,
                    )
                }
            }

            Box(
                Modifier.weight(1f).fillMaxWidth().onGloballyPositioned { coords ->
                    controller.bounds = coords.boundsInWindow()
                },
            ) {
                controller.failure?.let { msg ->
                    Box(Modifier.fillMaxSize().background(colors.page).padding(24.dp), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            ErrorState(message = msg, onRetry = controller::retry)
                            PillButton(
                                text = s.ktorSportsOpenInWeb,
                                onClick = onOpenWebFallback,
                                icon = Icons.Outlined.OpenInNew,
                            )
                        }
                    }
                }
            }
        }

        // OLED 防误触纯黑遮罩：长按或水平滑动 >= 120.dp 解锁
        if (darkCover) {
            val unlock = {
                darkCover = false
                dragDistancePx = 0f
            }
            Box(
                Modifier.fillMaxSize()
                    .background(Color.Black)
                    .pointerInput(controller) {
                        detectTapGestures(onLongPress = { unlock() })
                    }
                    .pointerInput(controller, unlockDragPx) {
                        detectHorizontalDragGestures(
                            onDragStart = { dragDistancePx = 0f },
                            onDragEnd = { dragDistancePx = 0f },
                            onDragCancel = { dragDistancePx = 0f },
                            onHorizontalDrag = { _, dragAmount ->
                                dragDistancePx += dragAmount
                                if (abs(dragDistancePx) >= unlockDragPx) unlock()
                            },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                val progress = (abs(dragDistancePx) / unlockDragPx).coerceIn(0f, 1f)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(32.dp),
                ) {
                    Text(
                        if (controller.running) s.ktorSportsOledActiveRunning else s.ktorSportsOledActive,
                        color = Color.White.copy(alpha = 0.24f + progress * 0.36f),
                        style = DzhzTheme.type.body,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        s.ktorSportsOledUnlockHint,
                        color = Color.White.copy(alpha = 0.18f + progress * 0.32f),
                        style = DzhzTheme.type.note,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }

    RoundDialog(
        show = controller.pendingLeave != null,
        title = s.ktorSportsRunLeaveTitle,
        summary = s.ktorSportsRunLeaveMsg,
        onDismissRequest = controller::dismissLeave,
    ) {
        DialogButtons(
            confirm = s.ktorSportsRunLeaveConfirm,
            onConfirm = controller::confirmLeave,
            cancel = commonStrings.cancel,
            onCancel = controller::dismissLeave,
            danger = true,
        )
    }
}

private class RunTime {
    private var startedAt: kotlin.time.TimeMark? = null
    private var elapsed = kotlin.time.Duration.ZERO
    var started = false
        private set

    fun transition(running: Boolean) {
        if (running && startedAt == null) {
            startedAt = TimeSource.Monotonic.markNow()
            started = true
        } else if (!running) {
            startedAt?.let { elapsed += it.elapsedNow() }
            startedAt = null
        }
    }

    fun seconds(): Long = (elapsed + (startedAt?.elapsedNow() ?: kotlin.time.Duration.ZERO)).inWholeSeconds
}
