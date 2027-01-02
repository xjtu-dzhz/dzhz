package com.xjtu.toolbox.game.net

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.core.l10n.CoreStrings
import com.xjtu.toolbox.platform.PermissionResult
import com.xjtu.toolbox.platform.SystemPermission
import com.xjtu.toolbox.platform.qrCodeModules
import com.xjtu.toolbox.platform.rememberPermissionGate
import com.xjtu.toolbox.qrlogin.QrCamera
import com.xjtu.toolbox.ui.l10n.CommonStrings
import io.github.dzhz.ui.controls.AppSegmentedTabs
import io.github.dzhz.ui.controls.PillButton
import io.github.dzhz.ui.controls.Text
import io.github.dzhz.ui.controls.TextLink
import io.github.dzhz.ui.feedback.ErrorState
import io.github.dzhz.ui.feedback.LoadingState
import io.github.dzhz.ui.lists.EntryCard
import io.github.dzhz.ui.media.CodeDots
import io.github.dzhz.ui.media.CodePicture
import io.github.dzhz.ui.media.CodePlate
import io.github.dzhz.ui.motion.AppSwitchContent
import io.github.dzhz.ui.surface.ContinuousRoundedShape
import io.github.dzhz.ui.theme.Corners
import io.github.dzhz.ui.theme.DzhzTheme

/**
 * 手机上的联机大厅：创建或加入房间、房主显示二维码候人、加入方扫码连接。三种棋共用，连上之后把会话交给棋盘页。
 * 流程在 [OnlineLobbyState]；各端只给蓝牙（[host] 与 [bluetooth]）和相机。没有蓝牙的端不显示联机入口。
 *
 * @param nearLink 星闪的权限，没有星闪的端不给。不答应也能联机，走蓝牙。
 * @param grantOnce 系统的一次答复只够连一次（鸿蒙）。加入方扫码耗时较长，改为扫到码、连接之前才问。
 */
