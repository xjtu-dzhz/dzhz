package com.xjtu.toolbox.home

import com.xjtu.toolbox.campusmap.CampusMaps
import com.xjtu.toolbox.schedule.CourseItem
import com.xjtu.toolbox.schedule.TermWeeks
import com.xjtu.toolbox.schedule.XjtuTime
import com.xjtu.toolbox.schedule.isSystemCalendar
import com.xjtu.toolbox.util.CampusTimeZone
import com.xjtu.toolbox.weather.CampusWeather
import com.xjtu.toolbox.weather.rainDuring
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/** 各端沿用首页已有的课表和节假日缓存，不把系统日历、考试或普通待办当成课程。 */
data class HomeWeatherDay(val date: LocalDate, val courses: List<CourseItem>) {
    companion object {
        fun from(
            date: LocalDate,
            startOfTerm: LocalDate?,
            courses: List<CourseItem>,
            holidays: Set<LocalDate>,
        ): HomeWeatherDay? {
            val week = TermWeeks.weekOf(startOfTerm ?: return null, date)
            if (week <= 0) return null
            return HomeWeatherDay(date, courses.filter {
                it.dayOfWeek == date.dayOfWeek.ordinal + 1 && it.isInWeek(week) &&
                    !it.isExam && !it.isAgenda && !it.isSystemCalendar && (date !in holidays || it.isUserCreated)
            })
        }
    }
}

internal data class WeatherMoment(
    val date: LocalDate,
    val minute: Int,
    val kind: Kind,
    val title: String,
    val detail: String = "",
    val rain: Boolean = false,
) {
    enum class Kind { FORECAST, END, WALK, START }
}

private data class Lesson(val course: CourseItem, val start: Int, val end: Int)

/** 同校区跨楼沿用「该出发」的步行估算和三分钟余量，最早从下课起算。 */
private fun walk(previous: Lesson, next: Lesson, weather: CampusWeather, date: LocalDate, now: Instant): WeatherMoment? {
    if (previous.end >= next.start) return null
    val from = previous.course.location.takeIf { it.isNotBlank() }?.let { CampusMaps.find(it) } ?: return null
    val to = next.course.location.takeIf { it.isNotBlank() }?.let { CampusMaps.find(it) } ?: return null
    if (from.first.campus != to.first.campus || from.second == to.second) return null
    val minutes = CampusMaps.walkMinutes(from.second, to.second)
    val leave = maxOf(previous.end, next.start - minutes - 3)
    return WeatherMoment(
        date, leave, WeatherMoment.Kind.WALK, "前往${to.second.name}",
        "从${from.second.name}出发 · 步行约 $minutes 分钟",
        weather.rainDuring(date, leave, next.start, now),
    )
}

/** 逐时预报保留后续日期，课程只叠加今天。降雨时段由公共天气规则解释，避免整点错一小时。 */
internal fun weatherTimeline(weather: CampusWeather, day: HomeWeatherDay?, now: Instant): List<WeatherMoment> {
    if (!weather.isUsable(now)) return emptyList()
    val today = now.toLocalDateTime(CampusTimeZone).date
    val rows = mutableListOf<WeatherMoment>()
    for (reading in weather.hourly) {
        val time = reading.campusTime
        if (time.date < today) continue
        rows += WeatherMoment(time.date, time.hour * 60 + time.minute, WeatherMoment.Kind.FORECAST,
            reading.label ?: continue)
    }
    if (day != null && day.date == today) {
        val summer = XjtuTime.isSummerTime(today.month.ordinal + 1)
        val lessons = day.courses.mapNotNull { course ->
            val timed = course.startMinuteOfDay in 0..1439 && course.endMinuteOfDay in (course.startMinuteOfDay + 1)..1440
            if (!timed && (course.startSection <= 0 || course.endSection < course.startSection ||
                    XjtuTime.getClassTime(course.endSection, summer) == null)) return@mapNotNull null
            val (start, end) = course.clockMinutes(summer)
            Lesson(course, start, end)
        }.sortedBy { it.start }
        for ((index, lesson) in lessons.withIndex()) {
            val (course, start, end) = lesson
            // 上课前和下课后各看十分钟，不把整堂课中途的雨算成出行提醒。
            rows += WeatherMoment(today, start, WeatherMoment.Kind.START, "上课 · ${course.courseName}",
                course.location, weather.rainDuring(today, maxOf(0, start - 10), start, now))
            rows += WeatherMoment(today, end, WeatherMoment.Kind.END, "下课 · ${course.courseName}",
                course.location, weather.rainDuring(today, end, minOf(1440, end + 10), now))
            if (index > 0) walk(lessons[index - 1], lesson, weather, today, now)?.let { rows += it }
        }
    }
    return rows.sortedWith(compareBy({ it.date }, { it.minute }, { it.kind.ordinal }))
}
