package com.xjtu.toolbox.schedule

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.plus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 考试同步进日程（#588）：去重、时间解析容错、考完判定与周视图映射。 */
class ExamScheduleTest {

    private val day = LocalDate(2027, 1, 13) // 周三

    private fun exam(
        name: String = "高等数学",
        date: String = "2027-01-13",
        time: String = "14:30-16:30",
        location: String = "主楼A-101",
        seat: String = "12",
        code: String = "MATH101",
    ) = ExamItem(
        courseName = name,
        courseCode = code,
        examDate = date,
        examTime = time,
        location = location,
        seatNumber = seat,
    )

    @Test
    fun 同一场重复考试自动去重并按开考时间排序() {
        val list = listOf(
            exam(name = "下午考试", time = "14:30-16:30"),
            exam(name = "下午考试", time = "14:30-16:30"),
            exam(name = "上午考试", time = "08:30-10:30"),
            exam(name = "时间待定", time = ""),
        )
        val entries = ExamSchedule.onDate(list, day)
        assertEquals(listOf("上午考试", "下午考试", "时间待定"), entries.map { it.exam.courseName })
        assertEquals(8 * 60 + 30, entries[0].startMinute)
        assertEquals(10 * 60 + 30, entries[0].endMinute)
        assertNull(entries[2].startMinute)
        assertNull(entries[2].endMinute)
    }

    @Test
    fun 全角冒号与中文连接符以及单时刻和异常时间容错() {
        val fullWidth = ExamSchedule.onDate(listOf(exam(time = "08：30至10：30")), day).single()
        assertEquals(8 * 60 + 30 to 10 * 60 + 30, fullWidth.startMinute to fullWidth.endMinute)
        assertEquals("08:30-10:30", fullWidth.timeDisplayText())

        val single = ExamSchedule.onDate(listOf(exam(time = "09:00")), day).single()
        assertEquals(9 * 60, single.startMinute)
        assertNull(single.endMinute)
        assertEquals("09:00", single.timeDisplayText())
        assertEquals(9 * 60 to 11 * 60, single.gridMinutes())

        val reversed = ExamSchedule.onDate(listOf(exam(time = "16:30-14:30")), day).single()
        assertEquals(16 * 60 + 30, reversed.startMinute)
        assertNull(reversed.endMinute)

        val unparsed = ExamSchedule.onDate(listOf(exam(time = "待通知")), day).single()
        assertNull(unparsed.startMinute)
        assertNull(unparsed.gridMinutes())
        assertEquals("待通知", unparsed.timeDisplayText())

        val blank = ExamSchedule.onDate(listOf(exam(time = "")), day).single()
        assertEquals("时间待定", blank.timeDisplayText())
    }

    @Test
    fun 考场与座位号拼接规则() {
        assertEquals("主楼A-101 · 12座", ExamSchedule.placeLabelOf(exam(location = "主楼A-101", seat = "12")))
        assertEquals("主楼A-101 · 12座", ExamSchedule.placeLabelOf(exam(location = "主楼A-101", seat = "12座")))
        assertEquals("主楼A-101", ExamSchedule.placeLabelOf(exam(location = "主楼A-101", seat = "")))
        assertEquals("5座", ExamSchedule.placeLabelOf(exam(location = "", seat = "5")))
        assertEquals("", ExamSchedule.placeLabelOf(exam(location = "", seat = "")))
    }

    @Test
    fun 结束状态判定_无结束时刻不提前判结束() {
        val timed = ExamSchedule.onDate(listOf(exam(time = "14:30-16:30")), day).single()
        assertFalse(timed.isDoneAt(LocalDateTime(2027, 1, 12, 23, 59)))
        assertFalse(timed.isDoneAt(LocalDateTime(2027, 1, 13, 15, 0)))
        assertTrue(timed.isDoneAt(LocalDateTime(2027, 1, 13, 16, 30)))
        assertTrue(timed.isDoneAt(LocalDateTime(2027, 1, 14, 8, 0)))

        val singleTime = ExamSchedule.onDate(listOf(exam(time = "09:00")), day).single()
        assertFalse(singleTime.isDoneAt(LocalDateTime(2027, 1, 13, 23, 0)))
        assertTrue(singleTime.isDoneAt(LocalDateTime(2027, 1, 14, 0, 1)))

        val untimed = ExamSchedule.onDate(listOf(exam(time = "")), day).single()
        assertFalse(untimed.isDoneAt(LocalDateTime(2027, 1, 13, 23, 59)))
        assertTrue(untimed.isDoneAt(LocalDateTime(2027, 1, 14, 0, 0)))
    }

