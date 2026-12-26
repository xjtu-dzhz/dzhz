package com.xjtu.toolbox.archive.remote

import io.github.dzhz.ui.feedback.NoticeTone
import io.github.dzhz.ui.feedback.NoticeBar
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.archive.ArchiveRegistry.DeviceFormFactor
import com.xjtu.toolbox.archive.sync.SyncProfileRef
import io.github.dzhz.ui.controls.PillButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun AutoSyncActionBlock(
    formFactor: DeviceFormFactor,
    canOperate: Boolean,
    isBusy: Boolean,
    canUndo: Boolean,
    remoteProfiles: Map<String, SyncProfileRef> = emptyMap(),
    onUndoLastSync: () -> Unit,
    onCopyProfileFrom: (DeviceFormFactor) -> Unit,
) {
    val otherSlots = remember(formFactor) { DeviceFormFactor.entries.filter { it != formFactor } }
    val availableHint = remember(otherSlots, remoteProfiles) {
        otherSlots.mapNotNull { slot ->
            remoteProfiles[slot.slotId]?.let { ref ->
                if (ref.updatedAt > 0L) "${formFactorLabel(slot)}（${formatBackupTime(ref.updatedAt)}）"
                else formFactorLabel(slot)
            }
        }.joinToString(" · ")
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PillButton(
            text = "撤销上次自动同步",
            onClick = onUndoLastSync,
            modifier = Modifier.fillMaxWidth(),
            enabled = !isBusy && canUndo,
            primary = true, tonal = true,
        )
        Text(
            text = "从其他形态复制布局",
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        if (availableHint.isNotEmpty()) {
            Text(
                text = "远端已有：$availableHint",
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            otherSlots.forEach { slot ->
                PillButton(
                    text = formFactorLabel(slot),
                    onClick = { onCopyProfileFrom(slot) },
                    modifier = Modifier.weight(1f),
                    enabled = canOperate,
                    primary = true, tonal = true,
                )
            }
        }
    }
}

@Composable
internal fun AutoSyncStatusBanner(state: AutoSyncState) {
    when {
        state.pausedAuth -> NoticeBar(
            state.lastStatus.ifBlank { "鉴权失败，已暂停自动同步；请更新密码或重新测试连接" },
            tone = NoticeTone.Danger,
        )
        state.pendingConfirmReason.isNotBlank() -> NoticeBar(state.pendingConfirmReason, tone = NoticeTone.Warning)
        state.lastAtMs > 0L || state.lastStatus.isNotBlank() -> {
            val detail = listOfNotNull(
                state.lastAtMs.takeIf { it > 0L }?.let(::formatBackupTime),
                state.lastRev.takeIf { it > 0L }?.let { "rev $it" },
                state.lastStatus.takeIf { it.isNotBlank() },
            ).joinToString(" · ")
            if (detail.isNotEmpty()) NoticeBar(detail, tone = NoticeTone.Info)
        }
    }
}

internal fun autoSyncHeaderSummary(state: AutoSyncState): String = when {
    state.pausedAuth -> "已暂停 · 鉴权失败"
    state.pendingConfirmReason.isNotBlank() -> "待确认 · 存在较多删除"
    state.options.enabled -> {
        val label = SYNC_INTERVAL_CHOICES.firstOrNull { it.first == state.options.intervalMinutes }?.second
            ?: "每 ${state.options.intervalMinutes} 分钟"
        "已开启 · $label"
    }
    else -> "已关闭（默认）"
}
