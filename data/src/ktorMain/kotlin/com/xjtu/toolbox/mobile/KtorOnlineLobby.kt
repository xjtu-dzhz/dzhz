package com.xjtu.toolbox.mobile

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.data.l10n.DataStrings
import com.xjtu.toolbox.game.net.GameKind
import com.xjtu.toolbox.game.net.LobbyOptionRow
import com.xjtu.toolbox.game.net.LobbyStage
import com.xjtu.toolbox.game.net.MobileBleLobbyHost
import com.xjtu.toolbox.game.net.OnlineGameSession
import com.xjtu.toolbox.game.net.OnlineLobby
import com.xjtu.toolbox.game.net.OnlineLobbyHost
import com.xjtu.toolbox.game.net.OnlineLobbyState
import com.xjtu.toolbox.game.net.OnlineQrPayload
import com.xjtu.toolbox.platform.CodeMatrix
import com.xjtu.toolbox.platform.qrCodeModules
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
import io.github.dzhz.ui.theme.DzhzTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 记住一个纯 KMP 的联机大厅实现：传输复用 [MobileBleLobbyHost]（蓝牙优先、可选星闪），
 * 扫码复用 [KtorMobilePlatform.qrCamera]，二维码渲染复用跨平台 [qrCodeModules] + [CodePlate]。
 *
 * 传输句柄只在调用方页面离开时关闭，避免大厅切到对局棋盘时误断正在使用的连接。
 */
@Composable
internal fun rememberKtorOnlineLobby(platform: KtorMobilePlatform): OnlineLobby {
    val bleHandle = remember(platform) { platform.game.createBleGatt() }
    val nearLinkHandle = remember(platform) { platform.game.createNearLink() }
    val lobby = remember(platform, bleHandle, nearLinkHandle) {
        KtorOnlineLobby(
            qrCamera = platform.qrCamera,
            bleHandle = bleHandle,
            nearLinkHandle = nearLinkHandle,
        )
    }
    DisposableEffect(bleHandle, nearLinkHandle) {
        onDispose {
            nearLinkHandle.close()
            bleHandle.close()
        }
    }
    return lobby
}

private class KtorOnlineLobby(
    private val qrCamera: QrCamera,
    private val bleHandle: KtorBleTransportHandle,
    private val nearLinkHandle: KtorBleTransportHandle,
) : OnlineLobby {
    override val host: OnlineLobbyHost = MobileBleLobbyHost(
        ble = bleHandle.gatt,
        nearLink = { nearLinkHandle.gatt },
    )

    @Composable
    override fun Content(
        state: OnlineLobbyState,
        kind: GameKind,
        ruleParam: String?,
        onSessionReady: (session: OnlineGameSession, amHost: Boolean, hostFirst: Boolean, ruleParam: String?) -> Unit,
        onCancel: () -> Unit,
        hostOptions: (@Composable () -> Unit)?,
    ) {
        KtorOnlineLobbyContent(
            state = state,
            kind = kind,
            ruleParam = ruleParam,
            qrCamera = qrCamera,
            bleHandle = bleHandle,
            nearLinkHandle = nearLinkHandle,
            onSessionReady = onSessionReady,
            onCancel = onCancel,
            hostOptions = hostOptions,
        )
    }
}

