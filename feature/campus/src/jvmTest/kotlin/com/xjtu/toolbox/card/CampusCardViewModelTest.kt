package com.xjtu.toolbox.card

import androidx.lifecycle.SavedStateHandle
import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.hello.StudentEnrollment
import com.xjtu.toolbox.util.todayOnCampus
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus

/** 校园卡：页面上的范围只随流水一起换；余额、流水各自失败各自交代。 */
class CampusCardViewModelTest {

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `换范围失败：数据和范围都留在原来那段，菜单退回，常驻失败提示`() {
        val source = FakeCardSource()
        val vm = CampusCardViewModel(source, SavedStateHandle(), now = { 1_000L })
        vm.awaitIdle()
        assertEquals(TimeRange.ONE_MONTH, vm.shown?.kind)
        val before = vm.transactions
        assertEquals(1, before.size)

        source.failTransactions = true
        vm.selectRange(TimeRange.ONE_YEAR)
        vm.awaitIdle()

        assertEquals(TimeRange.ONE_MONTH, vm.shown?.kind, "流水没换，范围也不能换")
        assertEquals(TimeRange.ONE_MONTH, vm.timeRange, "菜单退回页面上那段")
        assertEquals(before, vm.transactions)
        assertEquals(1_000L, vm.shown?.updatedAt, "更新时间还是旧的那次")
        assertNotNull(vm.transactionsError)
        assertNull(vm.errorMessage)
        val message = runBlocking { withTimeout(5_000) { vm.events.first { it is CampusCardEvent.Message } } }
        assertTrue("失败" in (message as CampusCardEvent.Message).text)
    }

    @Test
    fun `余额成功、流水失败：余额照常显示，流水单独失败，不给整页错误`() {
        val source = FakeCardSource().apply { failTransactions = true }
        val vm = CampusCardViewModel(source, SavedStateHandle())
        vm.awaitIdle()

        assertEquals(88.5, vm.cardInfo?.balance)
        assertNull(vm.shown)
        assertNotNull(vm.transactionsError)
        assertNull(vm.errorMessage)
        assertEquals(1, source.persistedCards, "余额照样落盘")

        source.failTransactions = false
        vm.load(silent = true)
        vm.awaitIdle()
        assertNotNull(vm.shown)
        assertNull(vm.transactionsError)
    }

    @Test
    fun `换范围时只有余额失效：流水照常换上，菜单和内容对得上`() {
        val source = FakeCardSource()
        val vm = CampusCardViewModel(source, SavedStateHandle())
        vm.awaitIdle()
        source.cardExpired = true
        vm.selectRange(TimeRange.ONE_YEAR)
        vm.awaitIdle()

        assertEquals(TimeRange.ONE_YEAR, vm.timeRange)
        assertEquals(TimeRange.ONE_YEAR, vm.shown?.kind)
        runBlocking { withTimeout(5_000) { vm.events.first { it == CampusCardEvent.AuthExpired } } }
    }

    @Test
    fun `两样都失败且没有缓存：整页错误`() {
        val source = FakeCardSource().apply { failTransactions = true; failCard = true }
        val vm = CampusCardViewModel(source, SavedStateHandle())
        vm.awaitIdle()

        assertNotNull(vm.errorMessage)
        assertNull(vm.cardInfo)
    }

    @Test
    fun `卡面失败而流水成功时不把旧余额当作刚更新的余额写回`() {
        val source = FakeCardSource()
        var changes = 0
        val vm = CampusCardViewModel(source, SavedStateHandle(), onBalanceChanged = { changes++ })
        vm.awaitIdle()
        source.failCard = true
        source.amount = -9.5
        vm.load()
        vm.awaitIdle()

        assertEquals(88.5, vm.cardInfo?.balance)
        assertEquals(1, source.persistedCards)
        assertEquals(1, source.persistedSnapshots)
        assertEquals(-9.5, source.transactionsOnly?.single()?.amount)
        assertEquals(vm.range, source.transactionsRange)
        assertEquals(1, changes)
    }

