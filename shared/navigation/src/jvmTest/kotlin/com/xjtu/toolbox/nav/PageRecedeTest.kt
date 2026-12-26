package com.xjtu.toolbox.nav

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals

/** 往后退：背景铺满不动，正文和底栏绕页面中心一起缩；回来以后原样。页面 400×800。 */
@OptIn(ExperimentalComposeUiApi::class)
class PageRecedeTest {
    @Test
    fun onlyContentRecedes() {
        var depth by mutableFloatStateOf(0f)
        var card: LayoutCoordinates? = null
        val scene = ImageComposeScene(400, 800, Density(1f)) {
            RecedePage({ depth }) {
                Box(Modifier.fillMaxSize().background(Color.Red)) {
                    RecedingContent(Modifier.matchParentSize()) {
                        Box(Modifier.fillMaxSize().background(Color.Blue)) {
                            Box(Modifier.offset(100.dp, 200.dp).size(80.dp).onGloballyPositioned { card = it })
                        }
                    }
                    RecedingContent(Modifier.align(Alignment.BottomCenter)) {
                        // 里面再包一次也只退一次
                        RecedingContent { Box(Modifier.fillMaxWidth().height(56.dp).background(Color.Green)) }
                    }
                }
            }
        }
        var now = 0L
        fun pixels(): (Int, Int) -> Color {
            var image = scene.render(now)
            repeat(3) { now += 16_000_000; image = scene.render(now) }
            val map = org.jetbrains.skia.Bitmap.makeFromImage(image).asComposeImageBitmap().toPixelMap()
            return { x, y -> map[x, y] }
        }
        fun rest(at: (Int, Int) -> Color) {
            assertEquals(Color.Blue, at(1, 1))
            assertEquals(Color.Green, at(1, 798))
            assertEquals(Offset(100f, 200f), card!!.localToRoot(Offset.Zero))
        }
        try {
            rest(pixels())

            depth = 1f
            val at = pixels()
            // 绕页面中心缩：原来在 (x, y) 的点现在画在哪
            fun x(v: Int) = (200 + (v - 200) * Recede.SCALE).toInt()
            fun y(v: Int) = (400 + (v - 400) * Recede.SCALE).toInt()
            for ((px, py) in listOf(1 to 1, 398 to 798, x(0) - 3 to 400, 200 to y(0) - 3, 200 to y(800) + 3)) {
                assertEquals(Color.Red, at(px, py), "背景应铺满：$px,$py")
            }
            assertEquals(Color.Blue, at(x(0) + 3, y(0) + 3))
            assertEquals(Color.Blue, at(200, y(744) - 3), "底栏上沿和正文一起往中间收")
            assertEquals(Color.Green, at(x(0) + 3, y(744) + 3))
            assertEquals(Color.Green, at(x(400) - 3, y(800) - 3))
            // 返回时卡片落到哪，读的就是退着的位置
            val moved = card!!.localToRoot(Offset.Zero)
            assertEquals(200 - 100 * Recede.SCALE, moved.x, 0.5f)
            assertEquals(400 - 200 * Recede.SCALE, moved.y, 0.5f)

            depth = 0f
            rest(pixels())
        } finally {
            scene.close()
        }
    }
}
