package com.xjtu.toolbox.iclassface

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import com.xjtu.toolbox.ui.theme.XJTUToolBoxTheme
import com.xjtu.toolbox.util.todayOnCampus
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalComposeUiApi::class)
class IclassfaceScreenTest {
    @Test
    fun datePickerButtonDoesNotOverlapDayStripAndRecordsRenderTimeline() = SwingUtilities.invokeAndWait {
        val fetchedDates = mutableListOf<LocalDate>()
        val source = object : IclassfaceSource {
            override suspend fun fetchRecords(date: LocalDate): List<CheckinRecord> {
                fetchedDates += date
                return listOf(
                    CheckinRecord("测试同学", "0000000000", "$date 14:14:37", "中3-2306", "电子班牌刷卡"),
                    CheckinRecord("测试同学", "0000000000", "$date 08:05:11", "主B-102", "电子班牌人脸识别"),
                )
            }
        }
        val owner = object : LifecycleOwner, ViewModelStoreOwner, NavigationEventDispatcherOwner {
            override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
            override val viewModelStore = ViewModelStore()
            override val navigationEventDispatcher = NavigationEventDispatcher()
        }
        val scene = ImageComposeScene(360, 740, Density(1f)) {
            CompositionLocalProvider(
                LocalLifecycleOwner provides owner,
                LocalViewModelStoreOwner provides owner,
                LocalNavigationEventDispatcherOwner provides owner,
            ) {
                XJTUToolBoxTheme(darkModeOverride = "light") {
                    IclassfaceScreen(source = source, onBack = {})
                }
            }
        }
        var time = 0L
        fun settle() = repeat(90) { time += 16_000_000L; scene.render(time) }
        fun tree(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::tree)
        fun nodes() = scene.semanticsOwners.flatMap { tree(it.rootSemanticsNode) }.filter { it.boundsInRoot.height > 0f }
        fun SemanticsNode.texts() = config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
        fun SemanticsNode.descs() = config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
        try {
            settle()
            val all = nodes()
            val calendarBtn = assertNotNull(
                all.firstOrNull { it.descs().any { d -> "选择更早的日期" in d } },
                "Calendar picker button must be present",
            )
            val dayCells = all.filter { it.config.getOrNull(SemanticsProperties.Role) == Role.RadioButton }
            assertTrue(dayCells.isNotEmpty(), "DayStrip radio cells must be present")
            val btnRect = calendarBtn.boundsInRoot
            assertTrue(
                dayCells.none { cell ->
                    val r = cell.boundsInRoot
                    btnRect.left < r.right && btnRect.right > r.left && btnRect.top < r.bottom && btnRect.bottom > r.top
                },
                "Calendar button $btnRect must not overlap any DayStrip cell",
            )
            val labels = all.flatMap { it.texts() }
            assertTrue("2 次" in labels, "StatusHero count tag missing in $labels")
            assertTrue("中3-2306" in labels && "主B-102" in labels, "StationLine locations missing in $labels")
            assertTrue(assertNotNull(calendarBtn.config.getOrNull(SemanticsActions.OnClick)?.action).invoke())
            settle()
            val dialogLabels = nodes().flatMap { it.texts() }
            assertTrue("选择日期" in dialogLabels && "确定" in dialogLabels, "Date picker dialog did not open: $dialogLabels")
            val yesterday = todayOnCampus().minus(1, DateTimeUnit.DAY)
            val targetBtn = assertNotNull(
                nodes().firstOrNull { it.config.getOrNull(SemanticsProperties.Role) == Role.RadioButton && yesterday.dayOfMonth.toString() in it.texts() },
                "Yesterday cell not found in calendar dialog",
            )
            assertTrue(assertNotNull(targetBtn.config.getOrNull(SemanticsActions.OnClick)?.action).invoke())
            settle()
            val confirmAction = assertNotNull(
                nodes().filter { node -> tree(node).any { "确定" in it.texts() } }
                    .mapNotNull { it.config.getOrNull(SemanticsActions.OnClick)?.action }
                    .lastOrNull(),
                "Confirm button action missing",
            )
            assertTrue(confirmAction.invoke())
            settle()
            assertTrue(fetchedDates.size >= 2, "Expected date change to trigger fetch, got $fetchedDates")
        } finally {
            scene.close()
            owner.viewModelStore.clear()
        }
    }
}
