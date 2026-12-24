package com.xjtu.toolbox.archive.remote

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.xjtu.toolbox.archive.ArchiveImportDialog
import com.xjtu.toolbox.archive.ArchiveImportMode
import com.xjtu.toolbox.archive.ArchiveImportPlan
import com.xjtu.toolbox.archive.ArchiveImportPrompt
import com.xjtu.toolbox.archive.ArchivePlanOutcome
import com.xjtu.toolbox.archive.ImportResult
import com.xjtu.toolbox.core.net.webdav.RemoteBackupMeta
import com.xjtu.toolbox.platform.showBriefMessage
import com.xjtu.toolbox.settings.SettingsColors
import com.xjtu.toolbox.settings.SettingsIcon
import com.xjtu.toolbox.ui.components.ArrowPreference
import com.xjtu.toolbox.util.campusDateTimeOf
import com.xjtu.toolbox.util.formatByteSize
import com.xjtu.toolbox.util.formatTwoDigits
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.time.Clock

internal const val LARGE_BACKUP_WARN_BYTES = 20 * 1024 * 1024

internal enum class BackupStatusTone { INFO, SUCCESS, WARNING, DANGER }

internal data class BackupStatus(val message: String, val tone: BackupStatusTone)

/**
 * 设置页的「WebDAV 云端备份」入口。
 *
 * 拉取远端存档后先按合并模式预计算差异，再收起抽屉并在同层挂载共享 [ArchiveImportDialog]。
 */
@Composable
fun WebDavBackupPreference(
    host: RemoteBackupHost,
    scope: CoroutineScope,
) {
    var record by remember(host) { mutableStateOf(host.store.load()) }
    var showSheet by remember { mutableStateOf(false) }
    var pendingZipBytes by remember { mutableStateOf<ByteArray?>(null) }
    var mergePlan by remember { mutableStateOf<ArchiveImportPlan?>(null) }
    var mirrorPlan by remember { mutableStateOf<ArchiveImportPlan?>(null) }
    var importNote by remember { mutableStateOf<String?>(null) }
    var importBusy by remember { mutableStateOf(false) }
    var mirrorLoading by remember { mutableStateOf(false) }

    val clearPreview: () -> Unit = {
        pendingZipBytes = null
        mergePlan = null
        mirrorPlan = null
        importNote = null
        mirrorLoading = false
        host.discardRemotePreview()
    }

    ArrowPreference(
        title = "WebDAV 云端备份",
        summary = backupPreferenceSummary(record),
        startAction = { SettingsIcon(Icons.Default.CloudSync, SettingsColors.Blue) },
        onClick = {
            record = host.store.load()
            showSheet = true
        },
    )

    WebDavBackupSheet(
        show = showSheet,
        host = host,
        scope = scope,
        onConfigChanged = { record = host.store.load() },
        onArchiveDownloaded = { bytes ->
            when (val outcome = runPlanSafely(host, bytes, ArchiveImportMode.MERGE)) {
                is ArchivePlanOutcome.Ok -> {
                    pendingZipBytes = bytes
                    mergePlan = outcome.plan
                    mirrorPlan = null
                    importNote = null
                    showSheet = false
                    null
                }
                is ArchivePlanOutcome.Failed -> {
                    val message = "备份包无效：${outcome.reason}"
                    clearPreview()
                    showBriefMessage(message)
                    message
                }
            }
        },
        onDismiss = { showSheet = false },
    )

    if (mergePlan != null || importNote != null) {
        ArchiveImportDialog(
            mergeDiff = mergePlan?.diff,
            mirrorDiff = mirrorPlan?.diff,
            note = importNote,
            busy = importBusy,
            onNeedMirror = {
                val bytes = pendingZipBytes ?: return@ArchiveImportDialog
                if (mirrorPlan != null || mirrorLoading) return@ArchiveImportDialog
                mirrorLoading = true
                scope.launch {
                    try {
                        when (val outcome = runPlanSafely(host, bytes, ArchiveImportMode.MIRROR)) {
                            is ArchivePlanOutcome.Ok -> mirrorPlan = outcome.plan
                            is ArchivePlanOutcome.Failed -> importNote = "无法比对替换差异：${outcome.reason}"
                        }
                    } finally {
                        mirrorLoading = false
                    }
                }
            },
            onImport = { mode ->
                val plan = if (mode == ArchiveImportMode.MIRROR) mirrorPlan else mergePlan
                if (plan == null || importBusy) return@ArchiveImportDialog
                importBusy = true
                scope.launch {
                    try {
                        applyPlanAndNotify(host, plan) { record = host.store.load() }
                    } finally {
                        importBusy = false
                        clearPreview()
                    }
                }
            },
            onCancel = { if (!importBusy) clearPreview() },
        )
    }
}

