package com.xjtu.toolbox.demo

import com.xjtu.toolbox.jwapp.NoScoreDetailException
import com.xjtu.toolbox.schedule.SchoolCourseQuery
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlin.test.*
import kotlin.time.Clock
import kotlin.time.Instant

class DemoStudentTest {
    private val clock = object : Clock {
        override fun now() = Instant.parse("2026-12-06T16:01:00Z")
    }

    @Test
    fun scheduleGradesAttendanceAndSearchAgree() = runTest {
        val host = DemoScheduleHost(clock)
        val current = host.currentSchedule()
        val student = host.student
        val scores = student.scores.getGrade(current.term).single().scoreList
        assertEquals(current.courses.map { it.courseCode }, scores.map { it.courseCode })
        val item = scores.single { it.courseCode == "DEMO-CS2" }
        val detail = student.scores.getScoreDetail(item.id)
        assertEquals(item.scoreValue, detail.itemList.sumOf { (it.itemScoreValue ?: 0.0) * it.itemPercent / 100 })
        assertFailsWith<NoScoreDetailException> { student.scores.getScoreDetail("unknown") }
        assertTrue(student.attendance.getWaterRecords().all { record -> current.courses.any { it.courseCode == record.courseCode } })
        assertFalse(student.attendance.capabilities.leave)
        val filtered = student.schoolCourses.query(SchoolCourseQuery(current.term, courseCode = "DEMO-CS2"), 1, 1)
        assertEquals(listOf("DEMO-CS2"), filtered.courses.map { it.courseCode })
    }

    @Test
    fun campusCardUsesCampusDayAndDoesNotPersist() = runTest {
        val host = DemoScheduleHost(clock)
        val card = host.student.campusCard
        val today = LocalDate(2026, 12, 7)
        val (total, rows) = card.transactions(today, today)
        assertEquals(1, total)
        assertTrue(rows.single().time.startsWith(today.toString()))
        card.persistCard(card.card().copy(balance = 0.0))
        assertEquals(host.student.cardInfo, card.card())
        assertNull(card.snapshot(today, today))
    }
}
