package com.xjtu.toolbox.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import com.xjtu.toolbox.ui.glass.coui.DesktopGraphics
import com.xjtu.toolbox.ui.input.InputProfile
import com.xjtu.toolbox.ui.input.InputScene
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/** 按住选中的那块拖：手指还没抬，经过哪格就到哪格；抬手停在最近一格。 */
class SegmentedTabsDragTest {
    private var selected by mutableIntStateOf(0)
    private val picked = mutableListOf<Int>()

    @AfterTest fun off() { DesktopGraphics.accelerated = false }

    @Test fun draggingTheBlockSelectsOnTheWay() = scene {
        val from = assertNotNull(find("上午"))
        val to = assertNotNull(find("晚上"))
        touchDown(from)
        for (i in 1..20) touchMove(from + (to - from) * (i / 20f))
        repeat(20) { touchMove(to) }
        assertEquals(listOf(1, 2), picked)
        touchUp(to)
        advance(800)
        assertEquals(2, selected)
        assertEquals(listOf(1, 2), picked)
    }

    @Test fun lettingGoHalfwayStopsAtTheNearest() = scene {
        val from = assertNotNull(find("上午"))
        val step = assertNotNull(find("下午")).x - from.x
        touchDown(from)
        for (i in 1..20) touchMove(from + Offset(step * 0.3f * i / 20f, 0f))
        touchUp(from + Offset(step * 0.3f, 0f))
        advance(800)
        assertEquals(emptyList(), picked)
    }

    @Test fun tapStillWorks() = scene {
        val at = assertNotNull(find("全天"))
        touchDown(at); touchUp(at); advance(800)
        assertEquals(listOf(3), picked)
    }

    /** 安卓 14 及以下、没有显卡加速时的简化画法也能拖、能点。 */
    @Test fun plainVersionDragsToo() = scene(accelerated = false) {
        val from = assertNotNull(find("上午"))
        val to = assertNotNull(find("晚上"))
        touchDown(from)
        for (i in 1..20) touchMove(from + (to - from) * (i / 20f))
        touchUp(to)
        advance(600)
        assertEquals(listOf(1, 2), picked)
        val last = assertNotNull(find("全天"))
        touchDown(last); touchUp(last); advance(600)
        assertEquals(listOf(1, 2, 3), picked)
    }

    private fun scene(accelerated: Boolean = true, test: InputScene.() -> Unit) {
        DesktopGraphics.accelerated = accelerated
        InputScene.run(InputProfile.Touch, {
            Box(Modifier.fillMaxSize()) {
                AppSegmentedTabs(listOf("上午", "下午", "晚上", "全天"), selected, { selected = it; picked += it }, embedded = true)
            }
        }, test)
    }
}
