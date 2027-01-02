package com.xjtu.toolbox.agent

import com.xjtu.toolbox.inbox.InboxCategories
import com.xjtu.toolbox.inbox.InboxData
import com.xjtu.toolbox.inbox.InboxItem
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.notification.NotificationSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InboxSignalsTest {

    private val nowMs = 1_776_646_800_000L

    @Test fun localizedNoticeUsesSiteHostAndOnlyLibraryActionIdsCanBeConsumed() {
        val notice = InboxItem("notice:https://dean.xjtu.edu.cn/info/123.htm", InboxCategories.NOTICE,
            "Academic Affairs Office", "Exam")
        val unrelated = InboxItem("other:check_in", InboxCategories.LIBRARY, "Library", "Wrong source")
        fun signals(vararg todos: InboxItem) = InboxSignals.of(
            InboxData(messages = listOf(notice), todos = mapOf(InboxCategories.LIBRARY to todos.toList())), emptySet(), nowMs,
        )
        val ignored = signals(unrelated, unrelated.copy(id = "library:"))
        assertEquals(NotificationSource.JWC, ignored.noticeSource)
        assertTrue(ignored.itemsOf("library").isEmpty())
        assertNull(ignored.libraryAction)
        val valid = signals(unrelated, unrelated.copy(id = "library:check_in"))
        assertEquals(setOf("library:check_in"), valid.itemsOf("library"))
        assertEquals("check_in", valid.libraryAction)
    }

    @Test
    fun skipsConsumedReadAndStaleItems() {
        val noticeUrl = "https://dean.xjtu.edu.cn/info/123.htm"
        val inbox = InboxData(
            messages = listOf(
                InboxItem("grade:1", InboxCategories.GRADE, "Grade", "New grade", time = nowMs - 60_000L),
                InboxItem("grade:2", InboxCategories.GRADE, "Grade", "Already read", time = nowMs - 60_000L),
                InboxItem("grade:3", InboxCategories.GRADE, "Grade", "Already consumed", time = nowMs - 60_000L),
                InboxItem("grade:4", InboxCategories.GRADE, "Grade", "Stale", time = nowMs - 30 * 60 * 60 * 1000L),
                InboxItem(
                    id = "notice:$noticeUrl",
                    category = InboxCategories.NOTICE,
                    source = NotificationSource.JWC.displayName,
                    title = "Exam notice",
                    time = nowMs - 10_000L,
                    route = AppRoute.Browser(noticeUrl).id,
                ),
                InboxItem("att:1", InboxCategories.ATTENDANCE, "Attendance", "1 absence", time = nowMs - 5_000L),
            ),
            todos = mapOf(
                InboxCategories.COUPON to listOf(InboxItem("coupon:1", InboxCategories.COUPON, "Coupon", "Free meal coupon")),
                InboxCategories.LIBRARY to listOf(InboxItem("library:check_in", InboxCategories.LIBRARY, "Library", "Seat ready")),
            ),
            readAt = mapOf("grade:2" to nowMs - 1_000L),
        )

        val s = InboxSignals.of(inbox, consumedIds = setOf("grade:3"), nowMs)
        assertEquals(1, s.newGradeCount)
        assertEquals(setOf("grade:1"), s.itemsOf("grade"))
        assertEquals("Exam notice", s.notice)
        assertEquals(noticeUrl, s.noticeLink)
        assertEquals(NotificationSource.JWC, s.noticeSource)
        assertEquals("check_in", s.libraryAction)
        assertEquals("1 absence", s.attendance)
        assertEquals("Free meal coupon", s.coupon)
    }
}
