package com.xjtu.toolbox.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.ui.input.InputProfile
import com.xjtu.toolbox.ui.input.InputScene
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FourthBatchTest {
    @Test fun digitsAndWordsAreSplit() {
        assertEquals(listOf("2023", "年", "10", "月"), rollParts("2023年10月"))
        assertEquals(listOf("还有 ", "3", " 天"), rollParts("还有 3 天"))
        // 跨年时月份变小了，仍是往前走
        assertEquals(1, rollWay(rollParts("2023年12月"), rollParts("2024年1月")))
        assertEquals(1, rollWay(rollParts("9 项"), rollParts("10 项")))
        assertEquals(-1, rollWay(rollParts("128.50"), rollParts("96.90")))
    }

    /** 连着快点、位数增减、换成另一句话，最后都停在最新的那句。 */
    @Test fun rollTextSettlesOnTheLatest() {
        var text by mutableStateOf("2023年9月")
        InputScene.run(InputProfile.Touch, { RollText(text) }) {
            for (next in listOf("2023年10月", "2023年11月", "2024年1月", "2023年12月")) { text = next; advance(60) }
            advance(1500)
            assertNotNull(find("2023年12月"))
            text = "已完成"; advance(1200)
            assertNotNull(find("已完成"))
            assertNull(find("2023年12月"))
            text = "2023年8月"; advance(1200)
            assertNotNull(find("2023年8月"))
        }
    }

    /** 右滑够了退回上一步，不够就留在原地；退完只剩一层。 */
    @Test fun swipeGoesBackOneStep() {
        var step by mutableIntStateOf(1)
        var forward by mutableStateOf(true)
        InputScene.run(InputProfile.Touch, {
            StepSwap(step, Modifier.fillMaxWidth(), forward, (step - 1).takeIf { it >= 0 }, { forward = false; step-- }) { Box(Modifier.fillMaxWidth().height(200.dp)) { androidx.compose.foundation.text.BasicText("第 $it 步") } }
        }) {
            touchDown(Offset(100f, 100f))
            for (x in 110..170 step 20) touchMove(Offset(x.toFloat(), 100f))
            advance(200)
            touchUp(Offset(170f, 100f)); advance(900)
            assertEquals(1, step)
            drag(Offset(60f, 100f), Offset(360f, 100f), PointerType.Touch)
            advance(900)
            assertEquals(0, step)
            assertNotNull(find("第 0 步"))
            assertNull(find("第 1 步"))
        }
    }

    /** 右滑一点又滑回原处松手，马上再碰一下：退完的那层已经划掉、界面还没重新组合，不能崩（真机闪退过）。 */
    @Test fun touchRightAfterAStepIsDropped() {
        InputScene.run(InputProfile.Touch, {
            StepSwap(1, Modifier.fillMaxWidth(), previous = 0) { Box(Modifier.fillMaxWidth().height(200.dp + 40.dp * it)) { androidx.compose.foundation.text.BasicText("第 $it 步") } }
        }) {
            touchDown(Offset(60f, 100f))
            touchMove(Offset(120f, 100f)); touchMove(Offset(160f, 100f))
            touchMove(Offset(60f, 100f)); touchMove(Offset(40f, 100f)); advance(200)
            touchBurst(listOf(Offset(40f, 100f), Offset(39f, 100f)), lift = true)
            advance(600)
            assertNotNull(find("第 1 步"))
            assertNull(find("第 0 步"))
        }
    }

    /** 按住才出放大镜，拖着一直报手指指着哪，松手算选中；轻点不算。 */
    @Test fun lensPicksWhatTheFingerIsOn() {
        val seen = mutableListOf<Offset>()
        var picked = 0
        InputScene.run(InputProfile.Touch, {
            HoldLens({ seen += it }, { picked++ }, Modifier.fillMaxWidth().height(500.dp)) { Box(Modifier.fillMaxSize()) }
        }) {
            touchDown(Offset(200f, 300f)); advance(100); touchUp(Offset(200f, 300f)); advance(300)
            assertEquals(0, picked)
            assertTrue(seen.isEmpty())
            touchDown(Offset(200f, 300f)); advance(700)
            touchMove(Offset(230f, 260f)); advance(100)
            touchUp(Offset(230f, 260f)); advance(600)
            assertEquals(1, picked)
            assertEquals(Offset(230f, 260f), seen.last())
        }
    }

    /** 没另外给大小时，和里面的内容一样大（地图曾经整个不见）；镜冒出来也不撑大它。 */
    @Test fun lensIsAsBigAsItsContent() {
        var size = IntSize.Zero
        InputScene.run(InputProfile.Touch, {
            Column { HoldLens({}, {}, Modifier.onSizeChanged { size = it }) { Box(Modifier.fillMaxWidth().height(90.dp)) } }
        }) {
            assertEquals(IntSize(400, 90), size)
            touchDown(Offset(200f, 60f)); advance(800)
            assertEquals(IntSize(400, 90), size)
        }
    }

    /** 上面放不下时挪到旁边，不压在手指上，也不出界。 */
    @Test fun lensStaysClearOfTheFinger() {
        val area = IntSize(400, 500)
        for (finger in listOf(Offset(200f, 400f), Offset(10f, 20f), Offset(390f, 60f), Offset(200f, 90f))) {
            val at = lensPlace(finger, area, 132f, 28f)
            assertTrue((at - finger).getDistance() >= 66f, "$finger")
            assertTrue(at.x in 66f..334f && at.y in 66f..434f, "$finger")
        }
    }

    /** 甩起来、停下、反着甩，列表照常滚，画面不出错。 */
    @Test fun speedBlurDoesNotGetInTheWay() {
        val list = LazyListState()
        InputScene.run(InputProfile.Touch, {
            LazyColumn(Modifier.fillMaxSize().speedBlur(list), list) {
                rowGroup("今天", List(200) { it }, { it }) { i, _ -> Column { NewsRow("第 $i 条", "教务处", {}, unread = i % 2 == 0) } }
            }
        }) {
            drag(Offset(200f, 700f), Offset(200f, 100f), PointerType.Touch)
            val there = list.firstVisibleItemIndex
            assertTrue(there > 5)
            drag(Offset(200f, 100f), Offset(200f, 700f), PointerType.Touch)
            assertTrue(list.firstVisibleItemIndex < there)
        }
    }

    /** 进页退出、返回手势拖出来一点又反悔、来回快切，最后都停在该在的地方；退走以后不留在界面里挡点击。 */
    @Test fun dockComesAndGoes() {
        var away by mutableStateOf(false)
        var peek by mutableStateOf(0f)
        InputScene.run(InputProfile.Touch, {
            Box(Modifier.fillMaxSize()) {
                SinkingDock(away, Modifier.align(androidx.compose.ui.Alignment.BottomCenter), { peek }) {
                    Box(Modifier.fillMaxWidth().height(80.dp)) { androidx.compose.foundation.text.BasicText("主页", Modifier.dockItem(0, 4)) }
                }
            }
        }) {
            val home = assertNotNull(find("主页"))
            away = true; advance(1500)
            assertNull(find("主页"))
            for (p in 1..5) { peek = p / 10f; advance(32) }
            advance(300)
            assertNotNull(find("主页"))
            peek = 0f; advance(1500)
            assertNull(find("主页"))
            repeat(3) { away = false; advance(90); away = true; advance(60) }
            away = false; advance(2500)
            val back = assertNotNull(find("主页"))
            assertEquals(home.x, back.x, 1f)
            assertEquals(home.y, back.y, 1f)
        }
    }

    /** 一开始就藏着的底栏，头一次出来时里面的图标也要出来。 */
    @Test fun dockItemsShowTheFirstTime() {
        var away by mutableStateOf(true)
        InputScene.run(InputProfile.Touch, {
            Box(Modifier.fillMaxSize().background(Color.White)) {
                SinkingDock(away, Modifier.align(androidx.compose.ui.Alignment.BottomCenter)) {
                    Box(Modifier.fillMaxWidth().height(80.dp).dockItem(0, 1).background(Color.Black))
                }
            }
        }) {
            assertTrue(luminance(200, 760) > 0.9f)
            away = false; advance(2500)
            assertTrue(luminance(200, 760) < 0.1f)
        }
    }
}
