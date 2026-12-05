package com.xjtu.toolbox.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Text

/**
 * 首页副标题「第 N 周」后面那颗版本 Badge（#723）：Beta 琥珀 `#EAB308` / Dev 紫 `#8B5CF6`，
 * 文案是「频道 - v版本号」，点击由宿主弹提示（Toast 在端上弹）。
 */
@Composable
fun HomeChannelBadgePill(badge: HomeChannelBadge, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val beta = badge.channel == "Beta"
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(if (beta) Color(0xFFEAB308) else Color(0xFF8B5CF6))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            "${badge.channel} - v${badge.version}",
            fontSize = 10.sp,
            lineHeight = 12.sp,
            maxLines = 1,
            color = if (beta) Color(0xFF422006) else Color(0xFFFFFFFF),
        )
    }
}
