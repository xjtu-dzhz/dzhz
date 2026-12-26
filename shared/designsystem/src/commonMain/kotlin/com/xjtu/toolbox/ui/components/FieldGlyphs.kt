package com.xjtu.toolbox.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp

/** 眼睛：粗线、宽眼形、实心瞳仁带一点高光。睁开、合上是同一条眼皮在动，合上是一道弧线和三根短睫毛，没有那道斜杠。 */
@Composable
internal fun EyeGlyph(open: Boolean, color: Color, modifier: Modifier = Modifier) {
    val t by animateFloatAsState(if (open) 1f else 0f, spring(0.82f, 380f, 0.001f))
    Canvas(modifier.size(26.dp)) {
        val u = size.width / 26f
        val line = Stroke(2.3f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        // 眼角尖、中间饱满
        fun lid(bend: Float) = Path().apply { moveTo(2.4f * u, 13f * u); cubicTo(7.2f * u, (13f + bend) * u, 18.8f * u, (13f + bend) * u, 23.6f * u, 13f * u) }
        val seen = t.coerceIn(0f, 1f)
        drawPath(lid(9.2f), color, style = line)
        if (seen > 0.02f) drawPath(lid(lerp(9.2f, -9.2f, t)), color, style = line)
        if (seen > 0.05f) {
            drawCircle(color, 3.9f * u * seen, Offset(13f * u, 13f * u))
            drawCircle(Color.White, 1.15f * u * seen, Offset(14.4f * u, 11.6f * u), alpha = 0.92f * seen)
        }
        val lash = (1f - seen * 2f).coerceIn(0f, 1f)
        if (lash > 0f) for ((x, y, dx) in listOf(Triple(6.4f, 17.6f, -1.9f), Triple(13f, 20.2f, 0f), Triple(19.6f, 17.6f, 1.9f))) {
            drawLine(color, Offset(x * u, y * u), Offset((x + dx * lash) * u, (y + 2.9f * lash) * u), line.width, StrokeCap.Round, alpha = lash)
        }
    }
}

/** 清除：一个细的叉。 */
@Composable
internal fun ClearGlyph(color: Color, modifier: Modifier = Modifier) = Canvas(modifier.size(24.dp)) {
    val a = size.width * 0.32f
    val b = size.width * 0.68f
    drawLine(color, Offset(a, a), Offset(b, b), 2.2.dp.toPx(), StrokeCap.Round)
    drawLine(color, Offset(b, a), Offset(a, b), 2.2.dp.toPx(), StrokeCap.Round)
}
