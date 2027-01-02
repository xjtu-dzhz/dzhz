package com.xjtu.toolbox.mobile

import com.xjtu.toolbox.notification.todayScheduleItems
import com.xjtu.toolbox.notification.freeGapHint
import com.xjtu.toolbox.card.mealHomeHint
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.xjtu.toolbox.account.cachedOnCampusForPlugin
import com.xjtu.toolbox.account.paymentCode
import com.xjtu.toolbox.attendance.l10n.AttendanceStrings
import com.xjtu.toolbox.auth.AccountType
import com.xjtu.toolbox.bulletin.Bulletin
import com.xjtu.toolbox.card.MealFacts
import com.xjtu.toolbox.data.SiteUsageStore
import com.xjtu.toolbox.data.l10n.DataStrings
import com.xjtu.toolbox.demo.DEMO_UNAVAILABLE
import com.xjtu.toolbox.demo.homeStats
import com.xjtu.toolbox.demo.nextUp
import com.xjtu.toolbox.home.EXAM_KEY
import com.xjtu.toolbox.game.GameStore
import com.xjtu.toolbox.home.AppService
import com.xjtu.toolbox.home.AppServices
import com.xjtu.toolbox.home.HomeStatRoutes
import com.xjtu.toolbox.home.HomeStatStore
import com.xjtu.toolbox.home.HomeStatsRefresher
import com.xjtu.toolbox.home.KtorHomeLocal
import com.xjtu.toolbox.home.KtorHomeStatsHost
import com.xjtu.toolbox.home.collectHomeStats
import com.xjtu.toolbox.home.fillKtorSchedule
import com.xjtu.toolbox.home.ktorMealFacts
import com.xjtu.toolbox.home.HomeCard
import com.xjtu.toolbox.home.HomeCards
import com.xjtu.toolbox.home.HomeChannelBadge
import com.xjtu.toolbox.home.HomeGlanceItem
import com.xjtu.toolbox.home.HomeHero
import com.xjtu.toolbox.home.HomeHost
import com.xjtu.toolbox.home.HomeInboxSummary
import com.xjtu.toolbox.home.HomeNextUp
import com.xjtu.toolbox.home.HomeQuickRoutes
import com.xjtu.toolbox.home.HomeStat
import com.xjtu.toolbox.home.HomeStatusLine
import com.xjtu.toolbox.home.HomeWeatherDay
import com.xjtu.toolbox.home.MobileHomeCardCache
import com.xjtu.toolbox.home.MobileHomeTab
import com.xjtu.toolbox.home.homeConnectionStatus
import com.xjtu.toolbox.home.homeGlances
import com.xjtu.toolbox.inbox.InboxStore
import com.xjtu.toolbox.l10n.L10nFormat
import com.xjtu.toolbox.l10n.L10nTbdSource
import com.xjtu.toolbox.library.LibraryFocus
import com.xjtu.toolbox.library.LibraryLastSeat
import com.xjtu.toolbox.main.BottomTab
import com.xjtu.toolbox.main.HomeTabFrame
import com.xjtu.toolbox.main.SiteLoginHost
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.nav.SeamlessCardSource
import com.xjtu.toolbox.nav.appRouteOf
import com.xjtu.toolbox.platform.Log
import com.xjtu.toolbox.platform.rememberPhoneDialer
import com.xjtu.toolbox.platform.showBriefMessage
import com.xjtu.toolbox.plugin.homeServices
import com.xjtu.toolbox.schedule.ScheduleCache
import com.xjtu.toolbox.schedule.SystemCalendarRules
import com.xjtu.toolbox.schedule.TermWeeks
import com.xjtu.toolbox.schedule.weekCalendar
import com.xjtu.toolbox.schedule.withoutSaved
import com.xjtu.toolbox.ui.rememberCampusNow
import io.github.dzhz.ui.page.LocalPageVisible
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlin.time.Clock

