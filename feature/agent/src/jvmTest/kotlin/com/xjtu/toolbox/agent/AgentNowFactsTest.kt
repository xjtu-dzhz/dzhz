package com.xjtu.toolbox.agent

import com.xjtu.toolbox.emptyroom.StudySeat
import com.xjtu.toolbox.library.LibrarySeatFact
import com.xjtu.toolbox.schedule.CourseItem
import com.xjtu.toolbox.schedule.TermAgenda
import com.xjtu.toolbox.util.campusEpochMsOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class AgentNowFactsTest {
    private val monday = LocalDate(2026, 12, 7)
    private fun at(hour: Int, minute: Int, date: LocalDate = monday) = LocalDateTime(date.year, date.month, date.day, hour, minute)

    private fun event(name: String, from: Int, to: Int, place: String = "") = CourseItem(
        courseName = name, dayOfWeek = 1, weekBits = "1", location = place, startMinuteOfDay = from * 60, endMinuteOfDay = to * 60,
    )

    private val agenda = TermAgenda("t", listOf(event("大学物理", 16, 18, "主楼A-203"), event("高数", 8, 10)), monday, 1)

    @Test fun 上课中写这节和下一节_下课后不再写() {
        assertEquals("这节课 08:00–10:00 高数；下一节课 16:00–18:00 大学物理，主楼A-203", AgentNowFacts.of(at(9, 0), agenda, null, null))
        assertEquals("下一节课 16:00–18:00 大学物理，主楼A-203", AgentNowFacts.of(at(12, 0), agenda, null, null))
        assertNull(AgentNowFacts.of(at(18, 0), agenda, null, null))
        assertNotNull(AgentNowFacts.classNow(at(9, 0), agenda))
        assertNull(AgentNowFacts.classNow(at(12, 0), agenda))
    }

    @Test fun 没把握就不写() {
        assertNull(AgentNowFacts.of(at(9, 0), null, null, null), "没有课表缓存")
        assertNull(AgentNowFacts.of(at(9, 0), TermAgenda("t", agenda.courses, null, 1), null, null), "没有开学日期")
        assertNull(AgentNowFacts.of(at(9, 0, LocalDate(2026, 12, 12)), agenda, null, null), "周末")
        assertNull(AgentNowFacts.of(at(9, 0), TermAgenda("t", agenda.courses, monday, 1, mapOf(monday to "校庆")), null, null), "放假")
    }

    @Test fun 图书馆座位标查到的时刻_太旧隔天取消都不写() {
        fun seat(at: LocalDateTime, status: String = "已入馆") = LibrarySeatFact("032", "三楼A区", status, emptyList(), campusEpochMsOf(at))
        assertEquals("图书馆 三楼A区 032，已入馆（15:05 查到）", AgentNowFacts.of(at(15, 20), null, seat(at(15, 5)), null))
        assertNull(AgentNowFacts.of(at(17, 30), null, seat(at(15, 5)), null))
        assertNull(AgentNowFacts.of(at(0, 30, LocalDate(2026, 12, 8)), null, seat(at(23, 50)), null))
        assertNull(AgentNowFacts.of(at(15, 20), null, seat(at(15, 5), "已取消"), null))
        val marked = StudySeat("主楼A-403", monday.toString(), scheduleKnown = true, untilMinute = 16 * 60)
        assertEquals("用户标记坐在 主楼A-403，16:00 起这间有课", AgentNowFacts.of(at(15, 20), null, seat(at(15, 5)), marked))
    }

    @Test fun 没变不重复带_都过去了只说一次() {
        val first = assertNotNull(AgentNowFacts.next("图书馆 032（15:05 查到）", null))
        assertNull(AgentNowFacts.next("图书馆 032（15:20 查到）", first))
        assertNotNull(AgentNowFacts.next("图书馆 033（15:20 查到）", first))
        val gone = assertNotNull(AgentNowFacts.next(null, first))
        assertNull(AgentNowFacts.next(null, gone))
        assertNull(AgentNowFacts.next(null, null))
        fun user(text: String) = buildJsonObject { put("role", "user"); put("content", text) }
        assertEquals(first, AgentNowFacts.lastIn(listOf(user("[现在：2026-12-07 15:20 周一]\n$first\n还能坐多久"), user("好"))))
        // 附注夹在这一行后面也要取得回来，改问题重发时接着用
        val annex = AgentAnnex.where("空闲教室")
        assertEquals(annex, AgentAnnex.recover("[现在：2026-12-07 15:20 周一]\n$first\n$annex\n\n换一间", "换一间"))
    }
}
