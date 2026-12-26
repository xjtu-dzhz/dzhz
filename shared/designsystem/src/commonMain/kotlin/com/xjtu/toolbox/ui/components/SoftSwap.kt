/*
 * 由糊变清的替换参考 Mochi（mochi-compose contributors，Apache-2.0）的 MochiBlurTransition：旧的先让开，新的再对上焦，不回弹。
 */
package com.xjtu.toolbox.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 换内容：旧的糊着淡掉，新的由糊变清。状态文字、按钮里的字、骨架换成真内容都用它。
 * 整页长列表不要用：模糊要逐帧算一大片，用普通淡入就够。
 */
@Composable
fun <T> SoftSwap(
    state: T,
    modifier: Modifier = Modifier,
    align: Alignment = Alignment.Center,
    blur: Dp = 8.dp,
    content: @Composable (T) -> Unit,
) {
    AnimatedContent(
        state, modifier, contentAlignment = align, label = "softSwap",
        transitionSpec = {
            (fadeIn(tween(320, delayMillis = 70)) + scaleIn(tween(360, delayMillis = 70), 0.97f)) togetherWith
                (fadeOut(tween(170)) + scaleOut(tween(200), 0.98f)) using SizeTransform(clip = false) { _, _ -> spring(1f, 420f) }
        },
    ) { shown -> Box(Modifier.focusing(transition, blur)) { content(shown) } }
}

/** 单个东西的出现与消失，同一种由糊变清；会顺带让出、收回自己的高度。 */
@Composable
fun SoftAppear(visible: Boolean, modifier: Modifier = Modifier, blur: Dp = 8.dp, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible, modifier,
        enter = expandVertically(spring(1f, 420f)) + fadeIn(tween(320, delayMillis = 60)),
        exit = fadeOut(tween(160)) + shrinkVertically(spring(1f, 420f)),
        label = "softAppear",
    ) { Box(Modifier.focusing(transition, blur)) { content() } }
}

@Composable
internal fun Modifier.focusing(transition: Transition<EnterExitState>, blur: Dp): Modifier {
    val away by transition.animateFloat({ if (targetState == EnterExitState.Visible) tween(360, delayMillis = 60) else tween(170) }, "blur") {
        if (it == EnterExitState.Visible) 0f else 1f
    }
    return graphicsLayer {
        val r = blur.toPx() * away
        renderEffect = if (r > 0.4f) BlurEffect(r, r, TileMode.Decal) else null
    }
}