@Composable
internal fun KtorHomeScreen(
    context: KtorPageContext,
    frame: HomeTabFrame,
    login: SiteLoginHost,
    openProfile: () -> Unit,
) {
    val workspace = context.workspace
    val scope = rememberCoroutineScope()
    val now = rememberCampusNow()
    val state = remember(workspace) { KtorHomeState(ktorSettings.pinnedQuickRoutes) }
    val revision by KtorSignals.scheduleRevision.collectAsState()
    val homeRefreshRevision by KtorSignals.homeRefreshRevision.collectAsState()
    val pluginRevision by KtorPluginsSignal.state.collectAsState()
    val plugins = rememberKtorPlugins(context)
    LaunchedEffect(plugins, pluginRevision) {
        // 插件可能改了自己的置顶入口
        state.pinnedQuick = ktorSettings.pinnedQuickRoutes
        plugins.host.refresh()
    }
    val pluginServices = plugins.host.homeServices()
    val demo = workspace.demo
    val loggedIn = workspace.isLoggedIn
    val accountState by workspace.accounts.state.collectAsState()
    val profileFlow = remember(workspace, loggedIn) {
        if (demo != null || !loggedIn) null
        else workspace.accounts.profileFor(workspace.epoch, workspace.accountId)
    }
    val profile = profileFlow?.collectAsState()?.value
    val fullName = demo?.student?.name
        ?: profile?.name?.takeIf { it.isNotBlank() }
        ?: accountState.active?.takeIf { it.accountId == workspace.accountId }?.nickname?.takeIf { it.isNotBlank() }
        ?: ""
    val demoBooking = demo?.library?.currentBooking?.collectAsState(demo.library.bookingInfo())?.value
    val cardSnapshot by workspace.card.snapshotFlow.collectAsState()
    val cardCache = remember(cardSnapshot, now.date) {
        MobileHomeCardCache.fromSnapshot(cardSnapshot, now.date)
    }
    var onCampus by remember(workspace) {
        mutableStateOf(
            if (demo != null || !loggedIn) null
            else workspace.accounts.sessionFor(workspace.epoch, workspace.accountId)?.cachedOnCampusForPlugin(),
        )
    }
    LaunchedEffect(workspace, loggedIn, revision) {
        if (demo != null || !loggedIn) {
            onCampus = null
            return@LaunchedEffect
        }
        val online = workspace.platform.isOnline()
        if (online == false) {
            onCampus = null
            return@LaunchedEffect
        }
        val detected = withContext(Dispatchers.Default) {
            runCatching {
                workspace.accounts.sessionFor(workspace.epoch, workspace.accountId)
                    ?.isOnCampus(ktorSettings.networkMode, online)
            }.getOrNull()
        }
        if (workspace.isCurrent()) onCampus = detected
    }
    var calendarRevision by remember(workspace) { mutableIntStateOf(0) }
    LaunchedEffect(workspace, loggedIn) {
        if (demo != null || !loggedIn) return@LaunchedEffect
        workspace.schedule.systemCalendarChanges().collect { calendarRevision++ }
    }
    val inboxVersion = InboxStore.version
    val inboxSummary = remember(workspace, loggedIn, demo, inboxVersion, now.hour, now.minute) {
        if (!loggedIn || demo != null) null
        else HomeCards.inboxSummary(InboxStore.snapshot(), Clock.System.now().toEpochMilliseconds())
            .takeUnless { it.isEmpty }
    }
    val visible = LocalPageVisible.current
    val usageStore = remember { SiteUsageStore() }
    var usageRevision by remember { mutableIntStateOf(0) }
    val usageQuick = remember(workspace, demo, visible.value, usageRevision) {
        if (demo != null) HomeQuickRoutes.FALLBACK_KEYS
        else (usageStore.topSites(16).filter { it in HomeQuickRoutes.CANDIDATE_KEYS } + HomeQuickRoutes.FALLBACK_KEYS)
            .distinct()
    }

    LaunchedEffect(workspace, loggedIn, revision, calendarRevision, demo?.scheduleRevision, demoBooking, now) {
        state.show(withContext(Dispatchers.Default) { readKtorHome(workspace, now) })
    }
    val gameVersion = GameStore.version
    LaunchedEffect(workspace, loggedIn, revision, demo?.scheduleRevision, demoBooking, now, state.statsRevision, gameVersion) {
        // 一轮里会接连变好几次，合在一起读
        if (state.stats.isNotEmpty()) delay(REREAD_DELAY_MS)
        state.stats = when {
            demo != null -> demo.homeStats(now.date)
            loggedIn -> collectHomeStats(KtorHomeLocal(workspace), HomeStatStore(workspace.cache))
            else -> emptyMap()
        }
        state.meals = if (demo != null || !loggedIn) null
        else withContext(Dispatchers.Default) { ktorMealFacts(workspace, now.date) }
        state.mealHint = if (demo != null || !loggedIn) null else withContext(Dispatchers.Default) {
            mealHomeHint(workspace.card.homeSnapshot(workspace.accountId)?.transactions.orEmpty(), now.date, now.hour)
        }
    }
    LaunchedEffect(workspace, loggedIn, homeRefreshRevision) {
        if (demo != null || !loggedIn || homeRefreshRevision == 0) return@LaunchedEffect
        state.reread()
    }
    // 从别的格、别的页回来，切回前台，都算露出来一次；该不该查由各自的间隔定
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(workspace, loggedIn, visible, lifecycle) {
        if (demo != null || !loggedIn) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            snapshotFlow { visible.value }.filter { it }.collect {
                state.reread()
                val from = state.takeOpened()
                // 另起一路：一轮可能要半分钟，期间又离开、又回来也要接得住
                launch { state.refresh(workspace, focus = from) }
            }
        }
    }

    val settingsOpen = remember { mutableStateOf(false) }
    val todayNow = rememberUpdatedState(now.date)
    val fullNameNow = rememberUpdatedState(fullName)
    val pluginServicesNow = rememberUpdatedState(pluginServices)
    val inboxNow = rememberUpdatedState(inboxSummary)
    val cardCacheNow = rememberUpdatedState(cardCache)
    val onCampusNow = rememberUpdatedState(onCampus)
    val usageQuickNow = rememberUpdatedState(usageQuick)
    val loginNow = rememberUpdatedState(login)
    val openProfileNow = rememberUpdatedState(openProfile)
    val openSettingsNow = rememberUpdatedState { settingsOpen.value = true }
    val dialPhone = rememberPhoneDialer()
    val dialPhoneNow = rememberUpdatedState(dialPhone)
    val host = remember(context, state, scope, usageStore, plugins) {
        KtorHomeHost(
            context = context,
            state = state,
            scope = scope,
            usageStore = usageStore,
            today = { todayNow.value },
            readFullName = { fullNameNow.value },
            pluginServices = { pluginServicesNow.value },
            inboxProvider = { inboxNow.value },
            cardCache = { cardCacheNow.value },
            onCampus = { onCampusNow.value },
            usageQuick = { usageQuickNow.value },
            login = { loginNow.value },
            onUsageRecorded = { usageRevision++ },
            onPinsEdited = { plugins.onHomePinsEdited(it) },
            openProfile = { openProfileNow.value() },
            openHomeSettings = { openSettingsNow.value() },
            dialPhone = { dialPhoneNow.value(it) },
        )
    }
    MobileHomeTab(
        host = host,
        showSettingsSheet = settingsOpen,
        frame = frame,
    )
}

