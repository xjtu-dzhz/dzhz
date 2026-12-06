package com.xjtu.toolbox.card

import com.xjtu.toolbox.demo.DemoFlag
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.error.FriendlyError
import com.xjtu.toolbox.error.SessionExpiredFailure
import com.xjtu.toolbox.util.todayOnCampus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.number
import kotlinx.datetime.yearMonth

internal enum class TimeRange(val label: String, val months: Int?) {
    ONE_MONTH("1个月", 1),
    THREE_MONTHS("3个月", 3),
    SIX_MONTHS("半年", 6),
    ONE_YEAR("1年", 12),
    CUSTOM("自定义", null);

    fun resolve(customStart: LocalDate, customEnd: LocalDate): Pair<LocalDate, LocalDate> {
        // `java.time` 的 `LocalDate.now().minusMonths(n)` → kotlinx-datetime 的
        // `todayOnCampus().minus(n, DateTimeUnit.MONTH)`（按学校时区的今天、日历减法）
        if (this == CUSTOM) return if (customStart > customEnd) customEnd to customStart else customStart to customEnd
        val today = todayOnCampus()
        return today.minus(months ?: 1, DateTimeUnit.MONTH) to today
    }
}

/**
 * 「自定义」子菜单里的常用区间。学期按学年对半分（9–2 月秋季、3–8 月春季）：
 * 假期不刷卡，多算进来的几周不影响统计。
 */
internal fun quickRanges(today: LocalDate): List<Pair<String, Pair<LocalDate, LocalDate>>> {
    val month = today.yearMonth
    val last = month.minus(1, DateTimeUnit.MONTH)
    val m = today.month.number
    val termStart = when {
        m >= 9 -> LocalDate(today.year, 9, 1)
        m <= 2 -> LocalDate(today.year - 1, 9, 1)
        else -> LocalDate(today.year, 3, 1)
    }
    return listOf(
        "本月" to (month.firstDay to today),
        "上月" to (last.firstDay to last.lastDay),
        "本学期" to (termStart to today),
        "上学期" to (termStart.minus(6, DateTimeUnit.MONTH) to termStart.minus(1, DateTimeUnit.DAY)),
    )
}

/** 按当前流水算出的各项统计；流水一变整份重算。 */
internal data class CardStats(
    val monthly: List<MonthlyStats> = emptyList(),
    val categories: Map<String, Double> = emptyMap(),
    /** 餐饮内部的主食构成：顶层分类里餐饮常年 95%+，真正能看出差别的是这一层。 */
    val food: Map<String, Double> = emptyMap(),
    val mealTimes: Map<String, MealTimeStats> = emptyMap(),
    val activeDays: Int = 0,
    val hourly: List<Int> = emptyList(),
    /** 近 30 天在校日均，「约够几天」用。 */
    val dailyRate: Double? = null,
    val weekdayWeekend: Pair<DayTypeStats, DayTypeStats>? = null,
    /** 干饭人账单，按当前选的时间范围算。 */
    val mealReport: MealReport? = null,
    /** 吃饭画像标签，见 [CampusCardAnalysis.personaTags]。 */
    val tags: List<Pair<String, String>> = emptyList(),
)

internal sealed interface CampusCardEvent {
    data object AuthExpired : CampusCardEvent
    /** 余额和今日消费已落盘，首页要重读。 */
    data object CacheUpdated : CampusCardEvent
    data class Message(val text: String, val long: Boolean = false) : CampusCardEvent
}

