package com.xjtu.toolbox.notification

import com.xjtu.toolbox.schedule.CourseItem
import com.xjtu.toolbox.schedule.TermWeeks
import com.xjtu.toolbox.schedule.XjtuTime
import com.xjtu.toolbox.util.CampusTimeZone
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/** 只算本地日程，不登录、不抓考勤；通知、闹钟与测试共用同一份时间边界。 */
data class DynamicScheduleItem(
    val course: CourseItem,
    val startAt: Long,
    val endAt: Long,
    val startMinute: Int,
    val endMinute: Int,
) {
    val isAgenda: Boolean get() = course.isAgenda
}

data class DynamicSchedulePlan(
    val current: DynamicScheduleItem?,
    val ongoing: Boolean,
    /** 尚未结束的条目，含正在展示的一项；同一门课不同时间段分别计数。 */
    val coursesLeft: Int,
    val agendasLeft: Int,
    val nextRefreshAt: Long,
)

/** 今天全部条目（含已结束的），按开始时间排序；自动勿扰的窗口也从这里算。 */
fun todayScheduleItems(
    courses: List<CourseItem>,
    termStart: LocalDate?,
    now: Instant,
    holidays: Set<LocalDate> = emptySet(),
): List<DynamicScheduleItem> {
    val today = now.toLocalDateTime(CampusTimeZone).date
    // 不猜周次：缺开学日期时等用户同步课表，而不是把整个学期的同星期课程都推出来。
    val week = termStart?.let { TermWeeks.weekOf(it, today) }
    val dayStart = today.atStartOfDayIn(CampusTimeZone)
    return courses.asSequence()
        .filter { week != null && it.isInWeek(week) && it.dayOfWeek == today.dayOfWeek.isoDayNumber }
        .filter { today !in holidays || it.isUserCreated }
        .filter { it.courseName.isNotBlank() }
        .map { course ->
            val (start, end) = course.clockMinutes(XjtuTime.isSummerTime(today.month.ordinal + 1))
            DynamicScheduleItem(
                course, (dayStart + start.minutes).toEpochMilliseconds(),
                (dayStart + end.minutes).toEpochMilliseconds(), start, end,
            )
        }
        .sortedWith(compareBy<DynamicScheduleItem> { it.startAt }.thenBy { it.endAt }.thenBy { it.course.courseCode })
        .toList()
}

fun planDynamicSchedule(
    courses: List<CourseItem>,
    termStart: LocalDate?,
    now: Instant,
    holidays: Set<LocalDate> = emptySet(),
): DynamicSchedulePlan = planDynamicSchedule(todayScheduleItems(courses, termStart, now, holidays), now)

fun planDynamicSchedule(items: List<DynamicScheduleItem>, now: Instant): DynamicSchedulePlan {
    val today = now.toLocalDateTime(CampusTimeZone).date
    val nowMs = now.toEpochMilliseconds()
    val midnight = today.plus(1, DateTimeUnit.DAY).atStartOfDayIn(CampusTimeZone).toEpochMilliseconds()
    val remaining = items.filter { it.endAt > nowMs }
    // 正在进行的优先；有重叠时先展示最早结束的一项，结束后自然切到另一项。
    val ongoing = remaining.filter { it.startAt <= nowMs }.minByOrNull { it.endAt }
    val current = ongoing ?: remaining.minByOrNull { it.startAt }
    val nextBoundary = remaining.flatMap { listOf(it.startAt, it.endAt) }
        .filter { it > nowMs }.minOrNull() ?: midnight
    return DynamicSchedulePlan(
        current = current,
        ongoing = ongoing != null,
        coursesLeft = remaining.count { !it.isAgenda },
        agendasLeft = remaining.count { it.isAgenda },
        nextRefreshAt = minOf(midnight, nextBoundary),
    )
}
