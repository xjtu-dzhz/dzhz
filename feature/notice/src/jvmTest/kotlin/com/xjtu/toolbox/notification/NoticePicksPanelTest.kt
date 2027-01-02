package com.xjtu.toolbox.notification

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.agent.AgentInsightHub
import com.xjtu.toolbox.agent.AgentInsights
import com.xjtu.toolbox.agent.InsightOutcome
import com.xjtu.toolbox.agent.InsightSpec
import com.xjtu.toolbox.notice.l10n.NoticeStrings
import com.xjtu.toolbox.notice.l10n.localizedName
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.ui.components.PidaiPanelScope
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
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** 每盘点一次都花用户的钱：打开时一次，之后只在点刷新时才调模型。 */
@OptIn(ExperimentalComposeUiApi::class)
class NoticePicksPanelTest {
    private val strings get() = NoticeStrings.current

    private class Model : AgentInsights {
        val asked = mutableListOf<String>()
        var gate: CompletableDeferred<Unit>? = null
        override val available = true
        override suspend fun run(spec: InsightSpec, input: String, force: Boolean, onProgress: (String) -> Unit): InsightOutcome {
            asked += input
            val turn = asked.size
            gate?.await()
            return InsightOutcome.Ok(
                buildJsonObject { put("summary", "第 $turn 次盘点") },
                at = Clock.System.now().toEpochMilliseconds(), cached = false,
            )
        }
    }

    private val model = Model()

    private fun clearPrefs() = keyValueStore("notice_picks" + AccountContext.safeSuffix()).clear()

    @BeforeTest fun setUp() {
        clearPrefs()
        AgentInsightHub.insights = model
    }

    @AfterTest fun tearDown() {
        AgentInsightHub.insights = AgentInsights.None
        clearPrefs()
    }

    private class Panel {
        val scene = ImageComposeScene(400, 2400, Density(1f)) {
            DzhzTheme(dark = false) { NoticePicksPanel(PidaiPanelScope(close = {}, trailing = {}), onOpen = {}) }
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

    @Test fun changingFiltersWaitsForRefresh() = panel {
        assertEquals(1, model.asked.size, "打开时盘点一次")
        click("调整")
        click("竞赛")
        click("讲座")
        click(NotificationSource.JWC.localizedName(strings))
        assertEquals(1, model.asked.size, "改条件不能调模型")
        assertTrue(shows("第 1 次盘点"), "原来的结果留着")
        assertTrue(shows(strings.picksChangedHint))

        click("重新生成")
        assertEquals(2, model.asked.size)
        assertTrue("竞赛、讲座" in model.asked.last() && NotificationSource.JWC.displayName in model.asked.last(), model.asked.last())
        assertTrue(shows("第 2 次盘点"))
        assertTrue(!shows(strings.picksChangedHint))
    }

    @Test fun filtersChangedWhileRunningMarkTheResultAsOutdated() {
        val gate = CompletableDeferred<Unit>()
        model.gate = gate
        panel {
            click("调整")
            click("竞赛")
            gate.complete(Unit)
            run()
            assertEquals(1, model.asked.size)
            assertTrue(shows("第 1 次盘点"))
            assertTrue(shows(strings.picksChangedHint), "这份是按原来的条件得出的，要说明")

            click("竞赛")
            assertTrue(!shows(strings.picksChangedHint), "条件改回去就对上了")
        }
    }
}
