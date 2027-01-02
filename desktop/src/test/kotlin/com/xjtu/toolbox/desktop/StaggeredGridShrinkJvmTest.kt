package com.xjtu.toolbox.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.ui.theme.XJTUToolBoxTheme
import io.github.dzhz.ui.adaptive.AdaptiveCardGrid
import io.github.dzhz.ui.adaptive.LocalIsWideLayout
import java.net.ProxySelector
import kotlin.test.Test
import kotlin.test.assertEquals

/** 宽屏多列的卡片网格：往回滚过之后列表变短，再滚动不能崩（#1628）。 */
@OptIn(ExperimentalComposeUiApi::class)
class StaggeredGridShrinkJvmTest {
    @Test
    fun `多列网格往回滚后列表变短，继续滚动不崩`() {
        // 走桌面真实的启动入口，规避写在那里；启动时换掉的系统代理选择器用完还原
        val proxy = ProxySelector.getDefault()
        try {
            runDesktop(emptyArray()) { _, _ -> scrollAfterShrink() }
        } finally {
            ProxySelector.setDefault(proxy)
        }
    }

    private fun scrollAfterShrink() {
        val grid = LazyStaggeredGridState()
        var count by mutableIntStateOf(60)
        val scene = ImageComposeScene(width = 600, height = 700, density = Density(1f)) {
            XJTUToolBoxTheme {
                CompositionLocalProvider(LocalIsWideLayout provides true) {
                    AdaptiveCardGrid(Modifier.fillMaxSize(), state = grid) {
                        items(count) { Box(Modifier.fillMaxWidth().height(80.dp)) }
                    }
                }
            }
        }
        var time = 0L
        fun frames(n: Int) = repeat(n) {
            time += 16_000_000
            scene.render(time).close()
        }
        fun scroll(step: Float, times: Int) = repeat(times) {
            grid.dispatchRawDelta(step)
            frames(1)
        }
        try {
            frames(5)
            assertEquals(2, grid.layoutInfo.visibleItemsInfo.maxOf { it.lane } + 1, "只有多列才会触发")
            while (grid.layoutInfo.visibleItemsInfo.last().index < 30) scroll(40f, 1)
            // 往回滚时末尾各项留在缓存里，列表变短也不清
            scroll(-40f, 1)
            count = 22
            frames(5)
            assertEquals(22, grid.layoutInfo.totalItemsCount)
            scroll(-40f, 10)
            scroll(40f, 15)
            assertEquals(21, grid.layoutInfo.visibleItemsInfo.maxOf { it.index }, "应能滚到最后一项")
        } finally {
            scene.close()
        }
    }
}
