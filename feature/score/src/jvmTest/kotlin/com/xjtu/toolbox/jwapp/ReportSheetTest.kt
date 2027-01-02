@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.xjtu.toolbox.jwapp

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import com.xjtu.toolbox.score.ReportedGrade
import io.github.dzhz.ui.overlay.OverlayHost
import io.github.dzhz.ui.theme.DzhzTheme
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** 成绩报表的课比一屏多时，滚到底要能看到最后一门。 */
class ReportSheetTest {
    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun lastCourseIsReachableWhenTheTermHasManyCourses() = SwingUtilities.invokeAndWait {
        val clock = StandardTestDispatcher()
        val grades = (1..24).map { ReportedGrade(courseName = "课程$it", coursePoint = 2.0, score = "90", term = "2026-2027-1") }
        val scene = ImageComposeScene(360, 740, Density(1f), coroutineContext = clock) {
            DzhzTheme(dark = false, applySystemBars = false) {
                OverlayHost {
                    Box(Modifier.fillMaxSize())
                    ReportSheet(
                        show = true, termName = "第一学期", grades = grades, filled = emptySet(),
                        loading = false, error = null, onRetry = {}, onDismiss = {},
                    )
                }
            }
        }
        fun frames(count: Int) = repeat(count) {
            clock.scheduler.advanceTimeBy(16)
            scene.render(clock.scheduler.currentTime * 1_000_000).close()
            clock.scheduler.runCurrent()
        }
        fun SemanticsNode.all(): List<SemanticsNode> = listOf(this) + children.flatMap { it.all() }
        fun nodes() = scene.semanticsOwners.flatMap { it.unmergedRootSemanticsNode.all() }
        try {
            frames(60)
            val list = assertNotNull(
                nodes().firstOrNull { (it.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)?.maxValue?.invoke() ?: 0f) > 0f },
                "课多时报表要能滚动",
            )
            assertTrue(assertNotNull(list.config[SemanticsActions.ScrollBy].action)(0f, 10_000f))
            frames(90)
            val last = nodes().first { node -> node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == "课程24" } }
            assertTrue(last.boundsInRoot.height > 0f && last.boundsInRoot.bottom <= 740f, "最后一门在 ${last.boundsInRoot}")
        } finally {
            scene.close()
        }
    }
}
