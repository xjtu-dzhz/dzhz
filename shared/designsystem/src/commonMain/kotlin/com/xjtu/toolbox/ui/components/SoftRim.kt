package com.xjtu.toolbox.ui.components

import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.unit.Dp
import com.xjtu.toolbox.ui.theme.LocalIsDarkTheme
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** 手指在按钮上的位置和按下的程度，给 [softRim] 点亮手指旁边那段边。 */
@Stable
class RimTouch internal constructor(private val scope: CoroutineScope) {
    internal var at by mutableStateOf(Offset.Zero)
    private val glow = Animatable(0f)
    internal val lit: Float get() = glow.value

    internal fun hold(on: Boolean) {
        scope.launch { glow.animateTo(if (on) 1f else 0f, spring(1f, if (on) 140f else 160f)) }
    }
}

@Composable
fun rememberRimTouch(): RimTouch {
    val scope = rememberCoroutineScope()
    return remember(scope) { RimTouch(scope) }
}

/** 只看触摸，不拦点击和滚动。 */
fun Modifier.trackRimTouch(touch: RimTouch, enabled: Boolean): Modifier = pointerInput(touch, enabled) {
    if (!enabled) return@pointerInput
    awaitEachGesture {
        touch.at = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).position
        touch.hold(true)
        try {
            while (true) {
                val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.pressed } ?: break
                touch.at = change.position
            }
        } finally {
            touch.hold(false)
        }
    }
}

/**
 * 实色按钮的表面，像光从上方落在一块润过的玻璃上：上沿一道细光，中间亮、往两头和往下自然淡没，底沿压一丝暗。
 * 没有一整圈的亮边。手指按住时，边从手指旁边开始微微亮起、往两边漫开，跟着手指走。
 *
 * @param solid 主色那种饱和的底：白光要亮一点才看得见
 */
fun Modifier.softRim(shape: Shape, fill: Color, solid: Boolean, dark: Boolean, touch: RimTouch): Modifier = drawWithCache {
    val path = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache)) }
    // 描边压在轮廓上，外面那半被裁掉，看见的是一半宽
    val fine = Stroke(2.dp.toPx())
    val wide = Stroke(5.dp.toPx())
    val top = when {
        solid -> if (dark) 0.34f else 0.46f
        else -> if (dark) 0.2f else 0.95f
    }
    // 底色只差一丝：上下差多了像早年的塑料按钮
    val body = Brush.verticalGradient(listOf(lerp(fill, Color.White, 0.02f), fill), endY = size.height * 0.7f)
    // 椭圆的光晕罩在上沿正中：横着收到两头，竖着不到一半高就没了
    val reach = size.width * 0.62f
    val fade = arrayOf(0f to 1f, 0.45f to 0.62f, 1f to 0f)
    fun light(alpha: Float, center: Offset, radius: Float) = Brush.radialGradient(
        *fade.map { (at, share) -> at to Color.White.copy(alpha = alpha * share) }.toTypedArray(), center = center, radius = radius,
    )
    val above = Brush.verticalGradient(
        0f to Color.White.copy(alpha = top), 0.22f to Color.White.copy(alpha = top * 0.35f), 0.5f to Color.Transparent,
    )
    val sheen = light(top * 0.22f, Offset(size.width / 2f, 0f), reach)
    val below = Brush.verticalGradient(0.6f to Color.Transparent, 1f to Color.Black.copy(alpha = if (solid) 0.04f else if (dark) 0.12f else 0.03f))
    val start = 20.dp.toPx()
    val end = 120.dp.toPx()
    onDrawBehind {
        drawRect(body)
        drawPath(path, below, style = fine)
        drawPath(path, sheen, style = wide)
        drawPath(path, above, style = fine)
        val lit = touch.lit
        if (lit > 0.01f) {
            // 从手指旁边一小段起，和里面的指尖光一起往两边漫；要比里面的光弱，不然看不出漫开
            drawPath(path, light((if (solid || dark) 0.18f else 0.4f) * lit, touch.at, start + (end - start) * lit), style = wide)
        }
    }
}

/** 浮在内容上面的实底：一层很淡的影子、上沿一道光。深色下影子看不见，靠底色亮一级分开。 */
@Composable
fun Modifier.floatingSurface(
    shape: Shape,
    fill: Color = floatingFill,
    elevation: Dp = 10.dp,
    rim: RimTouch = rememberRimTouch(),
): Modifier {
    val dark = LocalIsDarkTheme.current
    return shadow(if (dark) 0.dp else elevation, shape, ambientColor = FloatShade, spotColor = FloatShade).clip(shape).softRim(shape, fill, false, dark, rim)
}

/** 浮在内容上面的实底是什么颜色：深色下比卡片亮一级。 */
internal val floatingFill: Color
    @Composable get() = if (LocalIsDarkTheme.current) MiuixTheme.colorScheme.surfaceContainerHigh else MiuixTheme.colorScheme.surfaceContainer
