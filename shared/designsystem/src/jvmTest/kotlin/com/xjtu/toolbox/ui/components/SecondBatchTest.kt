package com.xjtu.toolbox.ui.components

import androidx.compose.material.icons.filled.Check
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.ui.input.InputProfile
import com.xjtu.toolbox.ui.input.InputScene
import com.xjtu.toolbox.ui.overlay.BannerHost
import com.xjtu.toolbox.ui.overlay.BannerState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import top.yukonga.miuix.kmp.basic.Text

/** 第二批控件的手势，画面 400×800。 */
class SecondBatchTest {
    private val done = mutableListOf<String>()

    private fun run(content: @androidx.compose.runtime.Composable () -> Unit, test: InputScene.() -> Unit) = InputScene.run(InputProfile.Touch, content, test)

    private fun InputScene.drag(from: Offset, to: Offset, steps: Int = 15, rest: Int = 8) {
        touchDown(from)
        for (i in 1..steps) touchMove(from + (to - from) * (i / steps.toFloat()))
        repeat(rest) { touchMove(to) }
        touchUp(to)
        advance(700)
    }

    @Test fun holdRunsOnlyWhenHeldLongEnough() = run({ PillButton("按住删除", { done += "删" }, Modifier.fillMaxWidth(), holdToConfirm = true) }) {
        val at = Offset(200f, 26f)
        touchDown(at); advance(400); touchUp(at); advance(600)
        assertEquals(emptyList(), done)
        touchDown(at); advance(1000); touchUp(at); advance(600)
        assertEquals(listOf("删"), done)
    }

    @Test fun busyButtonIgnoresTaps() {
        var phase by mutableStateOf(ButtonPhase.Idle)
        run({ PillButton("提交", { done += "交"; phase = ButtonPhase.Busy }, Modifier.fillMaxWidth(), phase = phase) }) {
            val at = Offset(200f, 26f)
            repeat(3) { touchDown(at); touchUp(at); advance(120) }
            assertEquals(listOf("交"), done)
        }
    }

    private fun swipe(test: InputScene.() -> Unit) = run({
        val state = rememberSwipeRowsState()
        Column(Modifier.fillMaxWidth()) {
            for (name in listOf("甲", "乙")) SwipeRow(
                listOf(SwipeAction("删除$name", Icons.Default.Delete, danger = true) { done += "删$name" }, SwipeAction("推迟$name", Icons.Default.Schedule) { done += "推$name" }),
                state,
            ) { Box(Modifier.fillMaxWidth().height(80.dp)) { Text(name) } }
        }
    }, test)

    @Test fun shortSwipeShowsButtonsAndOnlyOneRowStaysOpen() = swipe {
        drag(Offset(300f, 40f), Offset(170f, 40f))
        assertNotNull(find("推迟甲"))
        assertEquals(emptyList(), done)
        drag(Offset(300f, 120f), Offset(170f, 120f))
        assertNull(find("推迟甲"))
        val at = assertNotNull(find("推迟乙"))
        touchDown(at); touchUp(at); advance(600)
        assertEquals(listOf("推乙"), done)
        assertNull(find("推迟乙"))
    }

    @Test fun fullSwipeRunsTheFirstAction() = swipe {
        drag(Offset(390f, 40f), Offset(20f, 40f))
        assertEquals(listOf("删甲"), done)
    }

    @Test fun rightSwipeIsLeftAlone() = swipe {
        drag(Offset(60f, 40f), Offset(300f, 40f))
        assertNull(find("推迟甲"))
        assertEquals(emptyList(), done)
    }

    private fun refresh(test: InputScene.() -> Unit) {
        var busy by mutableStateOf(false)
        run({
            DropRefresh(busy, { done += "刷"; busy = true }) { LazyColumn(Modifier.fillMaxSize()) { items(30) { Text("行 $it", Modifier.fillMaxWidth().height(60.dp)) } } }
        }) {
            test()
            busy = false
            advance(1500)
            assertEquals(30f, assertNotNull(find("行 0")).y, 1f)
        }
    }

