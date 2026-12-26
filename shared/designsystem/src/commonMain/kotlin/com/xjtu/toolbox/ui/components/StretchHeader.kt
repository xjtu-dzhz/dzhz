/*
 * 下拉放大照首页头图的做法；上滑时头图慢半拍、快滚完时标题才浮出来，参考 Mochi（mochi-compose contributors，Apache-2.0）的 MochiStretchyHeader。
 */
package com.xjtu.toolbox.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** 头图和列表之间的联动：头图是列表的第一项。 */
@Stable
class StretchHeaderState internal constructor(private val list: LazyListState, private val scope: CoroutineScope) : NestedScrollConnection {
    internal var heightPx by mutableFloatStateOf(1f)
    internal val pull = Animatable(0f)
    private var raw = 0f

    internal val scrolled: Float
        get() = if (list.firstVisibleItemIndex > 0) heightPx else list.firstVisibleItemScrollOffset.toFloat()

    /** 头图滚走了多少：[barPx] 是顶栏的高度，头图只剩这么高时算滚完。最后一小段才从 0 走到 1，拿来显示顶栏标题。 */
    fun titleProgress(barPx: Float): Float {
        val end = (heightPx - barPx).coerceAtLeast(1f)
        val t = ((scrolled - end * 0.72f) / (end * 0.28f)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun move(delta: Float): Float {
        val before = raw
        raw = (raw + delta).coerceAtLeast(0f)
        val limit = heightPx * 0.9f
        val to = limit * (1f - 1f / (raw / limit * 0.6f + 1f))
        scope.launch { pull.snapTo(to) }
        return raw - before
    }

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
        if (source == NestedScrollSource.UserInput && available.y < 0f && raw > 0f) Offset(0f, move(available.y)) else Offset.Zero

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
        if (source == NestedScrollSource.UserInput && available.y > 0f) Offset(0f, move(available.y)) else Offset.Zero

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (raw <= 0f) return Velocity.Zero
        raw = 0f
        scope.launch { pull.animateTo(0f, spring(0.9f, 300f)) }
        return available
    }
}

@Composable
fun rememberStretchHeaderState(list: LazyListState): StretchHeaderState {
    val scope = rememberCoroutineScope()
    return remember(list, scope) { StretchHeaderState(list, scope) }
}

/** 挂在列表上：到顶还往下拉时头图变高，把下面的内容顶下去。 */
fun Modifier.stretchesHeader(state: StretchHeaderState): Modifier = nestedScroll(state)

/** 列表第一项的头图。[picture] 会放大、上滑时慢半拍；[overlay] 是压在上面的字和按钮，不跟着变形。 */
@Composable
fun StretchHeader(state: StretchHeaderState, height: Dp, modifier: Modifier = Modifier, overlay: @Composable BoxScope.() -> Unit = {}, picture: @Composable BoxScope.() -> Unit) {
    // 列表会裁掉自己边界以外的东西，所以是真的变高，不是画到外面去
    Box(
        modifier.fillMaxWidth().clipToBounds().layout { measurable, constraints ->
            val base = height.roundToPx()
            state.heightPx = base.toFloat()
            val full = base + state.pull.value.roundToInt()
            val placeable = measurable.measure(Constraints.fixed(constraints.maxWidth, full))
            layout(placeable.width, full) { placeable.place(0, 0) }
        },
    ) {
        Box(
            Modifier.fillMaxWidth().height(height).graphicsLayer {
                val pull = state.pull.value
                transformOrigin = TransformOrigin(0.5f, 0f)
                scaleX = (size.height + pull) / size.height
                scaleY = scaleX
                // 走得比列表慢一半
                translationY = if (pull > 0f) 0f else state.scrolled * 0.5f
                alpha = 1f - 0.5f * (state.scrolled / size.height).coerceIn(0f, 1f)
            },
            content = picture,
        )
        Box(Modifier.fillMaxSize(), content = overlay)
    }
}
