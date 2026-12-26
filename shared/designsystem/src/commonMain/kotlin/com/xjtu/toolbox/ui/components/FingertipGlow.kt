package com.xjtu.toolbox.ui.components

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.unit.Dp
import com.kyant.backdrop.RuntimeShader
import com.kyant.backdrop.asComposeShader
import com.kyant.backdrop.isRuntimeShaderSupported
import kotlin.math.pow
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangedIgnoreConsumed
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.ui.theme.LocalIsDarkTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * 屏幕能显示比白更亮的颜色（HDR）时，被拿起的卡片真的亮起来，最亮的边到原来的 [times] 倍。按倍数提亮，黑字还是黑的。
 * 由界面宿主提供，[ask] 告诉系统什么时候要用、用完就还，别处不受影响。
 */
class BrightLight(val times: Float, val ask: (Boolean) -> Unit)

val LocalBrightLight = staticCompositionLocalOf<BrightLight?> { null }

/** 按下时整块暗多少。suqi8、Mochi 的白卡片都是一成；深色卡片再暗看不出来，改成亮一成。 */
internal const val PRESS_SHADE = 0.1f

/** 离拿起的那张卡这么远以内，旁边的卡片才受影响。 */
private val NearReach = 96.dp

/**
 * 一片能长按换位置的卡片（首页）。
 * - 点一下、按住：只有这一张变暗。
 * - 按到长按：说明要挪动了。这张卡从手指处亮开、整张亮起来，边上最亮；挨着它的卡片只在朝着它的那条边上接到一线光，
 *   稍里面暗一点点。卡片之间的缝、离得远的卡片都不碰。
 *
 * 光的形状跟着卡片走，不是跟着手指的一个圆。卡片用 [fingertipGlow] 接。手指开始滚动列表就熄掉。只看触摸，不拦点击、长按和滚动。
 */
@Composable
fun GlowField(modifier: Modifier = Modifier, enabled: Boolean = true, light: CardLight = rememberCardLight(), content: @Composable BoxScope.() -> Unit) {
    CompositionLocalProvider(LocalCardLight provides light) {
        Box(modifier.onGloballyPositioned { light.coordinates = it }.pressLight(light, enabled), content = content)
    }
}

/** 拿起的卡片另外画在 [GlowField] 外面时，在外面建好，两边传同一个：里面照旧用，外面那张接 [liftedGlow]。 */
@Composable
fun rememberCardLight(): CardLight {
    val scope = rememberCoroutineScope()
    val bright = LocalBrightLight.current
    DisposableEffect(bright) { onDispose { bright?.ask?.invoke(false) } }
    return remember(scope, bright) { CardLight(scope, bright) }
}

@Composable
private fun rememberCardShader(): RuntimeShader? =
    remember { if (isRuntimeShaderSupported()) runCatching { RuntimeShader(CARD_LIGHT) }.getOrNull() else null }

/** 被拿起、跟着手走的那一张。手指始终按在卡片的同一点上，所以光从那一点亮开。 */
@Composable
fun Modifier.liftedGlow(light: CardLight, shape: Shape, corner: Dp): Modifier {
    val dark = LocalIsDarkTheme.current
    val shader = rememberCardShader()
    return drawWithCache {
        val edge = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache)) }
        onDrawWithContent {
            drawContent()
            if (light.lit.value > 0.005f || light.lift.value > 0.005f) {
                clipPath(edge) { paintLight(light, shader, Rect(Offset.Zero, size), light.grip, corner.toPx(), true, dark) }
            }
        }
    }
}

/** 卡片在 [GlowField] 里按下、长按时的样子，裁在 [shape] 里，[corner] 是它的圆角。不在里面时什么都不画。 */
@Composable
fun Modifier.fingertipGlow(shape: Shape, corner: Dp = 24.dp): Modifier {
    val light = LocalCardLight.current ?: return this
    val dark = LocalIsDarkTheme.current
    val card = remember { CardPlace() }
    val shader = rememberCardShader()
    return onGloballyPositioned { card.coordinates = it }.drawWithCache {
        val edge = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache)) }
        onDrawWithContent {
            drawContent()
            // 没亮的时候不多裁一刀：一屏几十张卡
            if (light.lit.value > 0.005f || light.lift.value > 0.005f) clipPath(edge) { drawPressed(light, card, shader, corner.toPx(), dark) }
        }
    }
}