@Composable
private fun KtorOnlineLobbyContent(
    state: OnlineLobbyState,
    kind: GameKind,
    ruleParam: String?,
    qrCamera: QrCamera,
    bleHandle: KtorBleTransportHandle,
    nearLinkHandle: KtorBleTransportHandle,
    onSessionReady: (session: OnlineGameSession, amHost: Boolean, hostFirst: Boolean, ruleParam: String?) -> Unit,
    onCancel: () -> Unit,
    hostOptions: (@Composable () -> Unit)?,
) {
    val scope = rememberCoroutineScope()
    val dataStrings = DataStrings.current
    val commonStrings = CommonStrings.current
    var pendingAction by remember { mutableStateOf(false) }
    var cameraGranted by remember { mutableStateOf<Boolean?>(null) }
    var cameraFailed by remember { mutableStateOf(false) }

    qrCamera.NavigationAppearance(state.stage == LobbyStage.JOIN_SCANNING)

    LaunchedEffect(state.stage) {
        if (state.stage != LobbyStage.JOIN_SCANNING) {
            cameraFailed = false
        }
    }

    fun startHost() {
        if (pendingAction) return
        pendingAction = true
        scope.launch {
            try {
                // 单次授权租约会在 advertise/connect 时消费，开房前现场申请。
                requestPermissionSafe(bleHandle)
                requestPermissionSafe(nearLinkHandle)
                state.startHost(kind, ruleParam) { session, hostFirst, rule ->
                    onSessionReady(session, true, hostFirst, rule)
                }
            } finally {
                pendingAction = false
            }
        }
    }

    fun beginJoinScan() {
        if (pendingAction) return
        pendingAction = true
        scope.launch {
            try {
                val bleGranted = requestPermissionSafe(bleHandle)
                if (!bleGranted) {
                    state.fail(state.host.hostFailureReason())
                    return@launch
                }
                cameraFailed = false
                cameraGranted = null
                state.beginScanning()
            } finally {
                pendingAction = false
            }
        }
    }

    fun startJoinWith(scanned: String) {
        if (state.stage != LobbyStage.JOIN_SCANNING || pendingAction) return
        val payload = OnlineQrPayload.decode(scanned)
        if (payload == null) {
            state.startJoinWith(scanned, kind) { _, _, _ -> }
            return
        }
        pendingAction = true
        scope.launch {
            try {
                // 扫码耗时较长，连接前重新刷新一次蓝牙（及可选星闪）租约。
                requestPermissionSafe(bleHandle)
                if (payload.nearLinkRevision != null) {
                    requestPermissionSafe(nearLinkHandle)
                }
                if (state.stage == LobbyStage.JOIN_SCANNING) {
                    state.startJoinWith(scanned, kind) { session, hostFirst, rule ->
                        onSessionReady(session, false, hostFirst, rule)
                    }
                }
            } finally {
                pendingAction = false
            }
        }
    }

    val cancel = {
        state.reset()
        nearLinkHandle.close()
        bleHandle.close()
        onCancel()
    }

    AppSwitchContent(state.stage, Modifier.fillMaxSize(), label = "ktorLobbyStage") { stage ->
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            when (stage) {
                LobbyStage.CHOOSE -> {
                    Text(dataStrings.ktorLobbyTitle, style = DzhzTheme.type.title)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        dataStrings.ktorLobbyIntro,
                        style = DzhzTheme.type.small,
                        color = DzhzTheme.colors.muted,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(12.dp))
                    LobbyOptionRow(dataStrings.ktorLobbyTurnOrder) {
                        AppSegmentedTabs(
                            tabs = listOf(dataStrings.ktorLobbyIGoFirst, dataStrings.ktorLobbyOpponentFirst),
                            selectedTabIndex = if (state.hostFirst) 0 else 1,
                            onTabSelected = { state.hostFirst = it == 0 },
                            compact = true,
                        )
                    }
                    hostOptions?.let {
                        Spacer(Modifier.height(8.dp))
                        it()
                    }
                    Spacer(Modifier.height(12.dp))
                    EntryCard(
                        title = dataStrings.ktorLobbyCreateRoom,
                        summary = dataStrings.ktorLobbyCreateRoomDesc,
                        icon = Icons.Filled.QrCode2,
                        onClick = ::startHost,
                    )
                    Spacer(Modifier.height(8.dp))
                    EntryCard(
                        title = dataStrings.ktorLobbyJoinRoom,
                        summary = dataStrings.ktorLobbyJoinRoomDesc,
                        icon = Icons.Filled.QrCodeScanner,
                        onClick = ::beginJoinScan,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        dataStrings.ktorLobbyRuleNote,
                        style = DzhzTheme.type.note,
                        color = DzhzTheme.colors.muted,
                        textAlign = TextAlign.Center,
                    )
                }

                LobbyStage.HOST_WAITING -> {
                    KtorHostQrCard(state.qrText)
                    Spacer(Modifier.height(12.dp))
                    LoadingState(state.statusText, compact = true)
                    Spacer(Modifier.height(12.dp))
                    PillButton(text = dataStrings.ktorLobbyCancelWait, onClick = cancel, small = true)
                }

                LobbyStage.JOIN_SCANNING -> {
                    Text(dataStrings.ktorLobbyScanHost, style = DzhzTheme.type.title)
                    Spacer(Modifier.height(12.dp))
                    when {
                        cameraGranted == true && !cameraFailed -> Box(
                            Modifier
                                .fillMaxWidth()
                                .height(320.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.Black),
                        ) {
                            qrCamera.Preview(
                                modifier = Modifier.fillMaxSize(),
                                onResult = ::startJoinWith,
                                onFailure = { cameraFailed = true },
                            )
                        }

                        cameraGranted == false || cameraFailed -> ErrorState(
                            title = dataStrings.ktorCameraOpenFailed,
                            message = dataStrings.ktorCameraPermissionRetry,
                            onRetry = {
                                cameraFailed = false
                                cameraGranted = null
                            },
                            compact = true,
                        )

                        else -> {
                            qrCamera.RequestPermission { granted -> cameraGranted = granted }
                            LoadingState(dataStrings.ktorCameraPermissionRequesting, compact = true)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    PillButton(text = commonStrings.cancel, onClick = cancel, small = true)
                }

                LobbyStage.JOIN_CONNECTING -> {
                    LoadingState(state.statusText, compact = true)
                    Spacer(Modifier.height(12.dp))
                    PillButton(text = commonStrings.cancel, onClick = cancel, small = true)
                }

                LobbyStage.FAILED -> {
                    ErrorState(
                        title = dataStrings.ktorLobbyConnectFailed,
                        message = state.failReason,
                        onRetry = { state.reset() },
                        compact = true,
                        secondaryAction = { TextLink(text = commonStrings.back, onClick = cancel) },
                    )
                }
            }
        }
    }
}

@Composable
private fun KtorHostQrCard(qrText: String?) {
    var matrix by remember(qrText) { mutableStateOf<CodeMatrix?>(null) }
    var failed by remember(qrText) { mutableStateOf(false) }

    LaunchedEffect(qrText) {
        val text = qrText ?: return@LaunchedEffect
        failed = false
        matrix = null
        val encoded = withContext(Dispatchers.Default) { qrCodeModules(text) }
        if (encoded == null) failed = true else matrix = encoded
    }

    when {
        failed -> Text(
            DataStrings.current.ktorLobbyQrFailed,
            style = DzhzTheme.type.small,
            color = DzhzTheme.colors.danger,
            textAlign = TextAlign.Center,
        )
        matrix != null -> {
            val dots = remember(matrix) {
                val m = matrix!!
                CodeDots(m.width, m.height) { x, y -> m[x, y] }
            }
            CodePlate(qrText) {
                CodePicture(dots, Modifier.size(220.dp), quiet = 1)
            }
        }
        else -> Box(Modifier.size(256.dp), Alignment.Center) {
            LoadingState(message = null, compact = true)
        }
    }
}

private suspend fun requestPermissionSafe(handle: KtorBleTransportHandle): Boolean = try {
    handle.requestPermission()
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    false
}
