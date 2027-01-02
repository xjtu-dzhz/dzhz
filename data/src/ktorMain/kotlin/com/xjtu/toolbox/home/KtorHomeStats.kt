package com.xjtu.toolbox.home

import com.xjtu.toolbox.account.degree
import com.xjtu.toolbox.account.fetchSchedule
import com.xjtu.toolbox.account.ktorFitnessSource
import com.xjtu.toolbox.account.reminderLmsTodos
import com.xjtu.toolbox.account.siteChannel
import com.xjtu.toolbox.account.timetable
import com.xjtu.toolbox.auth.AccountType
import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.util.AppJson
import com.xjtu.toolbox.auth.LoginType
import com.xjtu.toolbox.auth.SiteChannel
import com.xjtu.toolbox.card.MealFacts
import com.xjtu.toolbox.card.MealLog
import com.xjtu.toolbox.card.Transaction
import com.xjtu.toolbox.card.fetchLedger
import com.xjtu.toolbox.degree.DegreeSource
import com.xjtu.toolbox.fitness.FitnessSource
import com.xjtu.toolbox.library.LibraryBookingTimer
import com.xjtu.toolbox.library.LibrarySeatFact
import com.xjtu.toolbox.library.LibraryService
import com.xjtu.toolbox.library.MyBookingInfo
import com.xjtu.toolbox.lms.LmsDueCollector
import com.xjtu.toolbox.lms.LmsTodo
import com.xjtu.toolbox.mobile.KtorSignals
import com.xjtu.toolbox.mobile.KtorWorkspace
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.notification.NoticeCard
import com.xjtu.toolbox.platform.Log
import com.xjtu.toolbox.schedule.JwxtScheduleSource
import com.xjtu.toolbox.schedule.ScheduleCache
import com.xjtu.toolbox.schedule.ScheduleCacheStore
import com.xjtu.toolbox.schedule.TermAgenda
import com.xjtu.toolbox.schedule.ensureScheduleCache
import com.xjtu.toolbox.termreport.TermReportEnv
import com.xjtu.toolbox.util.todayOnCampus
import com.xjtu.toolbox.widget.BalanceCardStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlin.time.Clock

/** 首页要显示的、存在本机的内容。 */
internal class KtorHomeLocal(private val workspace: KtorWorkspace) : HomeLocalData {
    private val notifications get() = workspace.platform.notifications

    override val accountId: String get() = workspace.accountId
    override val cache: ScheduleCacheStore get() = workspace.cache

    /** 刚启动、流水还没取回来时，先用上次存下的余额。 */
    override fun card(): HomeCardMoney? =
        workspace.card.homeSnapshot(accountId)?.let { HomeCardMoney(it.cardInfo.balance, it.transactions) }
            ?: BalanceCardStore(accountId).current(todayOnCampus()).balance.takeIf { it >= 0f }
                ?.let { HomeCardMoney(it.toDouble(), emptyList()) }

    /** 刚约座、离开过、新的结果还没取回来时，不显示旧的。 */
    override fun seat(): LibrarySeatFact? =
        if (workspace.library?.needsHomeRefresh() == true) null else notifications.librarySeat(accountId)

    override fun seatTimer(): LibraryBookingTimer? = notifications.loadLibraryTimer(accountId)

    override fun notices(): List<NoticeCard.Entry> = workspace.noticeDelivery.watchState.card()
        .takeIf { Clock.System.now().toEpochMilliseconds() - it.updatedAt in 0..HomeStatStore.TTL_MS }?.entries.orEmpty()

    override suspend fun agenda(): TermAgenda? =
        TermAgenda.load(cache, workspace.schedule.customCourses, accountId, holidays())

    override fun holidays(): Map<LocalDate, String> = workspace.schedule.holidays.peekCached(cache)
}