    @Test
    fun `流水失败仍通知余额变化并保留选中的历史范围`() {
        val source = FakeCardSource()
        var changes = 0
        val vm = CampusCardViewModel(source, SavedStateHandle(), onBalanceChanged = { changes++ })
        vm.awaitIdle()
        vm.selectRange(TimeRange.THREE_MONTHS)
        vm.awaitIdle()
        source.failTransactions = true
        source.balance = 34.5
        vm.load()
        vm.awaitIdle()

        assertEquals(34.5, vm.cardInfo?.balance)
        assertEquals(TimeRange.THREE_MONTHS, vm.shown?.kind)
        assertEquals(3, changes)
    }

    @Test
    fun `请求期间切换后即使账号相同也不能发布原会话的余额`() {
        val initial = AccountContext.switchEpoch
        val pending = CompletableDeferred<Unit>()
        try {
            val source = FakeCardSource().apply { waitForCard = pending }
            val vm = CampusCardViewModel(source, SavedStateHandle())
            AccountContext.advanceSwitchEpoch()
            pending.complete(Unit)
            vm.awaitIdle()
            assertNull(vm.cardInfo)
            assertEquals(0, source.persistedCards)
            assertEquals(0, source.persistedSnapshots)
            assertNull(source.transactionsOnly)
        } finally {
            AccountContext.switchEpoch = initial
        }
    }

    @Test
    fun `范围变大只补更早的那段，已有的不重拉`() {
        val source = LedgerSource()
        val vm = CampusCardViewModel(source, SavedStateHandle())
        vm.awaitIdle()
        val heldStart = vm.range.first
        source.asked.clear()

        vm.selectRange(TimeRange.ONE_YEAR)
        vm.awaitIdle()

        val (start, end) = vm.range
        assertEquals(source.between(start, end), vm.transactions, "整段都在，不缺不重")
        assertTrue(source.asked.none { it.first < heldStart && it.second >= heldStart }, "更早的那段不该把已有的再带上：${source.asked}")
        assertTrue(source.asked.count { it.second == end } <= 2, "已有的那段接上就停")
    }

    @Test
    fun `看过长范围再看短的，长的仍留着`() {
        val source = LedgerSource()
        val vm = CampusCardViewModel(source, SavedStateHandle())
        vm.awaitIdle()
        vm.selectRange(TimeRange.ONE_YEAR)
        vm.awaitIdle()
        vm.selectRange(TimeRange.ONE_MONTH)
        vm.awaitIdle()
        assertEquals(source.between(vm.range.first, vm.range.second), vm.transactions, "页面只显示选的那段")
        source.asked.clear()

        vm.selectRange(TimeRange.ONE_YEAR)
        vm.awaitIdle()

        assertEquals(source.between(vm.range.first, vm.range.second), vm.transactions)
        assertTrue(source.asked.size <= 2, "一年的流水都在本机，只查最新的：${source.asked}")
    }

    @Test
    fun `隔了很久才打开：补上中间那段，以前存的不丢`() {
        val source = LedgerSource()
        val longAgo = todayOnCampus().minus(300, DateTimeUnit.DAY)
        source.hold(longAgo, todayOnCampus().minus(70, DateTimeUnit.DAY))
        val vm = CampusCardViewModel(source, SavedStateHandle())
        vm.awaitIdle()

        assertEquals(source.between(vm.range.first, vm.range.second), vm.transactions, "页面只显示选的那段")
        val kept = assertNotNull(source.held)
        assertEquals(longAgo.toString(), kept.rangeStart)
        assertEquals(source.between(longAgo, todayOnCampus()), kept.transactions, "从最早存的到今天，一天不缺")
    }

    @Test
    fun `离线终端晚传、排在几页之后的流水刷新后也能补上`() {
        val source = LedgerSource()
        val vm = CampusCardViewModel(source, SavedStateHandle())
        vm.awaitIdle()
        vm.selectRange(TimeRange.ONE_YEAR)
        vm.awaitIdle()
        val late = Transaction(time = "${todayOnCampus().minus(200, DateTimeUnit.DAY)} 07:30:00", amount = -3.0, description = "晚传（假）")
        source.upstream += late
        vm.load()
        vm.awaitIdle()
        assertEquals(1, vm.transactions.count { it == late })
        assertEquals(source.between(vm.range.first, vm.range.second), vm.transactions)
    }

