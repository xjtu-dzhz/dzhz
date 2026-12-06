package com.xjtu.toolbox.card

import com.xjtu.toolbox.auth.SiteSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate

/** `:core` 的 [CampusCardSource] 在 Android 与桌面两侧的实现。 */
class AppCampusCardSource(
    site: SiteSession,
    /** 本端的宿主存储；`null` = 不缓存（桌面端）。见 [CampusCardStore]。 */
    private val store: CampusCardStore? = null,
    isCurrent: () -> Boolean = { true },
) : CampusCardSource {

    companion object {
        val demo: CampusCardSource = object : CampusCardSource {
            override suspend fun card() = com.xjtu.toolbox.demo.DummyStudent.cardInfo

            override suspend fun transactions(from: LocalDate, to: LocalDate, page: Int, pageSize: Int) =
                demoCardTransactions(from, to, page, pageSize)

            override suspend fun snapshot(from: LocalDate, to: LocalDate, accountId: String?): CampusCardSnapshot {
                val (_, transactions) = demoCardTransactions(from, to, 1, Int.MAX_VALUE)
                return CampusCardSnapshot(card(), transactions, rangeStart = from.toString(),
                    rangeEnd = to.toString(), transactionsComplete = true)
            }

            override suspend fun persistCard(card: CardInfo, accountId: String?) = Unit

            override suspend fun persist(card: CardInfo, transactions: List<Transaction>, from: LocalDate, to: LocalDate, accountId: String?) = Unit
        }
    }

    private val api = CampusCardApi(site, isCurrent)

    override suspend fun card(): CardInfo = withContext(Dispatchers.IO) { api.getCardInfo() }

    override suspend fun transactions(
        from: LocalDate,
        to: LocalDate,
        page: Int,
        pageSize: Int,
    ): Pair<Int, List<Transaction>> = withContext(Dispatchers.IO) {
        api.getTransactions(startDate = from, endDate = to, page = page, pageSize = pageSize)
    }

    /** 落盘的那份快照，裁到 [from]..[to]。 */
    override suspend fun snapshot(
        from: LocalDate,
        to: LocalDate,
        accountId: String?,
    ): CampusCardSnapshot? {
        // 演示模式（#843）：读演示快照，不碰真实账号的存储（读与合并都算泄露/污染）
        if (com.xjtu.toolbox.demo.DemoFlag.active) return demo.snapshot(from, to, accountId)
        val cache = store ?: return null
        val held = withContext(Dispatchers.IO) { cache.load(accountId) } ?: return null
        return held.copy(
            transactions = held.transactions.filter { tx ->
                val date = tx.time.take(10)
                date >= from.toString() && date <= to.toString()
            },
        )
    }

    /** 卡面那三个 key：余额先到先显示。 */
    override suspend fun persistCard(card: CardInfo, accountId: String?) {
        // 演示模式（#843）：吞写，不覆盖真实快照
        val session = com.xjtu.toolbox.demo.DemoFlag.session
        if (session.active) return
        val cache = store ?: return
        withContext(Dispatchers.IO) {
            if (com.xjtu.toolbox.demo.DemoFlag.session == session) cache.persistCard(card, accountId)
        }
    }

    /** 全部写回：首页/小组件那组 key（余额 + 卡名 + 时刻 + 今日三餐 + 近 30 天日均）再加快照。 */
    override suspend fun persist(
        card: CardInfo,
        transactions: List<Transaction>,
        from: LocalDate,
        to: LocalDate,
        accountId: String?,
    ) {
        // 演示模式（#843）：吞写，不把假流水与真实流水合并落盘
        val session = com.xjtu.toolbox.demo.DemoFlag.session
        if (session.active) return
        val cache = store ?: return
        withContext(Dispatchers.IO) {
            if (com.xjtu.toolbox.demo.DemoFlag.session == session) cache.persist(card, transactions, from, to, accountId)
        }
    }
}
