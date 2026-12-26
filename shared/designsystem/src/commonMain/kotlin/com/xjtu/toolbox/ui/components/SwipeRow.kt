/*
 * 移植自 NEORUAA/Glasmio（Apache-2.0）的 GlasmioListSwipeActions：手势、滑到底时第一个动作拉长、行的边角跟着变圆。
 * 不同的地方：只有左滑（右滑留给整页返回），配色和图标用盒子自己的。
 */
package com.xjtu.toolbox.ui.components

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 左滑露出来的一个动作。[danger] 是红色的删除类。 */
class SwipeAction(val label: String, val icon: ImageVector, val color: Color = Color.Unspecified, val danger: Boolean = false, val run: () -> Unit)

/** 同一个列表共用一份：一次只开一行。 */
@Stable
class SwipeRowsState {
    internal var open by mutableStateOf<Any?>(null)
    fun close() { open = null }
}

@Composable
fun rememberSwipeRowsState(): SwipeRowsState = remember { SwipeRowsState() }

/**
 * 能左滑的一行：滑一点露出几颗胶囊按钮，滑到底松手直接执行最靠边的那个（[actions] 的第一个）。
 * 点行本身、滚动列表、滑另一行都会收回去。[rowColor] 要和这一行所在卡片的底色一样。
 */
@Composable
fun SwipeRow(
    actions: List<SwipeAction>,
    state: SwipeRowsState,
    modifier: Modifier = Modifier,
    rowColor: Color = LayerColors.card,
    fullSwipe: Boolean = true,
    content: @Composable () -> Unit,
) {
    val row = remember(state) { Any() }
    DisposableEffect(row) { onDispose { if (state.open === row) state.close() } }
    val haptics = LocalHapticFeedback.current
    var offset by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    var released by remember { mutableIntStateOf(0) }
    var width by remember { mutableIntStateOf(0) }
    val velocity = remember { floatArrayOf(0f) }
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val style = MiuixTheme.textStyles.footnote1.copy(fontWeight = FontWeight.Medium)
    val pills = remember(actions, density, style) {
        with(density) { actions.map { (measurer.measure(it.label, style, maxLines = 1).size.width + 46.dp.toPx()).coerceAtLeast(62.dp.toPx()).roundToInt() } }
    }
    val inset = with(density) { 10.dp.toPx() }
    val gap = with(density) { 8.dp.toPx() }
    val extent = pills.sum() + gap * (pills.size - 1) + inset * 2f
    val latest by rememberUpdatedState(actions)
    fun far() = max(width * 0.5f, extent + width * 0.08f).coerceAtMost(width.toFloat())

    val opened = state.open === row
    LaunchedEffect(opened, dragging, released, extent) {
        if (dragging) return@LaunchedEffect
        val to = if (opened) extent else 0f
        if (offset == to) return@LaunchedEffect
        animate(offset, to, velocity[0], spring(1f, 400f, 0.5f)) { v, _ -> offset = v.coerceAtLeast(0f) }
        velocity[0] = 0f
    }
    Box(
        modifier.fillMaxWidth().onSizeChanged { width = it.width }.clipToBounds()
            .semantics { customActions = actions.map { CustomAccessibilityAction(it.label) { state.close(); it.run(); true } } }
            .pointerInput(row, extent, fullSwipe) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (down.type == PointerType.Mouse) return@awaitEachGesture
                    if (state.open != null && state.open !== row) state.close()
                    val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                        // 往右滑只在已经打开时归这一行，平时让给整页返回
                        if (over < 0f || offset > 0.5f) change.consume()
                    } ?: return@awaitEachGesture
                    dragging = true
                    val tracker = VelocityTracker()
                    var travel = offset
                    var armed = false
                    fun update(delta: Float) {
                        travel = (travel - delta).coerceIn(0f, if (fullSwipe) width.toFloat() else extent)
                        offset = travel
                        val now = fullSwipe && travel >= far()
                        if (now && !armed) haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                        armed = now
                    }
                    update(start.positionChange().x)
                    val ended = horizontalDrag(start.id) {
                        tracker.addPosition(it.uptimeMillis, it.position)
                        update(it.positionChange().x)
                        it.consume()
                    }
                    val speed = -tracker.calculateVelocity().x
                    velocity[0] = speed.coerceIn(-4000f, 4000f)
                    val run = ended && armed && travel + speed * 0.1f >= far()
                    state.open = if (ended && !run && travel + speed * 0.1f >= extent * 0.5f) row else if (state.open === row) null else state.open
                    dragging = false
                    released++
                    if (run) latest.first().run()
                }
            },
    ) {
        if (offset > 0.5f) {
            SwipePills(actions, pills, inset, gap, extent, { offset }, enabled = opened && !dragging, Modifier.matchParentSize()) { state.close(); it.run() }
        }
        Box(
            Modifier.fillMaxWidth().offset { IntOffset(-offset.roundToInt(), 0) }.drawWithCache {
                val path = Path()
                onDrawWithContent {
                    // 越滑开，靠按钮这一侧的角越圆
                    val r = minOf(size.height / 2f, 26.dp.toPx()) * (offset / (extent * 0.7f)).coerceIn(0f, 1f)
                    if (r < 0.5f) {
                        drawRect(rowColor)
                        drawContent()
                    } else {
                        path.rewind()
                        path.addRoundRect(RoundRect(Rect(0f, 0f, size.width, size.height), topRight = CornerRadius(r), bottomRight = CornerRadius(r)))
                        clipPath(path) {
                            drawRect(rowColor)
                            this@onDrawWithContent.drawContent()
                        }
                    }
                }
            },
        ) {
            content()
            if (opened && !dragging) Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { state.close() } })
        }
    }
}

