package com.xjtu.toolbox.ui.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.ui.input.InputProfile
import com.xjtu.toolbox.ui.input.InputScene
import kotlin.test.Test
import kotlin.test.assertEquals

/** 能滚的页面里放一条选节次的滑杆（宽 400、在 300 处、高 33）。 */
class AppSliderTest {
    private var range by mutableStateOf(3f..6f)
    private var finished = 0
    private val scroll = ScrollState(100)

    /** 滑块中心：两边各让 16.5，中间 367 分成 10 段。 */
    private fun x(period: Float) = 16.5f + 36.7f * (period - 1f)
    private val y = 216f

    @Test
    fun fingerCanWanderAwayWithoutScrollingThePage() = scene {
        touchDown(Offset(x(6f), y))
        for (i in 1..10) touchMove(Offset(x(6f + i * 0.2f), y))
        // 手指往下挪开，再接着左右滑
        for (i in 1..15) touchMove(Offset(x(8f), y + 20f * i))
        for (i in 1..10) touchMove(Offset(x(8f + i * 0.1f), y + 300f))
        assertEquals(3f..9f, range)
        touchUp(Offset(x(9f), y + 300f))
        advance(800)
        assertEquals(3f..9f, range)
        assertEquals(100, scroll.value)
        assertEquals(1, finished)
    }

    @Test
    fun verticalSwipeStillScrollsThePage() = scene {
        touchDown(Offset(x(4f), y))
        for (i in 1..10) touchMove(Offset(x(4f), y - 10f * i))
        touchUp(Offset(x(4f), y - 100f))
        advance(800)
        assertEquals(3f..6f, range)
        assert(scroll.value > 100)
    }

    /** 点一下，滑块是滑过去的：中途在半路，过一会儿才到。 */
    @Test
    fun tappingGlidesToThePlace() = scene {
        fun knobAt(period: Float) = luminance(x(period).toInt(), y.toInt()) > 0.9f
        assertEquals(true, knobAt(6f))
        touchDown(Offset(x(10f), y)); touchUp(Offset(x(10f), y))
        assertEquals(3f..10f, range)
        assertEquals(false, knobAt(10f), "一下子跳过去了")
        advance(800)
        assertEquals(true, knobAt(10f))
    }

    @Test
    fun handlesDoNotCross() = scene {
        touchDown(Offset(x(3f), y))
        for (i in 1..20) touchMove(Offset(x(3f + i * 0.4f), y))
        touchUp(Offset(x(11f), y))
        assertEquals(6f..6f, range)
    }

    private fun scene(test: InputScene.() -> Unit) = InputScene.run(InputProfile.Touch, {
        Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
            Spacer(Modifier.height(300.dp))
            AppRangeSlider(range, { range = it }, valueRange = 1f..11f, steps = 9, onValueChangeFinished = { finished++ })
            Spacer(Modifier.height(1500.dp))
        }
    }, test)
}
