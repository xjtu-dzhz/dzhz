package com.xjtu.toolbox.shell

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Surface
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 频道横幅的信息（#723）：左半是频道 + 版本号，右半是关闭入口说明。 */
data class ShellChannelBadgeInfo(
    /** 频道名，"Beta" / "Dev"，同时决定横幅底色。 */
    val channel: String,
    /** 完整版本名，如 "6.3.1-dev.1"。 */
    val version: String,
)

/**
 * 预览包（beta/dev）垫在系统导航栏那一格的全宽频道横幅（#723），stable 不画：
 * 高度包住小白条（全面屏手势）或与经典导航键同高（即 `WindowInsets.navigationBars`），文字上下居中，
 * 左半是「频道: v版本号」，右半是偏小一号的关闭入口说明。色值来自 issue #723：Beta #EAB308 / Dev #8B5CF6。
 */
@Composable
fun ShellChannelBadge(info: ShellChannelBadgeInfo, height: Dp, modifier: Modifier = Modifier) {
    val beta = info.channel == "Beta"
    val fg = if (beta) Color(0xFF422006) else Color(0xFFFFFFFF)
    Surface(
        modifier = modifier.fillMaxWidth().height(height),
        color = if (beta) Color(0xFFEAB308) else Color(0xFF8B5CF6),
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "${info.channel}: v${info.version}",
                style = MiuixTheme.textStyles.body2,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.weight(1f))
            Text(
                "可以在 外观 | 频道横幅 内关闭",
                style = MiuixTheme.textStyles.footnote1,
                color = fg.copy(alpha = 0.72f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
