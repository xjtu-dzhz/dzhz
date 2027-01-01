package com.xjtu.toolbox.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.data.l10n.DataStrings
import com.xjtu.toolbox.library.LibraryFocus
import com.xjtu.toolbox.library.focusTarget
import com.xjtu.toolbox.library.parseLibrarySeatQr
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.network.l10n.NetworkStrings
import com.xjtu.toolbox.qrlogin.CasQrLogin
import com.xjtu.toolbox.ui.l10n.CommonStrings
import io.github.dzhz.ui.controls.Icon
import io.github.dzhz.ui.controls.NamePlate
import io.github.dzhz.ui.controls.PillButton
import io.github.dzhz.ui.controls.Text
import io.github.dzhz.ui.feedback.ErrorState
import io.github.dzhz.ui.feedback.ThemedLoader
import io.github.dzhz.ui.glass.GlassPageTopAppBar
import io.github.dzhz.ui.glass.GlassToolbarActionButton
import io.github.dzhz.ui.media.ScanFrame
import io.github.dzhz.ui.motion.DrawCheckmark
import io.github.dzhz.ui.motion.enterOnce
import io.github.dzhz.ui.overlay.DialogButtons
import io.github.dzhz.ui.overlay.FullScreenOverlay
import io.github.dzhz.ui.surface.SolidCard
import io.github.dzhz.ui.theme.DzhzTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private sealed class QrScanUiState {
    data object NeedPermission : QrScanUiState()
    data object PermissionDenied : QrScanUiState()
    data object Scanning : QrScanUiState()
    data object Routing : QrScanUiState()
    data class Notifying(val scanned: String) : QrScanUiState()
    data class Confirm(val scan: CasQrLogin.Result.Scanned) : QrScanUiState()
    data object Authorizing : QrScanUiState()
    data object Success : QrScanUiState()
    data class Error(
        val title: String,
        val message: String,
        val canRescan: Boolean,
        val recheckPermission: Boolean = false,
    ) : QrScanUiState()
}

/**
 * 移动端 / Ktor 扫一扫页：统一身份认证电脑端登录码，或图书馆桌面座位码。
 * 状态机与 Android 的 `QrLoginScreen` 对齐，相机授权、预览和系统栏外观全部交给 [context.platform.qrCamera]。
 */
@Composable
internal fun KtorQrScanPage(context: KtorPageContext) {
    FullScreenOverlay {
        KtorQrScanContent(context)
    }
}