private suspend fun runPlanSafely(
    host: RemoteBackupHost,
    zipBytes: ByteArray,
    mode: ArchiveImportMode,
): ArchivePlanOutcome = try {
    host.planRemoteZip(zipBytes, mode)
} catch (e: CancellationException) {
    throw e
} catch (e: Throwable) {
    ArchivePlanOutcome.Failed(e.message?.takeIf { it.isNotBlank() } ?: "解析未完成")
}

private suspend fun applyPlanAndNotify(
    host: RemoteBackupHost,
    plan: ArchiveImportPlan,
    onUpdated: () -> Unit,
) {
    val result = try {
        host.applyRemotePlan(plan)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        ImportResult.Failed(e.message?.takeIf { it.isNotBlank() } ?: "请稍后重试")
    }
    when (result) {
        is ImportResult.Ok -> {
            host.store.recordDownload(Clock.System.now().toEpochMilliseconds())
            onUpdated()
            showBriefMessage(ArchiveImportPrompt.resultMessage(result))
        }
        is ImportResult.Failed -> showBriefMessage("恢复未完成：${result.reason}")
    }
}

internal suspend fun performConnectionTest(channel: RemoteBackupChannel): BackupStatus =
    channel.testConnection().fold(
        onSuccess = { BackupStatus(formatRemoteMeta(it), BackupStatusTone.SUCCESS) },
        onFailure = { BackupStatus("连接未成功：${errorTextOf(it)}", BackupStatusTone.DANGER) },
    )

internal suspend fun performUpload(
    host: RemoteBackupHost,
    onConfigChanged: () -> Unit,
    onProgress: (String) -> Unit,
): BackupStatus {
    val bytes = host.exportArchiveZip().getOrElse {
        return BackupStatus("导出存档未完成：${errorTextOf(it)}", BackupStatusTone.DANGER)
    }
    val sizeText = formatByteSize(bytes.size.toLong())
    if (bytes.size > LARGE_BACKUP_WARN_BYTES) {
        showBriefMessage("备份包较大（$sizeText），正在继续上传…")
        onProgress("备份包 $sizeText，正在上传…")
    } else {
        onProgress("正在上传 $sizeText…")
    }
    return host.channel.uploadArchive(bytes).fold(
        onSuccess = { meta ->
            val recordedSize = meta.sizeBytes?.takeIf { it > 0L } ?: bytes.size.toLong()
            host.store.recordUpload(recordedSize, meta.etag, Clock.System.now().toEpochMilliseconds())
            onConfigChanged()
            BackupStatus("上传完成：${formatByteSize(recordedSize)}", BackupStatusTone.SUCCESS)
        },
        onFailure = { BackupStatus("上传未完成：${errorTextOf(it)}", BackupStatusTone.DANGER) },
    )
}

internal suspend fun performPull(
    channel: RemoteBackupChannel,
    onArchiveDownloaded: suspend (ByteArray) -> String?,
    onProgress: (String) -> Unit,
): BackupStatus? {
    val bytes = channel.downloadArchive().getOrElse {
        return BackupStatus("拉取未完成：${errorTextOf(it)}", BackupStatusTone.DANGER)
    }
    onProgress("正在校验备份包（${formatByteSize(bytes.size.toLong())}）…")
    return onArchiveDownloaded(bytes)?.let { BackupStatus(it, BackupStatusTone.DANGER) }
}

internal fun formatRemoteMeta(meta: RemoteBackupMeta): String {
    if (!meta.exists) return "连接成功，远端目录尚未存在备份文件"
    val sizeText = meta.sizeBytes?.takeIf { it >= 0L }?.let(::formatByteSize)
    val modified = meta.lastModified.orEmpty().trim()
    val detail = listOfNotNull(sizeText, modified.takeIf { it.isNotEmpty() }?.let { "更新于 $it" })
        .joinToString(" · ")
    return if (detail.isEmpty()) "连接成功，远端已有备份" else "连接成功，远端已有备份（$detail）"
}

internal fun errorTextOf(error: Throwable): String =
    error.message?.takeIf { it.isNotBlank() } ?: "请检查网络与地址配置"

internal fun backupPreferenceSummary(record: WebDavSyncRecord): String {
    if (record.serverUrl.isBlank()) return "未配置 · 支持跨设备迁移存档"
    val hostName = extractHostName(record.serverUrl)
    val tail = if (record.lastUploadAtMs > 0L) "上次备份 ${formatBackupTime(record.lastUploadAtMs)}" else "尚未备份"
    return "$hostName · $tail"
}

internal fun extractHostName(serverUrl: String): String {
    val trimmed = serverUrl.trim()
    val authority = trimmed.substringAfter("://", trimmed)
        .substringBefore('/')
        .substringBefore('?')
        .substringBefore('#')
    return authority.substringAfterLast('@').ifBlank { trimmed }
}

internal fun formatBackupTime(epochMs: Long): String {
    val dt = campusDateTimeOf(epochMs)
    return "${dt.year}-${formatTwoDigits(dt.month.ordinal + 1)}-${formatTwoDigits(dt.day)} " +
        "${formatTwoDigits(dt.hour)}:${formatTwoDigits(dt.minute)}"
}
