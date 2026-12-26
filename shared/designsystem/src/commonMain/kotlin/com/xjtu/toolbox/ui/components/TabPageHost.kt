/*
 * 换页的缩放、淡出曲线和松手判定参考 Mochi（mochi-compose contributors，Apache-2.0）的 MochiTabPageTransition，按盒子的规则重写手势仲裁。
 */
package com.xjtu.toolbox.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.math.abs
import kotlin.math.sign
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** 换页的样子。[Slide] 是以前的整排平移，留着给试验场对比。 */
enum class TabPageStyle { Depth, Slide }

/**
 * 并排几页之间换页的进度：每页各记一份「显出多少」，点底栏、左右滑、滑一半放弃都改它。
 * 只管进度，页面怎么摆由宿主决定，绘制时用 [TabPageMotion.draw]。
 */
@Stable
class TabPageMotion(private val count: Int, first: Int) {
    private val pages = List(count) { mutableFloatStateOf(if (it == first) 1f else 0f) }
    private var job: Job? = null

    /** 松手时的速度（页 / 秒），接下来那一程从它走起。 */
    private var speed = 0f

    /** 画在上面的那页：正要显出来的，滑一半放弃时是正要退回去的。 */
    var top by mutableIntStateOf(first)
        private set

    /** [index] 这页显出了多少，0 = 看不见，1 = 到位。绘制时读。 */
    fun shown(index: Int): Float = pages.getOrNull(index)?.floatValue?.coerceIn(0f, 1f) ?: 0f

    /** 换到 [target]：从此刻的样子接着走。 */
    suspend fun settle(target: Int) = coroutineScope {
        job?.cancel()
        // 滑了一小段又放弃：退回去的那页还在上面淡掉，底下这页不动
        if (shown(target) < 0.5f) top = target
        val start = speed
        speed = 0f
        job = launch {
            pages.forEachIndexed { i, page ->
                val to = if (i == target) 1f else 0f
                val from = page.floatValue
                if (from != to) launch {
                    animate(from, to, if (to > from) start else -start, spring(1f, 320f, 0.001f)) { v, _ -> page.floatValue = v }
                }
            }
        }
    }

    fun snapTo(target: Int) {
        job?.cancel()
        top = target
        pages.forEachIndexed { i, page -> page.floatValue = if (i == target) 1f else 0f }
    }

    internal fun grab() {
        job?.cancel()
    }

    internal fun letGo(pagesPerSecond: Float) {
        speed = pagesPerSecond
    }

    /** 从 [from] 往旁边拖了 [moved] 页（向右为正）。没有下一页时只让一点点。 */
    internal fun drag(from: Int, moved: Float) {
        val next = from - moved.sign.toInt()
        val far = abs(moved).coerceAtMost(1f)
        val real = next in 0 until count && next != from
        val away = if (real) far else 0.12f * (1f - 1f / (far * 0.55f / 0.12f + 1f))
        if (real) top = next
        pages.forEachIndexed { i, page ->
            page.floatValue = when { i == from -> 1f - away; real && i == next -> away; else -> 0f }
        }
    }

    /**
     * 把 [index] 这页画成此刻的样子：缩一点、淡一点，两页在中途都很淡，不会叠着两层字。
     *
     * @param dissolve 页面后面铺着壁纸时用：两页都变淡会闪出底色，改成下面那页不动、上面那页淡入淡出
     */
    fun draw(scope: GraphicsLayerScope, index: Int, dissolve: Boolean = false) = with(scope) {
        val v = shown(index)
        if (v <= 0f) {
            // 看不见的页挪出屏幕：它还留在组合里，不挪开会接到点击
            alpha = 0f
            translationX = size.width
            return@with
        }
        alpha = if (!dissolve) depthAlpha(v) else if (index == top) v * v * (3f - 2f * v) else 1f
        val s = if (dissolve) 1f else MIN_SCALE + (1f - MIN_SCALE) * v
        scaleX = s
        scaleY = s
        // 整页一起变淡，里面叠着的卡片不会各淡各的
        compositingStrategy = if (alpha > 0f && alpha < 1f) CompositingStrategy.Offscreen else CompositingStrategy.Auto
    }
}

