/*
 * 移植自 Mochi（mochi-compose contributors，Apache-2.0）的 MochiVelocityBlur、MochiAxisBlur：速度怎么量、多快开始糊、缩小了再糊都照原样，
 * 只留顺着滚动方向的那一轴；内容在边上不往外溢，直接接着边上的颜色糊。
 */
package com.xjtu.toolbox.ui.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.node.requireGraphicsContext
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * 列表甩得很快时，顺着滚动方向糊一点，眼睛看到的是连起来的一片，不是一格一格的重影。慢慢滑着看不受影响，一停立刻清楚。
 * 挂在列表自己上（裁剪范围和它一样大）。首页、聊天、玻璃顶栏下面的内容不要挂：那里本来就重。
 */
fun Modifier.speedBlur(state: LazyListState, orientation: Orientation = Orientation.Vertical, enabled: Boolean = true): Modifier =
    if (enabled) this then SpeedBlurElement(state, orientation) else this

fun Modifier.speedBlur(state: ScrollState, orientation: Orientation = Orientation.Vertical, enabled: Boolean = true): Modifier =
    if (enabled) this then SpeedBlurElement(state, orientation) else this

/** 一秒滑过这么远才开始糊、糊满；最多糊多少。 */
private val StartSpeed = 650.dp
private val FullSpeed = 3600.dp
private val MostBlur = 6.dp

private data class SpeedBlurElement(val state: Any, val orientation: Orientation) : ModifierNodeElement<SpeedBlurNode>() {
    override fun create() = SpeedBlurNode(state, orientation)

    override fun update(node: SpeedBlurNode) {
        val changed = node.state !== state
        node.state = state
        node.orientation = orientation
        if (changed) node.watch()
        node.invalidateDraw()
    }

    override fun InspectorInfo.inspectableProperties() { name = "speedBlur" }
}

private class SpeedBlurNode(var state: Any, var orientation: Orientation) : Modifier.Node(), DrawModifierNode {
    /** 像素/秒，平滑过。 */
    private val speed = mutableFloatStateOf(0f)
    private var job: Job? = null
    private var layer: GraphicsLayer? = null
    private var effect: BlurEffect? = null
    private var effectRadius = -1f

    override fun onAttach() = watch()

    override fun onDetach() {
        job?.cancel()
        speed.floatValue = 0f
        release()
    }

    fun watch() {
        job?.cancel()
        speed.floatValue = 0f
        val source = state
        job = coroutineScope.launch {
            snapshotFlow { if (source is LazyListState) source.isScrollInProgress else (source as ScrollState).isScrollInProgress }.collectLatest { moving ->
                if (!moving) {
                    speed.floatValue = 0f
                    return@collectLatest
                }
                val track = if (source is LazyListState) LazyTrack(source) else ScrollTrack(source as ScrollState)
                var last = 0L
                var still = 0
                while (true) {
                    val now = withFrameNanos { it }
                    val moved = track.moved()
                    if (last != 0L) {
                        val dt = ((now - last) / 1e9f).coerceIn(1e-4f, 0.05f)
                        if (moved < 0.5f) {
                            speed.floatValue = if (++still >= 2) 0f else speed.floatValue * exp(-dt / 0.01f)
                        } else {
                            still = 0
                            val fast = moved / dt
                            val before = speed.floatValue
                            // 快起来跟得慢一点，慢下来马上清楚
                            speed.floatValue = before + (fast - before) * (1f - exp(-dt / if (fast >= before) 0.022f else 0.01f))
                        }
                    }
                    last = now
                }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        val density = requireDensity()
        val from = with(density) { StartSpeed.toPx() }
        val t = ((speed.floatValue - from) / (with(density) { FullSpeed.toPx() } - from)).coerceIn(0f, 1f)
        val blur = with(density) { MostBlur.toPx() } * t * t * (3f - 2f * t)
        if (blur < 0.75f || size.width < 1f || size.height < 1f) {
            release()
            drawContent()
            return
        }
        // 糊得越多，先缩得越小再糊：看不出差别，省一大半
        val sigma = 0.57735f * blur + 0.5f
        val k = if (sigma >= 6.5f) 4 else if (sigma >= 3f) 2 else 1
        val low = if (k == 1) blur else ((sqrt((sigma * sigma - (k / 2.45f) * (k / 2.45f)).coerceAtLeast(0f)) / k - 0.5f) / 0.57735f).coerceAtLeast(0.5f)
        val radius = (low * 2f).roundToInt() / 2f
        val upright = orientation == Orientation.Vertical
        if (effect == null || effectRadius != radius) {
            // 另一轴留一点点：给 0 有的显卡驱动会整个跳过
            effect = if (upright) BlurEffect(0.1f, radius, TileMode.Clamp) else BlurEffect(radius, 0.1f, TileMode.Clamp)
            effectRadius = radius
        }
        val sx = if (upright) 1f else 1f / k
        val sy = if (upright) 1f / k else 1f
        val picture = layer ?: requireGraphicsContext().createGraphicsLayer().also {
            it.compositingStrategy = CompositingStrategy.Offscreen
            it.clip = true
            layer = it
        }
        picture.renderEffect = effect
        picture.record(IntSize(ceil(size.width * sx).toInt().coerceAtLeast(1), ceil(size.height * sy).toInt().coerceAtLeast(1))) {
            scale(sx, sy, Offset.Zero) { this@draw.drawContent() }
        }
        scale(1f / sx, 1f / sy, Offset.Zero) { drawLayer(picture) }
    }

    private fun release() {
        val old = layer ?: return
        if (isAttached) requireGraphicsContext().releaseGraphicsLayer(old)
        layer = null
    }
}

/** 和上一帧比走了多远。 */
private interface Track { fun moved(): Float }

private class ScrollTrack(val state: ScrollState) : Track {
    private var last = state.value
    override fun moved(): Float = abs(state.value - last).toFloat().also { last = state.value }
}

private class LazyTrack(val state: LazyListState) : Track {
    private var index = state.firstVisibleItemIndex
    private var offset = state.firstVisibleItemScrollOffset

    override fun moved(): Float {
        val nowIndex = state.firstVisibleItemIndex
        val nowOffset = state.firstVisibleItemScrollOffset
        val items = state.layoutInfo.visibleItemsInfo
        val before = items.firstOrNull { it.index == index }
        val far = when {
            nowIndex == index -> nowOffset - offset
            before != null -> before.offset + offset
            items.isEmpty() -> 0
            else -> ((nowIndex - index) * (items.sumOf { it.size }.toFloat() / items.size + state.layoutInfo.mainAxisItemSpacing)).roundToInt() + nowOffset - offset
        }
        index = nowIndex
        offset = nowOffset
        return abs(far).toFloat()
    }
}
