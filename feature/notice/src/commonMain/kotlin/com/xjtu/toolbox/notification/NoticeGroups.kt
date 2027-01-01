package com.xjtu.toolbox.notification

import com.xjtu.toolbox.l10n.L10nFormat
import com.xjtu.toolbox.notice.l10n.NoticeStringsTable
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.number

/** 列表里的一组属于哪段时间，也是组的身份。各段互不重叠，组名各不相同。 */
internal sealed interface NoticePeriod {
    /** 单独的一天：今天、昨天，以及日期写在今天之后的。 */
    data class Day(val daysAgo: Int) : NoticePeriod
    /** 这个自然周里昨天以前的几天，周一算第一天。 */
    data object ThisWeek : NoticePeriod
    data object LastWeek : NoticePeriod
    /** 上周以前的按月分，[first] 是当月一日。 */
    data class Month(val first: LocalDate) : NoticePeriod
    data object Undated : NoticePeriod

    /** 一组里不止一天：每条要另外写日期。 */
    val spansDays: Boolean get() = this == ThisWeek || this == LastWeek || this is Month

    fun title(strings: NoticeStringsTable): String = when (this) {
        is Day -> when (daysAgo) {
            1 -> strings.dayYesterday
            0 -> strings.dayToday
            -1 -> strings.dayTomorrow
            else -> strings.relDaysLater(-daysAgo)
        }
        ThisWeek -> strings.dayThisWeek
        LastWeek -> strings.relLastWeek
        is Month -> L10nFormat.yearMonth(first)
        Undated -> strings.dateUnknown
    }
}

internal data class NoticeGroup(val period: NoticePeriod, val notices: List<Notification>)

internal fun noticePeriod(notice: Notification, today: LocalDate): NoticePeriod {
    if (!notice.dated) return NoticePeriod.Undated
    val date = notice.date
    val daysAgo = date.daysUntil(today)
    if (daysAgo <= 1) return NoticePeriod.Day(daysAgo)
    val monday = today.minus(today.dayOfWeek.isoDayNumber - 1, DateTimeUnit.DAY)
    return when {
        date >= monday -> NoticePeriod.ThisWeek
        date >= monday.minus(7, DateTimeUnit.DAY) -> NoticePeriod.LastWeek
        else -> NoticePeriod.Month(LocalDate(date.year, date.month.number, 1))
    }
}

/**
 * 按日期分组，新的在前，没写日期的放最后；组内保持原来的先后。
 * 多个来源翻到下一页时，新来的可能比已有的还新，所以按整份列表分，不在末尾接着加组。
 */
internal fun groupNotices(notices: List<Notification>, today: LocalDate): List<NoticeGroup> =
    notices.groupBy { noticePeriod(it, today) }
        .map { (period, items) -> NoticeGroup(period, items) }
        .sortedWith(compareBy<NoticeGroup> { it.period == NoticePeriod.Undated }.thenByDescending { it.notices.first().date })
