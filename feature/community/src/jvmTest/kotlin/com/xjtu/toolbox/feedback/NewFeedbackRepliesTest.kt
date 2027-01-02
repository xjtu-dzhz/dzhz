package com.xjtu.toolbox.feedback

import com.xjtu.toolbox.platform.keyValueStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.runBlocking

/** 「我的」页的新回复标记：少查、查不到不吭声、看过就没。 */
class NewFeedbackRepliesTest {
    private class Backend : FeedbackSource {
        var asked = 0
        var answer: Map<String, FeedbackReply>? = emptyMap()
        override val isConfigured = true
        override suspend fun submit(ticket: String, category: String, content: String, contact: String, anonId: String, version: String?) = Unit
        override suspend fun replies(tickets: List<String>): Map<String, FeedbackReply> {
            asked++
            return answer ?: error("没有网络")
        }
        override suspend fun publicQa(): List<FeedbackPublicQa> = emptyList()
    }

    private val store = FeedbackStore("test_new_replies").also { keyValueStore("test_new_replies").clear() }
    private val backend = Backend()
    private val start = 1_800_000_000_000L
    private val minute = 60_000L
    private val replied = mapOf("T1" to FeedbackReply("已修复", "", ""))

    private fun check(at: Long) = runBlocking { store.checkReplies(backend, at) }

    @Test
    fun `没提过反馈的不查`() {
        assertEquals(0, check(start))
        assertEquals(0, backend.asked)
    }

    @Test
    fun `半小时内只查一次，看过以后标记消失`() {
        store.addTicket(FeedbackStore.Ticket("T1", "有bug", "课表打不开", 1L))
        assertEquals(0, check(start))
        backend.answer = replied
        assertEquals(0, check(start + 29 * minute))
        assertEquals(1, backend.asked)
        assertEquals(1, check(start + 30 * minute))
        assertEquals(1, check(start + 31 * minute), "没去看就一直标着")
        store.markRead(store.cachedReplies())
        assertEquals(0, check(start + 32 * minute))
        assertEquals(2, backend.asked)
    }

    @Test
    fun `查询失败保留已有的，也算查过一次`() {
        store.addTicket(FeedbackStore.Ticket("T1", "有bug", "课表打不开", 1L))
        store.cacheReplies(replied)
        backend.answer = null
        assertEquals(1, check(start))
        assertEquals(1, check(start + minute))
        assertEquals(1, backend.asked)
        check(start - 60 * minute)
        assertEquals(2, backend.asked, "手机时间往回调过也照查")
    }
}
