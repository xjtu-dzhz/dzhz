package com.xjtu.toolbox.ui.glass.coui

import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.ui.components.pageBackgroundColor

/** 顶栏表面录下的那层背景；顶栏里的搜索、分类胶囊和圆钮都采它。 */
val LocalCouiToolbarBackdrop = staticCompositionLocalOf<CouiBackdrop?> { null }
internal val LocalCouiToolbarOverlay = staticCompositionLocalOf<SharedTransitionScope?> { null }

/** 渐隐段从顶栏下沿往上伸进多少：标题行整块落在实色里，正文滑进来时不和字叠在一起。 */
private val GradientFadeOverlap = 16.dp

/**
 * 背景从标题栏顶部开始并向下延伸，不改变布局或触摸高度。
 * 有页面底色时铺「底色 → 透明」的竖向渐隐，不录页面、不跑卷积；
 * [gradientColor] 透明（页面铺了壁纸，底下是图）时退回渐进模糊，参数 fadeHeight 以下只对模糊生效。
 * topExtension 在测量时读取，背景向上延伸并平移，不改变内容占位或触摸范围。
 */
@Composable
fun CouiTopAppBarSurface(
    modifier: Modifier = Modifier,
    backdrop: CouiBackdrop = checkNotNull(LocalCouiBackdrop.current) {
        "顶栏需要显式 backdrop 或 ProvideCouiBackdrop 作用域"
    },
    gradientColor: Color = pageBackgroundColor,
    fadeHeight: Dp = CouiTopAppBarDefaults.fadeHeight,
    referenceBlurRadius: Dp = CouiTopAppBarDefaults.referenceBlurRadius,
    bottomExtension: Dp = CouiTopAppBarDefaults.bottomExtension,
    backgroundAlpha: () -> Float = { 1f },
    gradientSpeed: Float? = null,
    topExtension: () -> Dp = { 0.dp },
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current.density
    val destination = rememberCouiBackdrop(parent = backdrop)
    val backgroundModifier = if (gradientColor.alpha > 0f) {
        val fadePx = (bottomExtension + GradientFadeOverlap).value * density
        Modifier.drawWithCache {
            val start = (size.height - fadePx).coerceAtLeast(0f)
            // smoothstep 取 8 段，下沿零斜率淡出，不出现一条硬边
            val brush = Brush.verticalGradient(
                colorStops = Array(FadeStops) { i ->
                    val t = i / (FadeStops - 1f)
                    t to gradientColor.copy(alpha = gradientColor.alpha * (1f - t * t * (3f - 2f * t)))
                },
                startY = start,
                endY = size.height,
            )
            onDrawBehind { drawRect(brush) }
        }
    } else {
        Modifier.drawCouiGradientBackdrop(
            backdrop = backdrop,
            fadeHeightPx = fadeHeight.value * density,
            referenceBlurRadiusPx = referenceBlurRadius.value * density,
            gradientSpeed = gradientSpeed,
        )
    }
    SharedTransitionScope { overlayModifier ->
        Layout(
            modifier = modifier.then(overlayModifier),
            content = {
                Box(Modifier.couiBackdrop(destination)) {
                    Box(Modifier.matchParentSize().graphicsLayer { alpha = backgroundAlpha().coerceIn(0f, 1f) }) {
                        Spacer(Modifier.matchParentSize().then(backgroundModifier))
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

private const val FadeStops = 8
