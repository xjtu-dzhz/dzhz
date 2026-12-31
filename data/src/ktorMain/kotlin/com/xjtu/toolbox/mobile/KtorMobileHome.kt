package com.xjtu.toolbox.mobile

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.xjtu.toolbox.account.coupons
import com.xjtu.toolbox.account.ktorFitnessSource
import com.xjtu.toolbox.agent.AgentPendingPrompt
import com.xjtu.toolbox.attendance.l10n.AttendanceStrings
import com.xjtu.toolbox.auth.AccountType
import com.xjtu.toolbox.bulletin.Bulletin
import com.xjtu.toolbox.campus.l10n.CampusStrings
import com.xjtu.toolbox.coupon.CouponFilter
import com.xjtu.toolbox.data.SiteUsageStore
import com.xjtu.toolbox.data.l10n.DataStrings
import com.xjtu.toolbox.demo.DEMO_UNAVAILABLE
import com.xjtu.toolbox.demo.homeStats
import com.xjtu.toolbox.demo.nextUp
import com.xjtu.toolbox.fitness.hasResults
import com.xjtu.toolbox.fitness.orderedFitnessYears
import com.xjtu.toolbox.home.ConsumeHomeRefresh
import com.xjtu.toolbox.home.EXAM_KEY
import com.xjtu.toolbox.home.AppService
import com.xjtu.toolbox.home.HomeCard
import com.xjtu.toolbox.home.HomeCards
import com.xjtu.toolbox.home.HomeChannelBadge
import com.xjtu.toolbox.home.HomeGlanceItem
import com.xjtu.toolbox.home.HomeHero
import com.xjtu.toolbox.home.HomeHost
import com.xjtu.toolbox.home.HomeIcons
import com.xjtu.toolbox.home.HomeInboxSummary
import com.xjtu.toolbox.home.HomeNextUp
import com.xjtu.toolbox.home.HomeQuickRoutes
import com.xjtu.toolbox.home.HomeScheduleStats
import com.xjtu.toolbox.home.HomeStat
import com.xjtu.toolbox.home.HomeTone
import com.xjtu.toolbox.home.HomeWeatherDay
import com.xjtu.toolbox.home.KtorHomeSources
import com.xjtu.toolbox.home.MobileHomeRefresh
import com.xjtu.toolbox.home.MobileHomeSummaries
import com.xjtu.toolbox.home.MobileHomeTab
import com.xjtu.toolbox.home.fitnessHomeStat
import com.xjtu.toolbox.home.homeDateLabel
import com.xjtu.toolbox.inbox.InboxStore
import com.xjtu.toolbox.l10n.L10nTbdSource
import com.xjtu.toolbox.library.LibraryFocus
import com.xjtu.toolbox.library.LibraryLastSeat
import com.xjtu.toolbox.main.BottomTab
import com.xjtu.toolbox.main.HomeTabFrame
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.nav.SeamlessCardSource
import com.xjtu.toolbox.nav.appRouteOf
import com.xjtu.toolbox.platform.showBriefMessage
import com.xjtu.toolbox.plugin.homeServices
import com.xjtu.toolbox.schedule.ScheduleCache
import com.xjtu.toolbox.ui.rememberCampusNow
import io.github.dzhz.ui.page.LocalPageVisible
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlin.time.Clock