    @Test
    fun `学校更正过的一笔只留更正后的`() {
        val source = LedgerSource()
        val vm = CampusCardViewModel(source, SavedStateHandle())
        vm.awaitIdle()
        val corrected = source.upstream[1].copy(amount = -5.0)
        source.upstream[1] = corrected
        vm.load()
        vm.awaitIdle()
        assertEquals(listOf(corrected), vm.transactions.filter { it.time == corrected.time })
        assertEquals(source.between(vm.range.first, vm.range.second), source.held?.transactions)
    }

    @Test
    fun `更正的一笔正好是取到的最后一笔，也不留成两笔`() {
        val source = LedgerSource()
        val vm = CampusCardViewModel(source, SavedStateHandle())
        vm.awaitIdle()
        vm.selectRange(TimeRange.ONE_YEAR)
        vm.awaitIdle()
        // 一页五十条，头一页就接上了，再多拉一页：第一百条正好是最后取到的
        source.upstream[99] = source.upstream[99].copy(amount = -5.0)
        vm.load()
        vm.awaitIdle()
        assertEquals(source.between(vm.range.first, vm.range.second), vm.transactions)
    }

    @Test
    fun `两台设备的接不上：后一段不当成已经接上，中间的补回来`() {
        val source = LedgerSource()
        val today = todayOnCampus()
        fun ago(days: Int) = today.minus(days, DateTimeUnit.DAY)
        source.holdApart(ago(300) to ago(200), ago(60) to ago(1))
        val vm = CampusCardViewModel(source, SavedStateHandle())
        vm.awaitIdle()
        vm.selectRange(TimeRange.ONE_YEAR)
        vm.awaitIdle()
        assertEquals(source.between(vm.range.first, vm.range.second), vm.transactions, "中间缺的也要有")
    }

    /** 首页只要近三十天的，也得从存着的最后一天接起，不然一存就把以前的换掉。 */
    @Test
    fun `首页很久没刷新过，取近三十天也不丢以前存的`() = runBlocking {
        val source = LedgerSource()
        val today = todayOnCampus()
        val longAgo = today.minus(300, DateTimeUnit.DAY)
        source.hold(longAgo, today.minus(70, DateTimeUnit.DAY))
        val (fetched, since) = source.fetchLedger(today.minus(29, DateTimeUnit.DAY), today, null)
        source.persist(CardInfo(), fetched, since, today, null)
        assertEquals(longAgo.toString(), source.held?.rangeStart)
        assertEquals(source.between(longAgo, today), source.held?.transactions)
    }

    @Test
    fun `札记和小岱要用的流水先读存着的，缺的补回同一份`() = runBlocking {
        val source = LedgerSource()
        val today = todayOnCampus()
        fun ago(days: Int) = today.minus(days, DateTimeUnit.DAY)
        source.hold(ago(60), today)
        assertEquals(source.between(ago(200), ago(90)), source.ledger(ago(200), ago(90), null) { true })
        assertEquals(source.between(ago(200), today), source.held?.transactions, "补到的存了回去")
        source.asked.clear()
        source.ledger(ago(200), ago(90), null) { true }
        assertTrue(source.asked.size <= 2, "第二次只看有没有新的：${source.asked}")
    }

    @Test
    fun `取的途中切了账号，不存进原来那份`() = runBlocking {
        val source = LedgerSource()
        val today = todayOnCampus()
        source.hold(today.minus(60, DateTimeUnit.DAY), today)
        val before = source.held
        source.ledger(today.minus(200, DateTimeUnit.DAY), today, null) { false }
        assertEquals(before, source.held)
    }

