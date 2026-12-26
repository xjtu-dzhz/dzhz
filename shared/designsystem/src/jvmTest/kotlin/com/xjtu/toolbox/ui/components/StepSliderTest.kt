package com.xjtu.toolbox.ui.components

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import com.xjtu.toolbox.ui.input.InputProfile
import com.xjtu.toolbox.ui.input.InputScene
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StepSliderTest {
    /** 靠近一档时贴过去，正中间不偏，一路往前不倒退。 */
    @Test fun magnetPullsTowardTheStop() {
        assertTrue(magnet(1.15f) < 1.1f && magnet(1.15f) >= 1f)
        assertTrue(magnet(1.85f) > 1.9f)
        for (stop in 0..3) assertEquals(stop.toFloat(), magnet(stop.toFloat()))
        var last = 0f
        for (i in 0..300) { val now = magnet(i / 100f); assertTrue(now >= last - 1e-4f); last = now }
        assertTrue(abs(magnet(0.499f) - magnet(0.501f)) < 0.02f)
    }

    /** 点一档、拖到头再往外拖、拖一点又放回来；只在松手时报一次。 */
    @Test fun tapAndDragChooseAStep() {
        var at by mutableIntStateOf(0)
        val told = mutableListOf<Int>()
        InputScene.run(InputProfile.Touch, { StepSlider(listOf("低", "中", "高", "最高"), at, { at = it; told += it }, title = "强度", suffix = "思考") }) {
            advance(100)
            val y = 50f
            touchDown(Offset(140f, y)); touchUp(Offset(140f, y)); advance(600)
            assertEquals(1, at)
            touchDown(Offset(140f, y))
            for (x in 160..460 step 30) touchMove(Offset(x.toFloat(), y))
            assertEquals(listOf(1), told)
            touchUp(Offset(460f, y)); advance(600)
            assertEquals(listOf(1, 3), told)
            touchDown(Offset(380f, y)); touchBurst((1..6).map { Offset(380f - it * 8f, y) }, lift = true); advance(600)
            assertEquals(3, at)
        }
    }
}
