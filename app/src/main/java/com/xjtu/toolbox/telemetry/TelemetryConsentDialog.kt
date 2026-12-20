package com.xjtu.toolbox.telemetry

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog

/**
 * 用户协议之后的匿名统计选择：
 * - 「允许匿名使用统计」复选框默认勾选；用户可取消勾选后继续，也可直接点「暂不开启」；
 * - 点外面/返回键不隐式允许，按「暂不开启」处理；
 * - 两种选择都会生成并保存随机安装标识，用于分别统计正常活跃设备与暂不开启人数；
 * - 只有允许后才计入活跃/版本统计，之后可在设置里随时切换，沿用同一标识迁移。
 */
@Composable
internal fun TelemetryConsentDialog(onAllow: () -> Unit, onDecline: () -> Unit) {
    var allow by remember { mutableStateOf(true) }
    WindowDialog(
        show = true,
        title = "匿名使用统计",
        summary = "帮助我们了解活跃设备和版本使用情况。是否允许岱宗盒子收集匿名使用统计？",
        onDismissRequest = onDecline,
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "允许后每天发送一次活跃记录，用于统计活跃设备和版本分布。" +
                    "不会收集学号、账号、成绩、课表、聊天或公告正文，也不使用广告或设备硬件标识。",
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Checkbox(
                    state = if (allow) ToggleableState.On else ToggleableState.Off,
                    onClick = { allow = !allow },
                )
                Text(
                    text = "允许匿名使用统计（默认勾选）",
                    style = MiuixTheme.textStyles.body1,
                    color = MiuixTheme.colorScheme.onSurface,
                )
            }
            Text(
                text = "选择「暂不开启」或关闭统计时，仍会发送一次选择状态，不再发送活跃记录。" +
                    "两种记录都包含随机安装标识、应用版本和构建号、渠道、平台、事件标识和时间。可在「设置 → 数据与隐私」切换，重新开启会沿用同一安装标识。",
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            Spacer(Modifier.height(4.dp))
            TextButton(
                text = if (allow) "允许并继续" else "暂不开启并继续",
                onClick = { if (allow) onAllow() else onDecline() },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.textButtonColorsPrimary(),
            )
            if (allow) {
                Spacer(Modifier.height(2.dp))
                TextButton(
                    text = "暂不开启",
                    onClick = onDecline,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