    @Test
    fun `八月报到的新生，休学过的，流水都从更早存起`() {
        assertTrue(StudentEnrollment(2024, 4).keepCardSince <= LocalDate(2024, 8, 1))
        assertTrue(StudentEnrollment(2024, 4).keepCardSince <= LocalDate(2023, 8, 15), "休学一年，年级记成了下一届")
    }

    @Test
    fun `学校清掉的旧流水，本机存着的还在`() {
        val source = LedgerSource()
        val vm = CampusCardViewModel(source, SavedStateHandle())
        vm.awaitIdle()
        vm.selectRange(TimeRange.ONE_YEAR)
        vm.awaitIdle()
        val before = vm.transactions
        source.upstream.removeAll { it.time.take(10) < todayOnCampus().minus(100, DateTimeUnit.DAY).toString() }
        vm.load()
        vm.awaitIdle()
        assertEquals(before, vm.transactions)
        assertEquals(before, source.held?.transactions)
    }

    @Test
    fun `打开一次就把入学以来的流水都存下，页面仍只显示选的那段`() {
        val source = LedgerSource()
        val enrolledOn = todayOnCampus().minus(380, DateTimeUnit.DAY)
        val vm = CampusCardViewModel(source, SavedStateHandle(), keepSince = enrolledOn)
        vm.awaitIdle()
        runBlocking { withTimeout(5_000) { while (source.held?.rangeStart != enrolledOn.toString()) kotlinx.coroutines.delay(10) } }
        assertEquals(source.between(enrolledOn, todayOnCampus()), source.held?.transactions, "不缺不重")
        assertEquals(source.between(vm.range.first, vm.range.second), vm.transactions)

        source.asked.clear()
        vm.load()
        vm.awaitIdle()
        assertTrue(source.asked.all { it.second == vm.range.second }, "存过的不再去取：${source.asked}")
    }

    @Test
    fun `长范围的选项跟着入学时间走，到学制为止`() {
        val today = LocalDate(2027, 1, 2)
        assertEquals(1, StudentEnrollment(2026, 4).cardRangeYears(today), "大一没有更早的流水")
        assertEquals(3, StudentEnrollment(2024, 4).cardRangeYears(today))
        assertEquals(4, StudentEnrollment(2023, 4).cardRangeYears(today))
        assertEquals(4, StudentEnrollment(2019, 8).cardRangeYears(today), "学制更长也只给到四年")
        assertEquals(3, StudentEnrollment(2022, 3).cardRangeYears(today), "三年制到三年为止")
        assertEquals(
            listOf(TimeRange.ONE_MONTH, TimeRange.THREE_MONTHS, TimeRange.SIX_MONTHS, TimeRange.ONE_YEAR, TimeRange.TWO_YEARS),
            TimeRange.within(2),
        )
        assertEquals(TimeRange.ONE_YEAR, TimeRange.within(1).last(), "没有学籍信息时和以前一样")
    }

    @Test
    fun pageKeysSeparateAccountsAndNewSessions() {
        val first = CardPageOwner("A", 1L)
        assertEquals(first.key, CardPageOwner("A", 1L).key)
        assertNotEquals(first.key, CardPageOwner("B", 1L).key)
        assertNotEquals(first.key, CardPageOwner("A", 3L).key)
    }

    private fun CampusCardViewModel.awaitIdle() = runBlocking {
        withTimeout(5_000) {
            // 统计在 Dispatchers.Default 上算，等它落回来
            while (isLoading || isReloadingRange) kotlinx.coroutines.delay(10)
        }
    }

    private class FakeExpired : RuntimeException("登录态已失效"), com.xjtu.toolbox.error.SessionExpiredFailure

    /** 每天一笔、共 400 天的上游，落盘用和各端相同的合并规则。[asked] 记下每次查的区间。 */
    private class LedgerSource : CampusCardSource {
        val upstream = java.util.concurrent.CopyOnWriteArrayList(
            (0 until 400).map { Transaction(time = "${todayOnCampus().minus(it, DateTimeUnit.DAY)} 12:00:00", amount = -8.0, description = "食堂（假）") },
        )
        val asked = java.util.concurrent.CopyOnWriteArrayList<Pair<LocalDate, LocalDate>>()
        @Volatile var held: CampusCardSnapshot? = null
            private set

