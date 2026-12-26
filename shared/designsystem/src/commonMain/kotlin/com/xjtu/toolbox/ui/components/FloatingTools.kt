/*
 * 浮动工具栏。取自两处：
 * - suqi8/coui 的 FloatingToolbar（Apache-2.0）：整条从中心弹出、收起不回弹，图标增减时弹进弹出、胶囊跟着变宽，红点，尺寸；
 * - Mochi 的 MochiBarGroup、MochiSelectionToolbar（mochi-compose contributors，Apache-2.0）：几个图标共用一颗胶囊，按哪个都是整条在动、
 *   光从手指处亮起，中间一句话由糊变清。
 * 按住滑过去选、材质和上沿的光是自己的。
 */
package com.xjtu.toolbox.ui.components

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.ui.glass.coui.SpotlightPreset
import com.xjtu.toolbox.ui.theme.LocalIsDarkTheme
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 工具栏里的一个工具，[label] 也是它的身份：同一条里不能重名。
 *
 * @param on 开着：图标变成 [tint]，底下衬一小块同色的淡底
 * @param busy 正在做：图标换成转着的弧，这时点了没用
 * @param dot 右上角的红点
 */
class FloatingTool(
    val icon: ImageVector,
    val label: String,
    val on: Boolean = false,
    val busy: Boolean = false,
    val enabled: Boolean = true,
    val dot: Boolean = false,
    val tint: Color = Color.Unspecified,
    val onClick: () -> Unit,
) {
    internal val usable get() = enabled && !busy
}

/**
 * 浮在内容上的一条工具：地图、图片角上竖着放（[vertical]），多选时在底部横着放，[title] 写一句「已选 3 项」。
 * 用实底，和顶栏的玻璃圆钮分得开：那边管整页，这边只管这一块内容。
 *
 * 点一下，或者按住滑到想要的那个再松手；滑出去松手就不选。[tools] 变了图标弹进弹出。
 */
@Composable
fun FloatingTools(tools: List<FloatingTool>, modifier: Modifier = Modifier, vertical: Boolean = false, visible: Boolean = true, title: String? = null) {
    val shown = remember { Animatable(if (visible) 1f else 0f) }
    var present by remember { mutableStateOf(visible) }
    if (visible) present = true
    LaunchedEffect(visible) {
        shown.animateTo(if (visible) 1f else 0f, if (visible) spring(0.6f, 158f, 0.001f) else spring(1f, 632f, 0.001f))
        if (!visible) present = false
    }
    if (!present) return

    val dark = LocalIsDarkTheme.current
    val colors = MiuixTheme.colorScheme
    val touch = rememberTouch(visible, SpotlightPreset.OpaqueMedium2, press = false)
    val slots = remember { ToolSlots() }
    slots.update(tools)
    val held = slots.held?.let { slots.centers[it] }
    val at = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    val down = animateFloatAsState(if (held != null) 1f else 0f, spring(1f, if (held != null) 900f else 260f))
    LaunchedEffect(held) {
        if (held == null) return@LaunchedEffect
        // 刚按下时直接在那儿，按住滑动时才跟着滑过去
        if (down.value < 0.05f) at.snapTo(held) else at.animateTo(held, spring(0.78f, 620f))
    }
    val frame = modifier.graphicsLayer {
        val s = shown.value.coerceAtLeast(0f)
        scaleX = s
        scaleY = s
    }.touchable(touch).solidSurface(touch, ContinuousCapsule, floatingFill, raised = { 1f }).drawBehind {
        if (down.value > 0.01f) drawCircle(colors.onSurface, 19.dp.toPx(), at.value, alpha = PRESS_SHADE * down.value)
    }.pickTool(slots, visible).onPlaced { slots.whole = it }.padding(if (vertical) 2.dp else 4.dp, if (vertical) 4.dp else 2.dp)

    val content: @Composable () -> Unit = {
        for (label in slots.order) key(label) {
            val state = remember { MutableTransitionState(slots.settled) }
            state.targetState = label in slots.live
            if (state.isIdle && !state.currentState && !state.targetState) LaunchedEffect(Unit) { slots.drop(label) }
            val bounce = spring<Float>(0.6f, 158f, 0.001f)
            AnimatedVisibility(
                state,
                enter = fadeIn(spring(1f, 500f)) + scaleIn(bounce, 0.3f) + if (vertical) expandVertically(spring(0.8f, 260f), Alignment.CenterVertically, clip = false) else expandHorizontally(spring(0.8f, 260f), Alignment.CenterHorizontally, clip = false),
                exit = fadeOut(spring(1f, 900f)) + scaleOut(spring(1f, 632f), 0.3f) + if (vertical) shrinkVertically(spring(1f, 500f), Alignment.CenterVertically, clip = false) else shrinkHorizontally(spring(1f, 500f), Alignment.CenterHorizontally, clip = false),
            ) { slots.tools[label]?.let { Tool(it, slots) } }
        }
        LaunchedEffect(Unit) { slots.settled = false }
    }
    if (vertical) Column(frame, horizontalAlignment = Alignment.CenterHorizontally) { content() }
    else Row(frame, verticalAlignment = Alignment.CenterVertically) {
        if (title != null) RollText(title, Modifier.padding(start = 16.dp, end = 8.dp), fontWeight = FontWeight.Medium)
        content()
    }
}

