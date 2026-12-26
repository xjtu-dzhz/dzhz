package com.xjtu.toolbox.ui.components

import io.github.dzhz.ui.theme.Corners
import io.github.dzhz.ui.surface.SolidCard
import io.github.dzhz.ui.lists.ListRow
import androidx.compose.foundation.layout.PaddingValues
import io.github.dzhz.ui.surface.AppInsetColor
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 通知页「屁岱精选」和对话结果共用一条通知，来源信息始终从原始通知取得。 */
@Composable
fun NoticePickItem(
    title: String, metadata: String, why: String = "", level: Int = 1,
    enabled: Boolean = true, onOpen: () -> Unit, modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    val color = when (level) {
        3 -> MiuixTheme.colorScheme.error
        2 -> MiuixTheme.colorScheme.primary
        else -> MiuixTheme.colorScheme.onSurfaceVariantSummary
    }
    SolidCard(modifier.fillMaxWidth(), color = AppInsetColor, corner = Corners.Block) {
        ListRow(
            title, note = why, overline = metadata, marker = color,
            below = if (trailing == null) null else ({ trailing() }),
            chevron = enabled, titleLines = 3, noteLines = Int.MAX_VALUE,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            // 没有原文可看的点不动，样子不变
            onClickLabel = "查看通知原文", onClick = onOpen.takeIf { enabled },
        )
    }
}
