/*
 * 尺寸和切换的样子移植自 suqi8/coui 的 RadioButton（compose-coui-ui contributors，Apache-2.0）：
 * 24dp 里一圈细环，选中时变成实心圆、中间长出白点，切换时整个轻轻鼓一下。按下的微缩和震动同 [AppCheckbox]。
 */
package com.xjtu.toolbox.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 单选。[onClick] 给 null 时只画样子，点击由整行处理。 */
@Composable
fun AppRadio(selected: Boolean, onClick: (() -> Unit)?, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val scheme = MiuixTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val on = animateFloatAsState(if (selected) 1f else 0f, tween(if (selected) 300 else 240, easing = RadioEasing))
    val press = animateFloatAsState(if (pressed) 0.88f else 1f, spring(0.55f, 520f))
    val pulse = remember { Animatable(1f) }
    var fresh by remember { mutableStateOf(true) }
    LaunchedEffect(selected) {
        if (fresh) { fresh = false; return@LaunchedEffect }
        pulse.animateTo(1f, keyframes { durationMillis = 300; 1.08f at 150 using RadioEasing })
    }
    val click = if (onClick == null) Modifier else Modifier.selectable(selected, source, null, enabled, Role.RadioButton) {
        if (!selected) haptics.performHapticFeedback(HapticFeedbackType.ToggleOn)
        onClick()
    }
    Canvas(
        modifier.then(click).size(24.dp).graphicsLayer {
            scaleX = press.value * pulse.value
            scaleY = scaleX
            alpha = if (enabled) 1f else 0.4f
        },
    ) {
        val unit = size.minDimension / 24f
        val t = on.value
        if (t < 1f) drawCircle(scheme.onSurface, 9.2f * unit, alpha = 0.26f * (1f - t), style = Stroke(1.6f * unit))
        if (t > 0f) {
            drawCircle(scheme.primary, 10f * unit, alpha = t)
            drawCircle(Color.White, 5.4f * unit * t, alpha = t)
        }
    }
}

private val RadioEasing = CubicBezierEasing(0.3f, 0f, 0.1f, 1f)
