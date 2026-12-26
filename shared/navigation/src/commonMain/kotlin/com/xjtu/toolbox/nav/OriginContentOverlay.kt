package com.xjtu.toolbox.nav

import com.xjtu.toolbox.ui.motion.smooth
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.LayerOutsets
import androidx.compose.ui.graphics.TileMode
import androidx.compose.runtime.remember
import com.xjtu.toolbox.ui.overlay.ElementSurface
import com.xjtu.toolbox.ui.overlay.ElementTransform
import com.xjtu.toolbox.ui.overlay.SurfaceFrame
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.util.lerp
import kotlin.math.roundToInt

/** 源卡片与目的页共用形变窗口；位置、裁剪、透明度只在绘制阶段更新。 */
@Composable
fun OriginContentOverlay(screenCornerPx: Float, windowColor: androidx.compose.ui.graphics.Color) {
    val transition = ExpandOrigins.contentTransition.value ?: return
    // 换手放在帧开头（帧回调里，绘制之前）：导航库在绘制阶段报的结束只记了一笔，这里下一帧才切 ending，
    // 原卡「放出来」和叠加层「不画」在同一帧的绘制里同时生效，中间没有空帧。之后再盖两帧才撤
    androidx.compose.runtime.LaunchedEffect(transition) {
        // 第一帧只组合、摆位不画，下一帧开头才和原卡换手（见 ContentTransition.overlayReady）
        androidx.compose.runtime.withFrameNanos { }
        transition.overlayReady = true
        var tail = 0
        while (true) {
            // 弹簧只在这里推：帧开头、绘制之前，时间用这一帧的。导航库收尾之后（卡面还在落位回弹）也是这里接着推
            transition.advance(androidx.compose.runtime.withFrameNanos { it })
            if (transition.lost) break
            // 导航库不报转场结束，收尾动画每帧都会上报：连着几帧没人报，就是没人会来收尾的残留。
            // 手势按着不动时没人上报是正常的，但久到离谱也照样收掉，不让卡面一直盖在页面上
            val idle = ++transition.framesSinceReport > STALE_FRAMES
            val over = transition.endRequested ||
                (idle && (!transition.held || transition.framesSinceReport > HELD_STALE_FRAMES))
            // 返回要等卡面停稳再和原卡换手，最多等 [TAIL_FRAMES] 帧
            if (over && (!transition.popping || !transition.moving || ++tail > TAIL_FRAMES)) break
        }
        transition.ending = true
        androidx.compose.runtime.withFrameNanos { }
        androidx.compose.runtime.withFrameNanos { }
        ExpandOrigins.finishContent(transition)
    }
    val origin = transition.origin
    val snapshot = origin.snapshot ?: return
    if (ButtonZoom.isCircle(origin)) {
        ButtonMorph(transition, origin.surface ?: remember(origin) { RecordedSurface(snapshot) }, screenCornerPx, windowColor)
        return
    }
    Box(
        Modifier.fillMaxSize().graphicsLayer {
            val window = transition.window
            val grown = transition.grown
            translationX = window.left
            translationY = window.top
            shape = ContentWindowShape(Size(window.width, window.height), lerp(origin.cornerPx, screenCornerPx, grown))
            clip = true
            // 整个卡面先合成再淡出，文字、玻璃高光与底色不会各自叠加变深。
            // 贴近原位时不淡出：原卡整段藏着，转场结束那一帧一次换手，不和原卡叠在一起。
            // 结束后叠加层还留两帧（防空帧），这两帧必须不画：原卡已经放出来了，两张半透明玻璃卡叠着会亮一下。
            // 「藏叠加层」和「放原卡」都在绘制阶段读同一个 ending，同一帧生效
            // 返回接近原位时真卡片接手，替身在它上面淡掉（见 ExpandOrigins.follow）
            alpha = if (transition.ending || !transition.overlayReady) 0f
            else CardZoom.veilAlpha(transition.grown, transition.popping) * transition.standIn
        }
            // 窗口比卡片长得快：多出来的部分用页面底色填上。
            // 回到原位附近时底色退掉，只剩卡面本身的材质，和原处的玻璃卡对得上
            .drawBehind {
                val grown = transition.grown
                var fill = CardZoom.fillAlpha(grown, transition.popping)
                if (origin.recorded) fill = maxOf(fill, smooth((transition.window.height / origin.size.height.coerceAtLeast(1f) - 1f) / 0.05f))
                val base = if (origin.recorded && origin.fill.isSpecified) lerp(origin.fill, windowColor, smooth(grown / 0.5f)) else windowColor
                if (fill > 0f) drawRect(base.copy(alpha = base.alpha * fill))
            }
            // 点开那一刻的按压压暗接着画，开头一小段里退掉
            .drawWithContent {
                drawContent()
                val dim = origin.pressDim * CardZoom.pressLeft(transition.grown, transition.popping)
                if (dim > 0f) drawRect(androidx.compose.ui.graphics.Color.Black.copy(alpha = dim))
            },
    ) {
        if (origin.recorded) {
            RecordedPicture(transition, snapshot)
            return@Box
        }
        // 卡面铺满窗口但不拉伸：内容等比放大一部分，其余由卡面自己按更大的尺寸排版，
        // 材质、边缘顺着延出去，内容不变形
        // 返回 [宽, 高, 缩放, 外扩]（屏幕像素）。卡面自己的圆角跟着放大，会比窗口的圆角大，四角露出底色：
        // 把卡面四边各外扩一点，让它的圆角整段落在窗口圆角之外，角上由窗口来裁
        fun fit(): FloatArray {
            val window = transition.window
            val from = origin.bounds
            val tight = minOf(
                window.width / from.width.coerceAtLeast(1f),
                window.height / from.height.coerceAtLeast(1f),
            ).coerceAtLeast(0.01f)
            // 放大和延边各担一部分：全靠放大，图标和字会放大好几倍叠在页面上
            val scale = if (tight > 1f) 1f + (tight - 1f) * FACE_ZOOM else tight
            val windowCorner = lerp(origin.cornerPx, screenCornerPx, transition.grown)
            val bleed = (origin.cornerPx * scale - windowCorner).coerceAtLeast(0f) * CORNER_BLEED
            return floatArrayOf(window.width, window.height, scale, bleed)
        }
        Box(
            Modifier.layout { measurable, _ ->
                val (w, h, scale, bleed) = fit()
                val width = ((w + bleed * 2f) / scale).roundToInt().coerceAtLeast(1)
                val height = ((h + bleed * 2f) / scale).roundToInt().coerceAtLeast(1)
                val placeable = measurable.measure(Constraints.fixed(width, height))
                layout(width, height) { placeable.place(0, 0) }
            }.graphicsLayer {
                val (_, _, scale, bleed) = fit()
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = scale
                scaleY = scale
                translationX = -bleed
                translationY = -bleed
            },
        ) { snapshot(Modifier.fillMaxSize()) }
    }
}

