package com.xjtu.toolbox.widget

import com.xjtu.toolbox.schedule.CourseItem
import com.xjtu.toolbox.schedule.ExamItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

/** 课表桌面小组件同步展示考试条目（#588）。 */
class ScheduleWidgetExamTest {

    private val date = LocalDate.of(2027, 1, 13)

    private fun exam(
        name: String,
        examDate: String = "2027-01-13",
        examTime: String = "14:30-16:30",
        location: String = "主楼A-101",
        seat: String = "12",
    ) = ExamItem(
        courseName = name,
        courseCode = name,
        examDate = examDate,
        examTime = examTime,
        location = location,
        seatNumber = seat,
    )

    @Test
    fun 当天考试转成小组件条目_去重_标识_时间与结束状态正确() {
        val now = LocalDateTime.of(2027, 1, 13, 12, 0)
        val items = ScheduleWidgetUpdater.examsToWidgetCourses(
            exams = listOf(
                exam("下午考试", examTime = "14:30-16:30", location = "中二-1200", seat = "18"),
                exam("下午考试", examTime = "14:30-16:30", location = "中二-1200", seat = "18"),
                exam("上午考试", examTime = "08:30-10:30", location = "主楼B-201", seat = ""),
                exam("时间待定考试", examTime = "", location = "", seat = ""),
                exam("明天考试", examDate = "2027-01-14", examTime = "09:00-11:00"),
            ),
            date = date,
            now = now,
            showPlace = true,
        )

        assertEquals(listOf("上午考试", "下午考试", "时间待定考试"), items.map { it.name })
        assertTrue(items.all { it.isExam })
        assertTrue(items.all { it.color == ScheduleWidgetUpdater.EXAM_WIDGET_COLOR })

        // 上午 10:30 结束，12:00 时已结束
        assertTrue(items[0].done)
        assertEquals("08:30-10:30", items[0].timeText)
        assertEquals("主楼B-201", items[0].location)

        // 下午 14:30-16:30，12:00 时未结束
        assertFalse(items[1].done)
        assertEquals("14:30-16:30", items[1].timeText)
        assertEquals("中二-1200 · 18座", items[1].location)

        // 无具体时间：排在当天末尾，且当天不提前判结束
        assertFalse(items[2].done)
        assertEquals(CourseItem.MINUTES_PER_DAY, items[2].startMinute)
        assertEquals("时间待定", items[2].timeText)
        assertEquals("", items[2].location)
    }

    @Test
    fun 默认不在小组件上显示考场与座位号() {
        val items = ScheduleWidgetUpdater.examsToWidgetCourses(
            exams = listOf(exam("高数", location = "中二-1200", seat = "18")),
            date = date,
            now = LocalDateTime.of(2027, 1, 13, 12, 0),
        )
        assertEquals(1, items.size)
        assertEquals(ScheduleWidgetUpdater.EXAM_PLACE_HIDDEN, items[0].location)
        assertFalse(items[0].location.contains("18"))
    }

    @Test
    fun 课程与考试按时间混排_同时刻考试优先() {
        val courseMorning = WidgetCourse(
            name = "大学物理",
            location = "中三-1300",
            startMinute = 8 * 60,
            endMinute = 9 * 60 + 50,
            color = 0xFF2E6BE6.toInt(),
        )
        val courseAfternoon = WidgetCourse(
            name = "线性代数",
            location = "中二-1200",
            startMinute = 14 * 60 + 30,
            endMinute = 16 * 60 + 20,
            color = 0xFF34A853.toInt(),
        )
        val examSameTime = WidgetCourse(
            name = "高等数学",
            location = "主楼A-101 · 12座",
            startMinute = 14 * 60 + 30,
            endMinute = 16 * 60 + 20,
            color = ScheduleWidgetUpdater.EXAM_WIDGET_COLOR,
            isExam = true,
            timeText = "14:30-16:20",
        )
        val merged = ScheduleWidgetUpdater.mergeDayItems(
            courses = listOf(courseAfternoon, courseMorning),
            exams = listOf(examSameTime),
        )
        assertEquals(listOf("大学物理", "高等数学", "线性代数"), merged.map { it.name })
        assertFalse(merged[0].isExam)
        assertTrue(merged[1].isExam)
        assertFalse(merged[2].isExam)
    }
}
