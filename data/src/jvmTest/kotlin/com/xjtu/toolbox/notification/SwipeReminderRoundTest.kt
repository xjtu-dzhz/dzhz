package com.xjtu.toolbox.notification

import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.util.campusEpochMsOf
import com.xjtu.toolbox.widget.smart.SwipeReminderRules.Block
import com.xjtu.toolbox.widget.smart.SwipeReminderRules.Verdict
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SwipeReminderRoundTest {
    private val store = keyValueStore("swipe_round_test")
    private val state = ReminderState(store)
    private var clock = at(9, 40)
    private val round = SwipeReminderRound("a1", state, spreadMs = { 0 }) { clock }

    // 第一门 9:50 下课，第二门 12:00 下课
    private val first = Block("2026-10-12", "高等数学", "MATH1001", 1, 2, 480, 590)
    private val second = Block("2026-10-12", "大学物理", "PHYS1001", 3, 4, 610, 720)
    private val blocks = listOf(first, second)

    private fun at(hour: Int, minute: Int, day: Int = 12) = LocalDateTime(2026, 10, day, hour, minute)

    @AfterTest fun cleanUp() = store.clear()

    private suspend fun ask(verdict: Verdict, delivered: Boolean = true, current: () -> Boolean = { true }): List<Block> {
        val reminded = mutableListOf<Block>()
        round.check(blocks, current, ask = { verdict }, remind = { reminded += it; delivered })
        return reminded
    }

    @Test fun remindsOnceAndThenWaitsForTheNextClass() = runTest {
        assertEquals(campusEpochMsOf(at(9, 40)), round.nextAskAt(blocks))
        assertEquals(listOf(first), ask(Verdict.REMIND))
        assertTrue(ask(Verdict.REMIND).isEmpty())
        assertEquals(campusEpochMsOf(at(11, 50)), round.nextAskAt(blocks))
        clock = at(12, 0)
        assertEquals(campusEpochMsOf(at(0, 5, day = 13)), round.nextAskAt(blocks))
    }

    @Test fun accountsAskAtDifferentMomentsButBeforeTheRetry() {
        val times = (1..50).map { SwipeReminderRound("account$it", state) { clock }.nextAskAt(blocks) }
        assertTrue(times.toSet().size > 10, "都挤在同一刻")
        assertTrue(times.all { it in campusEpochMsOf(at(9, 40)) until campusEpochMsOf(at(9, 42)) })
    }

    @Test fun anUnansweredQuestionIsRetriedOnceFiveMinutesBeforeTheEnd() = runTest {
        ask(Verdict.UNKNOWN)
        assertEquals(campusEpochMsOf(at(9, 45)), round.nextAskAt(blocks))
        clock = at(9, 45)
        ask(Verdict.UNKNOWN)
        assertEquals(campusEpochMsOf(at(11, 50)), round.nextAskAt(blocks))
    }

    @Test fun undeliveredRemindersAreNotRecorded() = runTest {
        assertEquals(listOf(first), ask(Verdict.REMIND, delivered = false))
        assertEquals(campusEpochMsOf(at(11, 50)), round.nextAskAt(blocks, sending = first))
        assertEquals(campusEpochMsOf(at(9, 40)), round.nextAskAt(blocks))
        round.markDone(first)
        assertEquals(campusEpochMsOf(at(11, 50)), round.nextAskAt(blocks))
    }

    @Test fun nothingIsSentAfterTheAccountChangedOrTheClassEnded() = runTest {
        assertTrue(ask(Verdict.REMIND, current = { false }).isEmpty())
        assertEquals(campusEpochMsOf(at(9, 40)), round.nextAskAt(blocks))
        val reminded = mutableListOf<Block>()
        round.check(blocks, { true }, ask = { clock = at(9, 51); Verdict.REMIND }, remind = { reminded += it; true })
        assertTrue(reminded.isEmpty())
    }

    @Test fun knownSwipesAndHolidaysNeedNoQuestion() = runTest {
        val thisYear = setOf(LocalDate(2026, 10, 1))
        assertEquals(Verdict.SWIPED, round.knownVerdict(first, 475) { error("不该再查假期") })
        assertEquals(Verdict.UNKNOWN, round.knownVerdict(first, null) { emptySet() })
        assertEquals(Verdict.NOT_TRACKED, round.knownVerdict(first, null) { thisYear + LocalDate(2026, 10, 12) })
        assertNull(round.knownVerdict(first, 800) { thisYear })
    }

    @Test fun clearingAnAccountKeepsOthersWithTheSamePrefix() {
        val other = SwipeReminderRound("a10", state) { clock }
        round.markDone(first)
        other.markDone(first)
        SwipeReminderRound.clearAccount("a1", state)
        assertEquals(1, state.seen(ReminderKind.SWIPE).size)
    }
}
