package com.xjtu.toolbox.card

import com.xjtu.toolbox.account.AccountContext
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus

/** 校园卡的宿主存储缝 —— 把「写到哪里」从取数实现里切出来。 */
interface CampusCardStore {

    /** 上次落盘的那份快照，不裁（覆盖的区间与落盘时刻见 [CampusCardSnapshot.rangeStart] / `rangeEnd` / `savedAt`）；没有缓存返回 null。 */
    suspend fun load(accountId: String? = AccountContext.activeAccountId): CampusCardSnapshot?

    /** 只写「首页卡片与桌面小组件读的那组 key」（余额 / 卡名 / 落盘时刻）。 */
    suspend fun persistCard(
        card: CardInfo,
        accountId: String? = AccountContext.activeAccountId,
    )

    /** 先写那组 key（含今日三餐与近 30 天日均），再写「下次进屏要的那份快照」，覆盖 [from]..[to]。 */
    suspend fun persist(
        card: CardInfo,
        transactions: List<Transaction>,
        from: LocalDate,
        to: LocalDate,
        accountId: String? = AccountContext.activeAccountId,
    )

    /** 只并入流水、范围及其统计，保留已存卡面与余额更新时间。 */
    suspend fun persistTransactions(
        transactions: List<Transaction>,
        from: LocalDate,
        to: LocalDate,
        accountId: String? = AccountContext.activeAccountId,
    ) = Unit
}

/** 完整存着的流水从哪天到哪天；没存全或没存过是 null。 */
fun CampusCardSnapshot.heldRange(): ClosedRange<LocalDate>? {
    if (!transactionsComplete) return null
    val start = runCatching { LocalDate.parse(rangeStart) }.getOrNull() ?: return null
    val end = runCatching { LocalDate.parse(rangeEnd) }.getOrNull() ?: return null
    return if (start <= end) start..end else null
}

/**
 * 把 [from]..[to] 的整段流水并进已存的一份：这一段以新取的为准，段外存着的留下，卡面和余额更新时间不变。
 *
 * 两段接不上时只留新的：中间缺一截还当成整段都有，下次就不会去补。
 * 已存的最后一天当时还没过完，所以新的一段要从那天或更早取起才算接上。
 */
fun CampusCardSnapshot.withTransactions(
    transactions: List<Transaction>,
    from: LocalDate,
    to: LocalDate,
): CampusCardSnapshot {
    val held = heldRange()?.takeIf { from <= it.endInclusive && to >= it.start.minus(1, DateTimeUnit.DAY) }
        ?: return copy(
            transactions = transactions,
            rangeStart = from.toString(),
            rangeEnd = to.toString(),
            transactionsComplete = true,
        )
    val fetched = from.toString()..to.toString()
    return copy(
        // 首页按「最新的在前」取最近几笔
        transactions = (transactions + this.transactions.filter { it.time.take(10) !in fetched }).sortedByDescending { it.time },
        rangeStart = minOf(from, held.start).toString(),
        rangeEnd = maxOf(to, held.endInclusive).toString(),
    )
}

/** 不含今天的旧区间：能把已存的那份往前接长才并，否则返回 null，不动已存的。 */
fun CampusCardSnapshot.extendedBack(
    transactions: List<Transaction>,
    from: LocalDate,
    to: LocalDate,
): CampusCardSnapshot? {
    val start = heldRange()?.start ?: return null
    return if (from < start && to >= start.minus(1, DateTimeUnit.DAY)) withTransactions(transactions, from, to) else null
}

/** 旧区间不能用来算今日消费和近 30 天日均，也不能覆盖首页和下次进屏所读的近期流水。 */
fun coversCurrentCardPeriod(to: LocalDate, today: LocalDate = com.xjtu.toolbox.util.todayOnCampus()) =
    to >= today
