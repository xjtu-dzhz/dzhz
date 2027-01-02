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
    fun `多列网格往回滚后列表变短，继续滚动不崩`() = afterDesktopStartup {
        scrollAfterShrink(wide = true, from = 60, backBeforeShrink = true)
    }

    // ── 以下几条只用来弄清触发条件，确认后删除 ──
    @Test
    fun `探测 单列`() = afterDesktopStartup { scrollAfterShrink(wide = false, from = 60, backBeforeShrink = true) }

    @Test
    fun `探测 多列没有变短`() = afterDesktopStartup { scrollAfterShrink(wide = true, from = 22, backBeforeShrink = true) }

    @Test
    fun `探测 多列变短前只往下滚`() = afterDesktopStartup { scrollAfterShrink(wide = true, from = 60, backBeforeShrink = false) }

    @Test
    fun `探测 多列变短后最后一项在第一列`() = afterDesktopStartup { scrollAfterShrink(wide = true, from = 60, backBeforeShrink = true, to = 21) }

    /** 走一遍桌面真实的启动入口，再跑 [block]；启动时换掉的系统代理选择器用完还原。 */
    private fun afterDesktopStartup(block: () -> Unit) {
        val proxy = ProxySelector.getDefault()
        try {
            runDesktop(emptyArray()) { _, _ -> block() }
        } finally {
            ProxySelector.setDefault(proxy)
        }
    }

    private fun scrollAfterShrink(wide: Boolean, from: Int, backBeforeShrink: Boolean, to: Int = 22) {
        val grid = LazyStaggeredGridState()
        var count by mutableIntStateOf(from)
        val scene = ImageComposeScene(width = 600, height = 700, density = Density(1f)) {
            XJTUToolBoxTheme {
                CompositionLocalProvider(LocalIsWideLayout provides wide) {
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
            assertEquals(if (wide) 2 else 1, grid.layoutInfo.visibleItemsInfo.maxOf { it.lane } + 1)
            while (grid.layoutInfo.visibleItemsInfo.last().index < minOf(from - 1, 30)) scroll(40f, 1)
            if (backBeforeShrink) scroll(-40f, 1)
            count = to
            frames(5)
            assertEquals(to, grid.layoutInfo.totalItemsCount)
            scroll(-40f, 10)
            scroll(40f, 15)
            assertEquals(to - 1, grid.layoutInfo.visibleItemsInfo.maxOf { it.index })
        } finally {
            scene.close()
        }
    }
}
