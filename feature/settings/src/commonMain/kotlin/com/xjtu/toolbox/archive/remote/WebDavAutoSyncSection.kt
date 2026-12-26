package com.xjtu.toolbox.archive.remote

import io.github.dzhz.ui.lists.SwitchPreference
import io.github.dzhz.ui.lists.ExpandRow
import io.github.dzhz.ui.surface.SolidCard
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.archive.ArchiveRegistry.DeviceFormFactor
import com.xjtu.toolbox.archive.sync.SyncOptions
import com.xjtu.toolbox.archive.sync.SyncProfileRef
import io.github.dzhz.ui.controls.TextLink
import io.github.dzhz.ui.controls.PillButton
import io.github.dzhz.ui.theme.SemanticColors
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal val SYNC_INTERVAL_CHOICES = listOf(
    0 to "仅打开应用",
    30 to "每 30 分钟",
    120 to "每 2 小时",
)

@Composable
internal fun WebDavAutoSyncSection(
    state: AutoSyncState,
    destinationTested: Boolean,
    formFactor: DeviceFormFactor,
    supportsWifiOnly: Boolean,
    supportsSessionSync: Boolean = true,
    defaultExpanded: Boolean = false,
    canOperate: Boolean,
    isBusy: Boolean,
    canUndo: Boolean,
    remoteProfiles: Map<String, SyncProfileRef> = emptyMap(),
    onOptionsChange: (SyncOptions) -> Unit,
    onTestConnection: () -> Unit,
    onUndoLastSync: () -> Unit,
    onCopyProfileFrom: (DeviceFormFactor) -> Unit,
) {
    val initiallyExpanded = defaultExpanded ||
        state.options.enabled ||
        state.pausedAuth ||
        state.pendingConfirmReason.isNotBlank()
    var expanded by remember { mutableStateOf(initiallyExpanded) }
    LaunchedEffect(defaultExpanded, state.pausedAuth, state.pendingConfirmReason) {
        if (defaultExpanded || state.pausedAuth || state.pendingConfirmReason.isNotBlank()) expanded = true
    }

    SolidCard(Modifier.fillMaxWidth()) {
        ExpandRow("自动同步", expanded, { expanded = !expanded }, summary = autoSyncHeaderSummary(state)) {
            AutoSyncOptionsBlock(
                options = state.options,
                destinationTested = destinationTested,
                formFactor = formFactor,
                supportsWifiOnly = supportsWifiOnly,
                supportsSessionSync = supportsSessionSync,
                canOperate = canOperate,
                isBusy = isBusy,
                onOptionsChange = onOptionsChange,
                onTestConnection = onTestConnection,
            )
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AutoSyncStatusBanner(state)
                AutoSyncActionBlock(
                    formFactor = formFactor,
                    canOperate = canOperate,
                    isBusy = isBusy,
                    canUndo = canUndo,
                    remoteProfiles = remoteProfiles,
                    onUndoLastSync = onUndoLastSync,
                    onCopyProfileFrom = onCopyProfileFrom,
                )
            }
        }
    }
}

@Composable
private fun AutoSyncOptionsBlock(
    options: SyncOptions,
    destinationTested: Boolean,
    formFactor: DeviceFormFactor,
    supportsWifiOnly: Boolean,
    supportsSessionSync: Boolean,
    canOperate: Boolean,
    isBusy: Boolean,
    onOptionsChange: (SyncOptions) -> Unit,
    onTestConnection: () -> Unit,
) {
    val masterEnabled = !isBusy && (destinationTested || options.enabled)
    Column {
        SwitchPreference(
            title = "自动同步（默认关闭）",
            checked = options.enabled,
            enabled = masterEnabled,
            onCheckedChange = { onOptionsChange(options.copy(enabled = it)) },
        )
        if (!destinationTested && !options.enabled) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "请先测试连接通过后再开启",
                    style = MiuixTheme.textStyles.footnote1,
                    color = SemanticColors.current.warning.foreground,
                    modifier = Modifier.weight(1f),
                )
                TextLink(
                    text = "测试连接",
                    onClick = onTestConnection,
                    enabled = canOperate,
                )
            }
        }
        Text(
            text = "同步频率",
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SYNC_INTERVAL_CHOICES.forEach { (minutes, label) ->
                val selected = options.intervalMinutes == minutes
                PillButton(
                    text = label,
                    onClick = { onOptionsChange(options.copy(intervalMinutes = minutes)) },
                    modifier = Modifier.weight(1f),
                    enabled = !isBusy,
                    primary = true, tonal = !selected,
                )
            }
        }
        if (supportsWifiOnly) {
            SwitchPreference(
                title = "仅 Wi-Fi 同步",
                checked = options.wifiOnly,
                enabled = !isBusy,
                onCheckedChange = { onOptionsChange(options.copy(wifiOnly = it)) },
            )
        }
        if (supportsSessionSync) {
            SwitchPreference(
                title = "小岱对话记录",
                checked = options.syncSessions,
                enabled = !isBusy,
                onCheckedChange = { onOptionsChange(options.copy(syncSessions = it)) },
            )
        }
        SwitchPreference(
            title = "头像与壁纸",
            checked = options.syncMedia,
            enabled = !isBusy,
            onCheckedChange = { onOptionsChange(options.copy(syncMedia = it)) },
        )
        SwitchPreference(
            title = "同形态首页布局（${formFactorLabel(formFactor)}）",
            checked = options.syncProfile,
            enabled = !isBusy,
            onCheckedChange = { onOptionsChange(options.copy(syncProfile = it)) },
        )
    }
}