/** 缺哪学期（[term] 为空是本学期）的课表就补哪学期；[studentId] 给了才补教材。首页和札记共用。 */
internal suspend fun ensureKtorSchedule(
    workspace: KtorWorkspace,
    source: JwxtScheduleSource,
    term: String? = null,
    studentId: String? = null,
    cache: ScheduleCacheStore = workspace.cache,
    isCurrent: () -> Boolean = workspace::isCurrent,
) = ensureScheduleCache(
    cache, source, term, studentId, isCurrent,
    fetchCourses = { workspace.accounts.fetchSchedule(workspace.epoch, source, it, userInitiated = false, isCurrent).courses },
    holidays = { workspace.schedule.holidays.peekCached(cache) },
)

/** 刚登录、课表还没取过时补一份，不用先进日程页。补齐了返回 true。 */
internal suspend fun fillKtorSchedule(workspace: KtorWorkspace): Boolean {
    if (ScheduleCache.isComplete(workspace.cache)) return true
    val accounts = workspace.accounts
    if (!workspace.isCurrent() || !accounts.canRefreshSilently(workspace.epoch, workspace.accountId)) return false
    return try {
        accounts.withAccount(workspace.epoch) { it.loginSite(LoginType.JWXT, interactive = false) }
        ensureKtorSchedule(workspace, accounts.timetable(workspace.epoch, interactive = false), studentId = workspace.accountId)
        if (workspace.isCurrent()) KtorSignals.scheduleChanged()
        true
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        Log.w("KtorSchedule", "补课表缓存失败", failure) // l10n-ignore
        false
    }
}

/** 消息页下拉时现查一次预约，签过到的待办马上消失。 */
internal suspend fun KtorWorkspace.requeryBooking() {
    val library = library ?: return
    val askedAt = Clock.System.now().toEpochMilliseconds()
    accounts.withAccount(epoch) { it.loginSite(LoginType.LIBRARY) }
    // 查不到就留着上次的
    library.homeReader.fetchMyBooking().onSuccess { booking ->
        withContext(Dispatchers.Main) { library.publishBooking(booking, desk = false, askedAt = askedAt) }
    }
}

/** 同上，再问一次还没交的作业；有新作业或改了截止的，首页「思源」那张卡下一轮也重取。 */
internal suspend fun KtorWorkspace.requeryHomework(interactive: Boolean) {
    val changed = LmsDueCollector.requeryPending(
        accountId,
        todos = { accounts.withAccount(epoch) { it.loginSite(LoginType.LMS, interactive); it.reminderLmsTodos() } },
        ttl = kotlin.time.Duration.ZERO,
        publish = ::publishIfCurrent,
        afterSubmit = !interactive,
        isCurrent = ::isCurrent,
    )
    if (changed) HomeStatStore(cache).invalidate(AppRoute.Lms())
}

/** 和安卓存在同一处：放进课表缓存的话，更新应用会被清掉。 */
private const val MEAL_LOG_KEY = "card_meal_log"

private fun mealLogStore(accountId: String) = keyValueStore("campus_card" + AccountContext.suffixFor(accountId))

private fun mealLog(accountId: String): MealLog =
    mealLogStore(accountId).getString(MEAL_LOG_KEY)?.let { runCatching { AppJson.decodeFromString<MealLog>(it) }.getOrNull() } ?: MealLog()

/** 首页和校园卡页每取到一次余额或流水就记一次。 */
internal fun noteMeals(accountId: String, balance: Double, transactions: List<Transaction>?) {
    val log = mealLog(accountId).noted(balance, transactions, Clock.System.now().toEpochMilliseconds())
    mealLogStore(accountId).putString(MEAL_LOG_KEY, AppJson.encodeToString(log))
}

/** 首页说关心的话用，只读本机。 */
internal fun ktorMealFacts(workspace: KtorWorkspace, today: LocalDate): MealFacts? =
    mealLog(workspace.accountId).facts(workspace.card.homeSnapshot(workspace.accountId)?.transactions.orEmpty(), today)

