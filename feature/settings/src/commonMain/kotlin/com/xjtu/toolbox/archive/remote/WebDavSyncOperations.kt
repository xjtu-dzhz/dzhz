package com.xjtu.toolbox.archive.remote

import com.xjtu.toolbox.archive.ArchiveRegistry.DeviceFormFactor
import com.xjtu.toolbox.archive.sync.SyncOutcome
import com.xjtu.toolbox.archive.sync.SyncTrigger
import kotlin.time.Clock

internal suspend fun performSyncNow(
    host: RemoteBackupHost,
    trigger: SyncTrigger = SyncTrigger.MANUAL_SYNC,
    force: Boolean = false,
    onChanged: () -> Unit = {},
): BackupStatus {
    val engine = host.syncEngine ?: return BackupStatus("当前平台未启用统一同步", BackupStatusTone.INFO)
    val outcome = engine.syncNow(trigger, force)
    host.store.recordAutoSyncOutcome(outcome, Clock.System.now().toEpochMilliseconds())
    onChanged()
    return statusForSyncOutcome(outcome)
}

internal suspend fun performUndoSync(
    host: RemoteBackupHost,
    onChanged: () -> Unit = {},
): BackupStatus {
    val engine = host.syncEngine ?: return BackupStatus("当前平台未启用统一同步", BackupStatusTone.INFO)
    return engine.undoLastAutoSync().fold(
        onSuccess = { msg ->
            onChanged()
            BackupStatus(msg.ifBlank { "已撤销上次自动同步" }, BackupStatusTone.SUCCESS)
        },
        onFailure = { BackupStatus("撤销未完成：${errorTextOf(it)}", BackupStatusTone.DANGER) },
    )
}

internal suspend fun performCopyProfile(
    host: RemoteBackupHost,
    slot: DeviceFormFactor,
    onChanged: () -> Unit = {},
): BackupStatus {
    val engine = host.syncEngine ?: return BackupStatus("当前平台未启用统一同步", BackupStatusTone.INFO)
    return engine.copyProfileLayoutFrom(slot).fold(
        onSuccess = { msg ->
            onChanged()
            BackupStatus(msg.ifBlank { "已复制${formFactorLabel(slot)}布局" }, BackupStatusTone.SUCCESS)
        },
        onFailure = { BackupStatus("复制布局未完成：${errorTextOf(it)}", BackupStatusTone.DANGER) },
    )
}

internal fun statusForSyncOutcome(outcome: SyncOutcome): BackupStatus = when (outcome) {
    is SyncOutcome.Synced -> BackupStatus(
        outcome.summary.ifBlank { "同步完成（rev ${outcome.rev}）" },
        BackupStatusTone.SUCCESS,
    )
    is SyncOutcome.UpToDate -> BackupStatus("已是最新（rev ${outcome.rev}）", BackupStatusTone.SUCCESS)
    is SyncOutcome.NeedsConfirmation -> BackupStatus(
        outcome.reason.ifBlank { "需要确认后继续同步" },
        BackupStatusTone.WARNING,
    )
    is SyncOutcome.PausedAuthError -> BackupStatus(
        outcome.message.ifBlank { "鉴权失败，已暂停自动同步" },
        BackupStatusTone.DANGER,
    )
    is SyncOutcome.Skipped -> BackupStatus(outcome.reason.ifBlank { "已跳过同步" }, BackupStatusTone.INFO)
    is SyncOutcome.Failed -> BackupStatus(outcome.message.ifBlank { "同步未完成" }, BackupStatusTone.DANGER)
}

internal fun formFactorLabel(formFactor: DeviceFormFactor): String = when (formFactor) {
    DeviceFormFactor.MOBILE_COMPACT -> "手机"
    DeviceFormFactor.TABLET_WIDE -> "平板"
    DeviceFormFactor.DESKTOP_WEB -> "桌面 / 网页"
}