class MobileOnlineLobby(
    override val host: OnlineLobbyHost,
    private val bluetooth: SystemPermission,
    private val camera: QrCamera,
    private val nearLink: SystemPermission? = null,
    private val grantOnce: Boolean = false,
) : OnlineLobby {

    @Composable
    override fun Content(
        state: OnlineLobbyState,
        kind: GameKind,
        ruleParam: String?,
        onSessionReady: (session: OnlineGameSession, amHost: Boolean, hostFirst: Boolean, ruleParam: String?) -> Unit,
        onCancel: () -> Unit,
        hostOptions: (@Composable () -> Unit)?,
    ) {
        val gate = rememberPermissionGate(bluetooth)
        val nearLinkGate = nearLink?.let { rememberPermissionGate(it) }

        // 点了「创建」「加入」才问蓝牙权限，单机和同屏双人碰不到；答复回来之后才真正开房、进扫码
        fun withPermission(useNearLink: Boolean, action: () -> Unit) {
            val asked = state.stage
            gate.ask { answer ->
                when {
                    state.stage != asked -> Unit
                    answer != PermissionResult.Granted -> state.fail(CoreStrings.current.lobbyBluetoothPermission)
                    nearLinkGate == null || !useNearLink -> action()
                    else -> nearLinkGate.ask { if (state.stage == asked) action() }
                }
            }
        }

        fun startHost() = withPermission(useNearLink = true) {
            state.startHost(kind, ruleParam) { session, hostFirst, rule -> onSessionReady(session, true, hostFirst, rule) }
        }
        fun startJoin() = if (grantOnce) state.beginScanning() else withPermission(useNearLink = false, state::beginScanning)
        fun join(code: String) {
            val room = OnlineQrPayload.decode(code)
            fun connect() = state.startJoinWith(code, kind) { session, hostFirst, rule -> onSessionReady(session, false, hostFirst, rule) }
            if (grantOnce && room != null) withPermission(useNearLink = room.nearLinkRevision != null, ::connect) else connect()
        }
        val cancel = {
            state.reset()
            onCancel()
        }

        AppSwitchContent(state.stage, Modifier.fillMaxSize(), label = "lobbyStage") { stage ->
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                when (stage) {
                    LobbyStage.CHOOSE -> Choose(state, hostOptions, ::startHost, ::startJoin)
                    LobbyStage.HOST_WAITING -> {
                        RoomCode(state.qrText)
                        Gap(12)
                        Waiting(state.statusText, CoreStrings.current.lobbyCancelWaiting, cancel)
                    }
                    LobbyStage.JOIN_SCANNING -> {
                        Text(CoreStrings.current.lobbyScanHostQr, style = DzhzTheme.type.title)
                        Gap(12)
                        // 切走的过场动画里还会画一会儿，那时相机要先关
                        Scanner(camera, active = state.stage == LobbyStage.JOIN_SCANNING, onCode = ::join) {
                            state.fail(CoreStrings.current.lobbyCameraOpenFailed)
                        }
                        Gap(12)
                        PillButton(CommonStrings.current.cancel, onClick = cancel, small = true)
                    }
                    LobbyStage.JOIN_CONNECTING -> Waiting(state.statusText, CommonStrings.current.cancel, cancel)
                    LobbyStage.FAILED -> ErrorState(
                        title = CoreStrings.current.lobbyConnectFailed,
                        message = state.failReason,
                        onRetry = { state.reset() },
                        compact = true,
                        secondaryAction = {
                            if (gate.result == PermissionResult.Blocked) TextLink(gate.resolveText, onClick = gate::resolve)
                            else TextLink(CommonStrings.current.back, onClick = cancel)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun Choose(state: OnlineLobbyState, hostOptions: (@Composable () -> Unit)?, onHost: () -> Unit, onJoin: () -> Unit) {
    Text(CoreStrings.current.lobbyTitle, style = DzhzTheme.type.title)
    Gap(12)
    Hint(CoreStrings.current.lobbyIntro)
    Gap(12)
    // 开房的人定规则：先后手，以及各棋自己的参数（围棋路数）
    LobbyOptionRow(CoreStrings.current.lobbyTurnOrder) {
        AppSegmentedTabs(
            tabs = listOf(CoreStrings.current.lobbyIGoFirst, CoreStrings.current.lobbyOpponentFirst),
            selectedTabIndex = if (state.hostFirst) 0 else 1,
            onTabSelected = { state.hostFirst = it == 0 },
            compact = true,
        )
    }
    if (hostOptions != null) {
        Gap(8)
        hostOptions()
    }
    Gap(12)
    EntryCard(CoreStrings.current.lobbyCreateRoom, CoreStrings.current.lobbyCreateRoomDesc, Icons.Default.QrCode2, onHost)
    Gap(8)
    EntryCard(CoreStrings.current.lobbyJoinRoom, CoreStrings.current.lobbyJoinRoomDesc, Icons.Default.QrCodeScanner, onJoin)
    Gap(8)
    Hint(CoreStrings.current.lobbyRuleNote)
}

@Composable
private fun Waiting(status: String, cancelText: String, onCancel: () -> Unit) {
    LoadingState(status, compact = true)
    Gap(12)
    PillButton(cancelText, onClick = onCancel, small = true)
}

@Composable
private fun Scanner(camera: QrCamera, active: Boolean, onCode: (String) -> Unit, onFailure: () -> Unit) {
    val gate = rememberPermissionGate(camera.permission)
    LaunchedEffect(gate) { if (gate.result == null) gate.ask() }
    when (gate.result) {
        PermissionResult.Granted, null -> Box(
            Modifier.fillMaxWidth().height(320.dp).clip(ContinuousRoundedShape(Corners.Block)).background(Color.Black),
        ) {
            if (active && gate.result != null) camera.Preview(Modifier.fillMaxSize(), onCode, onFailure)
        }
        else -> {
            Hint(CoreStrings.current.scanCameraPermission)
            Gap(8)
            PillButton(gate.resolveText, onClick = gate::resolve, small = true)
        }
    }
}

@Composable
private fun RoomCode(text: String?) {
    val matrix = remember(text) { text?.let(::qrCodeModules) }
    when {
        matrix != null -> CodePlate(text) {
            CodePicture(
                remember(matrix) { CodeDots(matrix.width, matrix.height) { x, y -> matrix[x, y] } },
                modifier = Modifier.size(220.dp).semantics { contentDescription = CoreStrings.current.lobbyQrDesc },
                quiet = 1,
            )
        }
        // 房间关掉后，过场动画里码已经没了，位置先占着
        text == null -> Box(Modifier.size(256.dp))
        else -> Text(
            CoreStrings.current.lobbyQrFailed, style = DzhzTheme.type.small,
            color = DzhzTheme.colors.danger, textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun Hint(text: String) =
    Text(text, style = DzhzTheme.type.small, color = DzhzTheme.colors.muted, textAlign = TextAlign.Center)

@Composable
private fun Gap(height: Int) = Spacer(Modifier.height(height.dp))
