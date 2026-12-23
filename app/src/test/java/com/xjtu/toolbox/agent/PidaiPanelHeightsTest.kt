package com.xjtu.toolbox.agent

import org.junit.Assert.assertEquals
import org.junit.Test

class PidaiPanelHeightsTest {
    private val heights = PidaiPanelHeights(composer = 150f, window = 2400f, room = 2200f)

    @Test
    fun `高度和档位互相换得回来`() {
        for (level in listOf(0f, 0.4f, 1f, 1.7f, 2.5f, 3f)) {
            assertEquals(level, heights.levelAt(heights.at(level)), 1e-3f)
        }
    }

    @Test
    fun `键盘弹出后放不下的几档并到一起`() {
        val low = PidaiPanelHeights(composer = 150f, window = 2400f, room = 900f)
        assertEquals(900f, low.at(1f), 0f)
        assertEquals(900f, low.at(3f), 0f)
        assertEquals(150f, low.at(0f), 0f)
    }

    @Test
    fun `连输入栏都放不下时也不超出可用高度`() {
        val tiny = PidaiPanelHeights(composer = 400f, window = 1000f, room = 300f)
        for (level in 0..3) assertEquals(300f, tiny.at(level.toFloat()), 0f)
    }

    @Test
    fun `松手停在最近一档，快划多走一档，不低于下限`() {
        assertEquals(PidaiDetent.PEEK, heights.settle(1.2f, 0f, PidaiDetent.BAR))
        assertEquals(PidaiDetent.HALF, heights.settle(1.2f, -3_500f, PidaiDetent.BAR))
        assertEquals(PidaiDetent.BAR, heights.settle(0.6f, 4_000f, PidaiDetent.BAR))
        assertEquals(PidaiDetent.PEEK, heights.settle(0.6f, 4_000f, PidaiDetent.PEEK))
    }
}
