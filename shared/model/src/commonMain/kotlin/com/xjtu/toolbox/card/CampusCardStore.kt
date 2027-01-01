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
 * 已存的流水里，学校这次给的 [fetched]（查到 [to] 为止）管不到的。
 *
 * 从学校给的最早一笔起都以学校的为准：它会更正金额和说明，留着旧的就成了两笔。
 * 更早的可能是学校已经清掉的，只剩本机这一份，要留着；一笔都没给时全部留着。
 */
fun List<Transaction>.notCoveredBy(fetched: List<Transaction>, to: LocalDate): List<Transaction> {
    val oldest = fetched.minOfOrNull { it.time } ?: return this
    return filter { it.time < oldest || it.time.take(10) > to.toString() }
}

/**
 * 把 [from]..[to] 的整段流水并进已存的一份，卡面和余额更新时间不变。已存的哪些留下见 [notCoveredBy]。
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
    return copy(
        // 首页按「最新的在前」取最近几笔
        transactions = (transactions + this.transactions.notCoveredBy(transactions, to)).sortedWith(NEWEST_FIRST),
        rangeStart = minOf(from, held.start).toString(),
        rangeEnd = maxOf(to, held.endInclusive).toString(),
    )
}

/** 同一秒的几笔再按内容排，两台设备合出来的顺序才一样。 */
private val NEWEST_FIRST = compareByDescending<Transaction> { it.time }.thenByDescending { it.uniqueKey() }

/** 不含今天的旧区间：能把已存的那份往前接长才并，否则返回 null，不动已存的。 */
fun CampusCardSnapshot.extendedBack(
    transactions: List<Transaction>,
    from: LocalDate,
    to: LocalDate,
): CampusCardSnapshot? {
    val start = heldRange()?.start ?: return null
    return if (from < start && to >= start.minus(1, DateTimeUnit.DAY)) withTransactions(transactions, from, to) else null
}

/**
 * 两台设备各存的一份合成一份：卡面取较新的，流水取并集。和谁合谁无关，合过的再合一遍不变。
 * 分不清少的那笔是学校更正了还是这台没取到，所以都留着；下次从学校取到时以学校的为准。
 *
 * 两段接不上时留历史更早的那段：下次打开校园卡会从它的最后一天接着拉，中间和近期的都能补回来。
 */
fun CampusCardSnapshot.mergedWith(other: CampusCardSnapshot): CampusCardSnapshot {
    val newer = if (other.savedAt > savedAt) other else this
    val older = if (newer === this) other else this
    val newerRange = newer.heldRange()
    val olderRange = older.heldRange()
    val ledger = when {
        olderRange == null -> newer
        newerRange == null -> older
        else -> {
            val newerEndsLater = newerRange.endInclusive >= olderRange.endInclusive
            val (late, lateRange) = if (newerEndsLater) newer to newerRange else older to olderRange
            val (early, earlyRange) = if (newerEndsLater) older to olderRange else newer to newerRange
            when {
                lateRange.start <= earlyRange.endInclusive -> early.copy(
                    transactions = (late.transactions + early.transactions).distinctBy { it.uniqueKey() }.sortedWith(NEWEST_FIRST),
                    rangeStart = minOf(lateRange.start, earlyRange.start).toString(),
                    rangeEnd = lateRange.endInclusive.toString(),
                )
                else -> early
            }
        }
    }
    return ledger.copy(cardInfo = newer.cardInfo, savedAt = newer.savedAt)
}

/** 旧区间不能用来算今日消费和近 30 天日均，也不能覆盖首页和下次进屏所读的近期流水。 */
fun coversCurrentCardPeriod(to: LocalDate, today: LocalDate = com.xjtu.toolbox.util.todayOnCampus()) =
    to >= today
