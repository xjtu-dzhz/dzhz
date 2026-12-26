package com.xjtu.toolbox.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.progressSemantics
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin
import top.yukonga.miuix.kmp.theme.LocalContentColor

/** 等待：和下拉刷新圆钮里同一道弧，转着的时候一伸一缩。给了 [progress] 就按进度画，不转。 */
@Composable
fun LoadingArc(
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    strokeWidth: Dp = (size.value * 0.11f).coerceIn(1.5f, 3f).dp,
    color: Color = Color.Unspecified,
    progress: (() -> Float)? = null,
) {
    val ink = color.takeOrElse { LocalContentColor.current }
    val turn = if (progress != null) null else rememberInfiniteTransition().animateFloat(0f, 360f, infiniteRepeatable(tween(1100, easing = LinearEasing)))
    Canvas(modifier.progressSemantics().size(size)) {
        val r = (this.size.minDimension - strokeWidth.toPx()) / 2f
        val line = arcLine(strokeWidth.toPx())
        drawArcTrack(ink, r, line)
        if (turn != null) drawArcPart(ink, r, turn.value, arcBreath(turn.value), line)
        else drawArcPart(ink, r, 0f, 360f * (progress?.invoke() ?: 0f).coerceIn(0f, 1f), line)
    }
}

/** 转到 [turn] 度时弧有多长：转一圈伸缩一次，不死板。 */
internal fun arcBreath(turn: Float): Float = 108f + 44f * sin(turn * PI / 180).toFloat()

internal fun arcLine(width: Float) = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round)

internal fun DrawScope.drawArcTrack(ink: Color, r: Float, line: Stroke, alpha: Float = 1f) = drawCircle(ink, r, alpha = 0.12f * alpha, style = line)

/** 从正上方转过 [turn] 度开始，画 [sweep] 度。 */
internal fun DrawScope.drawArcPart(ink: Color, r: Float, turn: Float, sweep: Float, line: Stroke, alpha: Float = 1f) {
    if (sweep > 2f && alpha > 0f) drawArc(ink, -90f + turn, sweep, false, Offset(center.x - r, center.y - r), Size(r * 2f, r * 2f), alpha, line)
}

/** 居中写一个对勾，[written] 是写了几成；[unit] 为 1 时宽 11.6。 */
internal fun DrawScope.drawTick(ink: Color, written: Float, unit: Float, line: Stroke) {
    if (written <= 0f) return
    val whole = Path().apply {
        moveTo(center.x - 5.6f * unit, center.y + 0.5f * unit)
        lineTo(center.x - 1.5f * unit, center.y + 4.5f * unit)
        lineTo(center.x + 6f * unit, center.y - 4.3f * unit)
    }
    val measure = PathMeasure().apply { setPath(whole, false) }
    drawPath(Path().also { measure.getSegment(0f, measure.length * written, it, true) }, ink, style = line)
}
