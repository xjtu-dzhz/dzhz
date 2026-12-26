package com.xjtu.toolbox.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.ui.input.InputProfile
import com.xjtu.toolbox.ui.input.InputScene
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ThirdBatchTest {
    /** 纯黑没有色相。拖到最底下再拖回来，得还是原来那种颜色；外面把颜色原样传回来也不能冲掉。 */
    @Test fun hueSurvivesDraggingThroughBlack() {
        var color by mutableStateOf(Color(0xFF3482FF))
        val hue = color.hsvComponents().first
        InputScene.run(InputProfile.Touch, { ColorField(color, { color = it }, Modifier.fillMaxWidth(), swatches = emptyList()) }) {
            advance(100)
            // 圆点 26 + 间隔 16 = 42 起是方块，高 176
            touchDown(Offset(390f, 60f))
            touchMove(Offset(390f, 400f))
            advance(50)
            assertEquals(0f, color.hsvComponents().third, "拖出底边就是纯黑")
            touchMove(Offset(400f, 42f))
            touchUp(Offset(400f, 42f))
            advance(100)
            val (h, s, v) = color.hsvComponents()
            assertEquals(hue, h, 1.5f)
            assertTrue(s > 0.97f && v > 0.97f)
            assertEquals(1f, color.alpha)
        }
    }

    /** 走满以后折成对勾；要收起的连高度一起收掉，又开始时再长回来。 */
    @Test fun progressFinishesAndRestarts() {
        var progress by mutableStateOf<Float?>(null)
        var paused by mutableStateOf(false)
        val tall = IntArray(2)
        InputScene.run(InputProfile.Touch, {
            Column {
                ProgressLine(progress, Modifier.onSizeChanged { tall[0] = it.height }, flowing = true, paused = paused, whenDone = LineEnd.Leave)
                ProgressLine(progress, Modifier.onSizeChanged { tall[1] = it.height }, whenDone = LineEnd.Tick)
            }
        }) {
            advance(600)
            for (step in listOf<Float?>(0.1f, 0.6f, null, 0.8f, 1f)) { progress = step; advance(500) }
            assertEquals(6, tall[0])
            advance(4000)
            assertEquals(listOf(0, 20), tall.toList())
            progress = 0.2f; paused = true; advance(1500)
            assertEquals(listOf(6, 6), tall.toList())
        }
    }

    /** 圆钮拉开成搜索框：能输入、能清空，取消后圆钮回来、还能再点开。 */
    @Test fun searchOpensTypesAndCloses() {
        var open by mutableStateOf(false)
        var text by mutableStateOf("")
        InputScene.run(InputProfile.Touch, {
            val morph = rememberSearchMorph(open)
            Box(Modifier.fillMaxWidth().height(64.dp)) {
                Box(Modifier.align(Alignment.CenterEnd).padding(end = 60.dp)) { SearchMorphButton(morph, { open = true }) }
                SearchMorphField(morph, open, text, { text = it }, { open = false })
            }
        }) {
            repeat(2) {
                val button = assertNotNull(find("搜索"))
                touchDown(button); touchUp(button); advance(1500)
                assertTrue(open)
                text = "成绩"; advance(400)
                val clear = assertNotNull(find("清空搜索"))
                touchDown(clear); touchUp(clear); advance(400)
                assertEquals("", text)
                val cancel = assertNotNull(find("取消"))
                touchDown(cancel); touchUp(cancel); advance(1500)
                assertTrue(!open)
                assertEquals(null, find("取消"))
            }
        }
    }
}
