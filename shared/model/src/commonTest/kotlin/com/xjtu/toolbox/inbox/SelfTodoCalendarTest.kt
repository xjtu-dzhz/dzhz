package com.xjtu.toolbox.inbox

import com.xjtu.toolbox.schedule.CalendarEventOrigin
import com.xjtu.toolbox.schedule.weekCalendar
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

/** 待办放进周视图。 */
class SelfTodoCalendarTest {
    private val monday = LocalDate(2026, 11, 2)
    private val week = (0..6).map { monday.plus(it, DateTimeUnit.DAY) }
    private fun at(hour: Int, minute: Int = 0) = SelfTodoRules.dueAt(monday, hour, minute)
    private fun todo(due: String?, start: String? = null) = SelfTodoRules.newTodo("写报告", dueDate = due, startDate = start, now = 1L)
    private fun drawn(todo: SelfTodo) = weekCalendar(week, 9, listOfNotNull(SelfTodoRules.toCalendarEvent(todo)))

    @Test fun aStartTimeTakesUpTheWholeStretch() {
        val cal = drawn(todo(at(16), at(14)))
        val slot = cal.slots.single()
        assertEquals(Triple(1, 14 * 60, 16 * 60), Triple(slot.dayOfWeek, slot.startMinuteOfDay, slot.endMinuteOfDay))
        assertEquals(CalendarEventOrigin.TODO, cal.events.getValue(slot.courseCode).origin)
    }

    @Test fun withoutAStartItMarksTheDeadline() {
        assertEquals(18 * 60, drawn(todo(at(18))).slots.single().startMinuteOfDay)
        val dayOnly = drawn(todo(at(23, 59)))
        assertTrue(dayOnly.slots.isEmpty())
        assertEquals(mapOf(monday to listOf("写报告")), dayOnly.allDay)
    }

    @Test fun nothingToPlaceWithoutADeadlineOrOnceDone() {
        assertNull(SelfTodoRules.toCalendarEvent(todo(null, at(9))))
        assertNull(SelfTodoRules.toCalendarEvent(SelfTodoRules.complete(todo(at(18)), 2L)))
    }

    @Test fun aStartAfterTheDeadlineIsIgnored() = assertEquals(0L, SelfTodoRules.startMillis(todo(at(9), at(10))))
}
