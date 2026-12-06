package com.xjtu.toolbox.demo

import com.xjtu.toolbox.core.net.TermStartData
import com.xjtu.toolbox.schedule.CourseItem
import com.xjtu.toolbox.schedule.ExamItem
import com.xjtu.toolbox.schedule.JwxtScheduleSource
import com.xjtu.toolbox.schedule.ScheduleChangeEvent
import com.xjtu.toolbox.schedule.SourceSchedule
import com.xjtu.toolbox.schedule.TextbookItem
import com.xjtu.toolbox.util.todayOnCampus
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlin.time.Clock

/** 日期在会话创建时固定。各消费者可独立取数，仍会拿到同一学期和考试日期。 */
class DemoScheduleSource(clock: Clock = Clock.System) : JwxtScheduleSource {
    private val today = todayOnCampus(clock)
    private val termStart = today.minus(today.dayOfWeek.isoDayNumber - 1 + 14, DateTimeUnit.DAY)
    private val current = if (termStart.month.ordinal + 1 in 2..7) {
        "${termStart.year - 1}-${termStart.year}-2"
    } else {
        val fallYear = termStart.year - if (termStart.month.ordinal == 0) 1 else 0
        "$fallYear-${fallYear + 1}-1"
    }
    private val fallYear = current.substringBefore('-').toInt()
    private val previous = if (current.endsWith("-2")) "$fallYear-${fallYear + 1}-1" else "${fallYear - 1}-$fallYear-2"
    private val terms = listOf(current, previous)

    private val currentCourses = listOf(
        course("DEMO-MATH2", "高等数学Ⅱ", "林书砚", "主楼 A305", 1, 1),
        course("DEMO-ENG2", "大学英语Ⅱ", "许知遥", "外文楼 B204", 1, 3),
        course("DEMO-CS2", "数据结构", "陈清禾", "实验楼 C302", 2, 3),
        course("DEMO-PHY2", "大学物理Ⅱ", "周明川", "主楼 C402", 3, 1),
        course("DEMO-MATH3", "线性代数", "唐闻溪", "主楼 A201", 4, 1),
        course("DEMO-LAB2", "数据结构实验", "陈清禾", "实验楼 C302", 5, 6),
    )
    private val previousCourses = listOf(
        course("DEMO-CS1", "程序设计基础", "陈清禾", "实验楼 C302", 2, 3),
        course("DEMO-MATH1", "高等数学Ⅰ", "林书砚", "主楼 A305", 4, 1),
    )

    override fun termNames(): Map<String, String> = terms.associateWith { term ->
        val semester = if (term.endsWith("-1")) "第一学期" else "第二学期"
        "${term.substringBeforeLast('-')}学年 $semester"
    }

    override fun termWeeksOf(term: String): Int? = WEEKS.takeIf { term in terms }
    override suspend fun currentTerm(): String = current
    override suspend fun termList(): List<String> = terms.toList()
    override suspend fun schedule(term: String?): SourceSchedule = SourceSchedule(courses = coursesOf(term))
    override suspend fun changes(term: String): List<ScheduleChangeEvent> = emptyList()

    override suspend fun termStart(term: String): TermStartData = when (term) {
        current -> TermStartData(term, termStart.toString(), WEEKS)
        previous -> TermStartData(term, termStart.minus(26, DateTimeUnit.WEEK).toString(), WEEKS)
        else -> TermStartData(term = term)
    }

    override suspend fun examSchedule(term: String?): List<ExamItem> = examsOf(term)

    private fun examsOf(term: String?): List<ExamItem> = when (term ?: current) {
        current -> listOf(exam(currentCourses[4], 2, "08:30-10:30"), exam(currentCourses[2], 5, "14:00-16:00"))
        previous -> listOf(exam(previousCourses.first(), -70, "14:00-16:00"))
        else -> emptyList()
    }

    override val textbooksWithoutStudentId: Boolean get() = true
    override suspend fun textbooks(studentId: String, term: String?): List<TextbookItem> =
        coursesOf(term).take(3).map { course ->
            TextbookItem(
                courseName = course.courseName,
                courseCode = course.courseCode,
                textbookName = "${course.courseName}讲义",
                author = course.teacher,
                publisher = "示例教材编辑部",
                edition = "第 1 版",
            )
        }

    data class CurrentSchedule(
        val term: String,
        val start: kotlinx.datetime.LocalDate,
        val weeks: Int,
        val courses: List<CourseItem>,
        val exams: List<ExamItem>,
    )

    fun currentSchedule() = CurrentSchedule(current, termStart, WEEKS, coursesOf(current), examsOf(current))

    private fun coursesOf(term: String?) = when (term ?: current) {
        current -> currentCourses.toList()
        previous -> previousCourses.toList()
        else -> emptyList()
    }

    private fun exam(course: CourseItem, daysFromToday: Int, time: String) = ExamItem(
        course.courseName, course.courseCode, today.plus(daysFromToday, DateTimeUnit.DAY).toString(),
        time, course.location, "07",
    )

    private fun course(code: String, name: String, teacher: String, room: String, day: Int, section: Int) = CourseItem(
        courseCode = code, courseName = name, teacher = teacher, location = "兴庆校区 $room",
        weekBits = "1".repeat(16), dayOfWeek = day, startSection = section, endSection = section + 1,
        courseType = "必修",
    )

    companion object {
        const val NAME = "小岱"
        const val STUDENT_ID = "8073686573"
        private const val WEEKS = 20
    }
}