    @Test
    fun 周视图映射_定时进网格_无具体时刻进全天栏_不干扰自定义日程判定() {
        val monday = LocalDate(2027, 1, 11)
        val weekDates = (0..6).map { monday.plus(it, DateTimeUnit.DAY) }
        val exams = listOf(
            exam(name = "高等数学", date = "2027-01-13", time = "14:30-16:30", location = "中二-1200", seat = "8"),
            exam(name = "体育测试", date = "2027-01-14", time = "", location = "操场", seat = ""),
            exam(name = "下周考试", date = "2027-01-20", time = "09:00-11:00"),
            exam(name = "无日期考试", date = "待定", time = "09:00-11:00"),
        )
        val result = ExamSchedule.weekExams(weekDates, week = 18, exams = exams)

        assertEquals(1, result.slots.size)
        val slot = result.slots.single()
        assertTrue(slot.isExam)
        assertFalse(slot.isUserCreated)
        assertEquals("高等数学", slot.courseName)
        assertEquals("中二-1200 · 8座", slot.location)
        assertEquals(3, slot.dayOfWeek)
        assertEquals(14 * 60 + 30, slot.startMinuteOfDay)
        assertEquals(16 * 60 + 30, slot.endMinuteOfDay)
        assertTrue(slot.isInWeek(18))
        assertFalse(slot.isInWeek(17))
        assertEquals(exams[0], result.slotToExam[slot.courseCode])

        assertEquals(
            mapOf(LocalDate(2027, 1, 14) to listOf("${ExamSchedule.ALL_DAY_EXAM_PREFIX}体育测试")),
            result.allDay,
        )
    }

    @Test
    fun 选周高亮识别考试周() {
        val termStart = LocalDate(2026, 9, 7) // 第 1 周周一
        val exams = listOf(exam(date = "2027-01-13")) // 第 19 周周三
        val examWeek = TermWeeks.weekOf(termStart, LocalDate(2027, 1, 13))
        assertTrue(ExamSchedule.hasExamInWeek(exams, termStart, examWeek))
        assertFalse(ExamSchedule.hasExamInWeek(exams, termStart, examWeek - 1))
        assertFalse(ExamSchedule.hasExamInWeek(exams, null, examWeek))
    }

    @Test
    fun 去重区分不同课程号_且计算最大考试周() {
        val sameTimeDifferentCode = listOf(
            exam(name = "高等数学", code = "MATH101", date = "2027-01-13", time = "14:30-16:30"),
            exam(name = "高等数学", code = "MATH102", date = "2027-01-13", time = "14:30-16:30"),
            exam(name = "高等数学", code = "MATH101", date = "2027-01-13", time = "14:30-16:30"),
        )
        assertEquals(2, ExamSchedule.distinct(sameTimeDifferentCode).size)

        val termStart = LocalDate(2026, 9, 7)
        val expectedWeek = TermWeeks.weekOf(termStart, LocalDate(2027, 1, 13))
        assertEquals(expectedWeek, ExamSchedule.maxWeekOf(sameTimeDifferentCode, termStart))
        assertEquals(0, ExamSchedule.maxWeekOf(sameTimeDifferentCode, null))
        assertEquals(0, ExamSchedule.maxWeekOf(emptyList(), termStart))
    }

    @Test
    fun 全学期总览拼出各周考试块_无时刻和开学日期未知时不画() {
        val termStart = LocalDate(2026, 9, 7)
        val list = listOf(
            exam(name = "高数", date = "2027-01-13", time = "14:30-16:30", code = "A"),
            exam(name = "线代", date = "2026-11-04", time = "08:30-10:30", code = "B"),
            exam(name = "体育", date = "2027-01-14", time = "", code = "C"),
        )
        val term = ExamSchedule.termExams(list, termStart)
        assertEquals(listOf("线代", "高数"), term.slots.map { it.courseName })
        assertTrue(term.slots.all { it.isExam })
        val week = TermWeeks.weekOf(termStart, LocalDate(2027, 1, 13))
        val gaoshu = term.slots.single { it.courseName == "高数" }
        assertTrue(gaoshu.isInWeek(week))
        assertFalse(gaoshu.isInWeek(week - 1))
        assertEquals(3, gaoshu.dayOfWeek)
        assertEquals("高数", term.slotToExam[gaoshu.courseCode]?.courseName)
        assertTrue(term.allDay.isEmpty())
        assertTrue(ExamSchedule.termExams(list, null).slots.isEmpty())
    }
}