        fun hold(from: LocalDate, to: LocalDate) {
            held = CampusCardSnapshot(CardInfo()).withTransactions(between(from, to), from, to)
        }

        /** 两台设备各存一段，中间没人取过。 */
        fun holdApart(early: Pair<LocalDate, LocalDate>, late: Pair<LocalDate, LocalDate>) {
            fun part(range: Pair<LocalDate, LocalDate>) =
                CampusCardSnapshot(CardInfo()).withTransactions(between(range.first, range.second), range.first, range.second)
            held = part(early).mergedWith(part(late))
        }

        fun between(from: LocalDate, to: LocalDate) =
            upstream.filter { it.time.take(10) in from.toString()..to.toString() }.sortedByDescending { it.time }

        override suspend fun card() = CardInfo(name = "示例同学（假）", balance = 88.5)

        override suspend fun transactions(from: LocalDate, to: LocalDate, page: Int, pageSize: Int): Pair<Int, List<Transaction>> {
            asked += from to to
            val all = between(from, to)
            return all.size to all.drop((page - 1) * pageSize).take(pageSize)
        }

        override suspend fun snapshot(from: LocalDate, to: LocalDate, accountId: String?) = held?.let { snapshot ->
            snapshot.copy(transactions = snapshot.transactions.filter { it.time.take(10) in from.toString()..to.toString() })
        }

        override suspend fun persistCard(card: CardInfo, accountId: String?) = Unit

        override suspend fun persist(card: CardInfo, transactions: List<Transaction>, from: LocalDate, to: LocalDate, accountId: String?) {
            held = (held ?: CampusCardSnapshot(card)).withTransactions(transactions, from, to)
        }

        override suspend fun persistTransactions(transactions: List<Transaction>, from: LocalDate, to: LocalDate, accountId: String?) {
            held = if (coversCurrentCardPeriod(to)) held?.withTransactions(transactions, from, to) else held?.extendedBack(transactions, from, to) ?: held
        }
    }

    private class FakeCardSource : CampusCardSource {
        @Volatile var failTransactions = false
        @Volatile var failCard = false
        @Volatile var cardExpired = false
        @Volatile var persistedCards = 0
        @Volatile var persistedSnapshots = 0
        @Volatile var transactionsOnly: List<Transaction>? = null
        @Volatile var transactionsRange: Pair<LocalDate, LocalDate>? = null
        @Volatile var amount = -12.0
        @Volatile var balance = 88.5
        var waitForCard: CompletableDeferred<Unit>? = null

        override suspend fun card(): CardInfo {
            waitForCard?.await()
            if (failCard) throw java.io.IOException("卡服务超时（假）")
            if (cardExpired) throw FakeExpired()
            return CardInfo(name = "示例同学（假）", balance = balance)
        }

        override suspend fun transactions(from: LocalDate, to: LocalDate, page: Int, pageSize: Int): Pair<Int, List<Transaction>> {
            if (failTransactions) throw java.io.IOException("流水服务超时（假）")
            val day = todayOnCampus()
            return 1 to listOf(Transaction(time = "$day 12:00:00", merchant = "一食堂（假）", amount = amount, type = "消费"))
        }

        override suspend fun snapshot(from: LocalDate, to: LocalDate, accountId: String?): CampusCardSnapshot? = null

        override suspend fun persistCard(card: CardInfo, accountId: String?) {
            persistedCards++
        }

        override suspend fun persist(card: CardInfo, transactions: List<Transaction>, from: LocalDate, to: LocalDate, accountId: String?) {
            persistedSnapshots++
        }

        override suspend fun persistTransactions(
            transactions: List<Transaction>,
            from: LocalDate,
            to: LocalDate,
            accountId: String?,
        ) {
            transactionsOnly = transactions
            transactionsRange = Pair(from, to)
        }
    }
}