/** 一条里有哪些工具、各在哪、手指停在谁上面。退场的先留着，演完再拿掉。 */
private class ToolSlots {
    val order = mutableStateListOf<String>()
    val tools = HashMap<String, FloatingTool>()
    var live by mutableStateOf<Set<String>>(emptySet())
    val centers = mutableStateMapOf<String, Offset>()
    var held by mutableStateOf<String?>(null)
    var whole: LayoutCoordinates? = null

    /** 第一次出现时整条一起弹，里面的图标不再各弹一次。 */
    var settled = true

    fun update(next: List<FloatingTool>) {
        for (tool in next) tools[tool.label] = tool
        val labels = next.map { it.label }
        if (labels.toSet() != live) live = labels.toSet()
        // 新的插在它前一个的后面，退场的原地不动
        labels.forEachIndexed { i, label -> if (label !in order) order.add(if (i == 0) 0 else order.indexOf(labels[i - 1]) + 1, label) }
    }

    fun drop(label: String) {
        order -= label
        tools -= label
        centers -= label
    }

    fun under(at: Offset, slack: Float): String? = centers.entries
        .filter { (label, center) -> label in live && tools[label]?.usable == true && Rect(center, slack).contains(at) }
        .minByOrNull { (it.value - at).getDistanceSquared() }?.key
}

@Composable
private fun Modifier.pickTool(slots: ToolSlots, enabled: Boolean): Modifier {
    val haptics by rememberUpdatedState(LocalHapticFeedback.current)
    return pointerInput(slots, enabled) {
        if (!enabled) return@pointerInput
        awaitEachGesture {
            val down = awaitFirstDown()
            // 落在胶囊上就归它，不漏给底下的地图
            down.consume()
            slots.held = slots.under(down.position, 26.dp.toPx())
            var picked: String? = null
            try {
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    if (change.isConsumed) break
                    if (!change.pressed) {
                        change.consume()
                        picked = slots.held
                        break
                    }
                    val now = slots.under(change.position, 30.dp.toPx())
                    if (now != slots.held) {
                        if (now != null) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        slots.held = now
                    }
                }
            } finally {
                slots.held = null
            }
            picked?.let { slots.tools[it]?.takeIf { tool -> tool.usable }?.onClick?.invoke() }
        }
    }
}

@Composable
private fun Tool(tool: FloatingTool, slots: ToolSlots) {
    val colors = MiuixTheme.colorScheme
    val accent = tool.tint.takeOrElse { colors.primary }
    val on = animateFloatAsState(if (tool.on) 1f else 0f, spring(0.7f, 420f))
    val near = animateFloatAsState(if (slots.held == tool.label) 1f else 0f, spring(0.6f, 420f))
    Box(
        Modifier.size(40.dp)
            .onPlaced { place -> slots.whole?.takeIf { it.isAttached }?.let { slots.centers[tool.label] = it.localBoundingBoxOf(place, false).center } }
            .drawBehind { if (on.value > 0.01f) drawCircle(accent, 19.dp.toPx() * (0.5f + 0.5f * on.value), alpha = 0.16f * on.value.coerceIn(0f, 1f)) }
            .semantics {
                role = Role.Button
                contentDescription = tool.label
                selected = tool.on
                if (tool.usable) onClick { tool.onClick(); true } else disabled()
            }
            .graphicsLayer {
                // 手指停在谁上面，谁的图标微微抬起来
                val s = 1f + 0.1f * near.value
                scaleX = s
                scaleY = s
                alpha = if (tool.enabled) 1f else 0.35f
            },
        Alignment.Center,
    ) {
        SoftSwap(tool.busy, blur = 4.dp) { busy ->
            if (busy) LoadingArc(size = 20.dp, color = colors.onSurface)
            else Icon(tool.icon, null, Modifier.size(22.dp), tint = if (tool.on) accent else colors.onSurface.copy(alpha = 0.8f))
        }
        if (tool.dot) Box(Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 8.dp).size(6.dp).drawBehind { drawCircle(colors.error) })
    }
}
