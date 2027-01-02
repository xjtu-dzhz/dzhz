package com.xjtu.toolbox.notification

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.platform.KeyValueStore
import com.xjtu.toolbox.platform.Log
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.util.UsageLog
import com.xjtu.toolbox.util.todayOnCampus
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

/**
 * 看过哪些通知。[since] 之前的一律不算没看过，后来加的来源从加入那天（[joined]）算起。
 * [opened] 是开过的网址和打开的日期。没写日期的无从判断新旧，也不算没看过。
 */
internal data class NoticeReads(
    val since: LocalDate,
    val joined: Map<NotificationSource, LocalDate> = emptyMap(),
    val opened: Map<String, LocalDate> = emptyMap(),
) {
    fun isUnread(notice: Notification): Boolean =
        notice.dated && notice.date >= since && joined[notice.source].let { it == null || notice.date >= it } &&
            notice.link !in opened

    fun join(sources: Set<NotificationSource>, today: LocalDate): NoticeReads =
        copy(joined = joined + sources.associateWith { today })

    /**
     * [on] 不早于通知的日期。记满 [limit] 条时去掉最早那天的记录，起始日跟着推到它之后；
     * 只丢记录的话，看过的会重新变成没看过。
     */
    fun open(link: String, on: LocalDate, limit: Int = MAX_OPENED): NoticeReads {
        if (link in opened) return this
        val all = opened + (link to on)
        if (all.size <= limit) return copy(opened = all)
        val earliest = all.values.min()
        return copy(since = maxOf(since, earliest.plus(1, DateTimeUnit.DAY)), opened = all.filterValues { it > earliest })
    }

    private companion object {
        const val MAX_OPENED = 500
    }
}

/** 当前账号的通知偏好：选了哪些来源、各来源的规则、看过哪些。 */
internal fun noticePreferences(): KeyValueStore = keyValueStore("notification_sources" + AccountContext.safeSuffix())

internal class NoticeReadStore(private val preferences: KeyValueStore) {
    /** 还没有记录（首次使用或刚升级）时，从 [today] 算起。读了 [revision]，在状态里用会跟着更新。 */
    fun load(today: LocalDate): NoticeReads = revision.let { stored() ?: NoticeReads(today) }

    /** 每次都在存着的那份上改：通知页开着时，别处也会记。 */
    fun update(today: LocalDate, change: (NoticeReads) -> NoticeReads) {
        val stored = stored()
        val updated = change(stored ?: NoticeReads(today))
        if (updated == stored) return
        // 磁盘满了、目录不可写时会抛。记不下只是圆点还在，不能让通知打不开
        runCatching {
            preferences.putString(SINCE, updated.since.toString())
            preferences.putStringSet(JOINED, updated.joined.map { (source, date) -> "$date ${source.name}" }.toSet())
            preferences.putString(OPENED, updated.opened.entries.joinToString("\n") { (link, date) -> "$date $link" })
            preferences.remove(OPENED_SET)
        }.onFailure { Log.w("NoticeReads", "看过的通知没有记下", it) } // l10n-ignore
        revision++
    }

    private fun stored(): NoticeReads? {
        val since = preferences.getString(SINCE)?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return null
        val joined = dates(preferences.getStringSet(JOINED).orEmpty())
        return NoticeReads(
            since,
            NotificationSource.entries.mapNotNull { source -> joined[source.name]?.let { source to it } }.toMap(),
            dates(preferences.getString(OPENED)?.lines() ?: preferences.getStringSet(OPENED_SET).orEmpty()),
        )
    }

    /** 每条是「日期 空格 名字」。 */
    private fun dates(lines: Collection<String>): Map<String, LocalDate> = lines.mapNotNull { line ->
        runCatching { line.substringAfter(' ') to LocalDate.parse(line.substringBefore(' ')) }.getOrNull()
    }.toMap()

    companion object {
        /** 存的内容变一次加一，别处记了一条，开着的通知页也知道。 */
        var revision by mutableIntStateOf(0)
            private set

        private const val SINCE = "read_since"
        private const val JOINED = "read_joined"
        /** 一行一条。网页版的字符串集合按逗号拼接，网址里有逗号会被切断，不能用它存。 */
        private const val OPENED = "read_links"
        /** 以前用字符串集合存的，只读。 */
        private const val OPENED_SET = "read_opened"
    }
}

/** 不论从哪儿打开了 [url]：是通知来源站点的网页就记为看过，并给札记记下是哪个来源。 */
fun recordNoticeOpened(url: String) {
    val source = NotificationSource.entries.firstOrNull { siteOf(it.baseUrl) == siteOf(url) } ?: return
    UsageLog.add(UsageLog.NOTICES, source.name)
    val today = todayOnCampus()
    NoticeReadStore(noticePreferences()).update(today) { it.open(url, today) }
}

private fun siteOf(url: String): String = url.substringAfter("://").substringBefore('/')
