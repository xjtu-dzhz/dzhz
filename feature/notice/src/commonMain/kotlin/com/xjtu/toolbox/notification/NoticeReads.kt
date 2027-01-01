package com.xjtu.toolbox.notification

import com.xjtu.toolbox.platform.KeyValueStore
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

/**
 * 看过哪些通知。[since] 之前的一律不算没看过，[seen] 是从那天起点开过的，网址对应通知日期。
 * 没写日期的无从判断新旧，也不算没看过。
 */
internal data class NoticeReads(val since: LocalDate, val seen: Map<String, LocalDate> = emptyMap()) {
    fun isUnread(notice: Notification): Boolean =
        notice.dated && notice.date >= since && notice.link !in seen

    /** 记满 [limit] 条时起始日往后推，去掉最早那天的记录；直接丢记录会让看过的重新变成没看过。 */
    fun markRead(notice: Notification, limit: Int = MAX_SEEN): NoticeReads {
        if (!isUnread(notice)) return this
        val all = seen + (notice.link to notice.date)
        if (all.size <= limit) return copy(seen = all)
        val earliest = all.values.min()
        return NoticeReads(earliest.plus(1, DateTimeUnit.DAY), all.filterValues { it > earliest })
    }

    private companion object {
        const val MAX_SEEN = 500
    }
}

/** 和来源选择存在同一个按账号分开的偏好里。第一行是起始日，往下每行一条：日期、空格、网址。 */
internal class NoticeReadStore(private val preferences: KeyValueStore) {
    /** 还没有记录（首次使用或刚升级）时，从 [today] 记起。 */
    fun load(today: LocalDate): NoticeReads =
        preferences.getString(KEY)?.let(::decode) ?: NoticeReads(today).also(::save)

    fun save(reads: NoticeReads) {
        val lines = listOf(reads.since.toString()) + reads.seen.map { (link, date) -> "$date $link" }
        preferences.putString(KEY, lines.joinToString("\n"))
    }

    private fun decode(text: String): NoticeReads? = runCatching {
        val lines = text.lines()
        NoticeReads(
            LocalDate.parse(lines.first()),
            lines.drop(1).associate { it.substringAfter(' ') to LocalDate.parse(it.substringBefore(' ')) },
        )
    }.getOrNull()

    private companion object {
        const val KEY = "read_notices"
    }
}
