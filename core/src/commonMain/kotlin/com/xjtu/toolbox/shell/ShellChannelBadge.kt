package com.xjtu.toolbox.shell

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Surface
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 预览包（beta/dev）底部那条很小的频道横幅：压在底栏上方（`bottomBarReserve` 那一格），stable 不画（#723）。 */
@Composable
fun ShellChannelBadge(label: String, modifier: Modifier = Modifier) {
    // 色值来自 issue #723：Beta #EAB308 / Dev #8B5CF6
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = if (label == "Beta") Color(0xFFEAB308) else Color(0xFF8B5CF6),
    ) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            style = MiuixTheme.textStyles.body2,
            color = if (label == "Beta") Color(0xFF422006) else Color(0xFFFFFFFF),
        )
    }
}
