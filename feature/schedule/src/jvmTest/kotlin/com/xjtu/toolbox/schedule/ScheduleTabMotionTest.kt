package com.xjtu.toolbox.schedule

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Density
import com.xjtu.toolbox.ui.components.AppSegmentedTabs
import com.xjtu.toolbox.ui.theme.XJTUToolBoxTheme
import java.io.File
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import top.yukonga.miuix.kmp.theme.MiuixTheme

@OptIn(ExperimentalComposeUiApi::class)
class ScheduleTabMotionTest {
    @Test
    fun weekArrowSlotsResizeTheTabsGraduallyInBothDirections() {
        SwingUtilities.invokeAndWait {
            val selected = mutableStateOf(0)
            var tabsWidth = 0
            val scene = ImageComposeScene(390, 90, Density(1f)) {
                XJTUToolBoxTheme(darkModeOverride = "light") {
                    val weekSelected = selected.value == 1
                    Row(
                        Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ScheduleWeekArrow(weekSelected, Icons.Default.ChevronLeft, "上一周", true) {}
                        Box(Modifier.weight(1f).onSizeChanged { tabsWidth = it.width }) {
                            AppSegmentedTabs(
                                tabs = listOf("今日", if (weekSelected) "第3周 ▾" else "第3周", "学期"),
                                selectedTabIndex = selected.value,
                                onTabSelected = { selected.value = it },
                            )
                        }
                        ScheduleWeekArrow(weekSelected, Icons.Default.ChevronRight, "下一周", true) {}
                    }
                }
            }
            try {
                var time = 0L
                fun frames(count: Int) {
                    repeat(count) {
                        scene.render(time)
                        time += 16_000_000L
                    }
                }
                fun saveFrame(name: String) {
                    val file = File("build/reports/layout/schedule-tabs-$name.png")
                    file.parentFile.mkdirs()
                    file.writeBytes(assertNotNull(scene.render(time).encodeToData()).bytes)
                }

                frames(3)
                assertEquals(390, tabsWidth)
                saveFrame("today")

                selected.value = 1
                frames(7)
                assertTrue(tabsWidth in 303..389, "进入周视图时标签栏应逐步变窄，宽度为 $tabsWidth")
                saveFrame("transition")
                frames(17)
                assertEquals(302, tabsWidth)
                saveFrame("week")

                selected.value = 2
                frames(7)
                assertTrue(tabsWidth in 303..389, "离开周视图时标签栏应逐步变宽，宽度为 $tabsWidth")
                frames(17)
                assertEquals(390, tabsWidth)
            } finally {
                scene.close()
            }
        }
    }
}
