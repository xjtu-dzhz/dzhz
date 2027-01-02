package com.xjtu.toolbox.sports

import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.platform.keyValueStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SportsJournalTest {
    @Test
    fun 没核对的办理换一个页面还在而且只拦自己的账号() {
        fun store(account: String) = SportsWriteStore(KeyValueSportsWriteJournal(account))
        listOf("sports-a", "sports-b").forEach { store(it).save(null) }
        val pending = PendingSportsWrite("course", "c1", "t1", before = "false", attempt = "x")
        assertNull(store("sports-a").begin(pending))
        store("sports-a").finish(pending)

        assertEquals(pending, store("sports-a").read())
        assertNotNull(store("sports-a").begin(pending.copy(attempt = "y")))
        assertNull(store("sports-b").read())
        assertTrue(store("sports-a").clear(pending))
        assertNull(store("sports-a").read())
    }

    @Test
    fun 办理日志文件损坏后仍记得没核对的办理() {
        // 读不出的文件会被挪走、从空表开始，等于这份存储清空了
        fun journal() = KeyValueSportsWriteJournal("sports-broken")
        SportsWriteStore(journal()).save(null)
        val pending = PendingSportsWrite("course", "c1", "t1", before = "false", attempt = "x")
        assertNull(SportsWriteStore(journal()).begin(pending))
        SportsWriteStore(journal()).finish(pending)
        keyValueStore("sports_pending_write${AccountContext.suffixFor("sports-broken")}").clear()

        assertEquals(pending, SportsWriteStore(journal()).read())
        assertEquals(pending, SportsWriteStore(journal()).begin(pending.copy(attempt = "y")))
        assertTrue(SportsWriteStore(journal()).clear(pending))
        assertNull(SportsWriteStore(journal()).read())
    }

    @Test
    fun 附件只给https链接并显示文件名() {
        assertEquals("体测通知.pdf", sportsLinkName("https://example.com/files/%E4%BD%93%E6%B5%8B%E9%80%9A%E7%9F%A5.pdf?t=1"))
        assertEquals("", sportsLinkName("https://example.com"))
        assertNull(sportsLinkName("http://example.com/a.pdf"))
        assertNull(sportsLinkName("https:///a.pdf"))
    }
}