@Composable
private fun KtorQrScanContent(context: KtorPageContext) {
    val camera = context.platform.qrCamera
    val workspace = context.workspace
    val scope = rememberCoroutineScope()
    val dataStrings = DataStrings.current
    val commonStrings = CommonStrings.current
    val networkStrings = NetworkStrings.current

    val accountLabel = remember(workspace.nickname, workspace.accountId, context.isDemo) {
        if (context.isDemo) return@remember null
        val nick = workspace.nickname?.takeIf { it.isNotBlank() }
        val user = workspace.accountId.takeIf { it.isNotBlank() }
        when {
            nick != null && user != null -> "$nick · $user"
            else -> nick ?: user
        }
    }

    var state by remember { mutableStateOf<QrScanUiState>(QrScanUiState.NeedPermission) }

    if (state is QrScanUiState.NeedPermission) {
        camera.RequestPermission { granted ->
            if (state is QrScanUiState.NeedPermission) {
                state = if (granted) QrScanUiState.Scanning else QrScanUiState.PermissionDenied
            }
        }
    }

    fun toError(result: CasQrLogin.Result): QrScanUiState.Error = when (result) {
        is CasQrLogin.Result.Invalid -> QrScanUiState.Error(
            title = dataStrings.ktorQrCannotLogin,
            message = result.reason,
            canRescan = true,
        )
        is CasQrLogin.Result.Expired -> QrScanUiState.Error(
            title = dataStrings.ktorQrCannotLogin,
            message = result.detail,
            canRescan = true,
        )
        is CasQrLogin.Result.Failed -> QrScanUiState.Error(
            title = dataStrings.ktorQrCannotLogin,
            message = result.detail,
            canRescan = true,
        )
        else -> QrScanUiState.Error(
            title = dataStrings.ktorQrCannotLogin,
            message = dataStrings.ktorQrActionIncomplete,
            canRescan = true,
        )
    }

    fun onDecoded(scanned: String) {
        if (state !is QrScanUiState.Scanning) return

        parseLibrarySeatQr(scanned)?.let { qr ->
            state = QrScanUiState.Routing
            LibraryFocus.request(qr.focusTarget())
            val alreadyOnLibrary = context.navigator.backStack.dropLast(1).lastOrNull() == AppRoute.Library
            context.back()
            if (!alreadyOnLibrary) context.open(AppRoute.Library)
            return
        }

        if (!CasQrLogin.isXjtuQrLogin(scanned)) {
            state = QrScanUiState.Error(
                title = dataStrings.ktorQrUnrecognizedTitle,
                message = dataStrings.ktorQrUnrecognized,
                canRescan = true,
            )
            return
        }

        if (context.isDemo) {
            state = QrScanUiState.Error(
                title = dataStrings.ktorQrCannotLogin,
                message = dataStrings.ktorQrDemoUnsupported,
                canRescan = true,
            )
            return
        }

        if (!workspace.isCurrent()) {
            state = QrScanUiState.Error(
                title = dataStrings.ktorQrCannotLogin,
                message = dataStrings.ktorAccountSwitched,
                canRescan = false,
            )
            return
        }

        state = QrScanUiState.Notifying(scanned)
        scope.launch {
            val result = try {
                CasQrLogin.markScanned(
                    workspace.accounts.qrTransport(workspace.epoch, workspace.accountId),
                    scanned,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CasQrLogin.Result.Failed(context.platform.errorMessage(e, dataStrings.ktorActionFailedRetry))
            }
            state = when (result) {
                is CasQrLogin.Result.Scanned -> QrScanUiState.Confirm(result)
                else -> toError(result)
            }
        }
    }

    fun runAuthorize(scan: CasQrLogin.Result.Scanned) {
        if (state !is QrScanUiState.Confirm) return
        if (context.isDemo || !workspace.isCurrent()) {
            state = QrScanUiState.Error(
                title = dataStrings.ktorQrCannotLogin,
                message = if (context.isDemo) dataStrings.ktorQrDemoUnsupported else dataStrings.ktorAccountSwitched,
                canRescan = context.isDemo,
            )
            return
        }
        state = QrScanUiState.Authorizing
        scope.launch {
            val result = try {
                scan.confirm()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CasQrLogin.Result.Failed(context.platform.errorMessage(e, dataStrings.ktorActionFailedRetry))
            }
            state = when (result) {
                is CasQrLogin.Result.Success -> QrScanUiState.Success
                else -> toError(result)
            }
        }
    }

    val scanning = state is QrScanUiState.Scanning
    camera.NavigationAppearance(scanning)

    Box(
        Modifier
            .fillMaxSize()
            .background(if (scanning) Color.Black else DzhzTheme.colors.card),
    ) {
        if (scanning) {
            KtorQrScannerBackdrop(
                onResult = ::onDecoded,
                onFailure = {
                    if (state is QrScanUiState.Scanning) {
                        state = QrScanUiState.Error(
                            title = dataStrings.ktorCameraOpenFailed,
                            message = dataStrings.ktorCameraPermissionRetry,
                            canRescan = true,
                            recheckPermission = true,
                        )
                    }
                },
                camera = camera,
            )
        }

        Column(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().background(DzhzTheme.colors.card)) {
                GlassPageTopAppBar(
                    title = dataStrings.ktorPageQrScan,
                    color = DzhzTheme.colors.card,
                    titleColor = DzhzTheme.colors.ink,
                    pinned = true,
                    navigationIcon = {
                        GlassToolbarActionButton(onClick = context.back) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = commonStrings.back,
                                tint = DzhzTheme.colors.ink,
                            )
                        }
                    },
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.navigationBars),
            ) {
                when (val s = state) {
                    is QrScanUiState.Scanning, is QrScanUiState.Routing -> Unit

                    is QrScanUiState.NeedPermission -> QrCenterCard {
                        ThemedLoader()
                        Spacer(Modifier.height(16.dp))
                        Text(dataStrings.ktorCameraPermissionRequesting, color = DzhzTheme.colors.ink)
                    }

                    is QrScanUiState.PermissionDenied -> QrCenterCard {
                        ErrorState(
                            message = dataStrings.ktorCameraPermissionRetry,
                            title = dataStrings.ktorCameraOpenFailed,
                            compact = true,
                            secondaryAction = {
                                DialogButtons(
                                    confirm = dataStrings.ktorQrReauthorize,
                                    onConfirm = { state = QrScanUiState.NeedPermission },
                                    cancel = commonStrings.back,
                                    onCancel = context.back,
                                )
                            },
                        )
                    }

                    is QrScanUiState.Notifying -> QrCenterCard {
                        ThemedLoader()
                        Spacer(Modifier.height(16.dp))
                        Text(dataStrings.ktorQrNotifyingPc, color = DzhzTheme.colors.ink)
                    }

                    is QrScanUiState.Confirm -> QrCenterCard {
                        Icon(
                            Icons.Filled.QrCodeScanner,
                            contentDescription = null,
                            tint = DzhzTheme.colors.accent,
                            modifier = Modifier.size(56.dp),
                        )
                        Spacer(Modifier.height(16.dp))
                        Text(
                            dataStrings.ktorQrConfirmLogin,
                            fontWeight = FontWeight.Bold,
                            color = DzhzTheme.colors.ink,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            dataStrings.ktorQrConfirmLoginDesc(networkStrings.qrLoginAction),
                            textAlign = TextAlign.Center,
                            color = DzhzTheme.colors.muted,
                        )
                        accountLabel?.let { label ->
                            Spacer(Modifier.height(12.dp))
                            NamePlate(label)
                        }
                        Spacer(Modifier.height(20.dp))
                        PillButton(
                            text = dataStrings.ktorQrConfirmLogin,
                            onClick = { runAuthorize(s.scan) },
                            modifier = Modifier.fillMaxWidth(),
                            primary = true,
                        )
                        Spacer(Modifier.height(8.dp))
                        PillButton(
                            text = commonStrings.cancel,
                            onClick = { state = QrScanUiState.Scanning },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    is QrScanUiState.Authorizing -> QrCenterCard {
                        ThemedLoader()
                        Spacer(Modifier.height(16.dp))
                        Text(dataStrings.ktorQrAuthorizing, color = DzhzTheme.colors.ink)
                    }

                    is QrScanUiState.Success -> QrCenterCard {
                        LaunchedEffect(Unit) {
                            delay(1600)
                            context.back()
                        }
                        DrawCheckmark(size = 72.dp)
                        Spacer(Modifier.height(16.dp))
                        Text(
                            dataStrings.ktorQrLoginSuccess,
                            fontWeight = FontWeight.Bold,
                            color = DzhzTheme.colors.ink,
                            modifier = Modifier.enterOnce(),
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            dataStrings.ktorQrPcLoginDone,
                            color = DzhzTheme.colors.muted,
                            modifier = Modifier.enterOnce(),
                        )
                        Spacer(Modifier.height(20.dp))
                        PillButton(
                            text = dataStrings.ktorQrDone,
                            onClick = context.back,
                            modifier = Modifier.fillMaxWidth(),
                            primary = true,
                        )
                    }

                    is QrScanUiState.Error -> QrCenterCard {
                        ErrorState(
                            message = s.message,
                            title = s.title,
                            compact = true,
                            secondaryAction = {
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    PillButton(commonStrings.back, context.back, Modifier.weight(1f))
                                    if (s.canRescan) {
                                        PillButton(
                                            text = dataStrings.ktorQrRescan,
                                            onClick = {
                                                state = if (s.recheckPermission) QrScanUiState.NeedPermission
                                                else QrScanUiState.Scanning
                                            },
                                            modifier = Modifier.weight(1f),
                                            primary = true,
                                        )
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun KtorQrScannerBackdrop(
    camera: com.xjtu.toolbox.qrlogin.QrCamera,
    onResult: (String) -> Unit,
    onFailure: () -> Unit,
) {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        camera.Preview(
            modifier = Modifier.fillMaxSize(),
            onResult = onResult,
            onFailure = onFailure,
        )
        ScanFrame(hint = DataStrings.current.ktorQrScanHint)
    }
}

@Composable
private fun QrCenterCard(content: @Composable ColumnScope.() -> Unit) {
    Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        SolidCard(Modifier.fillMaxWidth(), color = DzhzTheme.colors.page) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                content = content,
            )
        }
    }
}
