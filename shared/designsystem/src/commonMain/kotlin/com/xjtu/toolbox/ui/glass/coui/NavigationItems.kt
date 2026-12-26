// 移植自 COUI-Kit `navigation/NavigationBar.kt`（17.0.2，MPL 2.0，见 THIRD_PARTY_NOTICES.md）：手势与松手提交规则。
//
// 和原厂不同的地方：
//   1. selectedIndex 允许 -1（当前页不属于任何一格 → 无高亮）；原厂 require 是 in items.indices。
//   2. 格子内容全由 [itemContent] 画（图标、文字、屁岱机器人、徽标）；原厂的「图标 + 文字」默认画法删了。
//   3. 格子等宽、只有图标，底下一枚药丸跟着选中项滑；原厂按每格自己的宽度画，两侧各多出 8dp。
//      药丸按各格的选中进度加权定位，所以 -1（哪格都不选中）时能原地淡出；弹簧参数照原厂。
//   4. 没接原厂的 pagerState：换页由页面宿主管，底栏只看选中项。
//   5. 跟手拉伸在药丸上，按住时药丸变暗、压扁，整条不变形；原厂是整条一起拉、一起缩。
package com.xjtu.toolbox.ui.glass.coui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import com.xjtu.toolbox.ui.rememberHaptics
import com.xjtu.toolbox.ui.skin.AppSkins
import com.xjtu.toolbox.ui.skin.LocalSkinTone
import com.xjtu.toolbox.ui.skin.drawSkinArt

/** 格子离胶囊边的内距，也是选中药丸离胶囊边的距离（上下左右一样，药丸和胶囊同心）。 */
private val ItemInset = 8.dp
private val ItemGap = 4.dp

/** 按住时药丸上下压扁、左右撑开几成。 */
private const val PressSquash = 0.08f
private const val PressWiden = 0.03f

/** 拖着时药丸跟着拉伸：左右最多撑开自己的几成；上下变高时放大几倍（药丸矮，少了看不出来）。 */
private const val DragWidenMax = 0.1f
private const val DragTallen = 2f

/** 手指按着底栏拖时谁变形。[WholeBar] 是以前的样子，只留给试验场对比，定了就删。 */
enum class DockStretch { Pill, WholeBar }

val LocalDockStretch = staticCompositionLocalOf { DockStretch.Pill }

