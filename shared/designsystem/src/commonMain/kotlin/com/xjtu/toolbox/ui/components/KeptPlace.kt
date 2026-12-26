package com.xjtu.toolbox.ui.components

import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt

/**
 * 滚动页里，上面的内容变高、变矮时，眼前那一块留在原地。
 *
 * 不预测会变多少：[content] 摆放时每一块都已经量好了，直接看盯着的那一块往下挪了多少，同一帧就把整页反着挪回去；
 * 下一帧开头再把这段挪动换成真正的滚动量，两边同时变，画面不动。所以高度怎么变、带不带动画、变几次都一样。
 *
 * 已经滚到头、换不成滚动量的那一点（页底内容变短）不会一下跳过去，顺势滑回能滚到的地方。
 *
 * 用法：滚动内容最外层挂 [content]（紧跟在 verticalScroll 后面），每一块挂 [block]，每次组合用 [arrange] 说明谁排在哪一列；
 * 要变之前调 [hold]，用户动手改内容时调 [release]。用户接着滚不受影响。
 */
@Stable
class KeptPlace(private val scroll: ScrollState) {
    private class Block(val height: Int, val inset: Int)

    private val blocks = HashMap<Any, Block>()
    private var columns by mutableStateOf<List<List<Any>>>(emptyList())

    /** 哪一块的高度变了就加一：摆放时读它，几块一增一减、总高没变时也会重新摆。 */
    private var version by mutableIntStateOf(0)

    /** 上一次摆放时各块的顶边。[hold] 认的是变之前的样子。 */
    private var laid: Map<Any, Int> = emptyMap()

    private var anchor: Any? = null

    /** 上一次换算时，盯着的那一块的顶边和滚动量。 */
    private var seenTop = 0
    private var seenScroll = 0

    /** 换不成滚动量、还垫在摆放位置上的那一点。 */
    private var owed by mutableFloatStateOf(0f)
    private var unsettled by mutableStateOf(false)

    /** 各列从上到下是哪几块。在 SideEffect 里调。 */
    fun arrange(columns: List<List<Any>>) {
        if (this.columns != columns) this.columns = columns
    }

    /** 这一块此刻就排在页面上，可以盯。 */
    operator fun contains(id: Any): Boolean = id in laid

    /** 从现在起盯着 [id]：它上面怎么变，它都不动。没排出来过的不认。 */
    fun hold(id: Any?) {
        val top = laid[id]
        anchor = id.takeIf { top != null }
        seenTop = top ?: 0
        seenScroll = scroll.value
    }

    /**
     * 不盯了，到此为止的变化照样算完。改布局、拖东西之前调：那之后的高度变化是用户自己弄出来的，该往下长就往下长。
     */
    fun release() {
        if (anchor == null) return
        val rest = pending(laid)
        owed = rest - scroll.dispatchRawDelta(rest)
        if (owed != 0f) unsettled = true
        anchor = null
    }

    private fun measureTops(): Map<Any, Int> {
        version
        return buildMap {
            for (column in columns) {
                var y = 0
                for (id in column) {
                    val block = blocks[id] ?: continue
                    put(id, y + block.inset)
                    y += block.height
                }
            }
        }
    }

    /** 这一刻还差多少没换成滚动量。 */
    private fun pending(tops: Map<Any, Int>): Float {
        val top = tops[anchor] ?: return owed
        // 页面变短时滚动容器会自己把滚动量压回来，这一段不是用户滚的，要算进来
        val cut = (seenScroll - scroll.maxValue).coerceAtLeast(0)
        return owed + (top - seenTop) + cut
    }

    /** 到这一刻为止的变化都已经算进滚动量了。 */
    private fun see(tops: Map<Any, Int>) {
        tops[anchor]?.let { seenTop = it }
        seenScroll = scroll.value
    }

    /** 整页要往上挪多少。只在摆放时调：这时每一块、滚动范围都是这一帧的。 */
    private fun shift(): Int {
        val tops = measureTops()
        laid = tops
        val rest = pending(tops)
        if (rest == 0f) see(tops) else unsettled = true
        return rest.roundToInt()
    }

    /** 换成滚动量，返回还有没有剩。 */
    private fun settle(seconds: Float): Boolean {
        val rest = pending(laid)
        val left = rest - scroll.dispatchRawDelta(rest)
        see(laid)
        owed = if (abs(left) < 0.5f) 0f else left * exp(-seconds / SLIDE_BACK)
        return owed != 0f
    }

    internal suspend fun run() {
        snapshotFlow { unsettled }.collect { due ->
            if (!due) return@collect
            var last = 0L
            do {
                val now = withFrameNanos { it }
                val more = settle(if (last == 0L) 0f else ((now - last) / 1e9f).coerceAtMost(0.05f))
                last = now
            } while (more)
            unsettled = false
        }
    }

    /** 滚动内容的最外层，紧跟在 verticalScroll 后面。 */
    val content: Modifier = Modifier.layout { measurable, constraints ->
        val child = measurable.measure(constraints)
        layout(child.width, child.height) { child.place(0, -shift()) }
    }

    /** 其中一块。[inset] 是这一块上沿自带的空白（像素），盯的是空白下面那条边。 */
    fun block(id: Any, inset: Int = 0): Modifier = Modifier.layout { measurable, constraints ->
        val child = measurable.measure(constraints)
        val old = blocks[id]
        if (old == null || old.height != child.height || old.inset != inset) {
            blocks[id] = Block(child.height, inset)
            version++
        }
        layout(child.width, child.height) { child.place(0, 0) }
    }

    private companion object {
        /** 滚不动的那一点滑回去的快慢（秒）。 */
        const val SLIDE_BACK = 0.09f
    }
}

@Composable
fun rememberKeptPlace(scroll: ScrollState): KeptPlace {
    val place = remember(scroll) { KeptPlace(scroll) }
    LaunchedEffect(place) { place.run() }
    return place
}