private fun DrawScope.drawPressed(light: CardLight, owner: CardPlace, shader: RuntimeShader?, corner: Float, dark: Boolean) {
    val whole = light.coordinates?.takeIf { it.isAttached } ?: return
    val place = owner.coordinates?.takeIf { it.isAttached } ?: return
    val origin = whole.localPositionOf(place, Offset.Zero)
    val at = light.at - origin
    // 认按下的那一刻落在谁身上：拖着走时手指经过别的卡片，不会让它们一张张跟着变
    val mine = light.pressed === owner || light.pressed == null && at.x in 0f..size.width && at.y in 0f..size.height
    if (mine && light.pressed == null) {
        light.pressed = owner
        light.grip = at
        light.card = size
        light.corner = corner
    }
    if (light.pressed == null) return
    val source = if (mine) Rect(Offset.Zero, size) else Rect(at - light.grip, light.card)
    if (!mine && (light.lift.value < 0.005f || !source.inflate(NearReach.toPx()).overlaps(Rect(Offset.Zero, size)))) return
    paintLight(light, shader, source, at, corner, mine, dark)
}

private fun DrawScope.paintLight(light: CardLight, shader: RuntimeShader?, source: Rect, at: Offset, corner: Float, mine: Boolean, dark: Boolean) {
    val lit = light.lit.value.coerceIn(0f, 1f)
    val lift = light.lift.value.coerceIn(0f, 1f)
    if (shader == null) {
        if (mine) drawRect(if (dark) Color.White else Color.Black, alpha = PRESS_SHADE * lit * (if (dark) 1f else 1f - lift))
        return
    }
    shader.setFloatUniform("size", size.width, size.height)
    shader.setFloatUniform("corner", corner)
    shader.setFloatUniform("source", source.left, source.top, source.right, source.bottom)
    shader.setFloatUniform("sourceCorner", light.corner)
    shader.setFloatUniform("finger", at.x, at.y)
    // 光从手指处漫开，走到 1 时盖过整张卡最远的角
    shader.setFloatUniform("front", light.open.value * size.getDiagonal() * 2f)
    shader.setFloatUniform("lit", lit)
    shader.setFloatUniform("lift", lift)
    shader.setFloatUniform("mine", if (mine) 1f else 0f)
    shader.setFloatUniform("dark", if (dark) 1f else 0f)
    shader.setFloatUniform("dp", 1.dp.toPx())
    shader.setFloatUniform("gain", 0f)
    drawRect(ShaderBrush(shader.asComposeShader()))
    val bright = light.bright
    if (bright != null && lift > 0.005f) {
        // 屏幕上的数值和亮度差一个 2.2 次方，倍数要先换算，不然一大片都顶到最亮
        shader.setFloatUniform("gain", bright.times.pow(1f / 2.2f) - 1f)
        drawRect(ShaderBrush(shader.asComposeShader()), blendMode = BlendMode.Modulate)
    }
}

private fun Size.getDiagonal() = Offset(width, height).getDistance()

/** 离拿起的那张卡越近越亮，按两张卡的边算距离，所以光是贴着边的一条，不是一个圆。 */
private const val CARD_LIGHT = """
uniform float2 size;
uniform float corner;
uniform float4 source;
uniform float sourceCorner;
uniform float2 finger;
uniform float front;
uniform float lit;
uniform float lift;
uniform float mine;
uniform float dark;
uniform float dp;
uniform float gain;

float box(float2 p, float2 c, float2 h, float r) {
    float2 q = abs(p - c) - h + r;
    return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;
}

half4 main(float2 p) {
    float own = max(-box(p, size * 0.5, size * 0.5, min(corner, min(size.x, size.y) * 0.5)), 0.0);
    float light;
    float shade;
    if (mine > 0.5) {
        float open = lift * (1.0 - smoothstep(front * 0.4, front + 1.0, distance(p, finger)));
        light = open * (0.3 + 0.7 * exp(-own / (5.0 * dp)));
        shade = 0.1 * lit * (1.0 - open);
    } else {
        float2 c = (source.xy + source.zw) * 0.5;
        float2 h = (source.zw - source.xy) * 0.5;
        float d = max(box(p, c, h, sourceCorner), 0.0);
        float near = exp(-(d * d) / (900.0 * dp * dp));
        light = lift * near * (0.2 + 0.8 * exp(-own / (2.5 * dp)));
        shade = 0.05 * lift * (1.0 - near) * (1.0 - smoothstep(0.0, 96.0 * dp, d));
    }
    if (gain > 0.0) {
        float g = 1.0 + gain * light;
        return half4(g, g, g, 1.0);
    }
    if (dark > 0.5) {
        float a = mine > 0.5 ? 0.1 * lit * (1.0 - 0.5 * lift) + 0.2 * light : 0.22 * light;
        return half4(half(a));
    }
    float w = (mine > 0.5 ? 0.22 : 0.5) * light;
    return half4(half3(w), w + shade * (1.0 - w));
}
"""