internal class KtorHomeData(
    val nextUp: HomeNextUp?,
    val scheduleMissing: Boolean,
    val weekNumber: Int,
    val weatherDay: HomeWeatherDay? = null,
    val freeGap: String? = null,
)

private suspend fun readKtorHome(workspace: KtorWorkspace, now: LocalDateTime): KtorHomeData {
    val today = now.date
    workspace.demo?.let { demo ->
        return KtorHomeData(demo.nextUp(now), false, demo.schoolCalendar.currentTerm.currentWeek(today))
    }
    if (!workspace.isLoggedIn) {
        return KtorHomeData(null, scheduleMissing = true, weekNumber = 0)
    }
    val cache = workspace.cache
    val host = workspace.schedule
    val term = ScheduleCache.readCurrentTerm(cache)
    val schedule = ScheduleCache.readCurrentTermSchedule(cache, host.rememberCourseNames)
    val start = schedule?.start
    val missing = schedule == null || start == null
    val customItems = if (term == null) emptyList()
    else host.customCourses.getByTerm(workspace.accountId, term)
    val custom = customItems.map { it.toCourseItem() }
    val holidays = if (missing) emptySet() else host.holidays.peekCached(cache).keys
    val courses = schedule?.courses.orEmpty() + custom
    val calendarSlots = if (missing) emptyList() else try {
        val (calendarFrom, calendarTo) = SystemCalendarRules.queryWindow(today, 14)
        val calendarEvents = host.systemCalendarEvents(calendarFrom, calendarTo)
            .withoutSaved(customItems, start)
        val thisWeek = TermWeeks.weekOf(start, today)
        if (calendarEvents.isEmpty()) emptyList()
        else (thisWeek..thisWeek + 2).flatMap { week ->
            weekCalendar((1..7).map { TermWeeks.dateOf(start, week, it) }, week, calendarEvents).slots
        }
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        emptyList()
    }
    return KtorHomeData(
        weatherDay = HomeWeatherDay.from(today, start, courses, holidays),
        nextUp = if (missing) null else HomeHero.find(
            courses = courses + calendarSlots,
            startOfTerm = start,
            holidayDates = holidays,
            now = now,
            route = AppRoute.Schedule,
        ),
        scheduleMissing = missing,
        weekNumber = HomeHero.weekNumber(start, today),
        // 空堂建议只按课表算，不看系统日历
        freeGap = runCatching {
            val at = Clock.System.now()
            freeGapHint(todayScheduleItems(courses, start, at, holidays), at.toEpochMilliseconds())
        }.getOrNull(),
    )
}