@Composable
internal fun KtorHomeScreen(context: KtorPageContext, frame: HomeTabFrame, openProfile: () -> Unit) {
    val workspace = context.workspace
    val scope = rememberCoroutineScope()
    val now = rememberCampusNow()
    val state = remember(workspace) { KtorHomeState(ktorSettings.pinnedQuickRoutes) }
    val revision by KtorSignals.scheduleRevision.collectAsState()
    val homeRefreshRevision by KtorSignals.homeRefreshRevision.collectAsState()
    val pluginRevision by KtorPluginsSignal.state.collectAsState()
    val plugins = rememberKtorPlugins(context)
    LaunchedEffect(plugins, pluginRevision) { plugins.host.refresh() }
    val pluginServices = plugins.host.homeServices()
    val demo = workspace.demo
    val loggedIn = workspace.isLoggedIn
    val demoBooking = demo?.library?.currentBooking?.collectAsState(demo.library.bookingInfo())?.value
    val inboxVersion = InboxStore.version
    val inboxSummary = remember(workspace, loggedIn, demo, inboxVersion) {
        if (!loggedIn || demo != null) null
        else HomeCards.inboxSummary(InboxStore.snapshot(), Clock.System.now().toEpochMilliseconds())
    }

    LaunchedEffect(workspace, loggedIn, revision, demo?.scheduleRevision, demoBooking, now) {
        state.show(withContext(Dispatchers.Default) { readKtorHome(workspace, now) })
    }
    val visible = LocalPageVisible.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    if (demo == null && loggedIn) {
        ConsumeHomeRefresh(requests = state.requests, onError = {}) { req ->
            state.refresh(workspace, force = req.force)
        }
    }
    LaunchedEffect(workspace, loggedIn, homeRefreshRevision) {
        if (demo != null || !loggedIn || homeRefreshRevision == 0) return@LaunchedEffect
        state.requests.request(force = false)
    }
    LaunchedEffect(workspace, loggedIn, visible, lifecycle, pluginRevision) {
        if (demo != null || !loggedIn) return@LaunchedEffect
        state.showSaved(readSavedKtorStats(workspace))
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            snapshotFlow { visible.value }.filter { it }.collect { state.requests.request(force = false) }
        }
    }

    val settingsOpen = remember { mutableStateOf(false) }
    MobileHomeTab(
        host = KtorHomeHost(context, state, scope, now.date, pluginServices, inboxSummary, openProfile) { settingsOpen.value = true },
        showSettingsSheet = settingsOpen,
        frame = frame,
    )
}

internal class KtorHomeData(
    val nextUp: HomeNextUp?,
    val scheduleMissing: Boolean,
    val weekNumber: Int,
    val stats: Map<String, HomeStat>,
    val weatherDay: HomeWeatherDay? = null,
)

private suspend fun readKtorHome(workspace: KtorWorkspace, now: LocalDateTime): KtorHomeData {
    val today = now.date
    workspace.demo?.let { demo ->
        return KtorHomeData(demo.nextUp(now), false, demo.schoolCalendar.currentTerm.currentWeek(today), demo.homeStats(today))
    }
    if (!workspace.isLoggedIn) {
        return KtorHomeData(null, scheduleMissing = true, weekNumber = 0, stats = emptyMap())
    }
    val cache = workspace.cache
    val host = workspace.schedule
    val term = ScheduleCache.readCurrentTerm(cache)
    val schedule = ScheduleCache.readCurrentTermSchedule(cache, host.rememberCourseNames)
    val start = schedule?.start
    val missing = schedule == null || start == null
    val custom = if (term == null) emptyList()
    else host.customCourses.getByTerm(workspace.accountId, term).map { it.toCourseItem() }
    val holidays = if (missing) emptySet() else host.holidays.peekCached(cache).keys
    val courses = schedule?.courses.orEmpty() + custom
    return KtorHomeData(
        weatherDay = HomeWeatherDay.from(today, start, courses, holidays),
        nextUp = if (missing) null else HomeHero.find(
            courses = courses,
            startOfTerm = start,
            holidayDates = holidays,
            now = now,
            route = AppRoute.Schedule,
        ),
        scheduleMissing = missing,
        weekNumber = HomeHero.weekNumber(start, today),
        stats = HomeScheduleStats.of(cache, term, today),
    )
}

private suspend fun readSavedKtorStats(workspace: KtorWorkspace): Map<String, HomeStat> =
    withContext(Dispatchers.Default) {
        buildMap {
            for (route in listOf(AppRoute.CampusCard, AppRoute.Library, AppRoute.JwappScore, AppRoute.DegreeProgress, AppRoute.Fitness, AppRoute.Coupon)) {
                MobileHomeSummaries.read(workspace.cache, route.id)?.let { put(route.id, it) }
            }
        }
    }

