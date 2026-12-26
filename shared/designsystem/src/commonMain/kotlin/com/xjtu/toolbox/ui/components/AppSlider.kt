package com.xjtu.toolbox.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateOffsetAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.ui.glass.coui.SpotlightPreset
import com.xjtu.toolbox.ui.glass.coui.rememberCouiSpotlight
import com.xjtu.toolbox.ui.theme.LocalIsDarkTheme
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 滑杆三处的颜色；浮在视频画面这类主题色看不清的地方才需要自己给。 */
@Immutable
data class AppSliderColors(val fill: Color, val track: Color, val knob: Color)

/**
 * 滑杆。按住时底下的轨道向四周撑开、露出一圈浅边，光跟着手指走，
 * 整条被手指带着轻轻偏过去（和顶栏圆钮同一种阻尼），松手平缓归位。
 *
 * @param precise 播放进度、翻页这类要精确定位的长条：撑开得更少，整条不跟着偏、没有光，滑块始终贴着手指。
 */
@Composable
fun AppSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null,
    precise: Boolean = false,
    colors: AppSliderColors? = null,
) = SliderCore(
    listOf(value), { onValueChange(it[0]) }, modifier, enabled, valueRange, steps, onValueChangeFinished, precise, colors,
)

/** 两头都能拖的滑杆，手感同 [AppSlider]。两头不会互相越过。 */
@Composable
fun AppRangeSlider(
    value: ClosedFloatingPointRange<Float>,
    onValueChange: (ClosedFloatingPointRange<Float>) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null,
) = SliderCore(
    listOf(value.start, value.endInclusive), { onValueChange(it[0]..it[1]) },
    modifier, enabled, valueRange, steps, onValueChangeFinished, precise = false, custom = null,
)

