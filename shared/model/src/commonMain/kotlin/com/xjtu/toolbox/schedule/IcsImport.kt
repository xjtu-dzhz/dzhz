package com.xjtu.toolbox.schedule

import com.xjtu.toolbox.util.CampusTimeZone
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.atTime
import kotlinx.datetime.daysUntil
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/**
 * 读 `.ics`（RFC 5545）里的日程，重复的按 [from]..[to] 展开成每一次。
 *
 * 重复规则认 `DAILY` / `WEEKLY`（`INTERVAL`、`COUNT`、`UNTIL`、`BYDAY`）、`EXDATE` 和单次 `RECURRENCE-ID`；
 * 按月、按年的只取第一次。本 App 自己导出的课表（UID 后缀）跳过。
 */
object IcsImport {

    private const val MAX_OCCURRENCES = 1000
    private val WEEKDAYS = listOf("MO", "TU", "WE", "TH", "FR", "SA", "SU")

    private class Prop(val params: Map<String, String>, val value: String)

    /** 不是日历文件时返回 null。 */
    fun parse(
        text: String,
        from: LocalDate,
        to: LocalDate,
        zone: TimeZone = CampusTimeZone,
    ): List<SystemCalendarEvent>? {
        val lines = unfold(text)
        if (lines.none { it.trim().equals("BEGIN:VCALENDAR", ignoreCase = true) }) return null
        val events = mutableListOf<Map<String, List<Prop>>>()
        var current: MutableMap<String, MutableList<Prop>>? = null
        // VEVENT 里还会套 VALARM，里头的 DESCRIPTION、DTSTART 不是日程的
        var nested = 0
        for (line in lines) {
            val upper = line.trim().uppercase()
            when {
                upper == "BEGIN:VEVENT" -> { current = mutableMapOf(); nested = 0 }
                upper == "END:VEVENT" -> {
                    current?.let { events += it }
                    current = null
                }
                current != null && upper.startsWith("BEGIN:") -> nested++
                current != null && upper.startsWith("END:") -> nested--
                current != null && nested == 0 -> property(line)?.let { (name, prop) -> current.getOrPut(name) { mutableListOf() } += prop }
            }
        }
        // 改期或取消可以写在主事件前面，也可以移到导入窗口外。
        val replacements = events.mapNotNull { props ->
            val uid = props["UID"]?.firstOrNull()?.value?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val original = props["RECURRENCE-ID"]?.firstOrNull() ?: return@mapNotNull null
            uid to original
        }.groupBy({ it.first }, { it.second })
        val windowStart = from.atStartOfDayIn(zone)
        val windowEnd = to.plus(1, DateTimeUnit.DAY).atStartOfDayIn(zone)
        return events.flatMap { props ->
            val uid = props["UID"]?.firstOrNull()?.value?.trim().orEmpty()
            expand(props, replacements[uid].orEmpty(), windowStart, windowEnd, zone)
        }.distinct().sortedBy { it.begin }
    }

    /** 续行：下一行以空格或 Tab 开头的接在上一行后面。 */
    private fun unfold(text: String): List<String> {
        val out = mutableListOf<String>()
        text.removePrefix("﻿").lineSequence().forEach { raw ->
            val line = raw.removeSuffix("\r")
            if ((line.startsWith(" ") || line.startsWith("\t")) && out.isNotEmpty()) out[out.lastIndex] += line.drop(1) else out += line
        }
        return out
    }

    private fun property(line: String): Pair<String, Prop>? {
        // 参数值可以带引号，引号里的冒号不是分隔符
        var quoted = false
        val colon = line.indices.firstOrNull { i ->
            if (line[i] == '"') quoted = !quoted
            line[i] == ':' && !quoted
        } ?: return null
        val head = line.substring(0, colon).split(';')
        val params = head.drop(1).associate { it.substringBefore('=').uppercase() to it.substringAfter('=', "").trim('"') }
        return head.first().trim().uppercase() to Prop(params, line.substring(colon + 1))
    }

    private fun unescape(text: String): String =
        Regex("""\\([nN,;\\])""").replace(text) { if (it.groupValues[1].lowercase() == "n") "\n" else it.groupValues[1] }.trim()

    private class Stamp(val at: LocalDateTime, val zone: TimeZone, val dateOnly: Boolean) {
        val instant: Instant get() = at.toInstant(zone)
    }

    private fun stamp(prop: Prop, zone: TimeZone): Stamp? {
        val v = prop.value.trim()
        val date = runCatching { LocalDate(v.substring(0, 4).toInt(), v.substring(4, 6).toInt(), v.substring(6, 8).toInt()) }.getOrNull() ?: return null
        if (v.length == 8) return Stamp(date.atTime(0, 0), zone, dateOnly = true)
        val time = runCatching { LocalTime(v.substring(9, 11).toInt(), v.substring(11, 13).toInt()) }.getOrNull() ?: return null
        val own = when {
            v.endsWith("Z") -> TimeZone.UTC
            else -> prop.params["TZID"]?.let { id -> runCatching { TimeZone.of(id) }.getOrNull() } ?: zone
        }
        return Stamp(LocalDateTime(date, time), own, dateOnly = false)
    }

