/*
 * 移植自 Mochi（mochi-compose contributors，Apache-2.0）的 MochiBlurPortal。不同：两步高矮不一样时高度跟着过渡，退场的那层不接触摸。
 */
package com.xjtu.toolbox.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.LayerOutsets
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 同一件事的上一步、下一步：往前走，这一步缩小、糊着退到后面，下一步从近处落下来对上焦；往回走反过来。
 * 引导、分步填表、一位一位往下评用它。页面之间的跳转不用，那是从按钮、卡片里长出来的；整句话、小块内容换成别的用 [SoftSwap]。
 *
 * @param forward 这次是往前走
 * @param previous 右滑能退到的那一步，跟手；null 就不能滑
 * @param onBack 右滑够了、松了手，在这里把 [step] 换成 [previous]，[forward] 换成 false
 */
@Composable
fun <T : Any> StepSwap(
    step: T,
    modifier: Modifier = Modifier,
    forward: Boolean = true,
    previous: T? = null,
    onBack: () -> Unit = {},
    align: Alignment = Alignment.TopCenter,
    content: @Composable (T) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val layers = remember { mutableStateListOf(StepLayer(step, 1f)) }
    var dragging by remember { mutableStateOf(false) }
    val ahead by rememberUpdatedState(forward)
    val back by rememberUpdatedState(onBack)

    LaunchedEffect(step, dragging) {
        if (dragging) return@LaunchedEffect
        for (layer in layers.toList()) {
            if (layer.key == step || layer.leaving) continue
            if (layer.shown.value == 1f) layer.hidden = if (ahead) Far else Near
            layer.settle(scope, layers, false, Settle)
        }
        // 中途折返不调换两层的先后，半透明重叠的地方不会突然变色
        val layer = layers.firstOrNull { it.key == step } ?: StepLayer(step, 0f).also {
            it.hidden = if (ahead) Near else Far
            layers.add(it)
        }
        layer.settle(scope, layers, true, Settle)
    }

    val swipe = if (previous == null) Modifier else Modifier.pointerInput(step, previous) {
        val tracker = VelocityTracker()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            var over = 0f
            val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { change, slop -> if (slop > 0f) { change.consume(); over = slop } } ?: return@awaitEachGesture
            if (over <= 0f) return@awaitEachGesture
            val wide = size.width.toFloat().coerceAtLeast(1f)
            dragging = true
            val top = layers.firstOrNull { it.key == step } ?: StepLayer(step, 1f).also { layers.add(it) }
            val under = layers.firstOrNull { it.key == previous } ?: StepLayer(previous, 0f).also { layers.add(0, it) }
            // 只接管这两层，更早还没退完的继续退
            top.job?.cancel()
            under.job?.cancel()
            val topFrom = top.shown.value
            val underFrom = under.shown.value
            if (topFrom == 1f) top.hidden = Near
            if (underFrom == 0f) under.hidden = Far
            tracker.resetTracking()
            tracker.addPointerInputChange(down)
            tracker.addPointerInputChange(drag)
            var moved = over
            var lastMove = drag.uptimeMillis
            fun follow() {
                val part = moved / wide
                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    top.shown.snapTo((topFrom - part).coerceIn(0f, 1f))
                    under.shown.snapTo((underFrom + part).coerceIn(0f, 1f))
                }
            }
            fun finish(done: Boolean, velocity: Float) {
                dragging = false
                val spec = if (done) Settle else Return
                top.settle(scope, layers, !done, spec, -velocity)
                under.settle(scope, layers, done, spec, velocity)
            }
            val released = try {
                follow()
                horizontalDrag(drag.id) { change ->
                    moved = (moved + change.positionChange().x).coerceIn(0f, wide)
                    tracker.addPointerInputChange(change)
                    lastMove = change.uptimeMillis
                    change.consume()
                    follow()
                }
            } catch (e: CancellationException) {
                finish(false, 0f)
                throw e
            }
            // 停住一会儿再松手不算甩
            val paused = (currentEvent.changes.firstOrNull()?.uptimeMillis ?: lastMove) - lastMove > 80
            val fast = if (released && !paused) tracker.calculateVelocity().x / wide else 0f
            val done = released && (moved / wide > 0.42f || fast > 1.1f)
            finish(done, fast)
            if (done) back()
        }
    }

    Layout(
        content = {
            for (layer in layers) key(layer) {
                Box(Modifier.layoutId(layer)) {
                    content(layer.key)
                    if (layer.leaving) Spacer(Modifier.matchParentSize().pointerInput(Unit) {})
                }
            }
        },
        modifier = modifier.then(swipe),
    ) { measurables, constraints ->
        val children = measurables.map { it.measure(constraints.copy(minWidth = 0, minHeight = 0)) }
        // 认每一块自己带着的那层，不按名单的序号对：名单在触摸里就会增减，界面要到下一帧才跟上
        val drawn = measurables.map { it.layoutId as StepLayer<*> }
        val parts = drawn.map { it.shown.value.coerceIn(0f, 1f) }
        val sum = parts.sum()
        val wide = (children.maxOfOrNull { it.width } ?: 0).coerceIn(constraints.minWidth, constraints.maxWidth)
        val tall = if (children.size == 1 || sum <= 0f) children.maxOfOrNull { it.height } ?: 0
        else children.indices.sumOf { (children[it].height * parts[it] / sum).toDouble() }.roundToInt()
        layout(wide, tall.coerceIn(constraints.minHeight, constraints.maxHeight)) {
            children.forEachIndexed { i, child ->
                val layer = drawn[i]
                val at = align.align(IntSize(child.width, child.height), IntSize(wide, tall), layoutDirection)
                child.placeWithLayer(at) {
                    val t = layer.shown.value.coerceIn(0f, 1f)
                    val seen = ((t - 0.28f) / 0.66f).coerceIn(0f, 1f)
                    alpha = seen * seen * (3f - 2f * seen)
                    val size = lerp(layer.hidden, 1f, t)
                    scaleX = size
                    scaleY = size
                    val blur = StepBlur.toPx() * (1f - t)
                    renderEffect = if (blur > 0.4f && alpha > 0f) BlurEffect(blur, blur, TileMode.Decal) else null
                    outsets = StepOutsets
                }
            }
        }
    }
}

private val StepBlur = 14.dp
private val StepOutsets = LayerOutsets(all = 28.dp)

/** 退到后面、还在近处时各是多大。 */
private const val Far = 0.92f
private const val Near = 1.06f
private val Settle = spring(1f, 224f, 0.0005f)
private val Return = spring(0.86f, 341f, 0.0005f)

@Stable
private class StepLayer<T>(val key: T, shown: Float) {
    val shown = Animatable(shown)
    var leaving by mutableStateOf(false)
    var hidden = Near
    var job: Job? = null

    fun settle(scope: CoroutineScope, all: MutableList<StepLayer<T>>, visible: Boolean, spec: AnimationSpec<Float>, velocity: Float? = null) {
        // 松手后外面会马上换 step，这里已经在往那边走了，不重来，松手的速度还在
        if (velocity == null && visible == !leaving && job?.isActive == true) return
        val speed = velocity ?: shown.velocity
        job?.cancel()
        leaving = !visible
        job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val to = if (visible) 1f else 0f
            if (shown.value != to || speed != 0f) shown.animateTo(to, spec, speed)
            if (!visible) all.remove(this@StepLayer)
        }
    }
}