@Stable
internal class KtorHomeState(pinned: List<String>?) {
    var nextUp by mutableStateOf<HomeNextUp?>(null)
    var weatherDay by mutableStateOf<HomeWeatherDay?>(null)
    var loaded by mutableStateOf(false)
    var scheduleMissing by mutableStateOf(false)
    var weekNumber by mutableIntStateOf(0)
    var stats by mutableStateOf<Map<String, HomeStat>>(emptyMap())
    var meals by mutableStateOf<MealFacts?>(null)
    var freeGap by mutableStateOf<String?>(null)
    var mealHint by mutableStateOf<String?>(null)

    /** 有一格取到了新的就加一，首页重读一遍本机。 */
    var statsRevision by mutableIntStateOf(0)
        private set

    /** 用户下拉的那一轮还没完。 */
    var pullRefreshing by mutableStateOf(false)
        private set
    var pinnedQuick by mutableStateOf(pinned)

    /** 刚从首页打开的功能，回来时它那张卡提前取一次。 */
    var opened: AppRoute? = null

    fun takeOpened(): AppRoute? = opened?.takeIf(HomeStatRoutes::has).also { opened = null }

    fun show(data: KtorHomeData) {
        nextUp = data.nextUp
        weatherDay = data.weatherDay
        scheduleMissing = data.scheduleMissing
        weekNumber = data.weekNumber
        freeGap = data.freeGap
        loaded = true
    }

    /** 刚离开的那一页可能已经写了新的，重读一遍本机。 */
    fun reread() {
        statsRevision++
    }

    private var scheduleFilled = false
    private val filling = Mutex()

    /** 补的途中再露出来一次就等前一次补完：两边不能同时登录。切到后台会取消，下次再补。 */
    private suspend fun fillSchedule(workspace: KtorWorkspace) = filling.withLock {
        if (!scheduleFilled) scheduleFilled = fillKtorSchedule(workspace)
    }

    /** 静默刷新到期的几格：不弹登录，取不到就留着原来的。 */
    suspend fun refresh(workspace: KtorWorkspace, force: Boolean = false, focus: AppRoute? = null) {
        if (workspace.isDemo || !workspace.isLoggedIn || force && pullRefreshing) return
        if (force) pullRefreshing = true
        try {
            fillSchedule(workspace)
            val reports = ktorTermReportEnv(workspace) ?: return
            HomeStatsRefresher.refreshDue(KtorHomeStatsHost(workspace, reports, ::reread), force, focus)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Log.w("KtorHome", "首页刷新失败", failure) // l10n-ignore
        } finally {
            if (force) pullRefreshing = false
        }
    }
}

private const val REREAD_DELAY_MS = 300L

internal data class HomePinEdit(val ids: List<String>, val removedIds: Set<String>)