/** 一页里各块地方归谁滑，见 [tabPageSwipe]。每页各记各的：藏着的页上也有切换条，不能挡住当前页。 */
@Stable
class TabSwipeRegions {
    internal class Region(val prefersTabs: Boolean) { var coordinates: LayoutCoordinates? = null }

    internal val all = mutableListOf<Region>()

    internal fun hit(at: Offset, prefersTabs: Boolean) = all.any {
        it.prefersTabs == prefersTabs && it.coordinates?.takeIf { c -> c.isAttached }?.boundsInWindow()?.contains(at) == true
    }
}

/** 页面内容包在里面，里头的 [tabSwipeZone]、[ownsHorizontalDrag] 才登记得上。 */
@Composable
fun ProvideTabSwipeRegions(regions: TabSwipeRegions, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalTabSwipeRegions provides regions, content = content)

/**
 * 左右滑换页，挂在各页外面那一层。滑动归谁：
 * - 从 [tabSwipeZone]（顶栏）或屏幕两侧 [EdgeBand] 内起手，归换页，哪怕页面里有能横滑的内容；
 * - 其他地方页面里的横滑优先，没人要才换页；
 * - [ownsHorizontalDrag]（切换条、滑杆、左滑出操作的行）上起手，永远归它自己；
 * - 按住超过长按的时间再动，是长按拖动（排序），不换页。
 *
 * @param regions 此刻这一页的 [TabSwipeRegions]
 * @param onSelect 换到这一页；不让换就返回 false，页面自己退回去
 */
fun Modifier.tabPageSwipe(
    motion: TabPageMotion,
    enabled: Boolean,
    pageCount: Int,
    current: () -> Int,
    regions: () -> TabSwipeRegions?,
    onSelect: (Int) -> Boolean,
): Modifier = composed {
    val page by rememberUpdatedState(current)
    val here by rememberUpdatedState(regions)
    val select by rememberUpdatedState(onSelect)
    val scope = rememberCoroutineScope()
    val place = remember { arrayOfNulls<LayoutCoordinates>(1) }
    if (!enabled) return@composed this
    onGloballyPositioned { place[0] = it }.pointerInput(motion, pageCount) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            // 鼠标拖页面是选字、拖东西，不换页
            if (down.type == PointerType.Mouse) return@awaitEachGesture
            val from = page()
            if (from !in 0 until pageCount) return@awaitEachGesture
            val at = place[0]?.takeIf { it.isAttached }?.localToWindow(down.position) ?: return@awaitEachGesture
            val marks = here()
            if (marks?.hit(at, prefersTabs = false) == true) return@awaitEachGesture
            val first = marks?.hit(at, prefersTabs = true) == true ||
                down.position.x < EdgeBand.toPx() || down.position.x > size.width - EdgeBand.toPx()
            var claimed: Float? = null
            withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                claimed = if (first) awaitClaim(down.id, viewConfiguration.touchSlop)
                else awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }?.position?.x
            }
            val origin = claimed ?: return@awaitEachGesture
            val tracker = VelocityTracker()
            val width = size.width.toFloat().coerceAtLeast(1f)
            motion.grab()
            var moved = 0f
            while (true) {
                val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                tracker.addPosition(change.uptimeMillis, change.position)
                change.consume()
                if (!change.pressed) break
                moved = (change.position.x - origin) / width
                motion.drag(from, moved)
            }
            val speed = tracker.calculateVelocity().x / width
            val next = from - moved.sign.toInt()
            val go = next in 0 until pageCount && moved != 0f &&
                (abs(moved) > 0.5f || abs(speed) > FLING_PAGES_PER_SECOND && speed.sign == moved.sign)
            motion.letGo(if (go) abs(speed) else 0f)
            // 没换成（滑得不够，或宿主没答应）就回原页；答应了由宿主按新的选中项走完
            if (!go || !select(next)) scope.launch { motion.settle(from) }
        }
    }
}

/**
 * 底栏各页的宿主：去过的页留在组合里，点底栏或左右滑换页，新旧两页各自缩一点、淡一点交接。
 * 手势规则见 [tabPageSwipe]。
 */
