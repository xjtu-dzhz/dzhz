package com.xjtu.toolbox.ui.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/**
 * 「在标题上左右滑切模块」这一档的入口：`+1` = 去后一格（手指向左划），`-1` = 回前一格。
 *
 * 由主界面（`:app` 的 `MainScreen`）提供，因为它才知道底栏上有哪几格、现在在哪一格；
 * 默认 null = 这一端/这一页没有这一档（桌面、Web、压栈页），标题上就不挂手势，行为与从前一致。
 */
val LocalTitleSwipeStep = staticCompositionLocalOf<((Int) -> Unit)?> { null }

/** 划多远算一次切换：比 touch slop 明显大，免得「点标题」被读成切换。 */
val TitleSwipeThreshold: Dp = 56.dp

/**
 * 给「标题」那一片挂上左右滑切模块的手势；没提供 [LocalTitleSwipeStep] 时原样返回。
 *
 * 为什么只挂在标题上、而不是整页：主界面底栏那几格是平级的，而每一页的内容区里
 * 早就各有各的横划主人——日程切周、日程里同时间那几门课的翻页、校园卡的概览/流水/分析分栏，
 * 它们一个都不该被「切模块」抢走（#724 那一类冲突就是这么来的）。落点收在标题上，
 * 手指从标题起手才算切模块；从内容里起手，划多远都只动内容，一件也不外溢。
 *
 * 判据：越过横向 touch slop 之后累计位移达到 [TitleSwipeThreshold] 就切一次，
 * **一段手势只切一次**，之后剩余位移照样吃掉，免得同一次滑动又被下面的东西拿去干别的。
 * 纵向完全不碰，页面该怎么滚还怎么滚。
 *
 * 只在 Android 上生效：桌面 / Web 的导航是侧栏与标签栏，没有「底栏模块」这件事，
 * 那边的顶栏也不消费这个 modifier（见各端 `CouiPageTopAppBar` 的 actual）。
 */
@Composable
fun Modifier.titleSwipeToSwitch(): Modifier {
    val step = LocalTitleSwipeStep.current ?: return this
    // 回调每次重组都是新 lambda，用 rememberUpdatedState 转一手：pointerInput 的 key 里就不必带它，
    // 手划到一半时父级重组也不会把这段手势取消掉。
    val latest by rememberUpdatedState(step)
    val thresholdPx = with(LocalDensity.current) { TitleSwipeThreshold.toPx() }
    return pointerInput(thresholdPx) {
        awaitEachGesture {
            // requireUnconsumed = false：标题上还压着可点的子控件（头像、圆钮），
            // 它们先拿到按下也没关系——我们只在横向真划开之后才动手，点击照旧归它们
            val down = awaitFirstDown(requireUnconsumed = false)
            var dragged = 0f
            var fired = false
            val afterSlop = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                change.consume()
                dragged += over
                if (!fired && abs(dragged) >= thresholdPx) {
                    fired = true
                    latest(if (dragged > 0f) -1 else 1)
                }
            } ?: return@awaitEachGesture
            // slop 之后继续跟手：整段手势最多切一次，剩下的位移照旧吃掉
            var pointer = afterSlop.id
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Main)
                var change = event.changes.firstOrNull { it.id == pointer }
                if (change == null || !change.pressed) {
                    // 多指时主指可能被换掉：接着跟还按着的那一根
                    change = event.changes.firstOrNull { it.pressed } ?: break
                    pointer = change.id
                }
                // ⚠️ 必须用 ignoreConsumed 这一版：上面几帧的位移已经被我们自己 consume 过，
                // 读 positionChange() 会一直是 0，累计位移就永远到不了阈值，手势等于没接。
                dragged += change.positionChangeIgnoreConsumed().x
                change.consume()
                if (!fired && abs(dragged) >= thresholdPx) {
                    fired = true
                    latest(if (dragged > 0f) -1 else 1)
                }
            }
        }
    }
}