/** 一轮首页刷新用的环境，iOS 和鸿蒙共用。站点都静默打开，撞上短信验证只在卡片上说明。 */
internal class KtorHomeStatsHost(
    private val workspace: KtorWorkspace,
    private val reports: TermReportEnv,
    private val changed: () -> Unit,
) : HomeStatsHost, SchoolHomePorts {
    private val accounts get() = workspace.accounts
    private val epoch get() = workspace.epoch
    override val accountId: String get() = workspace.accountId
    override val local: HomeLocalData = KtorHomeLocal(workspace)
    override val store = HomeStatStore(workspace.cache)

    /** 研究生评教这两端还没有，不为它取数、留待办。 */
    override val sources: List<HomeStatSource> by lazy {
        val undergraduate = workspace.accountType == AccountType.UNDERGRADUATE
        val feeds = checkNotNull(workspace.ktorSchedule).publicFeeds
        publicHomeSources(feeds.bus, feeds.yellowPage, feeds.calendar, feeds.rooms, reports) +
            // 通知存在关注通知那一份里，卡片直接读它
            HomeStatSource(AppRoute.Notification, NOTICES_MS) {
                workspace.noticeDelivery.refreshHomeNotices(accountId, ::isCurrent)
                HomeStat()
            } +
            schoolHomeSources(this, this, undergraduate).filter { undergraduate || it.route != AppRoute.Judge }
    }

    override val sites = object : HomeSites {
        override val canLogin: Boolean get() = accounts.canRefreshSilently(epoch, accountId)

        override fun recentlyValidated(type: LoginType): Boolean = accounts.recentlyValidated(epoch, type)

        override fun loginEpoch(type: LoginType): Long? = silentSite(type).loginEpoch.takeIf { it >= 0L }

        override suspend fun open(type: LoginType): SiteChannel {
            accounts.withAccount(epoch) { it.loginSite(type, interactive = false) }
            return silentSite(type)
        }
    }

    private fun silentSite(type: LoginType): SiteChannel = accounts.siteChannel(epoch, type, interactive = false)

    override fun isCurrent(): Boolean = workspace.isCurrent()

    override fun publishIfCurrent(block: () -> Unit) = workspace.publishIfCurrent(block)

    override fun isOnline(): Boolean = workspace.platform.isOnline() != false

    override suspend fun onChanged() = withContext(Dispatchers.Main) { changed() }

    override suspend fun refreshCard(site: SiteChannel): Boolean {
        val source = workspace.card.homeSource()
        val card = source.card()
        source.persistCard(card, accountId)
        val today = todayOnCampus()
        val from = today.minus(29, DateTimeUnit.DAY)
        val now = Clock.System.now().toEpochMilliseconds()
        if (workspace.card.needsHomeLedger(accountId, from, today, now)) {
            val (fetched, since) = source.fetchLedger(from, today, accountId)
            source.persistTransactions(fetched, since, today, accountId)
        }
        return true
    }

    override fun fitness(site: SiteChannel): FitnessSource = ktorFitnessSource(accounts, epoch, interactive = false)

    override fun library(site: SiteChannel): LibraryService = checkNotNull(workspace.library).homeReader

    override suspend fun publishBooking(booking: MyBookingInfo?, askedAt: Long) = withContext(Dispatchers.Main) {
        workspace.library?.publishBooking(booking, desk = false, askedAt = askedAt) ?: Unit
    }

    override fun degree(): DegreeSource =
        accounts.degree(epoch, accounts.timetable(epoch, interactive = false), workspace.cache, interactive = false)

    private suspend fun todos(): List<LmsTodo> = accounts.withAccount(epoch) { it.reminderLmsTodos() }

    override suspend fun collectHomework(site: SiteChannel) {
        LmsDueCollector.collect(::todos, accountId, ::publishIfCurrent, isCurrent = ::isCurrent)
    }

    override suspend fun homeworkChanged(open: suspend () -> SiteChannel): Boolean = LmsDueCollector.requeryPending(
        accountId,
        todos = {
            open()
            todos()
        },
        publish = ::publishIfCurrent,
        isCurrent = ::isCurrent,
    )

    /** 学校消息不占首页的格子，跟着这一轮看一次。 */
    override suspend fun afterRound() {
        val inbox = accounts.schoolInbox(epoch, accountId, silent = true, online = ::isOnline)
        if (isCurrent() && inbox.isDue(accountId, Clock.System.now().toEpochMilliseconds())) inbox.refresh(accountId)
    }

    private companion object {
        const val NOTICES_MS = 30 * 60_000L
    }
}
