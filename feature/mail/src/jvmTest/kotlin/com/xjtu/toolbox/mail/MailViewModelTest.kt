package com.xjtu.toolbox.mail

import io.github.xjtudzhz.email.client.MailException
import io.github.xjtudzhz.email.coremail.MailQuery
import io.github.xjtudzhz.email.coremail.MailSendOutcome
import io.github.xjtudzhz.email.mime.MailDraft
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain

@OptIn(ExperimentalCoroutinesApi::class)
class MailViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @BeforeTest fun setUp() = Dispatchers.setMain(dispatcher)
    @AfterTest fun tearDown() = Dispatchers.resetMain()

    private class Accounts(var saved: MailAccount? = null) : MailAccountStore {
        override fun load() = saved
        override fun save(account: MailAccount) { saved = account }
        override fun clear() { saved = null }
    }

    private open class Mail(private val demo: DemoSchoolMail = DemoSchoolMail()) : SchoolMail by demo {
        var sends = 0
        val queries = mutableListOf<MailQuery>()
        override suspend fun page(query: MailQuery) = demo.page(query).also { queries += query }
        override suspend fun send(draft: MailDraft): MailSendOutcome { sends++; return MailSendOutcome.Unknown }
    }

    @Test fun `验证没通过就不保存专用密码`() = runTest(dispatcher) {
        val accounts = Accounts()
        val vm = MailViewModel(accounts, connect = { object : Mail() { override suspend fun verify() = throw MailException.Authentication() } })
        vm.bind("student", "wrong")
        advanceUntilIdle()
        assertFalse(vm.bound)
        assertNull(accounts.saved)
        assertNotNull(vm.bindError)
    }

    @Test fun `绑定后保存完整地址，解绑时清掉`() = runTest(dispatcher) {
        val accounts = Accounts()
        val vm = MailViewModel(accounts, connect = { Mail() })
        vm.bind("student", " secret ")
        advanceUntilIdle()
        assertTrue(vm.bound)
        assertEquals("student@stu.xjtu.edu.cn", accounts.saved?.address)
        assertEquals("secret", accounts.saved?.password)
        assertEquals(3, vm.items.size)
        vm.unbind()
        assertFalse(vm.bound)
        assertNull(accounts.saved)
        assertTrue(vm.items.isEmpty())
    }

    @Test fun `打开未读邮件后列表和未读数一起更新`() = runTest(dispatcher) {
        val vm = MailViewModel(null, connect = { Mail() }, demo = Mail())
        advanceUntilIdle()
        assertEquals(1, vm.unread)
        vm.open(vm.items.first { !it.seen })
        advanceUntilIdle()
        assertEquals(0, vm.unread)
        assertTrue(vm.items.all { it.seen })
        assertTrue(vm.opened!!.seen)
        assertEquals("预约的图书已到馆", vm.content?.message?.subject)
    }

    @Test fun `连续输入只搜最后一次`() = runTest(dispatcher) {
        val mail = Mail()
        val vm = MailViewModel(null, connect = { mail }, demo = mail)
        advanceUntilIdle()
        mail.queries.clear()
        vm.search("作"); vm.search("作业")
        advanceUntilIdle()
        assertEquals(listOf<String?>("作业"), mail.queries.map { it.keyword })
        assertEquals(1, vm.items.size)
    }

    @Test fun `发信结果不明时只提交一次，由页面拦住重发`() = runTest(dispatcher) {
        val mail = Mail()
        val vm = MailViewModel(null, connect = { mail }, demo = mail)
        val state = MailComposeState(to = "a@example.com", subject = "你好")
        var outcome: MailSendOutcome? = null
        vm.send(assertNotNull(state.draft("me@example.com", sending = true))) { outcome = it }
        advanceUntilIdle()
        assertEquals(MailSendOutcome.Unknown, outcome)
        assertEquals(1, mail.sends)
    }

    @Test fun `写了内容离开前要问，存草稿不要求收件人`() {
        val state = MailComposeState()
        assertTrue(state.requestLeave())
        state.body = "写到一半"
        assertFalse(state.requestLeave())
        assertTrue(state.askingToSave)
        assertNull(state.draft("me@example.com", sending = true))
        assertNotNull(state.error)
        assertNotNull(state.draft("me@example.com", sending = false))
        state.to = "不是地址"
        assertNull(state.draft("me@example.com", sending = false))
    }
}