/** 一片卡片共用的那束光：手指在哪、按下几成 [lit]、长按几成 [lift]。光心用弹簧追手指，拖着时有一点拖尾。 */
@Stable
class CardLight internal constructor(private val scope: CoroutineScope, internal val bright: BrightLight? = null) {
    private val x = Animatable(0f)
    private val y = Animatable(0f)
    internal val lit = Animatable(0f)
    internal val lift = Animatable(0f)
    internal val open = Animatable(0.12f)
    internal val at: Offset get() = Offset(x.value, y.value)
    internal var coordinates: LayoutCoordinates? = null

    /** 按下时落在哪张卡上；只在绘制里认一次。 */
    internal var pressed: Any? = null

    /** 手指按在卡片上的哪一点、那张卡多大：拿起后它跟着手走，这两样就定出它此刻在哪。 */
    internal var grip = Offset.Zero
    internal var card = Size.Zero
    internal var corner = 0f

    internal fun press(to: Offset) {
        scope.launch {
            x.snapTo(to.x)
            y.snapTo(to.y)
            // 位置先到，再重新认是哪张卡
            pressed = null
            open.snapTo(0.12f)
            lit.animateTo(1f, spring(1f, 620f, 0.001f))
        }
    }

    internal fun raise() {
        bright?.ask?.invoke(true)
        scope.launch { lift.animateTo(1f, spring(1f, 170f, 0.001f)) }
        scope.launch { open.animateTo(1f, spring(1f, 90f, 0.001f)) }
    }

    internal fun follow(to: Offset) {
        scope.launch { x.animateTo(to.x, spring(0.85f, 420f)) }
        scope.launch { y.animateTo(to.y, spring(0.85f, 420f)) }
    }

    /** 点得再快也先暗到七成再退，不然轻点什么都看不见。 */
    internal fun release() {
        scope.launch {
            if (lift.value == 0f && !lift.isRunning) return@launch
            lift.animateTo(0f, spring(1f, 130f, 0.001f))
            bright?.ask?.invoke(false)
        }
        scope.launch {
            if (lit.value < 0.7f) lit.animateTo(0.7f, spring(1f, 900f))
            lit.animateTo(0f, spring(1f, 130f, 0.001f))
        }
    }
}

private fun Modifier.pressLight(light: CardLight, enabled: Boolean): Modifier = pointerInput(light, enabled) {
    if (!enabled) return@pointerInput
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        light.press(down.position)
        try {
            // 长按以前动了、被列表接走，就是在滚动，熄掉
            val ended = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                while (true) {
                    val change = awaitPointerEvent(PointerEventPass.Final).changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed || change.isConsumed && change.positionChangedIgnoreConsumed()) break
                    if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) break
                }
                true
            } ?: false
            if (ended) return@awaitEachGesture
            light.raise()
            // 之后卡片跟着手走，移动会被它消费掉，光照样跟
            while (true) {
                val change = awaitPointerEvent(PointerEventPass.Final).changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) break
                light.follow(change.position)
            }
        } finally {
            light.release()
        }
    }
}

private val LocalCardLight = staticCompositionLocalOf<CardLight?> { null }

/** 只在绘制时读，不用做成状态：位置变了那一帧本来就要重画。 */
private class CardPlace {
    var coordinates: LayoutCoordinates? = null
}
