package com.xjtu.toolbox.ui.glass.coui

import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color

/** 顶栏表面录下的那层背景；顶栏里的搜索、分类胶囊和圆钮都采它。 */
val LocalCouiToolbarBackdrop = staticCompositionLocalOf<CouiBackdrop?> { null }
internal val LocalCouiToolbarOverlay = staticCompositionLocalOf<SharedTransitionScope?> { null }

/**
 * 叠在模糊上的深灰（深浅色同一种）：顶部 40%，到控件下沿还剩其中四成，再在收尾段里和模糊一起收到零。
 * 正文在收尾段里先沉进雾里，钻到控件背后时已经不成形。
 */
private val TintColor = com.xjtu.toolbox.ui.components.WallpaperVeilTint
private const val TintAlpha = .4f

/** 有底雾的页：标题是白字，压在糊掉的浅色卡片上也要够 3:1。 */
private const val VeilTintAlpha = .52f
private const val TintAtEdge = .4f
private const val TintStops = 12
private val TintLead = 40.dp

/**
 * 背景从标题栏顶部开始并向下延伸，不改变布局或触摸高度：渐进模糊 + 顶部深灰（照小米相册）。
 * 模糊和压暗在最后 [fadeHeight] 内按同一条二次曲线收到零，下沿不留硬边。
 * [backgroundAlpha] 在绘制阶段读，正文没压到顶栏下面时为 0，整块背景不画。
 * topExtension 在测量时读取，背景向上延伸并平移，不改变内容占位或触摸范围。
 */
@Composable
fun CouiTopAppBarSurface(
    modifier: Modifier = Modifier,
    backdrop: CouiBackdrop = checkNotNull(LocalCouiBackdrop.current) {
        "顶栏需要显式 backdrop 或 ProvideCouiBackdrop 作用域"
    },
    fadeHeight: Dp = CouiTopAppBarDefaults.fadeHeight,
    referenceBlurRadius: Dp = CouiTopAppBarDefaults.referenceBlurRadius,
    bottomExtension: Dp = CouiTopAppBarDefaults.bottomExtension,
    backgroundAlpha: () -> Float = { 1f },
    topExtension: () -> Dp = { 0.dp },
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current.density
    val destination = rememberCouiBackdrop(parent = backdrop)
    val blur = Modifier.drawCouiGradientBackdrop(
        backdrop = backdrop,
        fadeHeightPx = fadeHeight.value * density,
        referenceBlurRadiusPx = referenceBlurRadius.value * density,
    )
    val tintAlpha = if (com.xjtu.toolbox.ui.components.LocalWallpaperVeil.current != null) VeilTintAlpha else TintAlpha
    // 顶栏不顶着屏幕上沿（抽屉、弹层里）：压暗从上沿淡入，否则和上面的把手条之间是一条硬线
    var inset by remember { mutableStateOf(false) }
    val tint = Modifier.onGloballyPositioned { inset = it.positionInWindow().y > 1f }.drawWithCache {
        val fade = (fadeHeight.toPx()).coerceAtMost(size.height)
        val edge = (size.height - fade) / size.height
        val lead = if (inset) (TintLead.toPx() / size.height).coerceAtMost(edge) else 0f
        val stops = ArrayList<Pair<Float, Color>>(TintStops * 2 + 1)
        for (i in 0 until TintStops) {
            val t = i / TintStops.toFloat()
            val s = t * t * (3f - 2f * t)
            val enter = if (lead > 0f) (t * edge / lead).coerceIn(0f, 1f).let { it * it * (3f - 2f * it) } else 1f
            stops += t * edge to TintColor.copy(alpha = tintAlpha * (1f - (1f - TintAtEdge) * s) * enter)
        }
        for (i in 0..TintStops) {
            val r = 1f - i / TintStops.toFloat()
            stops += edge + (1f - edge) * (1f - r) to TintColor.copy(alpha = tintAlpha * TintAtEdge * r * r)
        }
        val brush = Brush.verticalGradient(colorStops = stops.toTypedArray(), startY = 0f, endY = size.height)
        onDrawBehind { drawRect(brush) }
    }
    SharedTransitionScope { overlayModifier ->
        Layout(
            modifier = modifier.then(overlayModifier),
            content = {
                Box(Modifier.couiBackdrop(destination)) {
                    // 透明度为 0 时连子层都不画：否则页面一动，看不见的那两遍模糊照样重录重算
                    Box(
                        Modifier.matchParentSize()
                            .drawWithContent { if (backgroundAlpha() > 0f) drawContent() }
                            .graphicsLayer { alpha = backgroundAlpha().coerceIn(0f, 1f) },
                    ) {
                        Spacer(Modifier.matchParentSize().then(blur))
                        Spacer(Modifier.matchParentSize().then(tint))
                    }
                }
                Box {
                    CompositionLocalProvider(
                        LocalCouiToolbarBackdrop provides destination,
                        LocalCouiToolbarOverlay provides this@SharedTransitionScope,
                        content = content,
                    )
                }
            },
        ) { measurables, constraints ->
            val topBar = measurables[1].measure(constraints.copy(minHeight = 0))
            val topExtensionPx = topExtension().roundToPx()
            val background = measurables[0].measure(
                Constraints.fixed(
                    width = topBar.width,
                    height = topBar.height + topExtensionPx + bottomExtension.roundToPx(),
                )
            )
            // 折叠时固定高度的背景随顶栏上移，渐进曲线不随当前栏高重新拉伸。
            layout(topBar.width, topBar.height) {
                background.placeRelative(0, -topExtensionPx)
                topBar.placeRelative(0, 0)
            }
        }
    }
}
