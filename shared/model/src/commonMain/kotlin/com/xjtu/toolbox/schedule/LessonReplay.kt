package com.xjtu.toolbox.schedule

import com.xjtu.toolbox.attendance.AttendanceWaterRecord
import com.xjtu.toolbox.lms.LmsActivity
import com.xjtu.toolbox.lms.LmsActivityType
import com.xjtu.toolbox.lms.LmsCourseSummary
import com.xjtu.toolbox.lms.lmsInstant
import com.xjtu.toolbox.util.campusDateTimeOf
import kotlinx.coroutines.CancellationException
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.number

data class LessonSession(val course: CourseItem, val date: LocalDate) {
    companion object {
        fun from(record: AttendanceWaterRecord): LessonSession? {
            val date = runCatching { LocalDate.parse(record.date.take(10)) }.getOrNull() ?: return null
            return LessonSession(
                CourseItem(
                    courseName = record.courseName,
                    courseCode = record.courseCode,
                    startSection = record.startTime,
                    endSection = record.endTime,
                ),
                date,
            )
        }
    }
}

data class LessonReplayLink(val courseId: Int, val activityId: Int? = null)

private fun String?.lessonDateTime(): LocalDateTime? {
    val value = this?.trim()?.replace(' ', 'T') ?: return null
    return lmsInstant(value)?.let { campusDateTimeOf(it.toEpochMilliseconds()) }
        ?: runCatching { LocalDateTime.parse(value) }.getOrNull()
}

private fun lessonTime(raw: String?, scheduled: String?): LocalDateTime? {
    raw.lessonDateTime()?.let { return it }
    val scheduledAt = scheduled.lessonDateTime() ?: return null
    if (raw.isNullOrBlank()) return scheduledAt
    val time = runCatching { LocalTime.parse(raw.trim()) }.getOrNull() ?: return null
    return LocalDateTime(scheduledAt.date, time)
}

internal fun lessonReplayCourse(courses: List<LmsCourseSummary>, session: LessonSession): LmsCourseSummary? {
    val code = session.course.courseCode.trim()
    val available = courses.filter { course ->
        course.id > 0 &&
            (course.startDate.lessonDate()?.let { it <= session.date } ?: true) &&
            (course.endDate.lessonDate()?.let { it >= session.date } ?: true)
    }.distinctBy { it.id }
    val exact = available.filter { code.isNotEmpty() && it.courseCode.trim().equals(code, ignoreCase = true) }
    if (exact.isNotEmpty()) return exact.singleOrNull()

    val stem = code.substringBefore('-')
    val sameStem = available.filter {
        val other = it.courseCode.trim()
        stem.isNotEmpty() && other.substringBefore('-').equals(stem, ignoreCase = true) &&
            ('-' !in code || '-' !in other)
    }
    if (sameStem.isNotEmpty()) return sameStem.singleOrNull()

    val name = session.course.courseName.courseNameKey()
    return available.singleOrNull {
        name.isNotEmpty() && it.name.courseNameKey() == name &&
            (code.isEmpty() || it.courseCode.isBlank())
    }
}

private fun String?.lessonDate(): LocalDate? =
    this?.lessonDateTime()?.date ?: this?.let { runCatching { LocalDate.parse(it.trim()) }.getOrNull() }

/** 两个入口共用。课程或课次有歧义时，不生成回放深链。 */
suspend fun resolveLessonReplay(
    session: LessonSession,
    courses: List<LmsCourseSummary>,
    activities: suspend (Int) -> List<LmsActivity>,
    metadata: suspend (LmsActivity) -> LmsActivity,
    hasReplay: suspend (LmsActivity) -> Boolean,
): LessonReplayLink? {
    val course = lessonReplayCourse(courses, session) ?: return null
    val fallback = LessonReplayLink(course.id)
    val summer = XjtuTime.isSummerTime(session.date.month.number)
    val start = XjtuTime.getClassTime(session.course.startSection, summer)?.start ?: return fallback
    val end = XjtuTime.getClassTime(session.course.endSection, summer)?.end ?: return fallback
    if (start >= end) return fallback

    val only = try {
        val lessons = activities(course.id).filter { it.type == LmsActivityType.LESSON && it.id > 0 }.distinctBy { it.id }
        var match: LmsActivity? = null
        for (brief in lessons) {
            val briefStart = lessonTime(brief.lessonStart, brief.startTime)
            val briefEnd = lessonTime(brief.lessonEnd, brief.endTime)
            if (briefStart != null && briefStart.date != session.date) continue
            if (briefEnd != null && briefEnd.date != session.date) continue
            val detail = metadata(brief)
            if (detail.id != brief.id || detail.type != LmsActivityType.LESSON ||
                (detail.courseId != 0 && detail.courseId != course.id)
            ) return fallback
            val lessonStart = lessonTime(detail.lessonStart ?: brief.lessonStart, detail.startTime ?: brief.startTime)
            val lessonEnd = lessonTime(detail.lessonEnd ?: brief.lessonEnd, detail.endTime ?: brief.endTime)
            if (lessonStart?.date != session.date || lessonEnd?.date != session.date) continue
            if (lessonStart.hour != start.hour || lessonStart.minute != start.minute ||
                lessonEnd.hour != end.hour || lessonEnd.minute != end.minute
            ) continue
            if (match != null) return fallback
            match = detail
        }
        match?.takeIf { hasReplay(it) }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }
    return only?.let { LessonReplayLink(course.id, it.id) } ?: fallback
}
