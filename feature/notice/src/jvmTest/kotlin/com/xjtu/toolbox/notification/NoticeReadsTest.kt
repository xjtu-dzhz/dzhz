package com.xjtu.toolbox.notification

import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.platform.keyValueStoreRootOverride
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate

class NoticeReadsTest {
    private val start = LocalDate(2027, 1, 1)
    private val later = LocalDate(2027, 1, 9)
    private var previousRoot: File? = null

    @BeforeTest fun setup() {
        previousRoot = keyValueStoreRootOverride
        keyValueStoreRootOverride = Files.createTempDirectory("notice-reads-").toFile()
    }

    @AfterTest fun teardown() { keyValueStoreRootOverride = previousRoot }

    private fun notice(id: String, date: LocalDate, dated: Boolean = true) =
        Notification(id, "https://example.invalid/$id", NotificationSource.JWC, date = date, dated = dated)

    @Test fun onlyDatedNoticesFromTheStartDayOnAreUnread() {
        val reads = NoticeReads(start)
        assertFalse(reads.isUnread(notice("旧", LocalDate(2026, 12, 31))))
        assertTrue(reads.isUnread(notice("当天", start)))
        assertFalse(reads.isUnread(notice("没写日期", later, dated = false)))
    }

    /** 起始日只在第一次记下；点开过的重进仍是看过，另一个账号不受影响。 */
    @Test fun readNoticesPersistPerAccount() {
        val opened = notice("opened", LocalDate(2027, 1, 3))
        val other = notice("other", LocalDate(2027, 1, 3))
        val mine = NoticeReadStore(keyValueStore("notification_sources_a"))
        NoticeReadStore(keyValueStore("notification_sources_b")).load(start)
        mine.save(mine.load(start).markRead(opened))

        val reopened = NoticeReadStore(keyValueStore("notification_sources_a")).load(later)
        assertFalse(reopened.isUnread(opened))
        assertTrue(reopened.isUnread(other))
        assertTrue(NoticeReadStore(keyValueStore("notification_sources_b")).load(later).isUnread(opened))
    }

    @Test fun reachingTheLimitNeverTurnsReadNoticesUnread() {
        val opened = (1..5).map { notice("$it", LocalDate(2027, 1, it)) }
        val reads = opened.fold(NoticeReads(start)) { reads, item -> reads.markRead(item, limit = 3) }
        assertTrue(reads.seen.size <= 3)
        assertEquals(emptyList(), opened.filter(reads::isUnread))
        assertTrue(reads.isUnread(notice("new", LocalDate(2027, 1, 6))))
    }
}
