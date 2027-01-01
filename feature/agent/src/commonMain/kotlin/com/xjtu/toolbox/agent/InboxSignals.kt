package com.xjtu.toolbox.agent

import com.xjtu.toolbox.inbox.InboxCategories
import com.xjtu.toolbox.inbox.InboxData
import com.xjtu.toolbox.inbox.InboxItem
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.nav.appRouteOf
import com.xjtu.toolbox.notification.NotificationSource
import io.ktor.http.parseUrl

/**
 * 收纳里本应用自己记的几类新消息：成绩、通知、考勤、加餐券、图书馆。首页没有另存这些状态的端从这里取。
 * 学校推来的消息由 [ProactiveRules] 直接读，不在这里。
 */
class InboxSignals private constructor(
    val newGradeCount: Int,
    val notice: String?,
    val noticeLink: String?,
    val noticeSource: NotificationSource?,
    val attendance: String?,
    val coupon: String?,
    val libraryAction: String?,
    /** 气泡的 id 对应的收纳条目，说过之后不再说。 */
    private val items: Map<String, Set<String>>,
) {
    fun itemsOf(id: String): Set<String> = items[id].orEmpty()

    companion object {
        private const val FRESH_WINDOW_MS = 24 * 60 * 60 * 1000L
        private const val LIBRARY_TODO_PREFIX = "library:"
        private const val NOTICE_ID_PREFIX = "notice:"

        fun of(inbox: InboxData, consumedIds: Set<String>, nowMs: Long): InboxSignals {
            fun unreadFresh(category: String): List<InboxItem> = inbox.messages
                .asSequence()
                .filter { item ->
                    item.category == category &&
                        item.id !in inbox.readAt &&
                        item.id !in inbox.cleared &&
                        item.id !in consumedIds &&
                        (item.time <= 0L || nowMs - item.time < FRESH_WINDOW_MS)
                }
                .sortedByDescending { it.time }
                .toList()

            val grades = unreadFresh(InboxCategories.GRADE)
            val notices = unreadFresh(InboxCategories.NOTICE)
            val latestNotice = notices.firstOrNull()
            val latestNoticeLink = latestNotice?.let { item ->
                browserUrlOf(item.route)
                    ?: item.id.removePrefix(NOTICE_ID_PREFIX).takeIf { item.id.startsWith(NOTICE_ID_PREFIX) && it.isNotBlank() }
            }
            val latestNoticeSource = latestNotice?.let { item ->
                NotificationSource.entries.firstOrNull { src ->
                    src.name == item.source || item.source.contains(src.displayName)
                } ?: latestNoticeLink?.let { link ->
                    // OwnInbox stores a localized label. The official site host survives locale changes.
                    val host = parseUrl(link)?.host
                    NotificationSource.entries.firstOrNull { it.baseUrl.substringAfter("://").substringBefore('/') == host }
                }
            }

            val attendance = unreadFresh(InboxCategories.ATTENDANCE).firstOrNull()
            val couponTodo = inbox.todos[InboxCategories.COUPON]
                .orEmpty()
                .firstOrNull { it.id !in inbox.ignored && it.id !in consumedIds }
            val libraryTodo = inbox.todos[InboxCategories.LIBRARY]
                .orEmpty()
                .firstOrNull {
                    it.id.startsWith(LIBRARY_TODO_PREFIX) && it.id.removePrefix(LIBRARY_TODO_PREFIX).isNotBlank() &&
                        it.id !in inbox.ignored && it.id !in consumedIds
                }

            val libraryAction = libraryTodo?.id?.removePrefix(LIBRARY_TODO_PREFIX)?.takeIf { it.isNotBlank() }

            return InboxSignals(
                newGradeCount = grades.size,
                notice = latestNotice?.title,
                noticeLink = latestNoticeLink,
                noticeSource = latestNoticeSource,
                attendance = attendance?.title,
                coupon = couponTodo?.title,
                libraryAction = libraryAction,
                items = mapOf(
                    "grade" to grades.mapTo(LinkedHashSet()) { it.id },
                    "notice" to setOfNotNull(latestNotice?.id),
                    "attendance" to setOfNotNull(attendance?.id),
                    "coupon" to setOfNotNull(couponTodo?.id),
                    "library" to setOfNotNull(libraryTodo?.id),
                ),
            )
        }

        private fun browserUrlOf(route: String?): String? =
            route?.let(::appRouteOf)?.let { it as? AppRoute.Browser }?.url?.takeIf { it.isNotBlank() }
    }
}