    /** `PT1H30M`、`P1D`、`P2W`。 */
    private fun duration(text: String): Duration? {
        val m = Regex("""P(?:(\d+)W)?(?:(\d+)D)?(?:T(?:(\d+)H)?(?:(\d+)M)?(?:\d+S)?)?""").matchEntire(text.trim()) ?: return null
        fun n(i: Int) = m.groupValues[i].toIntOrNull() ?: 0
        return (n(1) * 7 + n(2)).days + n(3).hours + n(4).minutes
    }

    private fun expand(
        props: Map<String, List<Prop>>,
        replacements: List<Prop>,
        windowStart: Instant,
        windowEnd: Instant,
        zone: TimeZone,
    ): List<SystemCalendarEvent> {
        fun text(name: String) = props[name]?.firstOrNull()?.let { unescape(it.value) }.orEmpty()
        if (text("STATUS").equals("CANCELLED", ignoreCase = true)) return emptyList()
        if (text("UID").endsWith(SystemCalendarRules.OWN_UID_SUFFIX)) return emptyList()
        val start = props["DTSTART"]?.firstOrNull()?.let { stamp(it, zone) } ?: return emptyList()
        val end = props["DTEND"]?.firstOrNull()?.let { stamp(it, zone) }
        val length = when {
            end != null -> end.instant - start.instant
            else -> text("DURATION").takeIf { it.isNotEmpty() }?.let(::duration) ?: if (start.dateOnly) 1.days else Duration.ZERO
        }.coerceAtLeast(Duration.ZERO)
        val isOverride = "RECURRENCE-ID" in props
        val exdates = props["EXDATE"].orEmpty().flatMap { p -> p.value.split(',').map { Prop(p.params, it) } }
        val skipped = (if (isOverride) exdates else exdates + replacements).mapNotNull { stamp(it, start.zone) }
        val skippedDates = skipped.filter { it.dateOnly }.map { it.at.date }.toSet()
        val skippedInstants = skipped.filterNot { it.dateOnly }.map { it.instant }.toSet()
        val rule = if (isOverride) "" else text("RRULE")
        return occurrences(start, rule, windowStart - length, windowEnd, zone)
            .filter { it < windowEnd && (it >= windowStart || it + length > windowStart) }
            .filter { it !in skippedInstants && (skippedDates.isEmpty() || it.toLocalDateTime(start.zone).date !in skippedDates) }
            .take(MAX_OCCURRENCES)
            .map { begin ->
                SystemCalendarEvent(
                    title = text("SUMMARY").ifEmpty { "（无标题）" },
                    begin = begin,
                    end = begin + length,
                    allDay = start.dateOnly,
                    location = text("LOCATION"),
                )
            }.toList()
    }

    private fun occurrences(
        start: Stamp,
        rule: String,
        earliestStart: Instant,
        windowEnd: Instant,
        zone: TimeZone,
    ): Sequence<Instant> {
        val parts = rule.split(';').filter { '=' in it }.associate { it.substringBefore('=').uppercase() to it.substringAfter('=') }
        val freq = parts["FREQ"]?.uppercase()
        if (freq != "DAILY" && freq != "WEEKLY") return sequenceOf(start.instant)
        val interval = parts["INTERVAL"]?.toIntOrNull()?.coerceAtLeast(1) ?: 1
        val count = parts["COUNT"]?.toIntOrNull()?.coerceAtLeast(0)
        // UNTIL 只写日期时那一天算在内
        val until = parts["UNTIL"]?.let { stamp(Prop(emptyMap(), it), zone) }
            ?.let { if (it.dateOnly) it.instant + 1.days - 1.minutes else it.instant }
        val byDay = parts["BYDAY"]?.split(',')?.mapNotNull { d -> WEEKDAYS.indexOf(d.trim().takeLast(2).uppercase()).takeIf { it >= 0 } }?.toSet()
        val first = start.at.date
        val last = windowEnd.toLocalDateTime(start.zone).date
        // COUNT 从 DTSTART 起算。没有 COUNT 时直接跳到窗口附近，并保留首日仍在进行的事件。
        val nearWindow = if (count == null && earliestStart > start.instant) {
            earliestStart.toLocalDateTime(start.zone).date
        } else {
            first
        }
        if (nearWindow > last) return emptySequence()
        val days: Sequence<LocalDate> = if (freq == "DAILY") {
            val initial = first.plus(first.daysUntil(nearWindow) / interval * interval, DateTimeUnit.DAY)
            generateSequence(initial) { date ->
                date.takeIf { it.daysUntil(last) >= interval }?.plus(interval, DateTimeUnit.DAY)
            }.filter { byDay == null || it.dayOfWeek.ordinal in byDay }
        } else {
            val monday = first.minus(first.dayOfWeek.ordinal, DateTimeUnit.DAY)
            val wanted = (byDay ?: setOf(first.dayOfWeek.ordinal)).sorted()
            val initial = monday.plus(monday.daysUntil(nearWindow) / 7 / interval * interval, DateTimeUnit.WEEK)
            generateSequence(initial) { week ->
                week.takeIf { it.daysUntil(last) / 7 >= interval }?.plus(interval, DateTimeUnit.WEEK)
            }
                .flatMap { week -> wanted.asSequence().map { week.plus(it, DateTimeUnit.DAY) } }
                .filter { it >= first }
        }
        val candidates = days.map { LocalDateTime(it, start.at.time).toInstant(start.zone) }
            .takeWhile { it < windowEnd && (until == null || it <= until) }
        return if (count == null) candidates else candidates.take(count)
    }
}
