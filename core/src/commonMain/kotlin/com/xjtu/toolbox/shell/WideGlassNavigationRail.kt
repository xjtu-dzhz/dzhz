package com.xjtu.toolbox.shell

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import com.xjtu.toolbox.ui.glass.CouiGlassPanel
import com.xjtu.toolbox.ui.glass.CouiPageBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.PI
import kotlin.math.roundToInt

internal fun railIndex(position: Float, itemHeight: Float, count: Int): Int =
    ((position / itemHeight) - 0.5f).roundToInt().coerceIn(0, count - 1)

// Damping ratios and periods from Miuix 0.9.5-rc03 GlassMotion (Apache-2.0).
private fun <T> railSpring(damping: Float, periodSeconds: Float) =
    spring<T>(dampingRatio = damping, stiffness = (2 * PI / periodSeconds).let { (it * it).toFloat() })

private fun railEdge(leading: Boolean) =
    if (leading) railSpring<Float>(0.7f, 0.4f) else railSpring(0.75f, 0.5f)

@Composable
internal fun WideGlassNavigationRail(
    nav: ShellNavState,
    tabs: List<ShellTab>,
    backdrop: CouiPageBackdrop?,
    modifier: Modifier = Modifier,
) {
    if (tabs.isEmpty()) return
    val scheme = MiuixTheme.colorScheme
    val density = LocalDensity.current
    val itemHeight = maxOf(60.dp, (38 + 17 * density.fontScale).dp)
    val heightPx = with(density) { itemHeight.toPx() }
    val selected = tabs.indexOfFirst { it.id == nav.selected?.id }
    val scroll = rememberScrollState()
    val scrollable by remember(scroll) { derivedStateOf { scroll.maxValue in 1 until Int.MAX_VALUE } }
    val latestSelection by rememberUpdatedState { index: Int -> nav.onSelect(tabs[index]) }
    val sources = remember(tabs.map { it.id }) { tabs.map { MutableInteractionSource() } }
    val pressing = sources.map { it.collectIsPressedAsState().value }.any { it }
    var dragCenter by remember { mutableFloatStateOf(Float.NaN) }
    var dragStretch by remember { mutableFloatStateOf(0f) }
    val dragging = !dragCenter.isNaN()
    val pressed = pressing || dragging
    val direction = remember { floatArrayOf(0f, 0f) }
    val center = if (dragging) dragCenter else (selected + 0.5f) * heightPx
    val movingDown = center >= direction[0]
    androidx.compose.runtime.SideEffect {
        if (center != direction[0]) {
            direction[1] = if (movingDown) 1f else -1f
            direction[0] = center
        }
    }
    val down = if (center != direction[0]) movingDown else direction[1] >= 0f
    val gap = with(density) { 4.dp.toPx() }
    val top by animateFloatAsState(
        center - heightPx / 2 + gap - if (dragging) dragStretch.coerceAtLeast(0f) else 0f,
        if (dragging) railSpring(1f, 0.15f) else railEdge(!down),
        label = "railIndicatorTop",
    )
    val bottom by animateFloatAsState(
        center + heightPx / 2 - gap + if (dragging) (-dragStretch).coerceAtLeast(0f) else 0f,
        if (dragging) railSpring(1f, 0.15f) else railEdge(down),
        label = "railIndicatorBottom",
    )
    val scale by animateFloatAsState(
        if (pressed) 1.07f else 1f,
        railSpring(0.99f, if (pressed) 0.15f else 0.3f),
        label = "railIndicatorPress",
    )
    val indicator by animateColorAsState(
        scheme.primary.copy(alpha = if (pressed) 0.26f else 0.16f),
        if (pressed) railSpring(1f, 0.2f) else railSpring(0.95f, 0.35f),
        label = "railIndicatorTint",
    )
    CouiGlassPanel(
        pageBackdrop = backdrop,
        modifier = modifier.width(FLOATING_RAIL_WIDTH)
            .heightIn(max = itemHeight * tabs.size).clip(CircleShape),
        cornerRadius = FLOATING_RAIL_WIDTH / 2,
        fallbackColor = scheme.surfaceContainerHigh,
        blurRadius = with(density) { 16.dp.toPx() },
    ) {
        Column(
            Modifier.fillMaxWidth()
                .verticalScroll(scroll, enabled = scrollable)
                .selectableGroup()
                .pointerInput(heightPx, tabs.size, scrollable) {
                    val start = { position: Offset ->
                        dragStretch = 0f
                        dragCenter = position.y.coerceIn(heightPx / 2, (tabs.size - 0.5f) * heightPx)
                    }
                    val move = { position: Float, amount: Float ->
                        dragCenter = position.coerceIn(heightPx / 2, (tabs.size - 0.5f) * heightPx)
                        dragStretch = (amount * 0.6f).coerceIn(-heightPx * 0.22f, heightPx * 0.22f)
                    }
                    val end = {
                        if (!dragCenter.isNaN()) latestSelection(railIndex(dragCenter, heightPx, tabs.size))
                        dragCenter = Float.NaN
                    }
                    val cancel = { dragCenter = Float.NaN }
                    // A short viewport needs ordinary scrolling. Long-press claims selection there.
                    if (scrollable) {
                        detectDragGesturesAfterLongPress(start, end, cancel) { change, amount ->
                            change.consume()
                            move(change.position.y, amount.y)
                        }
                    } else {
                        detectVerticalDragGestures(start, end, cancel) { change, amount ->
                            change.consume()
                            move(change.position.y, amount)
                        }
                    }
                }
                .drawBehind {
                    if (selected < 0 && !dragging) return@drawBehind
                    val middle = (top + bottom) / 2
                    val half = ((bottom - top) * scale / 2).coerceAtLeast(1f)
                    val margin = (6.dp.toPx() - (scale - 1f) * size.width / 2).coerceAtLeast(2.dp.toPx())
                    val y1 = (middle - half).coerceIn(2.dp.toPx(), size.height)
                    val y2 = (middle + half).coerceIn(y1, size.height)
                    val width = (size.width - 2 * margin).coerceAtLeast(0f)
                    val radiusPx = minOf(width, y2 - y1) / 2
                    drawRoundRect(indicator, Offset(margin, y1), Size(width, y2 - y1), CornerRadius(radiusPx))
                },
        ) {
            tabs.forEachIndexed { index, tab ->
                val active = if (dragging) index == railIndex(dragCenter, heightPx, tabs.size) else selected == index
                Box(
                    Modifier.fillMaxWidth().height(itemHeight)
                        .selectable(selected = selected == index, interactionSource = sources[index], indication = null, role = Role.Tab) {
                            latestSelection(index)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        val tint = if (active) scheme.primary else scheme.onSurface
                        Box {
                            Icon(tab.icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                            nav.badge(tab)?.let { Box(Modifier.align(Alignment.TopEnd)) { it() } }
                        }
                        Text(tab.label, color = tint, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
