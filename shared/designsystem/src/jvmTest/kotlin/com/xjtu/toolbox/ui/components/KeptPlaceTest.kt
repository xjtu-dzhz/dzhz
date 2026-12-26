package com.xjtu.toolbox.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.ui.input.InputProfile
import com.xjtu.toolbox.ui.input.InputScene
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** 屏幕 800 高、密度 1。每块常规 200，编辑时标题展开、多出 40；「空组」只在编辑时出现。 */
class KeptPlaceTest {
    private val scroll = ScrollState(0)
    private var editing by mutableStateOf(false)
    private var anchor: Any? = null
    private lateinit var kept: KeptPlace

    private fun scene(blocks: Int = 10, columns: Int = 1, test: InputScene.() -> Unit) = InputScene.run(InputProfile.Touch, {
        val place = rememberKeptPlace(scroll).also { kept = it }
        val open = remember { Animatable(0f) }
        LaunchedEffect(editing) { open.animateTo(if (editing) 1f else 0f, spring(0.7f, 300f)) }
        val last = remember { booleanArrayOf(false) }
        SideEffect { if (last[0] != editing) { last[0] = editing; place.hold(anchor) } }
        val shown = (0 until blocks).filter { editing || it != 1 }
        val laidOut = List(columns) { c -> shown.filterIndexed { i, _ -> i % columns == c } }
        SideEffect { place.arrange(laidOut) }
        Column(Modifier.fillMaxSize().verticalScroll(scroll).then(place.content)) {
            Box(Modifier.fillMaxWidth().height(100.dp))
            Row {
                for (column in laidOut) Column(Modifier.weight(1f)) {
                    for (id in column) key(id) {
                        Box(place.block(id).fillMaxWidth().layout { m, c ->
                            val h = 200 + (40 * open.value).roundToInt()
                            val p = m.measure(c.copy(minHeight = h, maxHeight = h))
                            layout(p.width, h) { p.place(0, 0) }
                        }) { BasicText("第 $id 组") }
                    }
                }
            }
            Box(Modifier.fillMaxWidth().layout { m, c ->
                val h = (120 * open.value).roundToInt().coerceAtLeast(0)
                val p = m.measure(c.copy(minHeight = h, maxHeight = h))
                layout(p.width, h) { p.place(0, 0) }
            })
        }
    }, { advance(200); test() })

    private fun InputScene.y(id: Int) = assertNotNull(find("第 $id 组")).y

    /** 切换以后逐帧看：盯着的那一组一帧都不许动。 */
    private fun InputScene.staysPut(id: Int, frames: Int = 90, change: () -> Unit) {
        val at = y(id)
        anchor = id
        change()
        repeat(frames) { frame(); assertEquals(at, y(id), 1f, "第 $it 帧") }
    }

    private fun InputScene.scrollTo(value: Int) { scroll.dispatchRawDelta((value - scroll.value).toFloat()); advance(100) }

    @Test fun enteringAndLeavingInTheMiddle() = scene {
        scrollTo(700)
        staysPut(5) { editing = true }
        staysPut(5) { editing = false }
        assertEquals(700, scroll.value, "进去又出来，滚动位置回到原处")
    }

    /** 滚到最底下时，滚动范围这一帧才变大：以前要先顶下去一截、下一帧才拉回来。 */
    @Test fun enteringAtTheVeryBottom() = scene {
        scrollTo(100_000)
        staysPut(7) { editing = true }
    }

    @Test fun changingMindHalfway() = scene {
        scrollTo(700)
        staysPut(5, 6) { editing = true }
        staysPut(5, 5) { editing = false }
        staysPut(5) { editing = true }
    }

    @Test fun twoColumns() = scene(blocks = 16, columns = 2) {
        scrollTo(500)
        staysPut(8) { editing = true }
        staysPut(8, 6) { editing = false }
    }

    /** 最底下退出：下面变短，没有那么多可滚的了。滑回去，每帧只动一点，不能跳。 */
    @Test fun leavingAtTheBottomSlidesBack() = scene {
        editing = true; advance(1500)
        scrollTo(100_000)
        anchor = 8
        var last = y(8)
        editing = false
        repeat(120) { frame(); val now = y(8); assertTrue(abs(now - last) < 40f, "第 $it 帧跳了 ${now - last}"); last = now }
        assertEquals(scroll.maxValue, scroll.value)
        // 停下以后，最后一块正好贴着屏幕底，没有悬在半空
        val rest = y(9)
        advance(500)
        assertEquals(rest, y(9), 1f)
        assertTrue(rest in 600f..620f, "最后一块在 $rest")
    }

    /** 动画没完就接着滚：手指走多少，页面走多少，不会被拽回去。 */
    @Test fun scrollingDuringTheSwitch() = scene {
        scrollTo(700)
        anchor = 5
        editing = true
        advance(60)
        val at = y(6)
        drag(Offset(200f, 600f), Offset(200f, 400f), PointerType.Touch)
        assertTrue(y(6) < at - 120f, "从 $at 到 ${y(6)}")
        val settled = y(6)
        advance(1000)
        assertEquals(settled, y(6), 1f)
    }

    /** 松开以后，上面再变高就照常往下推（拖卡片时组会加行，还盯着的话手指会越追越远）；松开那一下自己不跳。 */
    @Test fun releasedMeansNoLongerHeld() = scene(blocks = 16) {
        scrollTo(700)
        staysPut(5) { editing = true }
        val at = y(5)
        kept.release()
        advance(100)
        assertEquals(at, y(5), 1f)
        val before = scroll.value
        editing = false
        anchor = null
        advance(1500)
        assertEquals(before, scroll.value, "松开以后不再替用户滚")
    }
}
