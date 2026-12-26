package com.xjtu.toolbox.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.ui.input.InputProfile
import com.xjtu.toolbox.ui.input.InputScene
import kotlin.test.Test
import kotlin.test.assertEquals

/** 画面 400×800：第 0 页空白，第 1 页顶上是顶栏、往下是切换条和能横滑的内页，第 2 页空白。 */
class TabPageHostTest {
    private var at by mutableIntStateOf(0)
    private var inner by mutableIntStateOf(0)
    private var tapped = 0

    @Test fun blankPageSwipesEitherWay() = scene(1 to 0) {
        at = 0; advance(600)
        swipe(300f, 60f, 600f)
        assertEquals(1, at)
    }

    @Test fun shortSlowSwipeComesBack() = scene(0 to 0) {
        swipe(300f, 200f, 600f, steps = 60)
        assertEquals(0, at)
    }

    @Test fun noPageBeyondTheEnds() = scene(0 to 0) {
        swipe(100f, 380f, 600f)
        assertEquals(0, at)
    }

    @Test fun innerPagerWinsInTheMiddle() = scene(1 to 0) {
        swipe(300f, 90f, 600f)
        assertEquals(1 to 1, at to inner)
    }

    @Test fun edgeBeatsInnerPager() = scene(1 to 0) {
        swipe(380f, 100f, 600f)
        assertEquals(2 to 0, at to inner)
    }

    @Test fun topBarBeatsEverything() = scene(1 to 0) {
        swipe(250f, 30f, 25f)
        assertEquals(2 to 0, at to inner)
    }

    @Test fun ownedAreaIsNeverTaken() = scene(1 to 0) {
        swipe(380f, 100f, 75f)
        assertEquals(1, at)
    }

    /** 去过第 1 页以后回到第 0 页：它的切换条藏在下面，既不挡滑动，也不吃点击。 */
    @Test fun hiddenPageDoesNotInterfere() = scene(1 to 0) {
        at = 0; advance(600)
        touchDown(Offset(200f, 75f)); touchUp(Offset(200f, 75f)); advance(300)
        assertEquals(0, tapped)
        swipe(300f, 60f, 75f)
        assertEquals(1, at)
    }

    @Test fun verticalDragDoesNotSwitch() = scene(1 to 0) {
        touchDown(Offset(20f, 600f))
        for (i in 1..20) touchMove(Offset(20f + i * 2f, 600f - i * 15f))
        touchUp(Offset(60f, 300f)); advance(600)
        assertEquals(1, at)
    }

    /** 按住超过长按时间再拖，是拿起来排序，不换页；靠边也一样。 */
    @Test fun longPressDragIsNotASwipe() = scene(1 to 0) {
        touchDown(Offset(20f, 600f))
        repeat(50) { touchMove(Offset(20f, 600f)) }
        for (i in 1..12) touchMove(Offset(20f + i * 25f, 600f))
        touchUp(Offset(320f, 600f)); advance(800)
        assertEquals(1, at)
    }

    private fun InputScene.swipe(from: Float, to: Float, y: Float, steps: Int = 12) {
        touchDown(Offset(from, y))
        for (i in 1..steps) touchMove(Offset(from + (to - from) * i / steps, y))
        repeat(8) { touchMove(Offset(to, y)) }
        touchUp(Offset(to, y))
        advance(800)
    }

    private fun scene(start: Pair<Int, Int>, test: InputScene.() -> Unit) {
        at = start.first
        inner = start.second
        InputScene.run(InputProfile.Touch, {
            TabPageHost(3, at, { at = it }) { page ->
                if (page == 1) Column(Modifier.fillMaxSize()) {
                    Box(Modifier.tabSwipeZone().fillMaxWidth().height(50.dp))
                    Box(Modifier.ownsHorizontalDrag().fillMaxWidth().height(50.dp).clickable { tapped++ })
                    AppTabPager(3, inner, { inner = it }, Modifier.fillMaxSize()) { Box(Modifier.fillMaxSize()) }
                } else Box(Modifier.fillMaxSize())
            }
        }, test)
    }
}
