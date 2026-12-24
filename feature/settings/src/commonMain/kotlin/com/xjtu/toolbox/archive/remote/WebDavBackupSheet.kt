package com.xjtu.toolbox.archive.remote

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.core.net.webdav.UrlTransportPolicy
import com.xjtu.toolbox.platform.BackHandler
import com.xjtu.toolbox.ui.components.appDangerTextButtonColors
import com.xjtu.toolbox.ui.components.appTonalTextButtonColors
import com.xjtu.toolbox.ui.overlay.OverlayBottomSheet
import com.xjtu.toolbox.ui.sensitive
import com.xjtu.toolbox.ui.theme.SemanticColor
import com.xjtu.toolbox.ui.theme.SemanticColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** WebDAV 云端备份配置与同步操作抽屉。 */
@Composable
fun WebDavBackupSheet(
    show: Boolean,
    host: RemoteBackupHost,
    scope: CoroutineScope,
    onConfigChanged: () -> Unit,
    onArchiveDownloaded: suspend (ByteArray) -> String?,
    onDismiss: () -> Unit,
) {
    BackHandler(enabled = show) { onDismiss() }

    var serverUrl by remember { mutableStateOf("") }
    var remoteDir by remember { mutableStateOf(WebDavSyncRecord.DEFAULT_REMOTE_DIR) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var busyLabel by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<BackupStatus?>(null) }

    LaunchedEffect(show, host) {
        if (!show) return@LaunchedEffect
        val loaded = host.store.load()
        serverUrl = loaded.serverUrl
        remoteDir = loaded.remoteDir
        username = loaded.username
        password = loaded.password
        status = null
        busy = false
        busyLabel = ""
    }

    val urlPolicy = remember(serverUrl) { evaluateServerUrl(serverUrl) }
    val blockedPublicHttp = urlPolicy.policy == UrlTransportPolicy.INSECURE_PUBLIC_HTTP
    val canOperate = !busy && serverUrl.isNotBlank() && urlPolicy.valid && !blockedPublicHttp
    val canClear = !busy && (
        serverUrl.isNotBlank() || username.isNotBlank() || password.isNotBlank() || host.store.isConfigured()
        )

    val applySaved: (Pair<String, String>) -> Unit = { (url, dir) ->
        serverUrl = url
        remoteDir = dir
        onConfigChanged()
    }
    val runAction: (String, suspend () -> BackupStatus?) -> Unit = { label, block ->
        saveValidatedConfig(host.store, serverUrl, remoteDir, username, password).onSuccess { saved ->
            applySaved(saved)
            busy = true
            busyLabel = label
            status = null
            scope.launch {
                try {
                    status = block()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    status = BackupStatus(errorTextOf(e), BackupStatusTone.DANGER)
                } finally {
                    busy = false
                    busyLabel = ""
                }
            }
        }.onFailure { status = BackupStatus(errorTextOf(it), BackupStatusTone.DANGER) }
    }

    OverlayBottomSheet(
        show = show,
        title = "WebDAV 云端备份",
        insideMargin = DpSize(0.dp, 0.dp),
        backgroundColor = MiuixTheme.colorScheme.surface,
        onDismissRequest = onDismiss,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            WebDavFormFields(
                serverUrl, remoteDir, username, password, enabled = !busy,
                onServerUrl = { serverUrl = it; status = null },
                onRemoteDir = { remoteDir = it; status = null },
                onUsername = { username = it; status = null },
                onPassword = { password = it; status = null },
            )
            TransportPolicyNotice(urlPolicy)
            WebDavNotices(host.platformNotice, host.persistCredentialsSupported)
            WebDavStatusRow(busy, busyLabel, status)
            WebDavActions(
                canOperate = canOperate,
                canClear = canClear,
                onSave = {
                    saveValidatedConfig(host.store, serverUrl, remoteDir, username, password)
                        .onSuccess {
                            applySaved(it)
                            status = BackupStatus("已保存 WebDAV 配置", BackupStatusTone.SUCCESS)
                        }
                        .onFailure { status = BackupStatus(errorTextOf(it), BackupStatusTone.DANGER) }
                },
                onTest = { runAction("正在测试连接…") { performConnectionTest(host.channel) } },
                onUpload = { runAction("正在导出并上传备份…") { performUpload(host, onConfigChanged) { busyLabel = it } } },
                onPull = { runAction("正在拉取远端备份…") { performPull(host.channel, onArchiveDownloaded) { busyLabel = it } } },
                onClear = {
                    host.store.clear()
                    serverUrl = ""
                    remoteDir = WebDavSyncRecord.DEFAULT_REMOTE_DIR
                    username = ""
                    password = ""
                    onConfigChanged()
                    status = BackupStatus("已清除 WebDAV 配置", BackupStatusTone.INFO)
                },
            )
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun WebDavFormFields(
    serverUrl: String, remoteDir: String, username: String, password: String, enabled: Boolean,
    onServerUrl: (String) -> Unit, onRemoteDir: (String) -> Unit,
    onUsername: (String) -> Unit, onPassword: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TextField(
            value = serverUrl, onValueChange = onServerUrl, label = "服务器地址（https://...）",
            singleLine = true, enabled = enabled, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
        )
        TextField(
            value = remoteDir, onValueChange = onRemoteDir, label = "远端目录（默认 dzhz-backup）",
            singleLine = true, enabled = enabled, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        )
        TextField(
            value = username, onValueChange = onUsername, label = "用户名",
            singleLine = true, enabled = enabled, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        )
        TextField(
            value = password, onValueChange = onPassword, label = "密码 / 应用专用密码",
            singleLine = true, enabled = enabled, modifier = Modifier.fillMaxWidth().sensitive(),
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
        )
    }
}

@Composable
private fun TransportPolicyNotice(state: UrlPolicyState) {
    if (state.blank) return
    val colors = SemanticColors.current
    val (text, color) = when {
        !state.valid -> "地址格式不正确：${state.error ?: "请填写完整 URL"}" to colors.danger
        state.policy == UrlTransportPolicy.HTTPS -> "HTTPS 加密传输" to colors.success
        state.policy == UrlTransportPolicy.LOCAL_HTTP ->
            "局域网明文 HTTP：仅在可信内网使用，Android/浏览器默认可能拦截" to colors.warning
        else -> "非局域网地址必须使用 HTTPS，已禁止明文上传/下载" to colors.danger
    }
    NoticeBanner(text, color)
}

@Composable
private fun WebDavNotices(platformNotice: String?, persistCredentialsSupported: Boolean) {
    val colors = SemanticColors.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!platformNotice.isNullOrBlank()) NoticeBanner(platformNotice, colors.info)
        if (!persistCredentialsSupported) {
            NoticeBanner("当前平台密码仅本次会话有效，刷新后需重新输入", colors.warning)
        }
        NoticeBanner("默认不包含校园账号密码、Cookie、会话令牌与 AI API Key", colors.info)
    }
}

