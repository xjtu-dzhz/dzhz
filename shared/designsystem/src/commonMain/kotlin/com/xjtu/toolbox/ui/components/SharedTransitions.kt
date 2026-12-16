package com.xjtu.toolbox.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.SharedTransitionScope.OverlayClip
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import com.xjtu.toolbox.ui.glass.LocalTabBottomPadding

/*
 * 页面内的「一镜到底」（共享元素过渡）：列表里的一块（卡片、色带、封面、头像）飞到详情页里对应的那一块。
 *
 * 用法：
 * 1. 页面内切换的 AnimatedContent 换成 [SharedAnimatedContent]（它包一层 SharedTransitionLayout，
 *    并把两个作用域经 CompositionLocal 交给里面的页面）；
 * 2. 两端对应的那块各挂一个同键的 [sharedContainer]（外框长过去、内容交叉淡化）或 [sharedElementOf]（同一个东西原样飞过去）。
 * 拿不到作用域（不在 SharedAnimatedContent 里、桌面单页、预览）时两个修饰符什么都不做，可以放心挂。
 *
 * 只适用于同一个 AnimatedContent 里的两页。跨路由（导航库换页）不支持共享元素，用 nav 的卡片放大转场（ExpandOrigins）。
 */

@OptIn(ExperimentalSharedTransitionApi::class)
val LocalSharedTransitionScope = compositionLocalOf<SharedTransitionScope?> { null }
val LocalSharedVisibilityScope = compositionLocalOf<AnimatedVisibilityScope?> { null }
private val LocalSharedViewportSize = compositionLocalOf { IntSize.Zero }

/**
 * 页面底部还有一块不该被飞行中的共享元素盖住的东西（帖子详情的回帖栏）时，那一页把它的高度写进来；
 * 两页共用同一份，所以返回途中列表那一侧的元素也会让开。离开那一页时清零。
 */
val LocalSharedBottomReserve = compositionLocalOf<androidx.compose.runtime.MutableState<Dp>?> { null }

/** 共享过渡时两页之间默认的淡入淡出：飞的是那块共享的元素，整页再横滑就乱了。 */
fun sharedFade(durationMillis: Int = 320): ContentTransform =
    fadeIn(tween(durationMillis)) togetherWith fadeOut(tween(durationMillis))

