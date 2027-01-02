package com.xjtu.toolbox.inbox

import com.xjtu.toolbox.error.AuthenticationCancelled
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.test.runTest

class InboxRefreshTest {
    private class Cancelled : RuntimeException("已取消验证"), AuthenticationCancelled

    private class Source(private val failure: Exception?) : InboxSource {
        var localRequeries = 0
        override suspend fun refresh(account: String?) { failure?.let { throw it } }
        override fun isDue(account: String?, now: Long) = true
        val rechecked = mutableListOf<String>()
        override suspend fun recheck(category: String, account: String?) { rechecked += category }
        override suspend fun afterRefresh(data: InboxData) { localRequeries++ }
    }

    @Test
    fun `学校那几路失败照样补拉，用户取消了登录验证就不补拉`() = runTest {
        val broken = Source(IllegalStateException("HTTP 502"))
        assertFailsWith<IllegalStateException> { broken.refreshWithLocal("a", InboxData()) }
        assertEquals(1, broken.localRequeries)

        val cancelled = Source(Cancelled())
        assertFailsWith<Cancelled> { cancelled.refreshWithLocal("a", InboxData()) }
        assertEquals(0, cancelled.localRequeries)
    }

    /** 回来时的页面可能是新建的，用的也是另一个来源对象。 */
    @Test
    fun `点开待办再回来，重查那一类，只查一次`() = runTest {
        OpenedTodo.category = InboxCategories.LMS
        val back = Source(null)
        OpenedTodo.recheck(back, "a")
        OpenedTodo.recheck(back, "a")
        assertEquals(listOf(InboxCategories.LMS), back.rechecked)
    }
}