@Composable
private fun SliderCore(
    values: List<Float>,
    onValues: (List<Float>) -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onFinished: (() -> Unit)?,
    precise: Boolean,
    custom: AppSliderColors?,
) {
    val span = (range.endInclusive - range.start).takeIf { it > 0f } ?: 1f
    val current by rememberUpdatedState(values.map { ((it - range.start) / span).coerceIn(0f, 1f) })
    val emit by rememberUpdatedState(onValues)
    val finished by rememberUpdatedState(onFinished)
    val haptics = LocalHapticFeedback.current
    var held by remember { mutableIntStateOf(NONE) }
    var touched by remember { mutableStateOf(false) }
    // 有档位的滑杆，手指在两档之间时滑块先跟着手，松手才落到那一档
    var finger by remember { mutableStateOf<Float?>(null) }
    var pull by remember { mutableStateOf(Offset.Zero) }
    val press by animateFloatAsState(
        if (touched) 1f else 0f,
        // 松手比按下慢，都不过头：变化要让人觉得顺，不能抢眼
        spring(dampingRatio = 1f, stiffness = if (touched) 500f else 180f, visibilityThreshold = 0.001f),
    )
    // 滑块一直用弹簧追目标（参数同 MIUIX）：拖着时紧跟手指，点一下、换档、松手都是滑过去，不会跳
    val shown = values.indices.map { i ->
        val dragged = i == held && finger != null
        val low = if (i > 0) current[i - 1] else 0f
        val high = if (i < current.lastIndex) current[i + 1] else 1f
        animateFloatAsState(
            if (dragged) finger!!.coerceIn(low, high) else current[i],
            if (dragged) spring(0.9f, 1755f, 0.0001f) else spring(0.96f, 322f, 0.0001f),
        )
    }
    // 每个滑块各管各的大小：共用一个的话，松手换了抓着的那头，圆会一下子变回去
    val knobs = values.indices.map { i ->
        animateFloatAsState(if (i == held) KNOB_HELD else 1f, spring(0.8f, 380f, 0.001f))
    }
    // 整条被手指牵着走：走得越远越沉，最多 [DRAG_LIMIT]。慢半拍跟上、松手缓缓回来，都不过头
    val drag by animateOffsetAsState(
        pull,
        spring(1f, if (pull != Offset.Zero) 180f else 140f, Offset(0.1f, 0.1f)),
    )
    val (lightInput, light) = rememberCouiSpotlight(
        interactive = enabled && !precise, preset = SpotlightPreset.OpaqueMedium1, dark = LocalIsDarkTheme.current,
    )
    val colors = MiuixTheme.colorScheme
    val fill = custom?.fill ?: if (enabled) colors.primary else colors.disabledPrimarySlider
    val track = custom?.track ?: colors.sliderBackground
    val knobColor = custom?.knob ?: colors.onPrimary
    val rest = if (precise) 22.dp else 24.dp
    // 只有轨道撑到这么高，填色那条一直是 [rest]；左右也留出撑开的地方
    val grown = if (precise) 27.dp else AppSliderHeight

    fun snap(f: Float) = if (steps <= 0) f else (f * (steps + 1)).roundToInt() / (steps + 1f)

    fun move(index: Int, to: Float) {
        val now = current
        val low = if (index > 0) now[index - 1] else 0f
        val high = if (index < now.lastIndex) now[index + 1] else 1f
        val next = snap(to.coerceIn(0f, 1f)).coerceIn(low, high)
        if (abs(next - now[index]) < 1e-5f) return
        if (steps > 0 || next == 0f || next == 1f) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        emit(now.mapIndexed { i, v -> range.start + span * if (i == index) next else v })
    }

    Box(modifier.ownsHorizontalDrag().fillMaxWidth().height(grown)) {
        Spacer(
            Modifier
                .fillMaxSize()
                .then(lightInput)
                .pointerInput(enabled, precise, steps) {
                    if (!enabled) return@pointerInput
                    awaitEachGesture {
                        val pad = grown.toPx() / 2f
                        val room = (size.width - pad * 2f).coerceAtLeast(1f)
                        fun at(x: Float) = (x - pad) / room
                        val down = awaitFirstDown()
                        val start = at(down.position.x)
                        // 离哪一头近就抓哪一头；两头叠在一起时看往哪边拖
                        val near = current.indices.minBy { abs(current[it] - start) }
                        // 按在滑块上才有反应；点在别处，滑块自己滑过去就够了
                        val onKnob = abs(current[near] - start) * room < rest.toPx() * 0.6f
                        if (onKnob) held = near
                        touched = true
                        try {
                            var over = 0f
                            val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { change, slop ->
                                change.consume()
                                over = slop
                            }
                            if (drag == null) {
                                // 没拖就抬手：点哪去哪。被外面的滚动接走的不算
                                val up = currentEvent.changes.firstOrNull { it.id == down.id }
                                if (up != null && !up.pressed && !up.isConsumed) {
                                    up.consume()
                                    move(near, start)
                                    finished?.invoke()
                                }
                                return@awaitEachGesture
                            }
                            val index = if (current.size == 2 && current[0] == current[1]) (if (over > 0f) 1 else 0) else near
                            held = index
                            // 按在滑块上就保持手指和滑块的相对位置，不跳一下
                            val grab = if (onKnob) current[index] - start else 0f
                            fun follow(position: Offset) {
                                val to = at(position.x) + grab
                                finger = to.coerceIn(0f, 1f)
                                if (!precise) {
                                    val limit = DRAG_LIMIT.toPx()
                                    pull = Offset(tug(position.x - down.position.x, limit), tug(position.y - down.position.y, limit))
                                }
                                move(index, to)
                            }
                            follow(drag.position)
                            // 拖起来以后这根手指就归滑杆，往哪边移都占住：手指常往下挪开好看清数值，
                            // 只占横向的话，竖着移的那几下会让外面的页面滚起来，把手势抢走
                            while (true) {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == drag.id } ?: break
                                if (!change.pressed) {
                                    change.consume()
                                    break
                                }
                                if (change.positionChanged()) follow(change.position)
                                change.consume()
                            }
                            finished?.invoke()
                        } finally {
                            held = NONE
                            touched = false
                            finger = null
                            pull = Offset.Zero
                        }
                    }
                }
                .graphicsLayer {
                    translationX = drag.x
                    translationY = drag.y
                }
                .drawWithCache {
                    val path = Path()
                    onDrawBehind {
                        val h = rest.toPx()
                        val rim = (grown - rest).toPx() / 2f * press
                        val pad = grown.toPx() / 2f
                        val room = size.width - pad * 2f
                        val top = (size.height - h) / 2f
                        val at = shown.map { it.value.coerceIn(0f, 1f) }
                        fun x(f: Float) = pad + room * f
                        path.rewind()
                        val outer = h / 2f + rim
                        path.addContinuousRoundRect(Rect(pad - outer, top - rim, size.width - pad + outer, top + h + rim), outer, outer)
                        clipPath(path) {
                            drawRect(track)
                            val from = x(if (at.size == 2) at[0] else 0f) - h / 2f
                            val to = x(at.last()) + h / 2f
                            drawRoundRect(fill, Offset(from, top), Size(to - from, h), CornerRadius(h / 2f))
                            if (steps in 1..20) {
                                for (i in 0..steps + 1) {
                                    val f = i / (steps + 1f)
                                    val covered = f <= at.last() && (at.size == 1 || f >= at[0])
                                    drawCircle(
                                        if (covered) colors.sliderKeyPointForeground else colors.sliderKeyPoint,
                                        2.5.dp.toPx(), Offset(x(f), size.height / 2f),
                                    )
                                }
                            }
                            light?.invoke(this)
                        }
                        at.forEachIndexed { i, f ->
                            drawCircle(knobColor, rest.toPx() / 2f * KNOB_SHARE * knobs[i].value, Offset(x(f), size.height / 2f))
                        }
                    }
                },
        )
        // 读屏：每一头是一个可调的进度
        Row(Modifier.fillMaxSize()) {
            values.forEachIndexed { i, v ->
                Spacer(
                    Modifier.weight(1f).fillMaxHeight().semantics {
                        progressBarRangeInfo = ProgressBarRangeInfo(v, range, steps)
                        if (!enabled) disabled()
                        setProgress { target ->
                            move(i, (target - range.start) / span)
                            finished?.invoke()
                            true
                        }
                    },
                )
            }
        }
    }
}

/** [AppSlider] 占的高度：撑开后也不会超出。 */
val AppSliderHeight = 33.dp

private const val NONE = -1

/** 整条最多被牵走多远，和刚开始时手指每走一步它跟几成。只要觉得出它有分量，多了就晃。 */
private val DRAG_LIMIT = 6.dp
private const val DRAG_SHARE = 0.03f

private fun tug(distance: Float, limit: Float): Float =
    sign(distance) * limit * (1f - 1f / (abs(distance) * DRAG_SHARE / limit + 1f))

/** 滑块半径占整条半高的几成，按住时放大多少（同 MIUIX）。 */
private const val KNOB_SHARE = 0.72f
private const val KNOB_HELD = 1.127f