@Stable
internal class KtorHomeState(pinned: List<String>?) {
    var nextUp by mutableStateOf<HomeNextUp?>(null)
    var weatherDay by mutableStateOf<HomeWeatherDay?>(null)
    var loaded by mutableStateOf(false)
    var scheduleMissing by mutableStateOf(false)
    var weekNumber by mutableIntStateOf(0)
    private var local by mutableStateOf<Map<String, HomeStat>>(emptyMap())
    private var remote by mutableStateOf<Map<String, HomeStat>>(emptyMap())
    val stats: Map<String, HomeStat> get() = remote + local
    val requests = MobileHomeRefresh()
    val pullRefreshing: Boolean get() = requests.refreshing
    private var inFlight = false
    private var lastCompletedAtMs: Long = 0L
    var pinnedQuick by mutableStateOf(pinned)

    fun show(data: KtorHomeData) {
        nextUp = data.nextUp
        weatherDay = data.weatherDay
        scheduleMissing = data.scheduleMissing
        weekNumber = data.weekNumber
        local = data.stats
        loaded = true
    }

    fun showSaved(saved: Map<String, HomeStat>) {
        if (remote.isEmpty()) remote = saved
    }

    suspend fun refresh(workspace: KtorWorkspace, force: Boolean = false) {
        if (workspace.isDemo || inFlight) return
        if (!force && workspace.platform.isOnline() == false) return
        val nowMs = Clock.System.now().toEpochMilliseconds()
        if (!force && lastCompletedAtMs > 0L && (nowMs - lastCompletedAtMs) < SILENT_COOLDOWN_MS) return
        inFlight = true
        try {
            val latest = withContext(Dispatchers.Default) {
                val out = remote.toMutableMap()
                val sources = KtorHomeSources(
                    accounts = workspace.accounts,
                    epoch = workspace.epoch,
                    account = workspace.accountId,
                    cache = workspace.cache,
                    onSeatCardUpdated = { owner, booking ->
                        workspace.platform.notifications.updateSeatCard(owner, booking)
                    },
                )
                try {
                    val cardSnapshot = workspace.card.homeSnapshot(workspace.accountId)
                    if (cardSnapshot != null && workspace.isCurrent()) {
                        val balance = cardSnapshot.cardInfo.balance
                        val stat = HomeStat("¥$balance", DataStrings.current.ktorHomeCampusCardBalance)
                        out[AppRoute.CampusCard.id] = stat
                        MobileHomeSummaries.push(workspace.cache, AppRoute.CampusCard, stat.value, stat.detail)
                    }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                }
                try {
                    val booking = sources.library()
                    if (workspace.isCurrent()) {
                        val stat = sources.libraryStat(booking)
                        if (stat != null) {
                            out[AppRoute.Library.id] = stat
                            MobileHomeSummaries.push(workspace.cache, AppRoute.Library, stat.value, stat.detail, stat.lines)
                        } else {
                            out.remove(AppRoute.Library.id)
                        }
                    }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                }
                try {
                    val stat = sources.scores()
                    if (stat != null && workspace.isCurrent()) {
                        out[AppRoute.JwappScore.id] = stat
                        MobileHomeSummaries.push(workspace.cache, AppRoute.JwappScore, stat.value, stat.detail, stat.lines, stat.count)
                    }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                }
                try {
                    val stat = sources.degree()
                    if (stat != null && workspace.isCurrent()) {
                        out[AppRoute.DegreeProgress.id] = stat
                        MobileHomeSummaries.push(workspace.cache, AppRoute.DegreeProgress, stat.value, stat.detail, stat.lines, stat.count)
                    }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                }
                try {
                    val fitness = ktorFitnessSource(workspace.accounts, workspace.epoch, interactive = false)
                    val years = orderedFitnessYears(fitness.years())
                    for (year in years.take(3)) {
                        val score = try {
                            fitness.score(year.yearNum)
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (_: Exception) {
                            continue
                        }
                        if (score.hasResults() && workspace.isCurrent()) {
                            val stat = fitnessHomeStat(year.name, score)
                            out[AppRoute.Fitness.id] = stat
                            MobileHomeSummaries.push(workspace.cache, AppRoute.Fitness, stat.value, stat.detail, stat.lines, stat.count)
                            break
                        }
                    }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                }
                try {
                    val couponSource = workspace.accounts.coupons(workspace.epoch, interactive = false)
                    val available = couponSource.queryCoupons(CouponFilter.AVAILABLE, pageSize = 20)
                    val usable = couponSource.queryCoupons(CouponFilter.USABLE, pageSize = 20)
                    if (workspace.isCurrent()) {
                        val pending = available.records.size
                        val usableCount = usable.records.size
                        val strings = CampusStrings.current
                        val parts = buildList {
                            if (pending > 0) add(strings.couponSummaryPending(pending))
                            if (usableCount > 0) add(strings.couponSummaryUsable(usableCount))
                        }
                        val stat = HomeStat(
                            value = parts.firstOrNull() ?: strings.couponSummaryNone,
                            detail = parts.drop(1).firstOrNull(),
                            count = pending + usableCount,
                        )
                        out[AppRoute.Coupon.id] = stat
                        MobileHomeSummaries.push(workspace.cache, AppRoute.Coupon, stat.value, stat.detail, stat.lines, stat.count)
                    }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                }
                try {
                    workspace.reportArchives.homeStat()?.let { stat ->
                        out[AppRoute.TermReport.id] = stat
                    }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                }
                out
            }
            if (workspace.isCurrent()) {
                remote = latest
                lastCompletedAtMs = Clock.System.now().toEpochMilliseconds()
            }
        } finally {
            inFlight = false
        }
    }

    private companion object {
        const val SILENT_COOLDOWN_MS = 60_000L
    }
}

internal class KtorHomeHost(
    private val context: KtorPageContext,
    private val state: KtorHomeState,
    private val scope: CoroutineScope,
    today: LocalDate,
    private val pluginServices: List<AppService> = emptyList(),
    override val inbox: HomeInboxSummary? = null,
    private val openProfile: () -> Unit,
    private val openHomeSettings: () -> Unit,
) : HomeHost {
    private val workspace get() = context.workspace
    private val demo get() = workspace.demo
    private val usageStore = SiteUsageStore()
    private val showQuickActions = ktorSettings.showQuickActions

    override val appVersion: String get() = workspace.platform.appVersion
    override val agentEnabled: Boolean get() = ktorSettings.agentEnabled
    override val translationSources: List<L10nTbdSource> get() = listOf(AttendanceStrings)

    override val honoredCards: Set<HomeCard> =
        if (showQuickActions) HomeCard.entries.toSet() else HomeCard.entries.toSet() - HomeCard.QUICK_ACTIONS

    override val extraServices: List<AppService> get() = pluginServices
    override val openableRouteIds: Set<String> =
        if (pluginServices.isEmpty()) KTOR_OPENABLE_ROUTE_IDS
        else KTOR_OPENABLE_ROUTE_IDS + pluginServices.map { it.route.id }
    override val fitCardGroups: Boolean get() = false

    override val channelBadge: HomeChannelBadge?
        get() = if (ktorSettings.showChannelBanner && workspace.platform.appPreview) {
            HomeChannelBadge("Beta", workspace.platform.appVersion)
        } else null

    override val quickRoutes: List<AppRoute>
        get() = if (!showQuickActions) emptyList() else {
            val resolved = HomeQuickRoutes.resolve(state.pinnedQuick ?: HomeQuickRoutes.defaults(openableRouteIds), audience)
                .filter { it.id in openableRouteIds }
            if (agentEnabled) resolved else resolved.filterNot { it == AppRoute.Agent }
        }

    override val quickEditable: Boolean get() = showQuickActions

    override fun onQuickRoutesChange(routes: List<AppRoute>) {
        val ids = routes.map { it.id }
        state.pinnedQuick = ids
        ktorSettings.pinnedQuickRoutes = ids
    }

    override val audience: AccountType get() = workspace.accountType
    override val showsCampusWeather: Boolean get() = demo == null && workspace.isLoggedIn

    @Composable
    override fun weatherDay() = if (workspace.isLoggedIn) state.weatherDay else null

    override val greetingName: String =
        demo?.student?.name ?: workspace.nickname.orEmpty()
    override val dateLabel: String = homeDateLabel(today)
    override val weekNumber: Int get() = state.weekNumber
    override val studySeatAccount: String? get() = if (workspace.isLoggedIn) workspace.accountId else null
    override val bulletins: List<Bulletin> get() = if (demo == null) workspace.bulletins.launch.hero else emptyList()

    override val nextUp: HomeNextUp?
        get() = when {
            !workspace.isLoggedIn -> HomeNextUp(
                icon = HomeHero.LOGIN_ICON,
                title = DataStrings.current.ktorLoginSubtitle,
                route = AppRoute.Accounts,
            )
            else -> state.nextUp ?: HomeHero.placeholder(loaded = state.loaded, scheduleMissing = state.scheduleMissing)
        }

    override val glances: List<HomeGlanceItem>
        get() = if (!workspace.isLoggedIn) emptyList() else buildList {
            state.stats[AppRoute.CampusCard.id]?.let { card ->
                add(HomeGlanceItem(HomeIcons.of(AppRoute.CampusCard), DataStrings.current.ktorHomeCampusCardBalance, card.value, card.detail, route = AppRoute.CampusCard))
            }
            state.stats[EXAM_KEY]?.let { exam ->
                add(
                    HomeGlanceItem(
                        icon = HomeHero.EXAM_ICON,
                        label = exam.detail?.substringBefore(" · ")?.ifBlank { null } ?: DataStrings.current.ktorHomeNextExam,
                        value = exam.value,
                        caption = exam.detail?.substringAfter(" · ", "")?.ifBlank { null },
                        tone = HomeTone.ACCENT,
                        route = AppRoute.Schedule,
                    ),
                )
            }
        }

    override val stats: Map<String, HomeStat> get() = state.stats

    override val canPullRefresh: Boolean get() = demo == null && workspace.isLoggedIn
    override val pullRefreshing: Boolean get() = state.pullRefreshing

    override fun onPullRefresh() {
        state.requests.request(force = true)
    }

    override fun onRoute(route: AppRoute) {
        if (demo == null && workspace.isLoggedIn && route.id.none { it == '?' || it == '/' }) {
            usageStore.recordSiteUse(route.id)
        }
        val coursesOnBar = context.tabs.bar.any { it.id == BottomTab.COURSES.name }
        if (route == AppRoute.Schedule && coursesOnBar) context.tabs.select(BottomTab.COURSES)
        else context.open(route)
    }
    override fun onProfile() = openProfile()
    override fun onOpenLink(link: String) {
        if (demo != null && !link.startsWith("app:")) {
            showBriefMessage(DEMO_UNAVAILABLE)
            return
        }
        when {
            link.startsWith("app:") -> appRouteOf(link.removePrefix("app:"))?.let(::onRoute)
            link.startsWith(LibraryLastSeat.LINK_PREFIX) -> {
                LibraryLastSeat.parseLink(link)?.let(LibraryFocus::request)
                onRoute(AppRoute.Library)
            }
            link.startsWith("agent:") -> {
                AgentPendingPrompt.set(link.removePrefix("agent:"), draftOnly = true)
                onRoute(AppRoute.Agent)
            }
            link.startsWith("tel:") -> scope.launch { workspace.platform.openExternalBrowser(link) }
            else -> context.openWeb(link)
        }
    }
    override fun onBulletinTap(bulletin: Bulletin) = workspace.bulletins.launch.onHeroTap(bulletin)
    override fun onBulletinDetail(bulletin: Bulletin, source: SeamlessCardSource?) =
        context.open(AppRoute.NoticeDetail.of(bulletin))
    override fun onBulletinDismiss(bulletin: Bulletin) = workspace.bulletins.launch.dismissHero(bulletin)
    override val hasHomeSettings: Boolean get() = true
    override fun onOpenHomeSettings() = openHomeSettings()
}