/** 录下的那张画面：不跟着窗口拉长，保持原来的大小贴着上沿，糊着化开。 */
@Composable
private fun RecordedPicture(transition: ExpandOrigins.ContentTransition, picture: @Composable (Modifier) -> Unit) {
    val own = remember(transition) { transition.origin.size }
    val density = LocalDensity.current
    Box(
        Modifier.size(with(density) { own.width.toDp() }, with(density) { own.height.toDp() }).graphicsLayer {
            val window = transition.window
            val (kx, ky) = CardZoom.pictureScale(Size(window.width, window.height), own)
            transformOrigin = TransformOrigin(0f, 0f)
            scaleX = kx
            scaleY = ky
            translationX = (window.width - own.width * kx) / 2f
            val left = CardZoom.pictureAlpha(transition.grown)
            alpha = left
            val blur = ButtonZoom.MorphBlur.toPx() * (1f - left)
            renderEffect = if (blur > 0.5f && left > 0f) BlurEffect(blur, blur, TileMode.Decal) else null
            outsets = IconOutsets
        },
    ) { picture(Modifier.fillMaxSize()) }
}

/**
 * 圆钮长成页面：从头到尾只有按钮自己的那块玻璃，窗口（[ButtonZoom.draw]）多大它多大，边和光泽一直在。
 * 变的是它背后垫的东西：贴近按钮时透出后面的画面，长开就垫实；图标停在正中、越来越糊地化开，
 * 页面内容在里面由糊变清浮出来，这时玻璃才退。返回倒着走，最后剩下的就是那颗按钮。
 */
