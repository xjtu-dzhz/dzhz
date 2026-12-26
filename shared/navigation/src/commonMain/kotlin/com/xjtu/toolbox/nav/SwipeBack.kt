package com.xjtu.toolbox.nav

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.dp
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.NavigationEvent
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner

/**
 * 在页面任何地方往右滑都是返回，和从屏幕边缘拉出来的系统返回手势走同一条路：发给系统的返回分发器，
 * 谁在最上层谁先接——面板、页内的下一级先退，都没有才轮到整页。不直接退整页，否则会跳过页面自己的上一级。
 *
 * 只收子节点没要的横滑：标签页、滑杆、横向列表优先。按住超过长按的时间再动是长按拖动，不算；鼠标拖动是选字，也不算。
 *
 * 挂在导航宿主外面：页面跟着手指缩小时坐标不跟着变。
 */
fun Modifier.swipeBack(enabled: () -> Boolean): Modifier = composed {
    val dispatcher = LocalNavigationEventDispatcherOwner.current?.navigationEventDispatcher ?: return@composed this
    val input = remember(dispatcher) { DirectNavigationEventInput() }
    DisposableEffect(dispatcher, input) {
        dispatcher.addInput(input)
        onDispose { dispatcher.removeInput(input) }
    }
    val allowed by rememberUpdatedState(enabled)
    pointerInput(input) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (down.type == PointerType.Mouse || !allowed()) return@awaitEachGesture
            var origin = Offset.Unspecified
            withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                    if (over > 0f) {
                        change.consume()
                        origin = change.position
                    }
                }
            }
            if (origin == Offset.Unspecified) return@awaitEachGesture
            val width = size.width.toFloat().coerceAtLeast(1f)
            fun event(at: Offset) = NavigationEvent(
                swipeEdge = NavigationEvent.EDGE_LEFT, progress = ((at.x - origin.x) / width).coerceIn(0f, 1f), touchX = at.x, touchY = at.y,
            )
            val tracker = VelocityTracker()
            var at = origin
            var lifted = false
            input.backStarted(event(at))
            try {
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    tracker.addPosition(change.uptimeMillis, change.position)
                    at = change.position
                    change.consume()
                    if (!change.pressed) {
                        lifted = true
                        break
                    }
                    input.backProgressed(event(at))
                }
            } finally {
                val speed = tracker.calculateVelocity().x
                val fling = FlingBack.toPx()
                val far = at.x - origin.x > width * COMMIT_FRACTION
                // 往回甩算反悔
                if (lifted && (speed > fling || far && speed > -fling)) input.backCompleted() else input.backCancelled()
            }
        }
    }
}

/** 滑过这么宽，松手就返回。 */
private const val COMMIT_FRACTION = 0.35f

/** 甩得比它快（每秒），没滑够也返回。 */
private val FlingBack = 500.dp
