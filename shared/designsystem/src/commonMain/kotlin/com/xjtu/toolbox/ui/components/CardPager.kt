/*
 * 翻页圆点的尺寸与点按、拖动规则参考 NEORUAA/Glasmio（Apache-2.0）的 GlasmioPageControl，按盒子自己的控件重写。
 */
package com.xjtu.toolbox.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 一张不动的卡片，左右滑只换里面的内容，下面一排圆点跟着走。适合新功能介绍这类「一页一件事」的内容；
 * 要紧的东西别放在后几页，多数人不会去翻。
 *
 * @param height 内容区高度，各页一样高，翻的时候卡片才不会忽高忽低。
 */
@Composable
fun CardPager(
    pageCount: Int,
    height: Dp,
    modifier: Modifier = Modifier,
    state: PagerState = rememberPagerState { pageCount },
    containerColor: Color = LayerColors.card,
    page: @Composable BoxScope.(Int) -> Unit,
) {
    val scope = rememberCoroutineScope()
    Column(
        modifier.fillMaxWidth().clip(ContinuousRoundedShape(28.dp)).background(containerColor),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        HorizontalPager(state, Modifier.fillMaxWidth().height(height)) { index ->
            Box(Modifier.fillMaxWidth().height(height), contentAlignment = Alignment.Center) { page(index) }
        }
        if (pageCount > 1) {
            PageDots(
                pageCount = pageCount,
                position = { state.currentPage + state.currentPageOffsetFraction },
                onPage = { target, dragging ->
                    scope.launch { if (dragging) state.scrollToPage(target) else state.animateScrollToPage(target) }
                },
            )
        }
    }
}

/**
 * 翻页圆点。点圆点两侧翻一页，按住横着拖可以快速翻。
 *
 * @param position 此刻翻到哪（可以是小数，绘制阶段读，圆点跟着手指渐变）
 * @param onPage 目标页，以及是不是正在拖
 */
@Composable
fun PageDots(pageCount: Int, position: () -> Float, onPage: (Int, Boolean) -> Unit, modifier: Modifier = Modifier) {
    val now by rememberUpdatedState(position)
    val emit by rememberUpdatedState(onPage)
    val on = MiuixTheme.colorScheme.onSurface
    val off = on.copy(alpha = 0.25f)
    val plate = on.copy(alpha = 0.08f)
    val last = pageCount - 1
    Box(
        modifier
            .size(width = DotPitch * last + DotTouch, height = DotTouch)
            .semantics {
                val current = now().roundToInt().coerceIn(0, last)
                stateDescription = "第 ${current + 1} 页，共 $pageCount 页"
                progressBarRangeInfo = ProgressBarRangeInfo(current.toFloat(), 0f..last.toFloat(), (last - 1).coerceAtLeast(0))
                setProgress { emit(it.roundToInt().coerceIn(0, last), false); true }
            }
            .pointerInput(pageCount) {
                val pitch = DotPitch.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val start = now().roundToInt()
                    val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                    if (drag == null) {
                        val up = currentEvent.changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                        if (up.pressed || up.isConsumed) return@awaitEachGesture
                        up.consume()
                        val center = size.width / 2f + (start - last / 2f) * pitch
                        val target = start + if (up.position.x > center) 1 else -1
                        if (abs(up.position.x - center) >= pitch / 2f && target in 0..last) emit(target, false)
                        return@awaitEachGesture
                    }
                    var shown = start
                    horizontalDrag(drag.id) { change ->
                        change.consume()
                        val target = (start + ((change.position.x - down.position.x) / pitch).roundToInt()).coerceIn(0, last)
                        if (target != shown) {
                            shown = target
                            emit(target, true)
                        }
                    }
                }
            }
            .drawBehind {
                val at = now()
                // 圆点底下垫一条胶囊，和卡片分开一层
                val plateSize = Size(DotPitch.toPx() * last + 38.dp.toPx(), 25.dp.toPx())
                drawRoundRect(
                    plate, Offset((size.width - plateSize.width) / 2f, (size.height - plateSize.height) / 2f),
                    plateSize, CornerRadius(plateSize.height / 2f),
                )
                repeat(pageCount) { i ->
                    val near = (1f - abs(i - at)).coerceIn(0f, 1f)
                    drawCircle(
                        lerp(off, on, near), (3.5f + near).dp.toPx(),
                        Offset(size.width / 2f + (i - last / 2f) * DotPitch.toPx(), size.height / 2f),
                    )
                }
            },
    )
}

private val DotPitch = 17.dp
private val DotTouch = 44.dp