@Composable
private fun ButtonMorph(
    transition: ExpandOrigins.ContentTransition, surface: ElementSurface, screenCornerPx: Float, pageColor: androidx.compose.ui.graphics.Color,
) {
    val origin = transition.origin
    val size = remember(origin) { origin.size }
    val density = LocalDensity.current
    /** 按钮的按压、跟手只在按钮那一端起作用，长开就没了。 */
    fun held(): ElementTransform {
        val near = 1f - ButtonZoom.backing(transition.grown)
        val now = surface.transform()
        return if (near >= 1f) now
        else ElementTransform(now.translation * near, 1f + (now.scaleX - 1f) * near, 1f + (now.scaleY - 1f) * near)
    }
    Box(
        // 转场结束、真按钮放出来的那一帧起不画；返回接近原位时真按钮接手，这里在它上面淡掉（见 ExpandOrigins.follow）
        Modifier.fillMaxSize().graphicsLayer { alpha = if (transition.ending || !transition.overlayReady) 0f else transition.standIn },
    ) {
        surface.Surface(size) {
            val grown = transition.grown
            val alpha = ButtonZoom.coverAlpha(grown)
            if (alpha <= 0f) return@Surface null
            val window = transition.window
            val now = held()
            val w = window.width * now.scaleX
            val h = window.height * now.scaleY
            SurfaceFrame(
                Rect(window.center + now.translation - Offset(w / 2f, h / 2f), Size(w, h)), alpha,
                corner = lerp(minOf(w, h) / 2f, screenCornerPx, grown).coerceAtMost(minOf(w, h) / 2f),
                backing = pageColor.copy(alpha = ButtonZoom.backing(grown)),
            )
        }
        Box(
            Modifier.size(with(density) { size.width.toDp() }, with(density) { size.height.toDp() }).graphicsLayer {
                val left = ButtonZoom.iconAlpha(transition.grown)
                val now = held()
                val at = transition.window.center + now.translation
                translationX = at.x - size.width / 2f
                translationY = at.y - size.height / 2f
                scaleX = now.scaleX
                scaleY = now.scaleY
                alpha = left
                val blur = ButtonZoom.MorphBlur.toPx() * (1f - left)
                renderEffect = if (blur > 0.5f && left > 0f) BlurEffect(blur, blur, TileMode.Decal) else null
                // 糊开的部分比图标大，不留余量会被切成方的
                outsets = IconOutsets
            },
            contentAlignment = Alignment.Center,
        ) { surface.content() }
    }
}

private val IconOutsets = LayerOutsets(all = ButtonZoom.MorphBlur * 2)

/** 元素没有交出自己的表面：退回它此刻录下的画面，铺在窗口里，长开时换成实底。 */
private class RecordedSurface(private val picture: @Composable (Modifier) -> Unit) : ElementSurface {
    override val transform: () -> ElementTransform = { ElementTransform.Identity }
    override val content: @Composable () -> Unit = {}

    @Composable
    override fun Surface(size: Size, frame: () -> SurfaceFrame?) {
        val density = LocalDensity.current
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = frame()?.alpha ?: 0f }.drawBehind {
            val now = frame() ?: return@drawBehind
            drawRoundRect(now.backing, now.rect.topLeft, now.rect.size, CornerRadius(now.corner ?: 0f))
        }) {
            Box(
                Modifier.size(with(density) { size.width.toDp() }, with(density) { size.height.toDp() }).graphicsLayer {
                    val now = frame()
                    alpha = if (now == null) 0f else 1f - now.backing.alpha
                    if (now == null || size.width <= 0f || size.height <= 0f) return@graphicsLayer
                    transformOrigin = TransformOrigin(0f, 0f)
                    translationX = now.rect.left
                    translationY = now.rect.top
                    scaleX = now.rect.width / size.width
                    scaleY = now.rect.height / size.height
                },
            ) { picture(Modifier.fillMaxSize()) }
        }
    }
}

/** 窗口比卡片大出来的倍数里，卡面内容跟着放大这么多，其余靠延边。 */
private const val FACE_ZOOM = 0.75f

/** 大圆角要外扩多少才盖住小圆角：两者半径之差的 1 − 1/√2。 */
private const val CORNER_BLEED = 0.2929f

/** 连着这么多帧没人上报进度就当残留：正常转场每帧都报，留几帧余量给卡顿。 */
private const val STALE_FRAMES = 4

/** 手势按着时最多容忍这么多帧没人上报。 */
private const val HELD_STALE_FRAMES = 240

/** 返回落位后最多再等这么多帧让回弹停稳。 */
private const val TAIL_FRAMES = 90

private class ContentWindowShape(private val window: Size, private val radius: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(RoundRect(Rect(0f, 0f, window.width, window.height), CornerRadius(radius)))
}
