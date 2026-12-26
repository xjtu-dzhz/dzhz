package com.xjtu.toolbox.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.ui.input.InputProfile
import com.xjtu.toolbox.ui.input.InputScene
import kotlin.test.Test
import kotlin.test.assertEquals

/** 场景宽 400、密度 1：卡片铺满宽度，圆点在内容区（高 200）下面 44 高的一条里居中。 */
class CardPagerTest {
    private lateinit var state: PagerState

    @Test
    fun swipingTheCardTurnsOnePage() = scene {
        drag(Offset(300f, 100f), Offset(80f, 100f), PointerType.Touch)
        assertEquals(1, state.currentPage)
    }

    @Test
    fun tappingBesideTheDotTurnsTowardsIt() = scene {
        tap(Offset(230f, 222f))
        assertEquals(1, state.currentPage)
        tap(Offset(170f, 222f))
        assertEquals(0, state.currentPage)
        // 已经在第一页，再往左点不动
        tap(Offset(165f, 222f))
        assertEquals(0, state.currentPage)
    }

    @Test
    fun draggingTheDotsScrubs() = scene {
        drag(Offset(175f, 222f), Offset(175f + 17f * 3, 222f), PointerType.Touch)
        assertEquals(3, state.currentPage)
    }

    private fun InputScene.tap(at: Offset) {
        touchDown(at); touchUp(at); advance(800)
    }

    private fun scene(test: InputScene.() -> Unit) = InputScene.run(InputProfile.Touch, {
        state = rememberPagerState { 4 }
        Box(Modifier.fillMaxSize()) { CardPager(4, 200.dp, state = state) {} }
    }, test)
}
