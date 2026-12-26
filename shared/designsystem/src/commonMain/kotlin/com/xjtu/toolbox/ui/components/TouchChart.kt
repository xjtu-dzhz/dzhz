/*
 * 选点手势移植自 Mochi（mochi-compose contributors，Apache-2.0）的 chartSelectionGesture：按住或横拖选中，先竖着动就让给列表。
 * 画法是自己的：没有坐标轴和网格，手指处亮、别处暗，数字写在标题那一行。
 */
package com.xjtu.toolbox.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

class ChartPoint(val label: String, val value: Float)

/**
 * 能划着看数的走势图。平时标题行写 [title] 和 [summary]；按住或横着划时换成那一点的名字和数字，松手回来。
 *
 * @param bars 柱子；false 是平滑曲线
 * @param fromZero 纵向从 0 画起；绩点这种只在一小段里变化的给 false，起伏才看得出来
 */
@Composable
fun TouchChart(
    title: String,
    summary: String,
    points: List<ChartPoint>,
    format: (Float) -> String,
    modifier: Modifier = Modifier,
    height: Dp = 132.dp,
    bars: Boolean = false,
    fromZero: Boolean = bars,
    color: Color = MiuixTheme.colorScheme.primary,
) {
    if (points.isEmpty()) return
    val haptics = LocalHapticFeedback.current
    var selected by remember(points) { mutableIntStateOf(-1) }
    // 松手后光在原地淡掉，不跳回开头
    var last by remember(points) { mutableIntStateOf(points.lastIndex) }
    val focus by animateFloatAsState(if (selected >= 0) 1f else 0f, spring(1f, if (selected >= 0) 380f else 200f, 0.001f))
    val at by animateFloatAsState(last.toFloat(), spring(0.88f, 700f, 0.001f))
    val grow = remember { Animatable(0f) }
    LaunchedEffect(points) { grow.snapTo(0f); grow.animateTo(1f, tween(700, easing = FastOutSlowInEasing)) }
    val shown = points.getOrNull(selected)
    val number = shown?.value?.toDouble() ?: points.last().value.toDouble()
    val colors = MiuixTheme.colorScheme
    Column(
        modifier.semantics { contentDescription = "$title，$summary" },
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(Modifier.fillMaxWidth().height(34.dp), verticalAlignment = Alignment.CenterVertically) {
            SoftSwap(shown?.label ?: title, Modifier.weight(1f), Alignment.CenterStart, 4.dp) {
                Text(it, color = colors.onSurfaceVariantSummary, maxLines = 1)
            }
            SoftSwap(shown != null, align = Alignment.CenterEnd, blur = 5.dp) { reading ->
                if (reading) RollingNumberText(number, format, style = MiuixTheme.textStyles.title2, color = color, fontWeight = FontWeight.SemiBold, durationMillis = 220)
                else Text(summary, style = MiuixTheme.textStyles.title4, fontWeight = FontWeight.Medium, maxLines = 1)
            }
        }
        val low = if (fromZero) 0f else points.minOf { it.value }
        val high = points.maxOf { it.value }.coerceAtLeast(low + 1e-3f)
        Canvas(
            Modifier.fillMaxWidth().height(height).chartTouch(points.size, haptics) {
                selected = it
                if (it >= 0) last = it
            },
        ) {
            val part = { v: Float -> (v - low) / (high - low) }
            if (bars) drawBars(points, part, grow.value, at, focus, color) else drawCurve(points, part, grow.value, at, focus, color)
        }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            for (label in listOf(points.first().label, points.last().label)) {
                Text(label, style = MiuixTheme.textStyles.footnote2, color = colors.onSurfaceVariantSummary.copy(alpha = 1f - 0.5f * focus))
            }
        }
    }
}

private fun DrawScope.drawBars(points: List<ChartPoint>, part: (Float) -> Float, grow: Float, at: Float, focus: Float, color: Color) {
    val slot = size.width / points.size
    val w = minOf(slot * 0.62f, 26.dp.toPx())
    points.forEachIndexed { i, p ->
        val near = (1f - abs(i - at)).coerceIn(0f, 1f)
        // 离手指越近越亮，相邻的柱子一起渐变，不是一根一根跳
        val alpha = 1f - focus * 0.72f * (1f - near)
        // 从左到右依次长出来
        val rise = ((grow * 1.6f) - 0.6f * i / points.size).coerceIn(0f, 1f)
        val h = (size.height * 0.94f * part(p.value) * rise * (1f + 0.05f * near * focus)).coerceAtLeast(if (p.value > 0f) 3.dp.toPx() else 0f)
        val x = slot * i + (slot - w) / 2f
        drawRoundRect(
            Brush.verticalGradient(listOf(color.copy(alpha = alpha), color.copy(alpha = alpha * 0.62f)), size.height - h, size.height),
            Offset(x, size.height - h), Size(w, h), CornerRadius(minOf(w / 2f, h / 2f)),
        )
    }
}