/** 首页只提交当前可见的入口。保留暂时不可打开的插件页原有位置，移除操作只作用于可见项。 */
internal fun mergeHomePins(
    saved: List<String>,
    visible: List<AppRoute>,
    edited: List<AppRoute>,
): HomePinEdit {
    val visibleIds = visible.mapTo(mutableSetOf()) { it.id }
    val kept = edited.mapTo(linkedSetOf()) { it.id }
    val removedIds = visibleIds - kept
    val ids = kept.toMutableList()
    saved.forEachIndexed { index, id ->
        if (id !in visibleIds && id !in kept) {
            val route = appRouteOf(id)
            if (route is AppRoute.Plugin || route is AppRoute.PluginWeb) {
                ids.add(index.coerceAtMost(ids.size), id)
                kept.add(id)
            }
        }
    }
    return HomePinEdit(ids, removedIds)
}

internal fun mobileQuickRoutes(
    keys: List<String>,
    audience: AccountType,
    plugins: List<AppService>,
    openable: Set<String>,
    agentEnabled: Boolean,
): List<AppRoute> {
    val catalog = AppServices.homeFor(audience) + plugins.filter {
        it.showOnHome && (it.audience == null || it.audience == audience)
    }
    return keys.mapNotNull { key -> catalog.firstOrNull { it.route.id == key }?.route }
        .filter { it.id in openable && (agentEnabled || it != AppRoute.Agent) }
}

