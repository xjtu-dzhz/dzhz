package com.xjtu.toolbox.card

import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.util.todayOnCampus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus

/** 校园卡的取数端口：屏与 ViewModel 都在 `:core`，两端各自填同一批字段。 */
interface CampusCardSource {

    /** 将一次详情刷新中的并发读取和写回绑定到同一代次。无并发缓存的实现可以复用自身。 */
    fun forRefresh(): CampusCardSource = this

    /** 卡面信息（余额、待入账、挂失/冻结、卡类型）。 */
    suspend fun card(): CardInfo

    /** [from]..[to] 的流水按页取：[page] 从 1 开始，返回 (服务端总数, 当页流水)。 */
    suspend fun transactions(
        from: LocalDate,
        to: LocalDate,
        page: Int = 1,
        pageSize: Int = 50,
    ): Pair<Int, List<Transaction>>

    /** 上次落盘的那份快照（余额 + 今日消费 + 落盘时间），已裁到 [from]..[to]；没有缓存返回 null。 */
    suspend fun snapshot(
        from: LocalDate,
        to: LocalDate,
        accountId: String? = AccountContext.activeAccountId,
    ): CampusCardSnapshot?

    /** 只把卡面写回首页卡片与桌面小组件读的那组 key（余额 / 卡名 / 落盘时刻）。 */
    suspend fun persistCard(
        card: CardInfo,
        accountId: String? = AccountContext.activeAccountId,
    )

    /** 把这次取到的数据写回：[card] + [transactions] 覆盖 [from]..[to]。 */
    suspend fun persist(
        card: CardInfo,
        transactions: List<Transaction>,
        from: LocalDate,
        to: LocalDate,
        accountId: String? = AccountContext.activeAccountId,
    )

    /** 余额请求失败时只更新流水及其统计。没有本地存储的端无需处理。 */
    suspend fun persistTransactions(
        transactions: List<Transaction>,
        from: LocalDate,
        to: LocalDate,
        accountId: String? = AccountContext.activeAccountId,
    ) = Unit
}

/** 按服务端总数拉全部分页。 */
suspend fun CampusCardSource.allTransactions(
    startDate: LocalDate,
    endDate: LocalDate,
    maxPages: Int = 80,
    pageSize: Int = 50,
    allowIncomplete: Boolean = false,
): List<Transaction> {
    if (maxPages <= 0 || pageSize <= 0) {
        throw RuntimeException("查询校园卡流水的分页参数必须为正数")
    }
    val (total, firstPage) = transactions(startDate, endDate, 1, pageSize)
    if (total == 0) return emptyList()
    if (firstPage.isEmpty()) {
        if (allowIncomplete) return emptyList()
        throw RuntimeException("查询校园卡流水返回了残缺流水数据")
    }

    val records = firstPage.toMutableList()
    val seenPages = mutableSetOf(pageSignature(firstPage))
    val computedPages = maxOf(1, (total + pageSize - 1) / pageSize)
    val totalPages = minOf(computedPages, maxPages)
    if (records.size > total) {
        throw RuntimeException("查询校园卡流水返回的流水记录超过总数")
    }
    if (records.size == total) return records
    if (totalPages <= 1) {
        if (allowIncomplete) return records
        throw RuntimeException("查询校园卡流水返回了残缺流水数据")
    }

    // 其余分页最多 3 路并发，每页 45 秒超时
    val pageDispatcher = Dispatchers.Default.limitedParallelism(3)
    val gate = Semaphore(3)
    coroutineScope {
        val pages = (2..totalPages).map { page ->
            page to async(pageDispatcher) { gate.withPermit { withTimeout(45_000) { transactions(startDate, endDate, page, pageSize) } } }
        }
        for ((page, deferred) in pages) {
            val (pageTotal, batch) = try {
                deferred.await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw RuntimeException("查询校园卡流水第${page}页失败，请检查网络后重试", e)
            }
            if (pageTotal != total) {
                throw RuntimeException("查询校园卡流水返回的总数在分页过程中发生变化")
            }
            if (batch.isNotEmpty()) {
                val signature = pageSignature(batch)
                if (!seenPages.add(signature)) {
                    throw RuntimeException("查询校园卡流水返回了重复分页数据")
                }
                records += batch
            }
            if (records.size > total) {
                throw RuntimeException("查询校园卡流水返回的流水记录超过总数")
            }
        }
    }
    if (records.size == total) return records
    if (allowIncomplete) return records
    throw RuntimeException("查询校园卡流水返回了残缺流水数据")
}

/**
 * 只拉本机没有的：存着的那段从最新往回拉，接上为止；比存着的更早的那段另外拉全。
 * 本机没有这段范围里的流水时整段拉；很久没打开、和存着的隔了一截时，从存着的最后一天拉起，
 * 免得接不上、把以前存的丢掉。要存流水的地方都用它，别只拉最近一段就存。返回流水和实际从哪天拉起（可能早于 [start]）。
 */
