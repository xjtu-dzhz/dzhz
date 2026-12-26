package com.xjtu.toolbox.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import com.xjtu.toolbox.ui.input.appPressFeedbackType
import com.xjtu.toolbox.ui.input.appSinkFeedback
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardColors
import top.yukonga.miuix.kmp.basic.CardDefaults

/**
 * 卡片和列表行的按压：整块暗一级（深色下亮一级），[sink] 时再轻轻沉下去。轻点也看得见。
 * 按节点的裁剪画，圆角元素先 `clip`。能长按换位置的一片卡片用 [GlowField]，长按时另有一圈白光。
 *
 * @param sink 要不要沉；卡片里的一行、容器自己会沉的给 false
 */
data class SinkGlowFeedback(private val dark: Boolean, private val sink: Boolean = true) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = SinkGlowNode(interactionSource, dark, sink)
}

private class SinkGlowNode(
    private val source: InteractionSource,
    private val dark: Boolean,
    private val sink: Boolean,
) : Modifier.Node(), LayoutModifierNode, DrawModifierNode {
    private val depth = Animatable(0f)
    private val glow = Animatable(0f)

    override fun onAttach() {
        coroutineScope.launch {
            var active = 0
            source.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> active++
                    is PressInteraction.Release, is PressInteraction.Cancel -> active = (active - 1).coerceAtLeast(0)
                    else -> return@collect
                }
                val down = active > 0
                launch { depth.animateTo(if (down) 1f else 0f, spring(0.8f, 600f)) }
                launch {
                    // 轻点也要看得见：至少走到七成再退
                    if (!down && glow.value < 0.7f) glow.animateTo(0.7f, spring(1f, 900f)) { invalidateDraw() }
                    glow.animateTo(if (down) 1f else 0f, spring(1f, if (down) 620f else 130f)) { invalidateDraw() }
                }
            }
        }
    }

    /** 和 MIUIX 的下沉同一个分寸：越大的卡片缩得越少。 */
    private fun shrink(width: Float, height: Float, density: Float): Float {
        if (!sink) return 1f
        val ratio = maxOf(1f, maxOf(width, height) / (160f * density))
        return 1f - SINK * depth.value * 2f / (1f + ratio)
    }

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            placeable.placeWithLayer(0, 0) {
                val s = shrink(placeable.width.toFloat(), placeable.height.toFloat(), density)
                scaleX = s
                scaleY = s
            }
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        val lit = glow.value.coerceIn(0f, 1f)
        if (lit <= 0.005f) return
        scale(shrink(size.width, size.height, density)) { drawRect(if (dark) Color.White else Color.Black, alpha = PRESS_SHADE * lit) }
    }

    private companion object {
        const val SINK = 0.06f
    }
}

/** 能按的卡片：手感是 [SinkGlowFeedback]，指针设备上照旧用底色变化。 */
@Composable
fun PressableCard(
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = CardDefaults.CornerRadius,
    insideMargin: PaddingValues = CardDefaults.InsideMargin,
    colors: CardColors = CardDefaults.defaultColors(),
    onLongPress: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val outside = LocalIndication.current
    // 卡片自己已经会沉，这里只补光；里面能点的小东西照旧用外面那套
    val feedback = appSinkFeedback()
    val glow = remember(feedback) { (feedback as? SinkGlowFeedback)?.copy(sink = false) ?: feedback }
    val press = appPressFeedbackType()
    CompositionLocalProvider(LocalIndication provides glow) {
        Card(
            modifier = modifier, cornerRadius = cornerRadius, insideMargin = insideMargin, colors = colors,
            pressFeedbackType = if (onClick == null && onLongPress == null) top.yukonga.miuix.kmp.utils.PressFeedbackType.None else press,
            showIndication = true, onClick = onClick, onLongPress = onLongPress,
        ) {
            CompositionLocalProvider(LocalIndication provides outside) { content() }
        }
    }
}
