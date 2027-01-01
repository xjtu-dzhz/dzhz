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
 * 已加载的里面可以显示的，新的在前，没写日期的放最后。
 *
 * 几个来源一起翻页，更新慢的那个一页就翻到很久以前；全显示出来的话，别的来源下一页会插在中间。
 * 所以只显示到各来源都翻到了的那天（[reached] 里最晚的），更早的和没写日期的等翻到了再放出来，新的总接在末尾。
 */
internal fun settledNotices(notices: List<Notification>, reached: Map<NotificationSource, LocalDate>): List<Notification> {
    val until = reached.values.maxOrNull()
    return notices.filter { until == null || (it.dated && it.date >= until) }
        .sortedWith(compareBy<Notification> { !it.dated }.thenByDescending { it.date })
}

/** 又翻了一页 [next]。翻完的、没取到的来源从此不再等，不然它会一直卡着别的来源。 */
internal fun advanceReached(
    current: Map<NotificationSource, LocalDate>,
    next: Map<NotificationSource, LocalDate>,
): Map<NotificationSource, LocalDate> =
    current.mapNotNull { (source, date) -> next[source]?.let { source to minOf(date, it) } }.toMap()

/** 按日期分组，新的在前，没写日期的放最后；组内保持原来的先后。按整份列表分，翻页后同一段时间的仍是一组。 */
internal fun groupNotices(notices: List<Notification>, today: LocalDate): List<NoticeGroup> =
    notices.groupBy { noticePeriod(it, today) }
        .map { (period, items) -> NoticeGroup(period, items) }
        .sortedWith(compareBy<NoticeGroup> { it.period == NoticePeriod.Undated }.thenByDescending { it.notices.first().date })
