package com.xjtu.toolbox.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalWindowInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 壁纸上该盖多浓的底色、该糊多少，按这张壁纸自己算。
 *
 * [scrim] 是底色遮罩的不透明度：盖上之后，正文色在九成的位置上都达到要求的对比度。
 * [blur] 是建议的模糊半径（dp）：壁纸越花越要糊，字底下细节碎比明暗不够更难读。
 */
@Immutable
data class WallpaperProtection(val scrim: Float, val blur: Int)

/**
 * 按壁纸算保护：[minContrast] 是这一页压在壁纸上的字要达到的对比度（正文 4.5，只有大标题时 3）。
 * [extraCover] 是用户在滑条上额外加的遮罩（0 = 自动值），只能加、不能减到看不清。
 * 没有图（系统壁纸、还没解码）时按 [fallback] 盖。
 */
@Composable
fun rememberWallpaperProtection(
    image: String,
    surface: Color,
    ink: Color,
    minContrast: Float,
    extraCover: Float = 0f,
    fallback: Float = 0.8f,
): WallpaperProtection {
    val frost = rememberFrostedImage(image)
    val window = LocalWindowInfo.current.containerSize
    val aspect = if (window.height > 0) window.width.toFloat() / window.height else 0.5f
    var computed by remember(image) { mutableStateOf<WallpaperProtection?>(null) }
    LaunchedEffect(frost, surface, ink, minContrast, aspect) {
        val source = frost ?: return@LaunchedEffect
        computed = withContext(Dispatchers.Default) { measureProtection(source, surface, ink, minContrast, aspect) }
    }
    val base = computed
    val scrim by animateFloatAsState(
        ((base?.scrim ?: fallback) + extraCover).coerceIn(0f, 0.95f),
        tween(240),
        label = "wallpaperScrim",
    )
    return WallpaperProtection(scrim, base?.blur ?: 0)
}

/** 滑条（20–100，默认 100）换成额外遮罩：100 = 只用自动值，往下拉每少 10 多盖 8%。 */
fun extraCoverOf(opacity: Int): Float = ((100 - opacity) / 100f * 0.8f).coerceAtLeast(0f)

internal fun measureProtection(
    frost: ImageBitmap,
    surface: Color,
    ink: Color,
    minContrast: Float,
    viewAspect: Float,
): WallpaperProtection {
    val pixels = runCatching { frost.toPixelMap() }.getOrNull() ?: return WallpaperProtection(0.8f, MAX_BLUR)
    // 壁纸按 Crop 铺满屏幕：只看屏幕上露出来的中间那块
    val imageAspect = pixels.width.toFloat() / pixels.height
    val (w, h) = if (imageAspect > viewAspect) {
        (pixels.height * viewAspect).roundToInt().coerceAtLeast(1) to pixels.height
    } else {
        pixels.width to (pixels.width / viewAspect).roundToInt().coerceAtLeast(1)
    }
    val x0 = (pixels.width - w) / 2
    val y0 = (pixels.height - h) / 2
    val needs = ArrayList<Float>(w * h)
    var edges = 0f
    var edgeCount = 0
    for (y in y0 until y0 + h) for (x in x0 until x0 + w) {
        val c = pixels[x, y]
        needs += coverNeeded(c, surface, ink, minContrast)
        val l = c.luminance()
        if (x + 1 < x0 + w) { edges += abs(l - pixels[x + 1, y].luminance()); edgeCount++ }
        if (y + 1 < y0 + h) { edges += abs(l - pixels[x, y + 1].luminance()); edgeCount++ }
    }
    needs.sort()
    val scrim = needs[((needs.size - 1) * 0.9f).roundToInt()].coerceIn(MIN_SCRIM, MAX_SCRIM)
    // 低清图上相邻格的明暗起伏：纯色≈0，普通照片 0.02–0.06，密集纹理更高
    val busy = if (edgeCount == 0) 0f else edges / edgeCount
    val blur = (MIN_BLUR + (MAX_BLUR - MIN_BLUR) * ((busy - 0.01f) / 0.05f).coerceIn(0f, 1f)).roundToInt()
    return WallpaperProtection(scrim, blur)
}

/** 这一格要盖多浓的底色，[ink] 在上面才够 [minContrast]（二分，底色本身够不着时取满）。 */
private fun coverNeeded(pixel: Color, surface: Color, ink: Color, minContrast: Float): Float {
    if (contrastOf(pixel, ink) >= minContrast) return 0f
    var lo = 0f
    var hi = 1f
    repeat(10) {
        val mid = (lo + hi) / 2f
        if (contrastOf(lerp(pixel, surface, mid), ink) >= minContrast) hi = mid else lo = mid
    }
    return hi
}

private fun contrastOf(a: Color, b: Color): Float {
    val la = a.luminance()
    val lb = b.luminance()
    return (maxOf(la, lb) + 0.05f) / (minOf(la, lb) + 0.05f)
}

private const val MIN_SCRIM = 0.2f
private const val MAX_SCRIM = 0.85f
private const val MIN_BLUR = 4
private const val MAX_BLUR = 24
