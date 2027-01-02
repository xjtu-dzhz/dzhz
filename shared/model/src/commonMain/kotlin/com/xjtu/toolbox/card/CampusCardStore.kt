package com.xjtu.toolbox.card

import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.util.JournalClock
import kotlin.time.Clock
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
    val saved = runCatching { LocalDate.parse(rangeEnd) }.getOrNull() ?: return null
    // 手机时间调快时存的，会写成还没到的日子：只信到最后一笔，不然之后接不上的一截会当成已经有了
    val end = if (saved <= JournalClock.today()) saved
        else transactions.maxOfOrNull { it.time.take(10) }?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: start
    return if (start <= end) start..end else null
}

/** [from] 到 [to] 的流水都存着。存的最后一天当时还没过完，晚上的可能没有，所以得存到 [to] 之后。 */
fun CampusCardSnapshot.covers(from: LocalDate, to: LocalDate): Boolean = heldRange()?.let { it.start <= from && it.endInclusive > to } == true

/** 其中 [from] 到 [to] 的流水。 */
fun List<Transaction>.within(from: LocalDate, to: LocalDate): List<Transaction> = filter { it.time.take(10) in from.toString()..to.toString() }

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
 * 把 [from]..[to] 的整段流水并进已存的一份，卡面和余额更新时间不变。已存的哪些留下见 [notCoveredBy]，
 * 没留下的记进 [CampusCardSnapshot.replaced]。
 *
 * 两段接不上时只留新的：中间缺一截还当成整段都有，下次就不会去补。
 * 已存的最后一天当时还没过完，所以新的一段要从那天或更早取起才算接上。
 */
fun CampusCardSnapshot.withTransactions(
    transactions: List<Transaction>,
    from: LocalDate,
    to: LocalDate,
    now: Long = Clock.System.now().toEpochMilliseconds(),
): CampusCardSnapshot {
    val end = minOf(to, JournalClock.today())
    val held = heldRange()?.takeIf { from <= it.endInclusive && to >= it.start.minus(1, DateTimeUnit.DAY) }
        ?: return copy(
            transactions = transactions,
            rangeStart = from.toString(),
            rangeEnd = end.toString(),
            transactionsComplete = true,
        )
    val fetched = transactions.mapTo(HashSet()) { it.uniqueKey() }
    val kept = this.transactions.notCoveredBy(transactions, to)
    val dropped = this.transactions.map { it.uniqueKey() } - kept.mapTo(HashSet()) { it.uniqueKey() } - fetched
    return copy(
        // 首页按「最新的在前」取最近几笔
        transactions = (transactions + kept).sortedWith(NEWEST_FIRST),
        rangeStart = minOf(from, held.start).toString(),
        rangeEnd = maxOf(end, held.endInclusive).toString(),
        replaced = (
            replaced.mapValues { (key, was) -> if (!was.back && key in fetched) ReplacedAt(now, back = true) else was } +
                dropped.associateWith { ReplacedAt(now) }
            ).latest(),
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
 * 两台设备各存的一份合成一份：卡面取较新的，流水两边的都留，见 [unionWith]。和谁合谁无关，合过的再合一遍不变。
 *
 * 两段接不上时流水也都留着，区间只标更早的那段：下次打开校园卡会从它的最后一天接着拉，把中间补上。
 */
fun CampusCardSnapshot.mergedWith(other: CampusCardSnapshot): CampusCardSnapshot {
    // 同时存的再按内容比，两台设备才会选中同一份，不来回换
    val newer = maxOf(this, other, compareBy<CampusCardSnapshot>({ it.savedAt }, { it.cardInfo.toString() }))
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
            early.copy(
                transactions = early.unionWith(late),
                rangeStart = minOf(lateRange.start, earlyRange.start).toString(),
                rangeEnd = (if (lateRange.start <= earlyRange.endInclusive) lateRange else earlyRange).endInclusive.toString(),
                replaced = early.replacedWith(late),
            )
        }
    }
    return ledger.copy(cardInfo = newer.cardInfo, savedAt = newer.savedAt)
}

/** 两边的流水合在一起，哪台见过学校换掉了的那几笔就去掉。只有一边有、没说换掉的，可能是另一台没取到，留着。 */
private fun CampusCardSnapshot.unionWith(other: CampusCardSnapshot): List<Transaction> {
    val known = replacedWith(other)
    return (transactions + other.transactions).filter { known[it.uniqueKey()]?.back != false }.distinctBy { it.uniqueKey() }.sortedWith(NEWEST_FIRST)
}

/** 键以时间开头，按它排就是按时间。只留最近几百笔，更早的各台早就同步过了。 */
private fun Map<String, ReplacedAt>.latest(): Map<String, ReplacedAt> = entries.sortedBy { it.key }.takeLast(500).associate { it.key to it.value }

/** 两台说法不一时听后发现的；同时的当作还在，误删比多一笔更糟。 */
private fun CampusCardSnapshot.replacedWith(other: CampusCardSnapshot): Map<String, ReplacedAt> =
    (replaced.keys + other.replaced.keys).associateWith { key ->
        listOfNotNull(replaced[key], other.replaced[key]).maxWith(compareBy<ReplacedAt>({ it.at }, { it.back }))
    }.latest()

/** 旧区间不能用来算今日消费和近 30 天日均，也不能覆盖首页和下次进屏所读的近期流水。 */
fun coversCurrentCardPeriod(to: LocalDate, today: LocalDate = com.xjtu.toolbox.util.todayOnCampus()) =
    to >= today
