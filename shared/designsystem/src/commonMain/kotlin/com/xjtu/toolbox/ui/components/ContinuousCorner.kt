package com.xjtu.toolbox.ui.components

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp

/**
 * iOS 那种连续圆角：直边提前慢慢弯进去，过渡区是半径的 1.53 倍，比同半径的圆弧看着更大、更润。
 * 某个方向放不下这么长的过渡时，那一侧按放得下的长度收短，直到变回圆弧——所以 [radius] 给到短边一半就是胶囊，
 * 两头的圆不变，长边那侧仍是缓缓收进去的。
 */
@Immutable
data class ContinuousRoundedShape(val radius: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        if (size.minDimension <= 0f) return Outline.Rectangle(Rect(Offset.Zero, size))
        val r = with(density) { radius.toPx() }
        return Outline.Generic(Path().apply { addContinuousRoundRect(Rect(Offset.Zero, size), r, r) })
    }
}

/** 胶囊：半径取短边的一半。 */
val ContinuousCapsule: Shape = ContinuousRoundedShape(10_000.dp)

/** 过渡区最长是半径的几倍（UIKit 的连续圆角）。 */
internal const val CONTINUOUS_EXTENT = 1.528665f

/** 往路径里加一块连续圆角矩形，上面两角半径 [top]、下面两角 [bottom]（像素），超过短边一半按一半算。 */
internal fun Path.addContinuousRoundRect(rect: Rect, top: Float, bottom: Float) {
    val limit = rect.size.minDimension / 2f
    val t = top.coerceIn(0f, limit)
    val b = bottom.coerceIn(0f, limit)
    moveTo(rect.center.x, rect.top)
    corner(rect, Offset(rect.right, rect.top), -1f, 1f, t, clockwiseFromHorizontal = true)
    corner(rect, Offset(rect.right, rect.bottom), -1f, -1f, b, clockwiseFromHorizontal = false)
    corner(rect, Offset(rect.left, rect.bottom), 1f, -1f, b, clockwiseFromHorizontal = true)
    corner(rect, Offset(rect.left, rect.top), 1f, 1f, t, clockwiseFromHorizontal = false)
    close()
}

/**
 * 画一个角。[at] 是矩形的角点，[sx]、[sy] 指向矩形里面。
 * [clockwiseFromHorizontal]：从横边进、竖边出；否则反过来。
 */
private fun Path.corner(rect: Rect, at: Offset, sx: Float, sy: Float, r: Float, clockwiseFromHorizontal: Boolean) {
    if (r <= 0f) return lineTo(at.x, at.y)
    // 每半边各按自己放得下多长的过渡来弯
    val alongX = half(((rect.width / 2f / r).coerceIn(1f, CONTINUOUS_EXTENT) - 1f) / (CONTINUOUS_EXTENT - 1f))
    val alongY = half(((rect.height / 2f / r).coerceIn(1f, CONTINUOUS_EXTENT) - 1f) / (CONTINUOUS_EXTENT - 1f))
    fun onX(i: Int) = Offset(at.x + sx * r * alongX[i * 2], at.y + sy * r * alongX[i * 2 + 1])
    fun onY(i: Int) = Offset(at.x + sx * r * alongY[i * 2 + 1], at.y + sy * r * alongY[i * 2])
    fun run(p: (Int) -> Offset, inward: Boolean) {
        val order = if (inward) intArrayOf(1, 2, 3, 4, 5, 6) else intArrayOf(5, 4, 3, 2, 1, 0)
        for (k in 0..1) {
            val a = p(order[k * 3]); val b = p(order[k * 3 + 1]); val c = p(order[k * 3 + 2])
            cubicTo(a.x, a.y, b.x, b.y, c.x, c.y)
        }
    }
    val first: (Int) -> Offset = if (clockwiseFromHorizontal) ::onX else ::onY
    val second: (Int) -> Offset = if (clockwiseFromHorizontal) ::onY else ::onX
    first(0).let { lineTo(it.x, it.y) }
    run(first, inward = true)
    run(second, inward = false)
}

/**
 * 半个角（直边 → 45 度处）的控制点，单位是半径：先是沿这条边离角点多远，再是离这条边多深。
 * [smooth] 0 = 圆弧，1 = 完整的连续圆角。
 */
private fun half(smooth: Float): FloatArray = FloatArray(Arc.size) { lerp(Arc[it], Smooth[it], smooth) }

private val Arc = floatArrayOf(
    1f, 0f, 0.86868f, 0f, 0.73864f, 0.02586f, 0.61732f, 0.07612f, 0.49599f, 0.12637f, 0.38575f, 0.20003f, 0.29289f, 0.29289f,
)
private val Smooth = floatArrayOf(
    CONTINUOUS_EXTENT, 0f, 1.08849f, 0f, 0.86841f, 0f, 0.63149f, 0.07491f, 0.50216f, 0.12199f, 0.38655f, 0.19646f, 0.29151f, 0.29151f,
)
