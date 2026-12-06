package com.xjtu.toolbox.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * 这一页壁纸顶上的底雾。[fog] 由这一页的顶栏接上：顶栏自己的雾淡入多少，底雾就退多少，
 * 任何时刻顶上只有一层模糊、一层压暗。
 */
@Stable
class WallpaperVeilState {
    var fog: () -> Float by mutableStateOf({ 0f })
}

/**
 * 非 null = 这一页的壁纸顶上铺了底雾：顶栏一带（状态栏、标题、刊头）一律白字，顶栏自己的压暗也加深一档。
 * 壁纸宿主和首页各自提供；没有自定义壁纸时为 null。
 */
val LocalWallpaperVeil = compositionLocalOf<WallpaperVeilState?> { null }

/** 底雾与顶栏压暗用的同一种深灰。 */
val WallpaperVeilTint = Color(0xFF1C1C1E)

/**
 * 画在壁纸层里的顶部底雾：上面一段是糊过的壁纸加压暗，往下按二次曲线收到零，没有边。
 * 顶栏一带全是字，又永远在屏幕最显眼的位置，是整页唯一常驻保护的地方；
 * 压多暗按壁纸顶上那一条自己算，白字够 3:1 即止。它是壁纸的一部分，卡片玻璃和顶栏模糊采到的都是带雾的壁纸。
 */
@Composable
fun WallpaperTopVeil(image: String, state: WallpaperVeilState?, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val inset = WindowInsets.statusBars.getTop(density).toFloat()
    val fullPx = inset + with(density) { VEIL_FULL.toPx() }
    val tailPx = with(density) { VEIL_TAIL.toPx() }
    val alpha = rememberTopVeilAlpha(image)
    Box(modifier.fillMaxSize().graphicsLayer { this.alpha = 1f - (state?.fog?.invoke() ?: 0f).coerceIn(0f, 1f) }) {
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    drawRect(veilBrush(Color.Black, 1f, 1f, fullPx, tailPx), blendMode = BlendMode.DstIn)
                },
        ) {
            HeroCustomBackground(image, Modifier.fillMaxSize(), blur = VEIL_BLUR)
        }
        Spacer(Modifier.fillMaxSize().drawBehind { drawRect(veilBrush(WallpaperVeilTint, alpha(), VEIL_EDGE, fullPx, tailPx)) })
    }
}

/** 自上而下：[top] 缓缓降到 [fullPx] 处的 [top]×[edge]，再在 [tailPx] 里按二次曲线收到零。 */
private fun veilBrush(color: Color, top: Float, edge: Float, fullPx: Float, tailPx: Float): Brush {
    val end = fullPx + tailPx
    val stops = ArrayList<Pair<Float, Color>>(VEIL_STOPS + 2)
    stops += 0f to color.copy(alpha = top)
    for (i in 0..VEIL_STOPS) {
        val r = 1f - i / VEIL_STOPS.toFloat()
        stops += (fullPx + tailPx * (1f - r)) / end to color.copy(alpha = top * edge * r * r)
    }
    return Brush.verticalGradient(colorStops = stops.toTypedArray(), startY = 0f, endY = end)
}

@Composable
private fun rememberTopVeilAlpha(image: String): () -> Float {
    val frost = rememberFrostedImage(image)
    val window = LocalWindowInfo.current.containerSize
    val aspect = if (window.height > 0) window.width.toFloat() / window.height else 0.5f
    var need by remember(image) { mutableStateOf(VEIL_DEFAULT) }
    LaunchedEffect(frost, aspect) {
        val source = frost ?: return@LaunchedEffect
        need = withContext(Dispatchers.Default) { measureTopVeil(source, aspect) }
    }
    val animated = animateFloatAsState(need, tween(240), label = "wallpaperVeil")
    return { animated.value }
}

/** 壁纸顶上那一条（屏幕露出部分的上四分之一）九成的位置上，白字够 [VEIL_CONTRAST] 要压多暗。 */
internal fun measureTopVeil(frost: ImageBitmap, viewAspect: Float): Float {
    val pixels = runCatching { frost.toPixelMap() }.getOrNull() ?: return VEIL_DEFAULT
    val imageAspect = pixels.width.toFloat() / pixels.height
    val (w, h) = if (imageAspect > viewAspect) {
        (pixels.height * viewAspect).roundToInt().coerceAtLeast(1) to pixels.height
    } else {
        pixels.width to (pixels.width / viewAspect).roundToInt().coerceAtLeast(1)
    }
    val x0 = (pixels.width - w) / 2
    val y0 = (pixels.height - h) / 2
    val band = (h * 0.26f).roundToInt().coerceAtLeast(1)
    val needs = ArrayList<Float>(w * band)
    for (y in y0 until y0 + band) for (x in x0 until x0 + w) {
        val pixel = pixels[x, y]
        var lo = 0f
        var hi = 1f
        repeat(8) {
            val mid = (lo + hi) / 2f
            if (1.05f / (lerp(pixel, WallpaperVeilTint, mid).luminance() + 0.05f) >= VEIL_CONTRAST) hi = mid else lo = mid
        }
        needs += hi
    }
    needs.sort()
    // 标题不在最顶上，那里的雾已经比顶端淡一点：按顶端折回去
    return (needs[((needs.size - 1) * 0.9f).roundToInt()] / 0.9f).coerceIn(VEIL_MIN, VEIL_MAX)
}

/** 底雾铺到状态栏以下这么高（大标题、分段条、首页刊头都在里面），再往下 [VEIL_TAIL] 收完；模糊、浓度与顶栏收起后的雾同一档。 */
private val VEIL_FULL = 118.dp
private val VEIL_TAIL = 72.dp
private const val VEIL_EDGE = 0.6f
private const val VEIL_BLUR = 11
private const val VEIL_STOPS = 8
private const val VEIL_CONTRAST = 3.2f
private const val VEIL_MIN = 0.22f
private const val VEIL_MAX = 0.52f
private const val VEIL_DEFAULT = 0.4f

/** 有底雾的页面在前台时，状态栏图标要换成白的；几页同时在组合里，按「还有几页要」计数。 */
object StatusBarIcons {
    var lightRequests by mutableIntStateOf(0)
        internal set
}

/** 这一页看得见时让状态栏图标用白色（见 [StatusBarIcons]）。 */
@Composable
fun LightStatusBarIcons() {
    val visible = LocalPageVisible.current.value
    DisposableEffect(visible) {
        if (visible) StatusBarIcons.lightRequests++
        onDispose { if (visible) StatusBarIcons.lightRequests-- }
    }
}
