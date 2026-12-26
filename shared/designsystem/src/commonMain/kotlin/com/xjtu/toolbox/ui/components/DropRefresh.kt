package com.xjtu.toolbox.ui.components

import com.xjtu.toolbox.ui.motion.smooth
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 下拉刷新：顶上拉出一颗实底圆钮。拉得快它会被拽长一点，停下来弹回去；弧随距离画满就是拉够了，轻震一下。
 * 松手才刷新，没松手之前往回推，弧又退回去。刷新时弧转着，内容照常能滚；好了以后弧合拢、写成对勾，再收回顶上。
 *
 * @param topPadding 从多低的地方开始算空出来的部分，通常是顶栏的下沿
 */
@Composable
fun DropRefresh(
    refreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    topPadding: Dp = 0.dp,
    color: Color = Color.Unspecified,
    content: @Composable () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val refresh by rememberUpdatedState(onRefresh)
    val state = remember { DropRefreshState() }
    state.scope = scope
    state.trigger = with(density) { 84.dp.toPx() }
    state.haptics = haptics
    state.refresh = { refresh() }
    LaunchedEffect(refreshing) { state.follow(refreshing) }
    LaunchedEffect(state.busy) {
        if (!state.busy) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) withFrameNanos { now ->
            state.turn = (state.turn + (now - last) / 1e9f * 330f) % 360f
            last = now
        }
    }
    val visible by remember { derivedStateOf { state.pull.value > 0.5f } }
    Box(modifier.clipToBounds().nestedScroll(state)) {
        Box(Modifier.offset { IntOffset(0, state.pull.value.roundToInt()) }) { content() }
        // 只在顶栏以下露面，往上收时像藏进顶栏后面
        if (visible) Box(Modifier.matchParentSize().padding(top = topPadding).clipToBounds(), Alignment.TopCenter) { RefreshKnob(state, color) }
    }
}

@Composable
private fun RefreshKnob(state: DropRefreshState, color: Color) {
    val scheme = MiuixTheme.colorScheme
    val ink = color.takeOrElse { scheme.onSurface }
    val done = color.takeOrElse { scheme.primary }
    // 松手后弧从画满的长度收成转着的那一段，不是一下子变短
    val spin by animateFloatAsState(if (state.busy) 1f else 0f, tween(280))
    // 拉够的那一下轻轻鼓起来
    val pop by animateFloatAsState(if (state.broken && !state.busy) 1f else 0f, spring(0.5f, 520f, 0.001f))
    Canvas(
        Modifier
            .graphicsLayer {
                val pull = state.pull.value
                val part = (pull / state.trigger).coerceIn(0f, 1f)
                val grown = 0.5f + 0.5f * smooth(part / 0.75f)
                // 位置始终跟手，只有形状记着刚才的快慢：被拽长、压扁，再弹回来
                val stretch = ((pull - state.trail.value) / 90.dp.toPx()).coerceIn(-0.12f, 0.2f)
                translationY = pull / 2f - size.height / 2f
                scaleX = grown * (1f - stretch * 0.55f + 0.06f * pop)
                scaleY = grown * (1f + stretch + 0.06f * pop)
                alpha = smooth(pull / 22.dp.toPx())
            }
            .size(40.dp)
            .floatingSurface(CircleShape),
    ) {
        val part = (state.pull.value / state.trigger).coerceIn(0f, 1f)
        val r = 8.4.dp.toPx()
        val line = arcLine(2.4.dp.toPx())
        val end = state.finish.value
        drawArcTrack(ink, r, line, 1f - end)
        val turning = arcBreath(state.turn)
        val sweep = if (state.closing) turning + (360f - turning) * smooth(end / 0.42f)
        else 338f * smooth((part - 0.22f) / 0.78f) * (1f - spin) + turning * spin
        drawArcPart(ink, r, state.turn, sweep, line, if (state.closing) 1f - smooth((end - 0.3f) / 0.3f) else 1f)
        drawTick(done, smooth((end - 0.36f) / 0.44f), 1.dp.toPx(), line)
    }
}

@Stable
private class DropRefreshState : NestedScrollConnection {
    lateinit var scope: CoroutineScope
    lateinit var haptics: HapticFeedback
    var refresh: () -> Unit = {}
    var trigger = 1f
    val pull = Animatable(0f)

    /** 慢半拍跟着 [pull]：两者的差就是此刻被拽了多少。 */
    val trail = Animatable(0f)

    /** 收尾走到哪：弧合拢、对勾写完。 */
    val finish = Animatable(0f)
    var turn by mutableFloatStateOf(0f)
    var broken by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var closing by mutableStateOf(false)
        private set
    private var raw = 0f
    private var job: Job? = null

    /** 手指走多少只跟一截，越拉越难。 */
    private fun resist(x: Float) = trigger * 2.1f * (1f - 1f / (x / (trigger * 2.1f) * 0.72f + 1f))

    private fun move(delta: Float): Float {
        val before = raw
        raw = (raw + delta).coerceAtLeast(0f)
        val at = resist(raw)
        job?.cancel()
        job = scope.launch { pull.snapTo(at) }
        scope.launch { trail.animateTo(at, spring(0.5f, 460f)) }
        // 够了和退回错开一点，停在边上不会来回跳
        if (!broken && at >= trigger) {
            broken = true
            haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
        } else if (broken && at < trigger * 0.82f) broken = false
        return raw - before
    }

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (busy || closing || source != NestedScrollSource.UserInput || available.y >= 0f || raw <= 0f) return Offset.Zero
        return Offset(0f, move(available.y))
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (busy || closing || source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
        return Offset(0f, move(available.y))
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (raw <= 0f || busy) return Velocity.Zero
        raw = 0f
        if (broken) {
            busy = true
            refresh()
            job?.cancel()
            job = glide(trigger * 0.82f, spring(0.72f, 340f))
        } else {
            job?.cancel()
            job = glide(0f, spring(1f, 380f))
        }
        return available
    }

    private fun glide(to: Float, spec: AnimationSpec<Float>) = scope.launch {
        launch { trail.animateTo(to, spring(0.5f, 300f)) }
        pull.animateTo(to, spec)
    }

    /** 数据好了：对勾写完，圆钮收回顶上，内容跟着上来。 */
    suspend fun follow(refreshing: Boolean) {
        if (refreshing) {
            if (busy) return
            busy = true
            broken = true
            glide(trigger * 0.82f, spring(1f, 340f)).join()
        } else if (busy) {
            closing = true
            finish.animateTo(1f, tween(760, easing = LinearEasing))
            glide(0f, tween(360, easing = FastOutSlowInEasing)).join()
            busy = false
            broken = false
            closing = false
            turn = 0f
            finish.snapTo(0f)
        }
    }
}