/** 带共享过渡作用域的 AnimatedContent；参数与 AnimatedContent 相同。 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun <S> SharedAnimatedContent(
    targetState: S,
    modifier: Modifier = Modifier,
    transitionSpec: AnimatedContentTransitionScope<S>.() -> ContentTransform = { sharedFade() },
    contentAlignment: Alignment = Alignment.TopStart,
    label: String = "SharedAnimatedContent",
    contentKey: (targetState: S) -> Any? = { it },
    content: @Composable AnimatedContentScope.(targetState: S) -> Unit,
) {
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    val bottomReserve = remember { mutableStateOf(0.dp) }
    SharedTransitionLayout(modifier.onSizeChanged { viewportSize = it }) {
        val shared = this
        AnimatedContent(
            targetState = targetState,
            transitionSpec = transitionSpec,
            contentAlignment = contentAlignment,
            label = label,
            contentKey = contentKey,
        ) { state ->
            CompositionLocalProvider(
                LocalSharedTransitionScope provides shared,
                LocalSharedVisibilityScope provides this,
                LocalSharedViewportSize provides viewportSize,
                LocalSharedBottomReserve provides bottomReserve,
            ) { content(state) }
        }
    }
}

/**
 * 容器变形：外框从这一端的位置、大小长到另一端，内容交叉淡化。[shape] 是飞行途中的裁切形状。
 * 两端圆角、内容不同也没关系（卡片 → 详情页的信息卡、课程色带 → 页头大色带）。
 *
 * 飞行裁切会同时与页面可见范围（扣除底栏预留 [LocalTabBottomPadding]）求交，防止过高元素越出视口盖住底栏。
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.sharedContainer(key: Any, shape: Shape): Modifier {
    val shared = LocalSharedTransitionScope.current ?: return this
    val visibility = LocalSharedVisibilityScope.current ?: return this
    val viewport = LocalSharedViewportSize.current
    val bottomReserve = LocalTabBottomPadding.current
    val pageReserve = LocalSharedBottomReserve.current
    val overlayClip = remember(shape, viewport, bottomReserve, pageReserve) {
        ViewportOverlayClip(shape, viewport, bottomReserve, pageReserve)
    }
    return with(shared) {
        this@sharedContainer.sharedBounds(
            sharedContentState = rememberSharedContentState(key),
            animatedVisibilityScope = visibility,
            clipInOverlayDuringTransition = overlayClip,
        )
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
private class ViewportOverlayClip(
    private val shape: Shape,
    private val viewport: IntSize,
    private val bottomReserve: Dp,
    private val pageReserve: androidx.compose.runtime.State<Dp>? = null,
) : OverlayClip {
    private val shapePath = Path()
    private val viewportPath = Path()

    override fun getClipPath(
        sharedContentState: SharedTransitionScope.SharedContentState,
        bounds: Rect,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Path {
        shapePath.rewind()
        shapePath.addOutline(shape.createOutline(bounds.size, layoutDirection, density))
        shapePath.translate(bounds.topLeft)
        if (viewport.width <= 0 || viewport.height <= 0) return shapePath

        val reservePx = with(density) { maxOf(bottomReserve, pageReserve?.value ?: 0.dp).toPx() }.coerceAtLeast(0f)
        val visibleHeight = (viewport.height.toFloat() - reservePx).coerceAtLeast(0f)
        // 元素完全在可见范围内时直接按自身形状裁切，省去路径求交
        if (bounds.left >= 0f && bounds.top >= 0f && bounds.right <= viewport.width && bounds.bottom <= visibleHeight) {
            return shapePath
        }
        viewportPath.rewind()
        viewportPath.addRect(Rect(0f, 0f, viewport.width.toFloat(), visibleHeight))
        return Path.combine(PathOperation.Intersect, shapePath, viewportPath)
    }
}

/**
 * 文字飞过去（卡片上的课名 → 页头大标题）：按缩放过渡，飞行途中不重新排版，
 * 两端字号、行宽不同也不会半路换行、被裁。两端挂同一个 [key]。
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.sharedText(key: Any): Modifier {
    val shared = LocalSharedTransitionScope.current ?: return this
    val visibility = LocalSharedVisibilityScope.current ?: return this
    return with(shared) {
        this@sharedText.sharedBounds(
            sharedContentState = rememberSharedContentState(key),
            animatedVisibilityScope = visibility,
            resizeMode = SharedTransitionScope.ResizeMode.scaleToBounds(ContentScale.FillWidth, Alignment.CenterStart),
        )
    }
}

/**
 * 正文展开 / 收起（列表卡片的两行摘要 ↔ 详情页的整篇正文）：两端的字都按自己的大小画、不缩放，
 * 只是可见的框从这一端的高度长到另一端，像把正文拉开、收回。飞行途中同样按页面可见范围裁切。
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.sharedReveal(
    key: Any,
    /**
     * 飞行时画不画到最上层的浮层里。很长的那一端（帖子详情的整篇正文）传 false：留在自己页面里跟着收放，
     * 天然压在那一页的底栏、顶栏下面，返回途中怎么收都盖不住它们。
     */
    inOverlay: Boolean = true,
): Modifier {
    val shared = LocalSharedTransitionScope.current ?: return this
    val visibility = LocalSharedVisibilityScope.current ?: return this
    val viewport = LocalSharedViewportSize.current
    val bottomReserve = LocalTabBottomPadding.current
    val pageReserve = LocalSharedBottomReserve.current
    val overlayClip = remember(viewport, bottomReserve, pageReserve) {
        ViewportOverlayClip(androidx.compose.ui.graphics.RectangleShape, viewport, bottomReserve, pageReserve)
    }
    return with(shared) {
        this@sharedReveal.sharedBounds(
            sharedContentState = rememberSharedContentState(key),
            animatedVisibilityScope = visibility,
            resizeMode = SharedTransitionScope.ResizeMode.scaleToBounds(ContentScale.None, Alignment.TopStart),
            renderInOverlayDuringTransition = inOverlay,
            clipInOverlayDuringTransition = overlayClip,
        )
    }
}

/** 同一个东西原样飞过去（封面、头像、图标）：两端内容一样，只是位置和大小不同。 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.sharedElementOf(key: Any): Modifier {
    val shared = LocalSharedTransitionScope.current ?: return this
    val visibility = LocalSharedVisibilityScope.current ?: return this
    return with(shared) {
        this@sharedElementOf.sharedElement(
            sharedContentState = rememberSharedContentState(key),
            animatedVisibilityScope = visibility,
        )
    }
}
