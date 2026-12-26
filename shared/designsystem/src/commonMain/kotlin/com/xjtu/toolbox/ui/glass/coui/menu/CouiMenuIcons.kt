package com.xjtu.toolbox.ui.glass.coui.menu

import com.xjtu.toolbox.ui.motion.ramp
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * 有下一层的那一行，右边的箭头：平时朝右，下一层展开时弯下去朝下。[fold] 是展开了几成，绘制阶段读，跟着子菜单走，停在半路就停在半路。
 * 是一笔弯过去的：尖先走，两条腿慢半拍跟上，不是整个图标在转。
 */
@Composable
internal fun CouiMenuSubMenuArrow(color: Color, enabled: Boolean, fold: () -> Float) = Canvas(Modifier.size(width = 14.dp, height = 24.dp)) {
    val t = fold().coerceIn(0f, 1f)
    val tip = ramp(t, 0f, 0.72f) * 90f
    val legs = ramp(t, 0.1f, 1f) * 90f
    fun at(x: Float, y: Float, degrees: Float): Offset {
        val r = degrees * PI.toFloat() / 180f
        return center + Offset((x * cos(r) - y * sin(r)).dp.toPx(), (x * sin(r) + y * cos(r)).dp.toPx())
    }
    val path = Path().apply {
        val from = at(-2.3f, -4.6f, legs)
        val point = at(2.3f, 0f, tip)
        val to = at(-2.3f, 4.6f, legs)
        moveTo(from.x, from.y)
        lineTo(point.x, point.y)
        lineTo(to.x, to.y)
    }
    drawPath(path, color, if (enabled) 0.34f + 0.5f * t else 0.38f, Stroke(1.7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
}

