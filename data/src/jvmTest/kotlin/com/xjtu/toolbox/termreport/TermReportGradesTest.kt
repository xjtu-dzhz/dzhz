package com.xjtu.toolbox.termreport

import com.xjtu.toolbox.jwapp.ScoreItem
import com.xjtu.toolbox.jwapp.TermScore
import com.xjtu.toolbox.schedule.CourseItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TermReportGradesTest {

    private val term = KnownTerm("2025-2026-2", "26 春", "2026-02-23", "2026-07-05", 19)
    private val allWeeks = "1".repeat(16)

    private fun course(code: String, name: String, weeks: String = allWeeks) =
        CourseItem(courseName = name, courseCode = code, weekBits = weeks, dayOfWeek = 1, startSection = 1, endSection = 2)

    @Test
    fun smallCreditCoursesDoNotCountTowardComplete() {
        val courses = listOf(course("PHYS405309", "核物理导论"), course("PE001", "体育"), course("0HYS303500", "固体物理"))
        val credits = mapOf("PHYS405309" to 2.0, "PE001" to 1.0, "0HYS303500" to 4.0)
        val expected = TermReportGrades.expectedCourses(courses, 19, credits)
        assertEquals(setOf("PHYS405309", "0HYS303500"), expected.keys, "1 学分的课不算进「该出」")
    }

    @Test
    fun unknownCreditStillCounts() {
        val expected = TermReportGrades.expectedCourses(listOf(course("X1", "未知学分课")), 19, emptyMap())
        assertEquals(setOf("X1"), expected.keys)
    }

    @Test
    fun customEventsAndCoursesWithoutWeeksAreSkipped() {
        val courses = listOf(
            course("custom_abc", "自建日程"),
            course("NOWEEK", "没排课时", weeks = ""),
            course("", "没有课程号"),
        )
        assertTrue(TermReportGrades.expectedCourses(courses, 19, emptyMap()).isEmpty())
    }

    @Test
    fun progressMatchesByCodeAndFallsBackToName() {
        val scores = listOf(
            TermScore(
                termCode = term.code,
                scoreList = listOf(
                    ScoreItem(courseName = "核物理导论", courseCode = "PHYS405309"),
                    // 个别成绩条目不带课程号：按规整后的课名对上
                    ScoreItem(courseName = "固体 物理（1）", courseCode = null),
                ),
            ),
        )
        val graded = TermReportGrades.gradedKeys(scores, term.code)
        val p = TermReportGrades.Progress(
            term,
            expected = mapOf("PHYS405309" to "核物理导论", "0HYS303500" to "固体物理(1)", "PHYS523609" to "信息光学"),
            graded = graded,
        )
        assertEquals(listOf("信息光学"), p.missing)
        assertEquals(2, p.gradedCount)
        assertFalse(p.complete)
    }

    @Test
    fun noExpectedCoursesIsNeverComplete() {
        val p = TermReportGrades.Progress(term, expected = emptyMap(), graded = setOf("A"))
        assertFalse(p.complete, "对不上课表时不能说「成绩出齐了」")
    }
}