@Composable
private fun SwipePills(
    actions: List<SwipeAction>, widths: List<Int>, inset: Float, gap: Float, extent: Float,
    offset: () -> Float, enabled: Boolean, modifier: Modifier, onRun: (SwipeAction) -> Unit,
) = Layout(
    content = { actions.forEach { SwipePill(it, enabled) { onRun(it) } } },
    modifier = modifier,
) { measurables, constraints ->
    val open = offset()
    // 还没滑够时胶囊从小长大；滑过头时最靠边的那颗把多出来的地方全占了
    val grown = (open / extent).coerceIn(0f, 1f)
    val extra = (open - extent).coerceAtLeast(0f)
    val placeables = measurables.mapIndexed { i, m ->
        m.measure(Constraints(minWidth = 0, maxWidth = constraints.maxWidth, minHeight = 0, maxHeight = constraints.maxHeight).copy(
            minWidth = widths[i] + if (i == 0) extra.roundToInt() else 0, maxWidth = widths[i] + if (i == 0) extra.roundToInt() else 0,
        ))
    }
    layout(constraints.maxWidth, constraints.maxHeight) {
        var edge = inset
        placeables.forEach { p ->
            p.placeWithLayer((constraints.maxWidth - edge - p.width).roundToInt(), (constraints.maxHeight - p.height) / 2) {
                val s = 0.6f + 0.4f * grown
                scaleX = s
                scaleY = s
                alpha = (grown * 1.5f).coerceAtMost(1f)
            }
            edge += p.width + gap
        }
    }
}

@Composable
private fun SwipePill(action: SwipeAction, enabled: Boolean, onClick: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val fill = if (action.danger) colors.error else action.color.takeOrElse { colors.primary }
    Row(
        Modifier.fillMaxWidth().height(44.dp).clip(ContinuousCapsule).background(fill)
            .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(action.icon, null, Modifier.size(18.dp), tint = Color.White)
        Text(action.label, color = Color.White, style = MiuixTheme.textStyles.footnote1, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}