@Composable
fun TabPageHost(
    pageCount: Int,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    style: TabPageStyle = TabPageStyle.Depth,
    swipeEnabled: Boolean = true,
    /** 能不能滑到这一页。 */
    canSelect: (Int) -> Boolean = { true },
    page: @Composable (Int) -> Unit,
) {
    val motion = remember(pageCount) { TabPageMotion(pageCount, selected) }
    val regions = remember(pageCount) { List(pageCount) { TabSwipeRegions() } }
    val visited = remember(pageCount) { mutableStateListOf(selected) }
    val slide = remember(pageCount) { Animatable(selected.toFloat()) }
    val saved = rememberSaveableStateHolder()
    val current by rememberUpdatedState(selected)
    LaunchedEffect(motion, selected, style) {
        if (style == TabPageStyle.Slide) {
            motion.snapTo(selected)
            slide.animateTo(selected.toFloat(), tween(360, easing = SlideEasing))
        } else {
            slide.snapTo(selected.toFloat())
            motion.settle(selected)
        }
    }
    Box(modifier.fillMaxSize().tabPageSwipe(motion, swipeEnabled, pageCount, { current }, { regions.getOrNull(current) }, { to -> canSelect(to).also { if (it) onSelect(to) } })) {
        for (index in 0 until pageCount) key(index) {
            val showing by remember(motion) { derivedStateOf { motion.shown(index) > 0f } }
            if (showing || index == selected) SideEffect { if (index !in visited) visited += index }
            if (index in visited || showing || index == selected) Box(
                Modifier.fillMaxSize().zIndex(if (index == motion.top) 1f else 0f).graphicsLayer {
                    if (style == TabPageStyle.Depth) motion.draw(this, index) else {
                        val at = index - slide.value
                        translationX = at * size.width
                        alpha = if (abs(at) >= 1f) 0f else 1f
                    }
                },
            ) {
                ProvideTabSwipeRegions(regions[index]) { saved.SaveableStateProvider(index) { page(index) } }
                // 换页途中不是当前页就盖一层：上面那页的空白处点下去会漏到它身上
                if (index != selected) Box(Modifier.fillMaxSize().pointerInput(Unit) { awaitEachGesture { awaitFirstDown() } })
            }
        }
    }
}

/** 顶栏之类：在这上面左右滑一律是换页。 */
fun Modifier.tabSwipeZone(): Modifier = swipeRegion(prefersTabs = true)

/** 自己要横着拖的东西（切换条、滑杆、左滑出操作的行、能平移的图）：在它上面起手，换页不抢。 */
fun Modifier.ownsHorizontalDrag(): Modifier = swipeRegion(prefersTabs = false)

private fun Modifier.swipeRegion(prefersTabs: Boolean): Modifier = composed {
    val regions = LocalTabSwipeRegions.current ?: return@composed this
    val place = remember { TabSwipeRegions.Region(prefersTabs) }
    DisposableEffect(regions) {
        regions.all += place
        onDispose { regions.all -= place }
    }
    onGloballyPositioned { place.coordinates = it }
}

/** 抢在页面内容前面等一次横向拖动：横着走过起步距离就占住，返回那一刻的 x；竖着走、抬手、多指都放弃。 */
private suspend fun AwaitPointerEventScope.awaitClaim(id: PointerId, slop: Float): Float? {
    var travelled = Offset.Zero
    while (true) {
        val event = awaitPointerEvent(PointerEventPass.Initial)
        val change = event.changes.firstOrNull { it.id == id } ?: return null
        if (!change.pressed || event.changes.size > 1) return null
        travelled += change.position - change.previousPosition
        if (abs(travelled.y) > slop && abs(travelled.y) >= abs(travelled.x)) return null
        if (abs(travelled.x) > slop) {
            change.consume()
            return change.position.x
        }
    }
}

private val LocalTabSwipeRegions = staticCompositionLocalOf<TabSwipeRegions?> { null }

/** 离到位还剩这么多时才开始显出：中途两页都很淡，不会叠着两层字。 */
internal fun depthAlpha(shown: Float): Float {
    val t = ((shown - 0.35f) / 0.65f).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

private const val MIN_SCALE = 0.94f
private const val FLING_PAGES_PER_SECOND = 1.2f

/** 两侧这么宽的一条里起手归换页。最外沿二三十 dp 是系统返回手势，轮不到应用。 */
private val EdgeBand = 72.dp
private val SlideEasing = CubicBezierEasing(0.22f, 0.72f, 0.20f, 1f)
