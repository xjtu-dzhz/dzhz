package com.xjtu.toolbox.telemetry

import io.github.dzhz.ui.overlay.DialogButtons
import io.github.dzhz.ui.theme.DzhzTheme
import io.github.dzhz.ui.controls.Text
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.dzhz.ui.overlay.RoundDialog
import com.xjtu.toolbox.core.l10n.CoreStrings

/**
 * 用户协议之后的匿名统计选择：
 * - 点外面/返回键不隐式允许，按「暂不开启」处理；
 * - 两种选择都会生成并保存随机安装标识，用于分别统计正常活跃设备与暂不开启人数；
 * - 只有允许后才计入活跃/版本统计，之后可在设置里随时切换，沿用同一标识迁移。
 */
@Composable
fun TelemetryConsentDialog(onAllow: () -> Unit, onDecline: () -> Unit) {
    RoundDialog(
        show = true,
        title = CoreStrings.current.telemetryTitle,
        summary = CoreStrings.current.telemetrySummary,
        onDismissRequest = onDecline,
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(
                CoreStrings.current.telemetryDeclineNote,
                style = DzhzTheme.type.note, color = DzhzTheme.colors.muted,
            )
            DialogButtons(CoreStrings.current.telemetryAllow, onAllow, cancel = CoreStrings.current.telemetryDecline, onCancel = onDecline)
        }
    }
}
