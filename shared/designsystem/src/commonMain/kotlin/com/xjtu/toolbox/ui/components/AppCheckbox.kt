package com.xjtu.toolbox.ui.components

import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 圆形勾选框：按下微缩，选中时颜色从圆心长满，再写一个对勾（和刷新、提交完成是同一笔）。
 *
 * @param onCheckedChange 给 null 时只画样子，点击由整行处理
 */
@Composable
fun AppCheckbox(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val scheme = MiuixTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val fill = animateFloatAsState(if (checked) 1f else 0f, spring(if (checked) 0.62f else 1f, 480f))
    val written = animateFloatAsState(if (checked) 1f else 0f, if (checked) tween(260, 80, LinearOutSlowInEasing) else tween(110))
    val scale = animateFloatAsState(if (pressed) 0.86f else 1f, spring(0.55f, 520f))
    val toggle = if (onCheckedChange == null) Modifier else Modifier.toggleable(checked, source, null, enabled, Role.Checkbox) {
        haptics.performHapticFeedback(if (it) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
        onCheckedChange(it)
    }
    Canvas(
        modifier.then(toggle).size(24.dp).graphicsLayer {
            scaleX = scale.value
            scaleY = scale.value
            alpha = if (enabled) 1f else 0.4f
        },
    ) {
        val r = size.minDimension / 2f - 1.dp.toPx()
        val ring = 1.8.dp.toPx()
        drawCircle(scheme.onSurface, r - ring / 2f, alpha = 0.26f * (1f - fill.value.coerceIn(0f, 1f)), style = Stroke(ring))
        if (fill.value > 0.01f) drawCircle(scheme.primary, r * fill.value)
        drawTick(scheme.onPrimary, written.value, 0.92.dp.toPx(), arcLine(2.2.dp.toPx()))
    }
}