internal class KtorHomeHost(
    private val context: KtorPageContext,
    private val state: KtorHomeState,
    private val scope: CoroutineScope,
    private val usageStore: SiteUsageStore,
    private val today: () -> LocalDate,
    private val readFullName: () -> String,
    private val pluginServices: () -> List<AppService>,
    private val inboxProvider: () -> HomeInboxSummary?,
    private val cardCache: () -> MobileHomeCardCache,
    private val onCampus: () -> Boolean?,
    private val usageQuick: () -> List<String>,
    private val login: () -> SiteLoginHost,
    private val onUsageRecorded: () -> Unit,
    private val onPinsEdited: (removedIds: Set<String>) -> Unit,
    private val openProfile: () -> Unit,
    private val openHomeSettings: () -> Unit,
    private val dialPhone: (String) -> Unit,
) : HomeHost {
    private val workspace get() = context.workspace
    private val demo get() = workspace.demo
    private val showQuickActions get() = ktorSettings.showQuickActions

    override val inbox: HomeInboxSummary? get() = inboxProvider()
    override val appVersion: String get() = workspace.platform.appVersion
    override val agentEnabled: Boolean get() = ktorSettings.agentEnabled
    override val translationSources: List<L10nTbdSource> get() = listOf(AttendanceStrings)

    override val honoredCards: Set<HomeCard>
        get() = if (showQuickActions) HomeCard.entries.toSet() else HomeCard.entries.toSet() - HomeCard.QUICK_ACTIONS

    override val extraServices: List<AppService> get() = pluginServices()
    override val openableRouteIds: Set<String>
        get() {
            val base = KTOR_OPENABLE_ROUTE_IDS + workspace.platform.openableRouteIdsExtra
            val extras = pluginServices()
            return if (extras.isEmpty()) base
            else base + extras.map { it.route.id }
        }
    override val fitCardGroups: Boolean get() = workspace.platform.fitHomeCardGroups

    override val channelBadge: HomeChannelBadge?
        get() = if (ktorSettings.showChannelBanner && workspace.platform.appPreview) {
            HomeChannelBadge("Beta", workspace.platform.appVersion)
        } else null

    override val onChannelBadgeTap: () -> Unit
        get() = { showBriefMessage(DataStrings.current.ktorHomeBadgeSettingsTip) }

    override val quickRoutes: List<AppRoute>
        get() = if (!showQuickActions) emptyList() else {
            val pinned = state.pinnedQuick
            val openable = openableRouteIds
            val keys = pinned ?: usageQuick().filter { agentEnabled || it != AppRoute.Agent.id }
            val resolved = mobileQuickRoutes(keys, audience, pluginServices(), openable, agentEnabled)
            if (pinned == null) resolved.take(HomeQuickRoutes.MAX) else resolved
        }

    override val quickEditable: Boolean get() = showQuickActions

    override fun onQuickRoutesChange(routes: List<AppRoute>) {
        val edit = mergeHomePins(state.pinnedQuick.orEmpty(), quickRoutes, routes)
        state.pinnedQuick = edit.ids
        ktorSettings.pinnedQuickRoutes = edit.ids
        onPinsEdited(edit.removedIds)
    }

    override val audience: AccountType get() = workspace.accountType
    override val showsCampusWeather: Boolean get() = demo == null

    @Composable
    override fun weatherDay() = if (workspace.isLoggedIn) state.weatherDay else null

    override val meals: MealFacts? get() = state.meals

    // 饭点推荐优先于空堂建议；课表读完之前先不出，免得刚显示就被换掉
    override val hint: String? get() = if (state.loaded) state.mealHint ?: state.freeGap else null
    override val fullName: String get() = readFullName()
    override val dateLabel: String
        get() = today().let { "${L10nFormat.monthDay(it)} ${L10nFormat.weekdayFull(it.dayOfWeek)}" }
    override val weekNumber: Int get() = state.weekNumber
    override val statusLine: HomeStatusLine?
        get() = if (demo == null && workspace.isLoggedIn) {
            homeConnectionStatus(
                hasNetwork = workspace.platform.isOnline() != false,
                networkMode = ktorSettings.networkMode,
                onCampus = onCampus(),
                allSitesViaWebVpn = ktorSettings.allSitesViaWebVpn,
                restoring = false,
                login = login(),
            )
        } else null
    override val studySeatAccount: String? get() = if (workspace.isLoggedIn) workspace.accountId else null
    override val bulletins: List<Bulletin> get() = if (demo == null) workspace.bulletins.launch.hero else emptyList()

    override val nextUp: HomeNextUp?
        get() = when {
            !workspace.isLoggedIn -> HomeNextUp(
                icon = HomeHero.LOGIN_ICON,
                title = DataStrings.current.ktorHomeLoginForScheduleBalance,
            )
            else -> state.nextUp ?: HomeHero.placeholder(loaded = state.loaded, scheduleMissing = state.scheduleMissing)
        }

    override val glances: List<HomeGlanceItem>
        get() = if (!workspace.isLoggedIn) emptyList() else {
            val card = cardCache()
            val balance = if (card.hasBalance) {
                card.balance
            } else {
                state.stats[AppRoute.CampusCard.id]?.value?.removePrefix("¥")?.trim()?.toFloatOrNull() ?: -1f
            }
            val dailyRate = if (card.hasBalance) card.dailyRate else -1f
            homeGlances(balance, dailyRate, state.stats[EXAM_KEY])
        }

    override val stats: Map<String, HomeStat> get() = state.stats

    override val paymentAccount: String? get() = if (workspace.isLoggedIn) workspace.accountId else null

    override suspend fun paymentCode(): String? {
        if (demo != null || !workspace.isLoggedIn || !workspace.isCurrent()) return null
        return workspace.accounts.paymentCode(workspace.epoch, interactive = false).getBarCode()
    }

    override val canPullRefresh: Boolean get() = demo == null
    override val pullRefreshing: Boolean get() = state.pullRefreshing

    override fun onPullRefresh() {
        scope.launch { state.refresh(workspace, force = true) }
    }

    override fun onRoute(route: AppRoute) {
        val track = demo == null && workspace.isLoggedIn && route.id.none { it == '?' || it == '/' }
        val coursesOnBar = context.tabs.bar.any { it.id == BottomTab.COURSES.name }
        if (route == AppRoute.Schedule && coursesOnBar) {
            // 直接切标签不会走 AppRouter，只有这里需要自己记一次。
            if (track) usageStore.recordSiteUse(route.id)
            context.tabs.select(BottomTab.COURSES)
        } else {
            state.opened = route
            context.open(route)
        }
        if (track) onUsageRecorded()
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
                workspace.openAgentPrompt(link.removePrefix("agent:"), draftOnly = true) { onRoute(AppRoute.Agent) }
            }
            link.startsWith("tel:", ignoreCase = true) -> dialPhone(link.substring(4))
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