    @Test fun pullFarEnoughRefreshesOnRelease() = refresh {
        touchDown(Offset(200f, 100f))
        for (i in 1..30) touchMove(Offset(200f, 100f + 10f * i))
        assertEquals(emptyList(), done)
        touchUp(Offset(200f, 400f)); advance(500)
        assertEquals(listOf("刷"), done)
    }

    @Test fun pushingBackCancelsTheRefresh() = refresh {
        touchDown(Offset(200f, 100f))
        for (i in 1..30) touchMove(Offset(200f, 100f + 10f * i))
        for (i in 1..27) touchMove(Offset(200f, 400f - 10f * i))
        touchUp(Offset(200f, 130f)); advance(800)
        assertEquals(emptyList(), done)
    }

    @Test fun chartReadsUnderTheFingerAndLetsGo() = run({
        TouchChart("标题", "概要", List(5) { ChartPoint("点$it", it + 1f) }, { it.toInt().toString() }, Modifier.fillMaxWidth())
    }) {
        val y = 110f
        touchDown(Offset(200f, y))
        advance(500)
        assertNotNull(find("点2"))
        for (i in 1..10) touchMove(Offset(200f + 8f * i, y))
        advance(500)
        assertNotNull(find("点3"))
        touchUp(Offset(280f, y)); advance(600)
        assertNotNull(find("标题"))
        assertNull(find("点3"))
    }

    @Test fun lettersSkipEmptyOnes() {
        val has = setOf("B", "L", "Z")
        assertEquals("B", LetterKeys[letterAt(0f, LetterKeys, has)])
        assertEquals("L", LetterKeys[letterAt(0.45f, LetterKeys, has)])
        assertEquals("Z", LetterKeys[letterAt(1f, LetterKeys, has)])
        assertEquals(-1, letterAt(0.5f, LetterKeys, emptySet()))
        val rows = letterRows(27, 11)
        assertTrue(rows.size <= 11 && rows.first() == 0 && rows.last() == 26 && rows.any { it == null })
        assertEquals(27, letterRows(27, 40).size)
    }

    @Test fun undoBarWaitsWhileHeldAndFlicksAway() {
        val state = BannerState()
        run({ BannerHost(state) }) {
            state.undoable("已删除") { done += "撤" }
            advance(700)
            val at = assertNotNull(find("已删除"))
            touchDown(at); advance(6000)
            assertNotNull(find("已删除"))
            for (i in 1..5) touchMove(at + Offset(0f, 12f * i))
            touchUp(at + Offset(0f, 60f)); advance(800)
            assertNull(find("已删除"))
            assertEquals(emptyList(), done)
        }
    }

    /** 连着删几条并成一条，撤销按倒着的顺序全部恢复，且只恢复一次；已经收走的不会再被带回来。 */
    @Test fun undoBarRestoresEverythingItCovers() {
        val state = BannerState()
        run({ BannerHost(state) }) {
            state.undoable("已删除") { done += "过期" }
            advance(6500)
            assertNull(find("已删除"))
            for (name in listOf("一", "二")) { state.undoable("已删除") { done += name }; advance(500) }
            val undo = assertNotNull(find("撤销"))
            repeat(2) { touchDown(undo); touchUp(undo) }
            advance(800)
            assertEquals(listOf("二", "一"), done)
        }
    }

    /** 按住滑到另一个再松手选的是后一个，滑出去松手不选，正在做和不能用的点不动。 */
    @Test fun toolsPickWhereTheFingerLifts() = run({
        FloatingTools(
            listOf(
                FloatingTool(Icons.Default.Check, "一") { done += "一" },
                FloatingTool(Icons.Default.Check, "二") { done += "二" },
                FloatingTool(Icons.Default.Check, "三", enabled = false) { done += "三" },
            ),
        )
    }) {
        advance(400)
        val first = Offset(24f, 22f)
        val second = Offset(64f, 22f)
        touchDown(first); touchUp(first); advance(200)
        drag(first, second)
        drag(first, Offset(24f, 300f))
        val third = Offset(104f, 22f)
        touchDown(third); touchUp(third); advance(200)
        assertEquals(listOf("一", "二"), done)
    }
}
