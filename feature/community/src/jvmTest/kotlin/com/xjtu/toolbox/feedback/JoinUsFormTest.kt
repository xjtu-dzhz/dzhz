package com.xjtu.toolbox.feedback

import com.xjtu.toolbox.platform.keyValueStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlinx.coroutines.runBlocking

/** 「加入我们」：正文的格式后台要认；联系方式只发给后端。 */
class JoinUsFormTest {
    private class Backend(private val down: Boolean = false) : FeedbackSource {
        var sent: List<String> = emptyList()
        override val isConfigured = true
        override suspend fun submit(ticket: String, category: String, content: String, contact: String, anonId: String, version: String?) {
            if (down) error("没有网络")
            sent = listOf(ticket, category, content, contact)
        }
        override suspend fun replies(tickets: List<String>): Map<String, FeedbackReply> = emptyMap()
        override suspend fun publicQa(): List<FeedbackPublicQa> = emptyList()
    }

    private val store = FeedbackStore("test_join_us").also { keyValueStore("test_join_us").clear() }

    @Test
    fun `正文按标题分段，没填的不写`() {
        assertEquals(
            "【想做什么】\n开发、设计、测试与翻译\n\n【自我介绍】\n大二，想写安卓\n\n【GitHub】\noctocat",
            joinUsContent(dev = true, mod = false, other = true, intro = " 大二，想写安卓\n", experience = " ", github = "@octocat "),
        )
    }

    @Test
    fun `发出去的记进我的反馈，联系方式不留在本机`() = runBlocking {
        val backend = Backend()
        val ticket = store.send(backend, FeedbackStore.JOIN_US, "【自我介绍】\n你好", contact = "qq 10000")
        assertEquals(listOf(ticket, "加入申请", "【自我介绍】\n你好", "qq 10000"), backend.sent)
        assertEquals(listOf(ticket), store.tickets().map { it.id })
        assertFalse("10000" in keyValueStore("test_join_us").getString("tickets").orEmpty())
        assertEquals(FeedbackStore.JOIN_US, FeedbackStore.normalizeCategory(store.tickets().single().category))
    }

    @Test
    fun `没发出去的不记`() {
        assertFailsWith<IllegalStateException> { runBlocking { store.send(Backend(down = true), FeedbackStore.JOIN_US, "你好") } }
        assertEquals(emptyList(), store.tickets())
    }
}
