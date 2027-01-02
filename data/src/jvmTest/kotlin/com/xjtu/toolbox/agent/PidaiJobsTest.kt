package com.xjtu.toolbox.agent

import com.xjtu.toolbox.inbox.InboxStore
import com.xjtu.toolbox.widget.WidgetTwoDayData
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDateTime
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PidaiJobsTest {
    private val owner = "pidaijobs${System.nanoTime()}"
    private val before = ProactiveRules.currentLevel()

    @BeforeTest fun setUp() = ProactiveRules.setProactiveLevel(ProactiveLevel.STANDARD)

    @AfterTest fun cleanUp() {
        ProactiveRules.setProactiveLevel(before)
        PidaiBriefRules.clearAccount(owner)
        PidaiTaskStore.all(owner).forEach { PidaiTaskStore.remove(owner, it.id) }
        InboxStore.clearAccount(owner)
    }

    private class Insights(val answer: suspend (InsightSpec) -> Unit = {}) : AgentInsights {
        val asked = mutableListOf<String>()
        override val available = true
        override suspend fun run(spec: InsightSpec, input: String, force: Boolean, onProgress: (String) -> Unit): InsightOutcome {
            asked += spec.id
            answer(spec)
            return InsightOutcome.Ok(buildJsonObject { put("title", "**标题**"); put("body", "正文"); put("comment", "点评") }, 0, false)
        }
    }

    private inner class Host(val model: Insights?, val campus: Insights? = null) : PidaiJobHost {
        val pushed = mutableListOf<PidaiPush>()
        var current = true
        override val accountId = owner
        override fun isCurrent() = current
        override val weeklyReport = true
        override suspend fun insights(): AgentInsights? = model
        override suspend fun withCampusInsights(ask: suspend (AgentInsights) -> InsightOutcome) = campus?.let { ask(it) }
        override fun schedule(): WidgetTwoDayData? = null
        override fun cardSpends() = listOf(WeeklyReportCardSpend(-12.5, "2026-12-26"))
        override fun sessions() = AgentSessionPersistence.None
        override fun notify(push: PidaiPush) { pushed += push }
    }

    private val sundayEvening = LocalDateTime(2026, 12, 27, 21, 0)
    private val mondayNoon = LocalDateTime(2026, 12, 28, 12, 0)

    @Test fun eachBriefGoesOutOncePerDay() = runTest {
        val model = Insights()
        val host = Host(model)
        PidaiJobs(host).run(sundayEvening)
        PidaiJobs(host).run(sundayEvening)
        assertEquals(listOf("pidai_evening", "pidai_weekly"), model.asked)
        assertEquals(listOf("evening", "weekly"), host.pushed.map { it.key })
        assertEquals("标题", host.pushed.first().title)
        assertTrue(host.pushed.last().body.endsWith("点评"))
        assertEquals(setOf("pidai:evening:2026-12-27", "pidai:weekly:2026-12-27"), InboxStore.load(owner).messages.map { it.id }.toSet())
    }

    @Test fun withoutAKeyOnlyTheWeeklyReportIsSent() = runTest {
        val host = Host(model = null)
        PidaiJobs(host).run(sundayEvening)
        assertEquals(listOf("weekly"), host.pushed.map { it.key })
        // 没发出去的不算跑过，配好 Key 当晚还能收到
        assertTrue(!PidaiBriefRules.hasRunToday(owner, PidaiBriefRules.Kind.EVENING, "2026-12-27"))
    }

    @Test fun nothingRunsWhenProactiveIsOff() = runTest {
        ProactiveRules.setProactiveLevel(ProactiveLevel.OFF)
        PidaiTaskStore.add(owner, PidaiTask("t", "看通知", 11, 0))
        val host = Host(Insights())
        PidaiJobs(host).run(mondayNoon)
        assertTrue(host.pushed.isEmpty())
    }

    @Test fun onlyTasksTheUserAgreedToMayQueryCampusData() = runTest {
        PidaiTaskStore.add(owner, PidaiTask("public", "看通知", 11, 0))
        PidaiTaskStore.add(owner, PidaiTask("campus", "看成绩", 11, 0, campusData = true))
        val model = Insights()
        val campus = Insights()
        val host = Host(model, campus)
        PidaiJobs(host).run(mondayNoon)
        assertEquals(1, model.asked.size)
        assertEquals(1, campus.asked.size)
        assertEquals(listOf("task:public", "task:campus"), host.pushed.map { it.key })
        PidaiJobs(host).run(mondayNoon)
        assertEquals(2, host.pushed.size)
    }

    @Test fun cancelledTasksAndSwitchedAccountsAreNotDelivered() = runTest {
        PidaiTaskStore.add(owner, PidaiTask("t", "看通知", 11, 0))
        val cancelled = Host(Insights { PidaiTaskStore.remove(owner, "t") })
        PidaiJobs(cancelled).run(mondayNoon)
        assertTrue(cancelled.pushed.isEmpty())

        PidaiTaskStore.add(owner, PidaiTask("u", "看通知", 11, 0))
        lateinit var switched: Host
        switched = Host(Insights { switched.current = false })
        PidaiJobs(switched).run(mondayNoon)
        assertTrue(switched.pushed.isEmpty())
        assertTrue(InboxStore.load(owner).messages.isEmpty())
    }
}
