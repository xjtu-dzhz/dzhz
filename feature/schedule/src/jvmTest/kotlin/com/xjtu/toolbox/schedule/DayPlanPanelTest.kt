package com.xjtu.toolbox.schedule

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import com.xjtu.toolbox.agent.AgentInsightHub
import com.xjtu.toolbox.agent.AgentInsights
import com.xjtu.toolbox.agent.InsightOutcome
import com.xjtu.toolbox.agent.InsightSpec
import com.xjtu.toolbox.schedule.l10n.ScheduleStrings
import com.xjtu.toolbox.ui.components.PidaiPanelScope
import com.xjtu.toolbox.util.AppJson
import io.github.dzhz.ui.overlay.OverlayHost
import io.github.dzhz.ui.theme.DzhzTheme
import javax.swing.SwingUtilities
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.jsonObject

/** 每排一次都花用户的钱：只有提交和重新生成才调模型，排好的安排不因为换日期、加日程而消失。 */
@OptIn(ExperimentalComposeUiApi::class)
class DayPlanPanelTest {
    private val strings get() = ScheduleStrings.current
    private val today = LocalDate(2027, 1, 4)
    private val asked = mutableListOf<String>()
    private val added = mutableListOf<Pair<LocalDate, List<PlanItem>>>()
    private var snapshot by mutableStateOf("今天没有课")
    private var gate: CompletableDeferred<Unit>? = null

    @BeforeTest fun setUp() {
        AgentInsightHub.insights = object : AgentInsights {
            override val available = true
            override suspend fun run(spec: InsightSpec, input: String, force: Boolean, onProgress: (String) -> Unit): InsightOutcome {
                asked += input
                gate?.await()
                return InsightOutcome.Ok(AppJson.parseToJsonElement(PLAN).jsonObject, Clock.System.now().toEpochMilliseconds(), cached = false)
            }
        }
    }

    @AfterTest fun tearDown() {
        AgentInsightHub.insights = AgentInsights.None
    }

    private val owner = object : NavigationEventDispatcherOwner { override val navigationEventDispatcher = NavigationEventDispatcher() }

    private inner class Panel {
        val scene = ImageComposeScene(400, 1600, Density(1f)) {
            CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides owner) {
                DzhzTheme(dark = false) {
                    OverlayHost {
                        DayPlanPanel(
                            PidaiPanelScope(close = {}, trailing = {}), snapshot, today,
                            onAdd = { date, items ->
                                added += date to items
                                snapshot = "今天没有课\n自习"
                            },
                        )
                    }
                }
            }
        }
        private var time = 0L

        fun run() = repeat(70) { scene.render(time).close(); time += 16_000_000 }
        private fun all(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::all)
        private fun nodes() = scene.semanticsOwners.flatMap { all(it.rootSemanticsNode) }
        private fun SemanticsNode.says(text: String) =
            config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text } ||
                text in config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()

        fun shows(text: String) = nodes().any { it.says(text) }
        fun click(text: String) {
            val node = nodes().firstOrNull { it.config.getOrNull(SemanticsActions.OnClick) != null && it.says(text) }
            assertNotNull(assertNotNull(node, "没有可点的「$text」").config[SemanticsActions.OnClick].action).invoke()
            run()
        }
    }

    private fun panel(check: Panel.() -> Unit) = SwingUtilities.invokeAndWait {
        val panel = Panel()
        try {
            panel.run()
            panel.check()
        } finally {
            panel.scene.close()
        }
    }

    @Test fun addingToScheduleKeepsThePlan() = panel {
        assertEquals(0, asked.size, "没提交之前不调模型")
        click(strings.dayPlanSubmit)
        assertEquals(1, asked.size)

        click(strings.dayPlanAddEvent)
        assertEquals(listOf("自习"), added.single().second.map { it.title })
        assertEquals(1, asked.size, "加进日程改了快照，不能因此重排")
        assertTrue(shows(SUMMARY), "排好的还在")

        click("重新生成")
        assertEquals(2, asked.size)
        assertTrue("自习" in asked.last(), "重新生成带上最新的日程")
    }

    @Test fun switchingDateWaitsForSubmit() = panel {
        click(strings.dayPlanSubmit)
        click(strings.dayToday)
        click(strings.dayTomorrow)
        assertEquals(1, asked.size, "换日期不能重排")
        assertTrue(shows(strings.dayPlanTitle(strings.dayToday)), "下面排的还是今天")

        click(strings.dayPlanAddEvent)
        assertEquals(today, added.single().first, "加进排好的那天，不是刚选的那天")

        click(strings.dayPlanSubmit)
        assertEquals(2, asked.size)
        assertTrue("2027-01-05" in asked.last())
        assertTrue(shows(strings.dayPlanTitle(strings.dayTomorrow)))
    }

    @Test fun oldPlanKeepsItsDateUntilTheNewOneArrives() = panel {
        click(strings.dayPlanSubmit)
        click(strings.dayToday)
        click(strings.dayTomorrow)
        val waiting = CompletableDeferred<Unit>()
        gate = waiting
        click(strings.dayPlanSubmit)
        assertEquals(2, asked.size)
        assertTrue(shows(strings.dayPlanTitle(strings.dayToday)), "明天的还没排出来，屏上仍是今天的")
        click(strings.dayPlanAddEvent)
        assertEquals(today, added.single().first)

        waiting.complete(Unit)
        run()
        assertTrue(shows(strings.dayPlanTitle(strings.dayTomorrow)))
    }

    private companion object {
        const val SUMMARY = "下午自习"
        const val PLAN = """{"summary":"下午自习","blocks":[{"start":"14:00","end":"15:50","title":"自习","place":"","kind":"study","type":"event","note":""}],"tips":[]}"""
    }
}
