package com.xjtu.toolbox.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/** 页面上压字的那张壁纸快照（与卡片玻璃那份分开：卡片不采样时字也要取色）。 */
val LocalWallpaperInkSource = staticCompositionLocalOf<WallpaperGlass?> { null }

/**
 * 直接压在壁纸上的字（刊头、组标题、顶栏标题）该用的颜色与贴着字形的柔光。
 * [track] 挂在字上：位置一变就重采字底下那块背景。
 */
@Immutable
class WallpaperInk(val color: Color, val shadow: Shadow?, val track: Modifier)

/**
 * 按字底下那块背景（[glass] 的模糊快照）选黑 / 白字，再贴着字形叠一圈反色柔光兜底。
 *
 * 字色不追着背景跳：现在这个颜色还看得清就不换（比换色的门槛低一档）；要换也得在新背景上停住
 * [INK_SETTLE_MS] 才换，滚动中掠过的不算；换的时候缓慢过渡。柔光的浓度按缺多少对比连续变。
 * [glass] 为 null（没有壁纸）时原样返回 [preferred]、不加柔光。
 */
@Composable
fun rememberWallpaperInk(preferred: Color, glass: WallpaperGlass? = LocalWallpaperInkSource.current): WallpaperInk {
    val haloRadius = with(LocalDensity.current) { 7.dp.toPx() }
    if (glass == null) return remember(preferred) { WallpaperInk(preferred, null, Modifier) }
    val bounds = remember(glass) { mutableStateOf<Rect?>(null) }
    var settled by remember(glass, preferred) { mutableStateOf(InkPick(preferred, MIN_CONTRAST)) }
    val pick by remember(glass, preferred) {
        derivedStateOf {
            val samples = bounds.value?.let(glass::sampleColors).orEmpty()
            if (samples.isEmpty()) settled else pickInk(samples, preferred, settled.color)
        }
    }
    LaunchedEffect(glass, preferred) {
        var first = true
        snapshotFlow { pick }.collectLatest { next ->
            if (!first && next.color != settled.color) delay(INK_SETTLE_MS)
            first = false
            settled = next
        }
    }
    val track = remember(glass) {
        Modifier.onGloballyPositioned { c ->
            val next = glass.backgroundBoundsOf(c) ?: return@onGloballyPositioned
            val prev = bounds.value
            if (prev == null || abs(prev.top - next.top) > 2f || abs(prev.left - next.left) > 2f) bounds.value = next
        }
    }
    val color by animateColorAsState(settled.color, tween(INK_FADE_MS), label = "wallpaperInk")
    // 够清楚时只留很淡的一圈，免得像贴纸；越不够越浓
    val lack = ((CLEAR_CONTRAST - settled.contrast) / (CLEAR_CONTRAST - KEEP_CONTRAST)).coerceIn(0f, 1f)
    val haloAlpha by animateFloatAsState(0.16f + 0.5f * lack, tween(INK_FADE_MS), label = "wallpaperHalo")
    val halo = if (color.luminance() > 0.5f) Color.Black else Color.White
    return WallpaperInk(color, Shadow(halo.copy(alpha = haloAlpha), Offset.Zero, haloRadius), track)
}

private data class InkPick(val color: Color, val contrast: Float)

private fun pickInk(samples: List<Color>, preferred: Color, current: Color): InkPick {
    fun worst(ink: Color): Float = samples.minOf { contrast(it, ink) }
    val stay = worst(current)
    if (stay >= KEEP_CONTRAST) return InkPick(current, stay)
    val keep = worst(preferred)
    if (keep >= MIN_CONTRAST) return InkPick(preferred, keep)
    val black = worst(Color.Black)
    val white = worst(Color.White)
    return if (black >= white) InkPick(Color.Black, black) else InkPick(Color.White, white)
}

private fun contrast(a: Color, b: Color): Float {
    val la = a.luminance()
    val lb = b.luminance()
    return (maxOf(la, lb) + 0.05f) / (minOf(la, lb) + 0.05f)
}

/** 标题是大字，按 WCAG 大字号的 3:1 判。 */
private const val MIN_CONTRAST = 3f

/** 已经在用的字色低于这个才换：比 [MIN_CONTRAST] 低一档，背景在门槛附近晃时字色不来回跳。 */
private const val KEEP_CONTRAST = 2.2f

/** 对比到这个数柔光就只剩最淡的一圈。 */
private const val CLEAR_CONTRAST = 4.5f
private const val INK_SETTLE_MS = 280L
private const val INK_FADE_MS = 450