@Composable
private fun WebDavStatusRow(busy: Boolean, busyLabel: String, status: BackupStatus?) {
    if (busy) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CircularProgressIndicator(size = 16.dp, strokeWidth = 2.dp)
            Text(
                text = busyLabel.ifBlank { "正在处理…" },
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
        return
    }
    val current = status ?: return
    val colors = SemanticColors.current
    val tint = when (current.tone) {
        BackupStatusTone.INFO -> colors.info
        BackupStatusTone.SUCCESS -> colors.success
        BackupStatusTone.WARNING -> colors.warning
        BackupStatusTone.DANGER -> colors.danger
    }
    NoticeBanner(current.message, tint)
}

@Composable
private fun NoticeBanner(text: String, semanticColor: SemanticColor) {
    Text(
        text = text,
        style = MiuixTheme.textStyles.footnote1,
        color = semanticColor.foreground,
        modifier = Modifier.fillMaxWidth().background(semanticColor.container, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

@Composable
private fun WebDavActions(
    canOperate: Boolean, canClear: Boolean,
    onSave: () -> Unit, onTest: () -> Unit, onUpload: () -> Unit, onPull: () -> Unit, onClear: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton(text = "保存配置", onClick = onSave, modifier = Modifier.weight(1f), enabled = canOperate, colors = appTonalTextButtonColors())
            TextButton(text = "测试连接", onClick = onTest, modifier = Modifier.weight(1f), enabled = canOperate, colors = appTonalTextButtonColors())
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton(text = "上传备份", onClick = onUpload, modifier = Modifier.weight(1f), enabled = canOperate, colors = ButtonDefaults.textButtonColorsPrimary())
            TextButton(text = "拉取恢复", onClick = onPull, modifier = Modifier.weight(1f), enabled = canOperate, colors = appTonalTextButtonColors())
        }
        TextButton(text = "清除配置", onClick = onClear, modifier = Modifier.fillMaxWidth(), enabled = canClear, colors = appDangerTextButtonColors())
    }
}