suspend fun CampusCardSource.fetchLedger(start: LocalDate, end: LocalDate, accountId: String?): Pair<List<Transaction>, LocalDate> {
    // 旧版本最多缓存 12 页，却标记整段已覆盖；没标完整的（见 heldRange）整段重拉，修复这类旧缓存。
    val cached = snapshot(start, end, accountId)
    val held = cached?.heldRange()
    if (held != null && held.endInclusive < start && coversCurrentCardPeriod(end)) {
        return allTransactions(held.endInclusive, end, maxPages = 400) to held.endInclusive
    }
    if (cached == null || held == null || cached.transactions.isEmpty()) return allTransactions(start, end, maxPages = 400) to start
    val heldStart = held.start
    val from = maxOf(start, heldStart)
    val kept = cached.transactions
    // 两台设备的接不上时，存着的那段之后还有另一段，中间缺着：碰到它不能停，要一直拉到存着的那段
    val known = kept.filter { it.time.take(10) <= held.endInclusive.toString() }.mapTo(HashSet()) { it.uniqueKey() }
    var total = 0
    val fresh = transactionsUntilKnown(from, end, maxPages = 400, onTotal = { total = it }) { it.uniqueKey() in known }
    val freshKeys = fresh.mapTo(HashSet()) { it.uniqueKey() }
    val oldest = fresh.minOfOrNull { it.time }
    var recent = fresh.distinctBy { it.uniqueKey() } + kept.filter { oldest == null || it.time < oldest }
    // 取到的最后一秒和存着的对不上：可能学校更正了，也可能这一秒有几笔、只取到一部分
    val unsure = kept.any { it.time == oldest && it.uniqueKey() !in freshKeys }
    // 服务端的条数比手里的多：离线终端晚传的一笔排在很后面，没拉到。两种都整段重对一遍
    if (unsure || recent.count { it.time.take(10) in from.toString()..end.toString() } < total) {
        val all = allTransactions(from, end, maxPages = 400)
        recent = all + kept.notCoveredBy(all, end)
    }
    val older = if (start < heldStart) allTransactions(start, heldStart.minus(1, DateTimeUnit.DAY), maxPages = 400) else emptyList()
    return (recent + older).sortedByDescending { it.time } to start
}

/**
 * 要用 [from] 到 [to] 的流水都走这里：存着的直接用，缺的从学校补上，也存回同一份。
 * 本机没有存着的（电脑、网页、还没打开过校园卡）就只取这一段。
 */
suspend fun CampusCardSource.ledger(
    from: LocalDate,
    to: LocalDate,
    accountId: String?,
    today: LocalDate = todayOnCampus(),
    /** 取的途中切了账号，取到的可能是别人的，不能存进 [accountId] 那份。 */
    isCurrent: () -> Boolean,
): List<Transaction> {
    if (snapshot(from, to, accountId)?.heldRange() == null) return allTransactions(from, to, maxPages = 400)
    val (fetched, since) = fetchLedger(from, today, accountId)
    if (isCurrent()) persistTransactions(fetched, since, today, accountId)
    return fetched.within(from, to)
}

/** 从第 1 页往后拉，拉到某页里出现 [isKnown] 的流水为止。[onTotal] 收到服务端说的这段总条数。 */
suspend fun CampusCardSource.transactionsUntilKnown(
    startDate: LocalDate,
    endDate: LocalDate,
    maxPages: Int,
    pageSize: Int = 50,
    onTotal: (Int) -> Unit = {},
    isKnown: (Transaction) -> Boolean,
): List<Transaction> {
    val records = mutableListOf<Transaction>()
    val seenPages = mutableSetOf<String>()
    // 碰到已知记录后再多拉一页：离线终端晚上传的流水按交易时间排在已知记录之后，只拉到第一条已知就停会永远漏掉
    var extra = -1
    for (page in 1..maxPages) {
        val (total, batch) = transactions(startDate, endDate, page, pageSize)
        onTotal(total)
        if (batch.isEmpty() && records.size < total) throw RuntimeException("查询校园卡流水返回了残缺流水数据")
        if (batch.isNotEmpty() && !seenPages.add(pageSignature(batch))) throw RuntimeException("查询校园卡流水返回了重复分页数据")
        records += batch
        if (records.size >= total) return records
        if (extra < 0 && batch.any(isKnown)) extra = EXTRA_PAGES_AFTER_KNOWN
        else if (extra > 0) extra--
        if (extra == 0) return records
    }
    throw RuntimeException("校园卡流水较多，尚未拉取完整，请缩小日期范围后重试")
}

/** 碰到已知记录后多拉几页（见 [transactionsUntilKnown]）。 */
private const val EXTRA_PAGES_AFTER_KNOWN = 1

private fun pageSignature(batch: List<Transaction>): String = batch.joinToString("\n") { it.uniqueKey() }