private fun DrawScope.drawCurve(points: List<ChartPoint>, part: (Float) -> Float, grow: Float, at: Float, focus: Float, color: Color) {
    val pad = 9.dp.toPx()
    val w = size.width - pad * 2f
    val h = size.height - pad * 2f
    val xs = points.indices.map { pad + if (points.size == 1) w / 2f else w * it / (points.size - 1) }
    val ys = points.map { pad + h * (1f - part(it.value) * grow) }
    val line = Path().apply {
        moveTo(xs[0], ys[0])
        for (i in 1..points.lastIndex) {
            // 两头水平的平滑曲线：不会在两点之间冲过最高最低
            val mid = (xs[i - 1] + xs[i]) / 2f
            cubicTo(mid, ys[i - 1], mid, ys[i], xs[i], ys[i])
        }
    }
    val area = Path().apply { addPath(line); lineTo(xs.last(), size.height); lineTo(xs.first(), size.height); close() }
    drawPath(area, Brush.verticalGradient(listOf(color.copy(alpha = 0.26f - 0.12f * focus), color.copy(alpha = 0f)), pad, size.height))
    val i = floor(at).toInt().coerceIn(0, points.lastIndex)
    val j = (i + 1).coerceAtMost(points.lastIndex)
    val f = at - i
    val x = xs[i] + (xs[j] - xs[i]) * f
    val ease = f * f * (3f - 2f * f)
    val y = ys[i] + (ys[j] - ys[i]) * ease
    if (focus > 0.01f) {
        // 手指处一束光照在曲线下面
        drawPath(area, Brush.radialGradient(listOf(color.copy(alpha = 0.5f * focus), color.copy(alpha = 0f)), Offset(x, y), size.height * 0.95f))
    }
    val stroke = Stroke(3.dp.toPx(), cap = StrokeCap.Round)
    drawPath(line, color.copy(alpha = 1f - 0.68f * focus), style = stroke)
    if (focus > 0.01f) {
        drawPath(line, Brush.radialGradient(0f to color.copy(alpha = focus), 0.45f to color.copy(alpha = 0.7f * focus), 1f to color.copy(alpha = 0f), center = Offset(x, y), radius = size.width * 0.3f), style = stroke)
    }
    drawCircle(color.copy(alpha = 0.18f * focus), 15.dp.toPx() * focus, Offset(x, y))
    drawCircle(color, (4.5f + 2.5f * focus).dp.toPx(), Offset(x, y))
    drawCircle(Color.White, (1.8f + 1.4f * focus).dp.toPx(), Offset(x, y))
}

/** 按住 0.3 秒或横着划过起步距离开始选；先竖着动就整次让给外面的列表。 */
private fun Modifier.chartTouch(count: Int, haptics: HapticFeedback, onSelect: (Int) -> Unit): Modifier = pointerInput(count) {
    fun indexAt(x: Float) = (x / size.width * count - 0.5f).roundToInt().coerceIn(0, count - 1)
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        var x = down.position.x
        var time = down.uptimeMillis
        while (true) {
            val wait = HOLD_MS - (time - down.uptimeMillis)
            val event = (if (wait > 0) withTimeoutOrNull(wait) { awaitPointerEvent() } else null) ?: break
            val change = event.changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
            if (!change.pressed || change.isConsumed) return@awaitEachGesture
            time = change.uptimeMillis
            x = change.position.x
            val moved = change.position - down.position
            if (abs(moved.y) > viewConfiguration.touchSlop && abs(moved.y) > abs(moved.x)) return@awaitEachGesture
            if (abs(moved.x) > viewConfiguration.touchSlop) {
                change.consume()
                break
            }
        }
        var chosen = -1
        fun pick(to: Int) {
            if (to == chosen) return
            chosen = to
            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            onSelect(to)
        }
        try {
            pick(indexAt(x))
            while (true) {
                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                change.consume()
                if (!change.pressed) break
                pick(indexAt(change.position.x))
            }
        } finally {
            onSelect(-1)
        }
    }
}

private const val HOLD_MS = 300L
