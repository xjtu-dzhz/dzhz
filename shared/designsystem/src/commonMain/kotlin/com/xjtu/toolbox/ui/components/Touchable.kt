package com.xjtu.toolbox.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.ui.glass.coui.CouiPressMotion
import com.xjtu.toolbox.ui.glass.coui.CouiTouchMotion
import com.xjtu.toolbox.ui.glass.coui.SpotlightPreset
import com.xjtu.toolbox.ui.glass.coui.couiPressMotion
import com.xjtu.toolbox.ui.glass.coui.couiTouchMotion
import com.xjtu.toolbox.ui.glass.coui.rememberCouiPressMotion
import com.xjtu.toolbox.ui.glass.coui.rememberCouiSpotlight
import com.xjtu.toolbox.ui.glass.coui.rememberCouiTouchMotion
import com.xjtu.toolbox.ui.theme.LocalIsDarkTheme

/**
 * 实底控件被手碰到时的那一套：按下微缩、手指带着走时拉扯压扁、指尖有光、手指旁边的边亮起来，松手一起弹回。
 * 按钮、胶囊、搜索框、工具条都用它，不各接各的。两步：[touchable] 挂在最外面管手势和形变，[solidSurface] 画实底。
 *
 * 玻璃圆钮有自己的渲染器，不走这里。
 */
@Stable
class Touch internal constructor(
    internal val enabled: Boolean,
    internal val dark: Boolean,
    private val follow: CouiTouchMotion?,
    private val press: CouiPressMotion?,
    internal val rim: RimTouch,
    private val lightInput: Modifier,
    internal val light: (DrawScope.() -> Unit)?,
    private val letGoOnScroll: Boolean,
) {
    internal fun input(modifier: Modifier): Modifier {
        var m = modifier
        if (follow != null) m = m.couiTouchMotion(follow, expanded = enabled, cancelOnConsumedMove = letGoOnScroll)
        if (press != null) m = m.couiPressMotion(press, enabled = enabled, cancelOnConsumedMove = letGoOnScroll)
        return m.then(lightInput).trackRimTouch(rim, enabled)
    }

    internal fun pose(scope: GraphicsLayerScope) = with(scope) {
        val pressed = (press?.scale?.value ?: 1f) - 1f
        translationX = follow?.translationX?.value ?: 0f
        translationY = follow?.translationY?.value ?: 0f
        scaleX = (follow?.scaleX?.value ?: 1f) + pressed
        scaleY = (follow?.scaleY?.value ?: 1f) + pressed
    }
}

/**
 * @param light 指尖光有多大：大按钮 OpaqueMedium、小圆钮 OpaqueSmall、一排胶囊 ChipTab；null 是不要光
 * @param follow 跟着手指拉扯；小圆钮、日历上的小按钮不要
 * @param press 按下微缩；输入框这类长条不要
 * @param letGoOnScroll 放在能滚动的列表里：手指一开始滚动就松开
 */
@Composable
fun rememberTouch(
    enabled: Boolean = true, light: SpotlightPreset? = SpotlightPreset.OpaqueMedium1, follow: Boolean = true, press: Boolean = true, letGoOnScroll: Boolean = false,
): Touch {
    val dark = LocalIsDarkTheme.current
    val followed = if (follow) rememberCouiTouchMotion(expanded = enabled) else null
    val pressed = if (press) rememberCouiPressMotion() else null
    val rim = rememberRimTouch()
    val (input, glow) = if (light == null) Modifier to null
    else rememberCouiSpotlight(interactive = enabled, preset = light, dark = dark, cancelOnConsumedMove = letGoOnScroll)
    return remember(enabled, dark, followed, pressed, rim, input, glow, letGoOnScroll) { Touch(enabled, dark, followed, pressed, rim, input, glow, letGoOnScroll) }
}

/** 接手势、跟着变形。[more] 在形变之后接着改这一层（再乘缩放、加位移、改透明度）。 */
fun Modifier.touchable(touch: Touch, more: GraphicsLayerScope.() -> Unit = {}): Modifier =
    touch.input(this).graphicsLayer { touch.pose(this); more() }

/** 指尖的光。画在底色上、字的下面。 */
fun Modifier.touchLight(touch: Touch): Modifier = if (touch.light == null) this else drawBehind { touch.light.invoke(this) }

/**
 * 实底：裁成 [shape]，铺 [fill]，上沿一道细光，指尖的光混在底色上。
 *
 * @param solid 主色那种饱和的底
 * @param raised 浮起几成，影子跟着它；深色下没有影子，靠底色亮一级分开
 * @param shown 整块显出几成
 */
fun Modifier.solidSurface(
    touch: Touch, shape: Shape, fill: Color, solid: Boolean = false, elevation: Dp = 12.dp, raised: () -> Float = { 0f }, shown: () -> Float = { 1f },
): Modifier = graphicsLayer {
    alpha = shown().coerceIn(0f, 1f)
    shadowElevation = if (touch.dark) 0f else elevation.toPx() * raised().coerceIn(0f, 1f)
    ambientShadowColor = FloatShade
    spotShadowColor = FloatShade
    this.shape = shape
    clip = true
}.softRim(shape, fill, solid, touch.dark, touch.rim).touchLight(touch)

/** 浮起来的东西影子的颜色，各处同一个。 */
internal val FloatShade = Color.Black.copy(alpha = 0.3f)
