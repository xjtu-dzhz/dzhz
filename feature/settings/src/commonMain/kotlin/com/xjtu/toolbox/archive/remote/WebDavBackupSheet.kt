package com.xjtu.toolbox.archive.remote

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.core.net.webdav.UrlTransportPolicy
import com.xjtu.toolbox.core.net.webdav.WebDavConfig
import com.xjtu.toolbox.platform.BackHandler
import com.xjtu.toolbox.ui.overlay.OverlayBottomSheet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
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

    var serverUrl by remember(host) { mutableStateOf("") }
    var remoteDir by remember(host) { mutableStateOf(WebDavSyncRecord.DEFAULT_REMOTE_DIR) }
    var username by remember(host) { mutableStateOf("") }
    var password by remember(host) { mutableStateOf("") }
    var activeJob by remember(host) { mutableStateOf<Job?>(null) }
    var busy by remember(host) { mutableStateOf(false) }
    var busyLabel by remember(host) { mutableStateOf("") }
    var status by remember(host) { mutableStateOf<BackupStatus?>(null) }
    var autoSyncTick by remember(host) { mutableIntStateOf(0) }

    LaunchedEffect(show, host) {
        if (!show) return@LaunchedEffect
        // 抽屉关闭不会取消进行中的请求，重开时保留运行态与表单快照避免并发操作。
        if (activeJob?.isActive == true) {
            busy = true
            return@LaunchedEffect
        }
        val loaded = host.store.load()
        serverUrl = loaded.serverUrl
        remoteDir = formatRemoteDirForInput(loaded.remoteDir)
        username = loaded.username
        password = loaded.password
        status = null
        busy = false
        busyLabel = ""
        autoSyncTick++
    }

    val isBusy = busy || activeJob?.isActive == true
    val urlPolicy = remember(serverUrl) { evaluateServerUrl(serverUrl) }
    val blockedPublicHttp = urlPolicy.policy == UrlTransportPolicy.INSECURE_PUBLIC_HTTP
    val canOperate = !isBusy && serverUrl.isNotBlank() && urlPolicy.valid && !blockedPublicHttp
    val hasDraft = serverUrl.isNotBlank() || username.isNotBlank() || password.isNotBlank()
    val canClear = !isBusy && (hasDraft || host.store.isConfigured())
    val autoSyncState = remember(host, autoSyncTick) { host.store.loadAutoSyncState() }
    val destinationTested = remember(host, autoSyncTick) { host.store.isCurrentDestinationTested() }
    val canUndo = remember(host, autoSyncTick) { host.syncEngine?.canUndoLastSync() == true }

    val applySaved: (Pair<String, String>) -> Unit = { (url, dir) ->
        serverUrl = url
        remoteDir = formatRemoteDirForInput(dir)
        autoSyncTick++
        onConfigChanged()
    }
    val launchTask: (String, suspend () -> BackupStatus?) -> Unit = { label, block ->
        busy = true
        busyLabel = label
        status = null
        var job: Job? = null
        job = scope.launch {
            try {
                status = block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                status = BackupStatus(errorTextOf(e), BackupStatusTone.DANGER)
            } finally {
                busy = false
                busyLabel = ""
                autoSyncTick++
                if (activeJob === job) activeJob = null
            }
        }
        if (job.isActive) activeJob = job
    }
    val runAction: (String, suspend (RemoteBackupChannel, WebDavConfig) -> BackupStatus?) -> Unit = { label, block ->
        if (!isBusy) {
            saveValidatedConfig(host.store, serverUrl, remoteDir, username, password).onSuccess { saved ->
                applySaved(saved)
                val snapshot = host.store.toWebDavConfig()
                val channel = host.channel
                launchTask(label) { block(channel, snapshot) }
            }.onFailure { status = BackupStatus(errorTextOf(it), BackupStatusTone.DANGER) }
        }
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
                serverUrl, remoteDir, username, password, enabled = !isBusy,
                onServerUrl = { serverUrl = it; status = null },
                onRemoteDir = { remoteDir = it; status = null },
                onUsername = { username = it; status = null },
                onPassword = { password = it; status = null },
            )
            TransportPolicyNotice(urlPolicy, serverUrl, remoteDir)
            WebDavNotices(host.platformNotice, host.persistCredentialsSupported)
            if (host.syncEngine != null) {
                WebDavAutoSyncSection(
                    state = autoSyncState,
                    destinationTested = destinationTested,
                    formFactor = host.formFactor,
                    supportsWifiOnly = host.supportsWifiOnlyConstraint,
                    canOperate = canOperate,
                    isBusy = isBusy,
                    canUndo = canUndo,
                    onOptionsChange = { next ->
                        host.store.saveAutoSyncOptions(next)
                        autoSyncTick++
                        host.onAutoSyncConfigChanged(next)
                    },
                    onSyncNow = { force ->
                        runAction(if (force) "正在确认并继续同步…" else "正在同步…") { _, _ ->
                            performSyncNow(host, force = force) { autoSyncTick++ }
                        }
                    },
                    onUndoLastSync = {
                        if (!isBusy) launchTask("正在撤销上次自动同步…") {
                            performUndoSync(host) { autoSyncTick++ }
                        }
                    },
                    onCopyProfileFrom = { slot ->
                        runAction("正在从${formFactorLabel(slot)}复制布局…") { _, _ ->
                            performCopyProfile(host, slot) { autoSyncTick++ }
                        }
                    },
                )
            }
            WebDavStatusRow(isBusy, busyLabel, status)
            WebDavActions(
                canOperate = canOperate,
                canClear = canClear,
                onSave = {
                    if (!isBusy) {
                        saveValidatedConfig(host.store, serverUrl, remoteDir, username, password)
                            .onSuccess {
                                applySaved(it)
                                status = BackupStatus("已保存 WebDAV 配置", BackupStatusTone.SUCCESS)
                            }
                            .onFailure { status = BackupStatus(errorTextOf(it), BackupStatusTone.DANGER) }
                    }
                },
                onTest = {
                    runAction("正在测试连接…") { channel, snapshot ->
                        performConnectionTest(channel, snapshot, host.store)
                    }
                },
                onUpload = {
                    runAction("正在导出并上传备份…") { channel, snapshot ->
                        performUpload(host, onConfigChanged, { busyLabel = it }, snapshot, channel)
                    }
                },
                onPull = {
                    runAction("正在拉取远端备份…") { channel, snapshot ->
                        performPull(channel, onArchiveDownloaded, { busyLabel = it }, snapshot, host.syncEngine)
                    }
                },
                onClear = {
                    if (!isBusy) {
                        host.store.clear()
                        serverUrl = ""
                        remoteDir = WebDavSyncRecord.DEFAULT_REMOTE_DIR
                        username = ""
                        password = ""
                        autoSyncTick++
                        onConfigChanged()
                        status = BackupStatus("已清除 WebDAV 配置", BackupStatusTone.INFO)
                    }
                },
            )
            Spacer(Modifier.height(8.dp))
        }
    }
}