/** 各端共用格子、拖动和选中动画，外层负责平台的材质和触摸取消信号。 */
@Composable
internal fun NavigationItems(
    itemCount: Int,
    selectedIndex: Int,
    dark: Boolean,
    itemContent: @Composable RowScope.(index: Int, selected: Boolean) -> Unit,
    onSelection: (Int) -> Unit,
    isCancelled: (PointerEvent) -> Boolean,
    feedback: @Composable Modifier.(MutableInteractionSource) -> Modifier = { this },
) {
    // 手指滑到的那一格，只是预选：松手才切页，被系统打断就作废
    var pending by remember(itemCount) { mutableStateOf<Int?>(null) }
    val previewSelection = pending ?: selectedIndex
    val currentSelection by rememberUpdatedState(selectedIndex)
    val onSelect by rememberUpdatedState(onSelection)
    val haptics by rememberUpdatedState(rememberHaptics())
    val itemBounds = remember(itemCount) { mutableMapOf<Int, Rect>() }
    var menuCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    // 每格的选中进度 0..1：药丸位置按它算，换格时药丸从旧格滑到新格
    val selection = key(itemCount) {
        List(itemCount) { index ->
            animateFloatAsState(if (previewSelection == index) 1f else 0f,
                spring(dampingRatio = 0.9f, stiffness = couiStiffness(0.4f)), label = "navSelection")
        }
    }
    val accent = LocalSkinTone.current?.accent
    val pill = accent ?: if (dark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.07f)
    // 按住时变暗，像被按下去；深色下药丸是浅的，暗就是收掉一些亮度。主题铺成实色的，压深一点，认得出还是那个颜色
    val pressedPill = accent?.let { lerp(it, Color.Black, 0.18f) } ?: if (dark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.16f)
    val perch = AppSkins.current?.perch
    val pillStretches = LocalDockStretch.current == DockStretch.Pill
    val motion = rememberCouiTouchMotion(pillStretches)
    var held by remember { mutableStateOf(false) }
    // 按下很快压扁；松手弹回来，稍微过一点头
    val press by animateFloatAsState(
        if (held && pillStretches) 1f else 0f,
        if (held) spring(0.85f, 700f, 0.001f) else spring(0.5f, 320f, 0.001f),
        label = "navPress",
    )
    Row(
        Modifier.fillMaxSize().selectableGroup().onGloballyPositioned { menuCoordinates = it }
            .couiTouchMotion(motion, pillStretches)
            .pointerInput(itemCount) {
                var active: PointerId? = null
                var downItem: Int? = null
                var hasLeftDownItem = false
                fun hit(position: Offset): Int? = itemBounds.entries.firstOrNull { it.value.contains(position) }?.key
                // 滑动时只看横向：拇指划的是弧线，会滑出胶囊上下沿；格子之间的缝归离得近的那格
                fun nearest(x: Float): Int? = itemBounds.entries.minByOrNull { abs(it.value.center.x - x) }?.key
                // position 为 null 表示被系统打断（上滑回桌面、下拉通知栏）：不切页，预选退回当前页
                fun finish(position: Offset?) {
                    val target = position?.let {
                        couiNavigationReleaseTarget(currentSelection, pending, downItem, hit(it))
                    }
                    active = null
                    held = false
                    pending = null
                    downItem = null
                    hasLeftDownItem = false
                    // 切页那一下由外壳震（侧栏、经典底栏、滑标题切页都经过它），这里只管滑过每一格
                    if (target != null) onSelect(target)
                }
                try {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Main)
                            if (isCancelled(event)) {
                                finish(null)
                                continue
                            }
                            val tracked = event.changes.firstOrNull { it.id == active }
                            val pointer = tracked?.takeIf { it.pressed }
                                ?: event.changes.firstOrNull { it.pressed }
                                ?: tracked ?: continue
                            if (active == null) {
                                downItem = hit(pointer.position)
                            } else if (pointer.pressed && pointer.position != pointer.previousPosition) {
                                nearest(pointer.position.x)?.let { index ->
                                    // 离开过按下的那格，再滑回来也要震
                                    if (index != downItem) hasLeftDownItem = true
                                    if (index != (pending ?: currentSelection)) {
                                        pending = index
                                        if (hasLeftDownItem) haptics.click()
                                    }
                                }
                            }
                            active = pointer.id
                            held = pointer.pressed
                            if (!pointer.pressed) finish(pointer.position)
                            event.changes.forEach { it.consume() }
                        }
                    }
                } finally {
                    // 节点移除时只丢掉预选, 不能在离开页面时触发导航。
                    held = false
                    pending = null
                }
            }.drawBehind {
                val total = selection.sumOf { it.value.coerceAtLeast(0f).toDouble() }.toFloat()
                if (total < 0.01f) return@drawBehind
                val inset = ItemInset.toPx()
                val unit = (size.width - 2 * inset - ItemGap.toPx() * (itemCount - 1)) / itemCount
                // 药丸 = 各格位置按选中进度加权：两格都在半路时它正好在两格之间
                var left = 0f
                selection.forEachIndexed { index, state ->
                    left += state.value.coerceAtLeast(0f) * (inset + index * (unit + ItemGap.toPx()))
                }
                val height = size.height - 2 * inset
                val x = (left / total).let { if (layoutDirection == LayoutDirection.Rtl) size.width - it - unit else it }
                // 拉伸以上下为主：左右只按药丸自己的宽度算；变矮不放大，免得和按下的压扁叠在一起
                val tall = height * (motion.scaleY.value - 1f)
                val stretch = Offset(
                    (unit * (motion.scaleX.value - 1f)).coerceIn(-unit * DragWidenMax, unit * DragWidenMax),
                    if (tall > 0f) tall * DragTallen else tall,
                )
                val shown = Size(
                    (unit * (1f + PressWiden * press) + stretch.x).coerceIn(unit * 0.6f, unit + 2 * inset),
                    (height * (1f - PressSquash * press) + stretch.y).coerceIn(height * 0.6f, size.height),
                )
                val at = Offset(x + (unit - shown.width) / 2f, (size.height - shown.height) / 2f)
                drawRoundRect(lerp(pill, pressedPill, press.coerceIn(0f, 1f)), at, shown, CornerRadius(shown.minDimension / 2f), alpha = total.coerceAtMost(1f))
                // 主题的小装饰站在选中块上沿，跟着它一起滑；高度正好是选中块到胶囊边的那道缝
                if (perch != null) {
                    val w = inset * perch.aspect
                    drawSkinArt(perch, Offset(at.x + 15.dp.toPx(), at.y - inset + 0.5.dp.toPx()), w, alpha = total.coerceAtMost(1f))
                }
            }.padding(horizontal = ItemInset),
        horizontalArrangement = Arrangement.spacedBy(ItemGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(itemCount) { index ->
            val isSelected = previewSelection == index
            val interactionSource = remember { MutableInteractionSource() }
            Box(
                Modifier.weight(1f).height(48.dp)
                    .onGloballyPositioned { node -> menuCoordinates?.let { itemBounds[index] = it.localBoundingBoxOf(node, false) } }
                    .semantics(mergeDescendants = true) {
                        role = Role.Tab
                        selected = isSelected
                        onClick {
                            if (index != currentSelection) onSelect(index)
                            true
                        }
                    }.onKeyEvent {
                        if (it.type == KeyEventType.KeyUp && (it.key == Key.Enter || it.key == Key.Spacebar)) {
                            if (index != currentSelection) onSelect(index)
                            true
                        } else false
                    }.focusable(interactionSource = interactionSource),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    Modifier.fillMaxSize().feedback(interactionSource),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) { itemContent(index, isSelected) }
            }
        }
    }
}

// 对应 Base 的 UP 子项 click, 再接 NavigationBarMenuView 的 pending dispatch。
internal fun couiNavigationReleaseTarget(
    selected: Int, pending: Int?, down: Int?, up: Int?,
): Int? {
    if (pending == null) return up?.takeIf { it != selected }
    return if (up != null && up != down) up else pending
}