/** 校园卡的 ViewModel。 */
internal class CampusCardViewModel(
    /** 本端的取数 + 落盘实现（Android = `AppCampusCardSource`，Web = `CampusCardNetApi`）。 */
    private val source: CampusCardSource,
    private val saved: SavedStateHandle,
    /** 见类 KDoc：Android = 刷新桌面小组件；Web = 空。 */
    private val onBalanceChanged: () -> Unit = {},
) : ViewModel() {
    private val eventChannel = Channel<CampusCardEvent>(Channel.BUFFERED)
    val events = eventChannel.receiveAsFlow()

    var isLoading by mutableStateOf(true); private set
    /** 已有内容时换范围 / 刷新：不挡整页，只在标签行下面显示细进度条。 */
    var isReloadingRange by mutableStateOf(false); private set
    var isLoadingMore by mutableStateOf(false); private set
    var errorMessage by mutableStateOf<String?>(null); private set
    var cardInfo by mutableStateOf<CardInfo?>(null); private set
    var transactions by mutableStateOf<List<Transaction>>(emptyList()); private set
    var stats by mutableStateOf(CardStats()); private set

    var timeRange by mutableStateOf(saved[KEY_RANGE] ?: TimeRange.ONE_MONTH); private set
    private var customStart: LocalDate = saved.get<String>(KEY_START)?.let(LocalDate::parse) ?: todayOnCampus().minus(1, DateTimeUnit.MONTH)
    private var customEnd: LocalDate = saved.get<String>(KEY_END)?.let(LocalDate::parse) ?: todayOnCampus()
    private var generation = 0
    private val session = DemoFlag.session
    private val accountId = AccountContext.activeAccountId
    private val accountEpoch = AccountContext.switchEpoch

    private fun isCurrent() = DemoFlag.session == session &&
        AccountContext.activeAccountId == accountId && AccountContext.switchEpoch == accountEpoch

    val range: Pair<LocalDate, LocalDate> get() = timeRange.resolve(customStart, customEnd)

    init {
        viewModelScope.launch {
            // 缓存覆盖的区间可能比当前范围宽：先裁到当前范围，首屏与网络结果一致，不会闪一下多出来的面板
            //（裁剪由端口做：`snapshot(from, to)` 返回的就是这一段）
            val (start, end) = range
            // 演示模式（#843）：快照取回后演示状态翻转过 → 内容真假口径不明，不发布
            val cached = source.snapshot(start, end, accountId)
            if (cached != null && isCurrent()) {
                cardInfo = cached.cardInfo
                show(cached.transactions)
                isLoading = false
            }
            load(silent = transactions.isNotEmpty())
        }
    }

    fun selectRange(value: TimeRange) {
        if (value == timeRange) return
        timeRange = value
        saved[KEY_RANGE] = value
        load(silent = true)
    }

    fun selectCustomRange(start: LocalDate, end: LocalDate) {
        customStart = start
        customEnd = end
        saved[KEY_START] = start.toString()
        saved[KEY_END] = end.toString()
        timeRange = TimeRange.CUSTOM
        saved[KEY_RANGE] = TimeRange.CUSTOM
        load(silent = true)
    }

    /** 换上新流水：统计在后台算好再一次性换上。 */
    private suspend fun show(
        all: List<Transaction>,
        cardToPersist: CardInfo? = null,
        requestGeneration: Int = generation,
    ) {
        val (start, end) = range
        val computed = withContext(Dispatchers.Default) { computeStats(all, start, end) }
        // 后台算统计期间演示开关翻转：旧口径的流水不再发布（#843 CodeRabbit）
        if (!isCurrent() || requestGeneration != generation) return
        transactions = all
        stats = computed
        if (cardToPersist != null) {
            source.persist(cardToPersist, all, start, end, accountId)
            if (isCurrent()) onBalanceChanged()
        }
    }

    private fun computeStats(all: List<Transaction>, start: LocalDate, end: LocalDate): CardStats {
        val (meals, days) = analyzeMealTimes(all)
        val food = breakdownFood(all)
        val hourly = hourlyMeals(all)
        return CardStats(
            monthly = calculateMonthlyStats(all, start, end),
            categories = categorizeSpending(all),
            food = food,
            mealTimes = meals,
            activeDays = days,
            hourly = hourly,
            dailyRate = dailySpendRate(all),
            weekdayWeekend = analyzeWeekdayVsWeekend(all),
            mealReport = MealReport.build(all) { categoryOf(it) == "餐饮" },
            tags = CampusCardAnalysis.personaTags(food, meals, days, hourly, slotRegular(all)),
        )
    }

    fun load(silent: Boolean = false) {
        if (!isCurrent()) return
        val hasContent = transactions.isNotEmpty() || cardInfo != null
        if (silent || hasContent) isReloadingRange = true else isLoading = true
        errorMessage = null
        val mine = ++generation
        val (start, end) = range
        viewModelScope.launch {
            try {
                if (!isCurrent() || mine != generation) return@launch
                // 卡信息和流水互不依赖，一起发；余额先到先显示
                val (info, all) = coroutineScope {
                    // 阻塞式 IO 由端口实现自己包，这里只剩合并/去重/排序的纯计算。
                    val txs = async(Dispatchers.Default) { fetchRange(start, end, accountId) }
                    if (!isCurrent()) throw CancellationException("校园卡会话已切换")
                    val info = source.card()
                    if (isCurrent() && mine == generation) {
                        cardInfo = info
                        // 余额先写：流水失败时它照样落盘。
                        source.persistCard(info, accountId)
                    }
                    info to txs.await()
                }
                if (mine != generation || !isCurrent()) return@launch
                show(all, cardToPersist = info, requestGeneration = mine)
                if (isCurrent() && mine == generation) eventChannel.send(CampusCardEvent.CacheUpdated)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!isCurrent()) return@launch
                // `catch` 抓不了接口 ⇒ 先抓 Exception 再判；会话失效不设 errorMessage。
                if (e is SessionExpiredFailure) {
                    eventChannel.send(CampusCardEvent.AuthExpired)
                } else {
                    errorMessage = FriendlyError.of(e, "加载校园卡")
                    if (transactions.isNotEmpty()) eventChannel.send(CampusCardEvent.Message("更新失败，当前显示上次缓存的数据", long = true))
                }
            } finally {
                if (mine == generation) {
                    isLoading = false
                    isReloadingRange = false
                }
            }
        }
    }

    /**
     * 缓存覆盖了这段范围就从最新往回拉，接上缓存为止（平时一页）；否则整段拉。
     * 以前固定补最近 7 天，隔了一周以上没打开，中间那段就漏了。
     */
    private suspend fun fetchRange(start: LocalDate, end: LocalDate, accountId: String?): List<Transaction> {
        // 分页过程中切换也立即停止继续读取，避免从另一模式补页。
        val guardedSource = object : CampusCardSource by source {
            override suspend fun transactions(from: LocalDate, to: LocalDate, page: Int, pageSize: Int): Pair<Int, List<Transaction>> {
                if (!isCurrent()) throw CancellationException("校园卡会话已切换")
                return source.transactions(from, to, page, pageSize)
            }
        }
        if (!isCurrent()) throw CancellationException("校园卡会话已切换")
        val cached = source.snapshot(start, end, accountId)
        val cachedStart = cached?.rangeStart?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        // 旧版本最多缓存 12 页，却标记整段已覆盖；完整拉取后再覆盖快照，修复这类旧缓存。
        if (cached == null || !cached.transactionsComplete || cachedStart == null || cachedStart > start || cached.transactions.isEmpty()) {
            return guardedSource.allTransactions(start, end, maxPages = 400)
        }
        val known = cached.transactions.mapTo(HashSet()) { it.uniqueKey() }
        val fresh = guardedSource.transactionsUntilKnown(start, end, maxPages = 400, pageSize = PAGE_SIZE) { it.uniqueKey() in known }
        return (fresh + cached.transactions.filter { tx -> tx.date()?.let { it in start..end } == true })
            .distinctBy { it.uniqueKey() }
            .sortedByDescending { it.time }
    }

    fun loadMore() {
        if (isLoadingMore || !isCurrent()) return
        isLoadingMore = true
        val (start, end) = range
        val held = transactions
        val mine = generation
        viewModelScope.launch {
            try {
                if (!isCurrent()) return@launch
                // 服务端按 50 条一页排。已有列表可能是缓存合并出来的，条数不一定正好落在页边界：
                // 从已有条数所在的那一页接着拉，重叠的几条靠唯一键去掉，既不跳页也不重复。
                val (_, more) = source.transactions(
                    from = start,
                    to = end,
                    page = held.size / PAGE_SIZE + 1,
                    pageSize = PAGE_SIZE,
                )
                val known = held.mapTo(HashSet()) { it.uniqueKey() }
                val fresh = more.filter { known.add(it.uniqueKey()) }
                // 拉的过程中换了范围或刷新过列表：这批结果对不上了，丢掉
                if (fresh.isNotEmpty() && isCurrent() && mine == generation && transactions === held) {
                    val all = held + fresh
                    val computed = withContext(Dispatchers.Default) { computeStats(all, start, end) }
                    if (!isCurrent() || mine != generation || transactions !== held) return@launch
                    stats = computed
                    transactions = all
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!isCurrent()) return@launch
                if (e is SessionExpiredFailure) {
                    eventChannel.send(CampusCardEvent.AuthExpired)
                } else {
                    eventChannel.send(CampusCardEvent.Message("加载更多失败，请重试"))
                }
            } finally {
                isLoadingMore = false
            }
        }
    }

    private companion object {
        const val PAGE_SIZE = 50
        const val KEY_RANGE = "range"
        const val KEY_START = "customStart"
        const val KEY_END = "customEnd"
    }
}

private fun Transaction.date(): LocalDate? = runCatching { LocalDate.parse(time.substringBefore(" ")) }.getOrNull()
