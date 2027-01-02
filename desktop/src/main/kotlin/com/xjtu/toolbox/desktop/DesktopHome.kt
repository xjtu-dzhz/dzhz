package com.xjtu.toolbox.desktop

import com.xjtu.toolbox.webvpn.WebVpnUtil
import com.xjtu.toolbox.shell.ShellHomeScreen
import com.xjtu.toolbox.search.campusDirectories
import com.xjtu.toolbox.main.MobileSearchHost
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.attendance.l10n.AttendanceStrings
import com.xjtu.toolbox.desktop.l10n.DesktopStrings
import com.xjtu.toolbox.auth.AccountType
import com.xjtu.toolbox.bulletin.Bulletin
import com.xjtu.toolbox.home.EXAM_KEY
import com.xjtu.toolbox.home.HomeCard
import com.xjtu.toolbox.home.HomeCards
import com.xjtu.toolbox.home.HomeGlanceItem
import com.xjtu.toolbox.home.HomeHero
import com.xjtu.toolbox.home.HomeHost
import com.xjtu.toolbox.home.HomeIcons
import com.xjtu.toolbox.home.HomeInboxSummary
import com.xjtu.toolbox.home.HomeNextUp
import com.xjtu.toolbox.home.HomeQuickRoutes
import com.xjtu.toolbox.home.HomeStat
import com.xjtu.toolbox.home.HomeStatStore
import com.xjtu.toolbox.home.HomeStatsRefresher
import com.xjtu.toolbox.home.collectHomeStats
import com.xjtu.toolbox.home.HomeTone
import com.xjtu.toolbox.home.homeDateLabel
import com.xjtu.toolbox.home.openHomeLink
import com.xjtu.toolbox.inbox.InboxStore
import com.xjtu.toolbox.l10n.L10nTbdSource
import com.xjtu.toolbox.demo.DemoScheduleHost
import com.xjtu.toolbox.demo.homeStats
import com.xjtu.toolbox.demo.nextUp
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.nav.SeamlessCardSource
import com.xjtu.toolbox.schedule.ScheduleCache
import com.xjtu.toolbox.schedule.ScheduleCacheStore
import com.xjtu.toolbox.shell.ShellHomeState
import com.xjtu.toolbox.shell.loadShellHomeSnapshot
import com.xjtu.toolbox.shell.rememberShellHomeData
import com.xjtu.toolbox.util.singletonState
import com.xjtu.toolbox.util.todayOnCampus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** 桌面端的首页（`AppRoute.Main`）—— 与 Android 的首页是同一份屏（`:feature:home` 的 [HomeScreen]）。 */
@Composable
internal fun DesktopHomeScreen(
    auth: DesktopAuth,
    demo: DemoScheduleHost? = null,
    bulletins: DesktopBulletins,
    bottomPadding: Dp = 0.dp,
    onNavigate: (DesktopTarget) -> Unit,
) {
    val campusNow = com.xjtu.toolbox.ui.rememberCampusNow()
    val accountId = if (demo == null) AccountContext.activeAccountId else demo.student.studentId
    val host = demo ?: remember(auth) { DesktopScheduleHost(auth) }
    val cache: ScheduleCacheStore = remember(accountId) { host.cache(accountId) }
    val state = remember(accountId) { ShellHomeState(desktopSettings.pinnedQuickRoutes) }
    // 有一格取到了新的就加一，首页重读一遍本机
    var statsRevision by remember(accountId) { mutableIntStateOf(0) }

    // ── 课表族缓存里那几样（下一项安排 / 教学周 / 各功能此刻的状态）──
    // 只在「进这一屏」「切账号」「课表同步过」时读一次；读的都是本机缓存，一个请求都不发。
    val demoBooking = demo?.library?.currentBooking?.collectAsState(initial = demo.library.bookingInfo())?.value
    rememberShellHomeData(state, accountId, demo?.scheduleRevision ?: DesktopHomeSignals.scheduleVersion, campusNow, demoBooking, statsRevision) {
        // 一轮里会接连变好几次，合在一起读
        if (state.isLoaded) delay(300)
        loadShellHomeSnapshot(
            cache = cache,
            holidays = { host.holidays.peekCached(it).keys },
            rememberCourseNames = host.rememberCourseNames,
            customCourses = { code -> if (accountId.isNullOrBlank()) emptyList() else host.customCourses.getByTerm(accountId, code) },
            includeWeatherDay = demo == null,
            nextUpOverride = if (demo != null) ({ _ -> demo.nextUp(campusNow) }) else null,
            weekNumberOverride = { today, schedule -> demo?.schoolCalendar?.currentTerm?.currentWeek(today) ?: schedule.weekNumber },
            statsOverride = { today -> demo?.homeStats(today) ?: collectHomeStats(DesktopHomeLocal(accountId, host, cache), HomeStatStore(cache)) },
            readContext = Dispatchers.IO,
        )
    }

    // 桌面首页只取不用登录的几格：学校那边的登录留给用户打开功能时
    if (demo == null) LaunchedEffect(accountId) {
        while (true) {
            val ran = HomeStatsRefresher.refreshDue(
                DesktopHomeStatsHost(accountId, DesktopHomeLocal(accountId, host, cache), DesktopTermReportEnv(auth)) { statsRevision++ },
            )
            // 上一次打开首页的那一轮还没收尾，等一会儿再来
            delay(if (ran) 10.minutes else 10.seconds)
        }
    }

    // 换了版本会清掉课表缓存：登录好了就静默补一次，不等用户进日程页
    if (demo == null) LaunchedEffect(accountId, auth.loggedIn) {
        if (!auth.loggedIn || accountId in DesktopHomeSignals.filledAccounts) return@LaunchedEffect
        if (withContext(Dispatchers.IO) { ScheduleCache.isComplete(cache) } || fillDesktopSchedule(auth)) {
            DesktopHomeSignals.filledAccounts += accountId
        }
    }

    val inboxVersion = InboxStore.version
    val inbox = if (demo == null) remember(inboxVersion, accountId) {
        HomeCards.inboxSummary(InboxStore.load(accountId), Clock.System.now().toEpochMilliseconds())
            .takeUnless { it.isEmpty }
    } else null

    // 姓名登录后才取到，跟着登录状态和首页刷新重读
    val fullName = remember(accountId, auth.loggedIn, statsRevision) { demo?.student?.name ?: auth.savedFullName() }

    ShellHomeScreen(
        host = DesktopHomeHost(
            bulletinHost = bulletins,
            demo = demo,
            fullName = fullName,
            state = state,
            inboxSummary = inbox,
            // 「今天」每次重组现取：跨零点还开着的窗口，日期那一行自己就跟上了
            today = { todayOnCampus() },
            onNavigate = onNavigate,
            showQuickActions = desktopSettings.showQuickActions,
            onPinQuick = { desktopSettings.pinnedQuickRoutes = it },
        ),
        search = MobileSearchHost(
            accountType = if (demo == null) AccountContext.activeAccountType else AccountType.UNDERGRADUATE,
            directories = remember(cache, demo) { campusDirectories(cache.takeIf { demo == null }, null) },
            openWithWebVpn = { url -> openInBrowser(WebVpnUtil.toVpnUrl(url)) },
        ),
        onOpenUrl = { url -> desktopBrowserTarget(url)?.let { openInBrowser(it) } },
        extraBottomPadding = bottomPadding,
    )
}

/** 桌面端首页的宿主面 —— 「这一端有什么」，与 `DesktopScheduleHost` / `DesktopSettingsHost`同一套纪律。 */
internal class DesktopHomeHost(
    private val bulletinHost: DesktopBulletins,
    private val state: ShellHomeState,
    /** 「待办与消息」那一格；null = 不画（没有待办也没有未读时就不画，免得画个 0）。 */
    private val inboxSummary: HomeInboxSummary?,
    /** 「今天」由调用方给：屏上那行日期跟着重组走，测试里要能钉死。 */
    private val today: () -> LocalDate,
    private val onNavigate: (DesktopTarget) -> Unit,
    /** 设置里的「常用功能」开关。 */
    private val showQuickActions: Boolean = true,
    /** 用户在首页上改了常用入口：落盘（路由 id，按显示顺序）。 */
    private val onPinQuick: (List<String>) -> Unit = {},
    private val demo: DemoScheduleHost? = null,
    override val fullName: String = demo?.student?.name.orEmpty(),
) : HomeHost {

    override val appVersion: String = DesktopBuildConfig.VERSION_NAME
    override val translationSources: List<L10nTbdSource> get() = listOf(AttendanceStrings)

    /**
     * 关掉「常用功能」时连卡片组也不认这一档：否则保存过的分组会在「卡片组」首页里照旧显示。
     * 只影响画不画，不动已保存的布局 —— 开关打开后分组原样回来。
     */
    override val honoredCards: Set<HomeCard> =
        if (showQuickActions) HomeCard.entries.toSet() else HomeCard.entries.toSet() - HomeCard.QUICK_ACTIONS

    /** 常用入口：置顶过按置顶的，没有就用 [HomeQuickRoutes.defaults]（桌面不记点击次数）。 */
    override val quickRoutes: List<AppRoute>
        get() = if (!showQuickActions) emptyList() else {
            HomeQuickRoutes.resolve(state.pinnedQuick ?: HomeQuickRoutes.defaults(openableRouteIds), audience)
                .filter { it.id in openableRouteIds }
        }

    override val quickEditable: Boolean get() = showQuickActions

    override fun onQuickRoutesChange(routes: List<AppRoute>) {
        val ids = routes.map { it.id }
        state.pinnedQuick = ids
        onPinQuick(ids)
    }

    override val audience: AccountType = if (demo == null) AccountContext.activeAccountType else AccountType.UNDERGRADUATE


    @Composable
    override fun weatherDay() = state.weatherDay
    override val showsCampusWeather: Boolean get() = demo == null

    override val dateLabel: String get() = homeDateLabel(today())

    override val weekNumber: Int get() = state.weekNumber

    override val bulletins: List<Bulletin> get() = if (demo == null) bulletinHost.heroBulletins else emptyList()

    override val studySeatAccount: String?
        get() = if (demo != null) com.xjtu.toolbox.account.DEMO_ACCOUNT_ID else com.xjtu.toolbox.account.AccountContext.activeAccountId

    override val nextUp: HomeNextUp?
        get() = state.nextUp ?: HomeHero.placeholder(loaded = state.isLoaded, scheduleMissing = state.scheduleDataMissing)

    override val glances: List<HomeGlanceItem>
        get() = buildList {
            val strings = DesktopStrings.current
            add(
                HomeGlanceItem(
                    icon = HomeIcons.of(AppRoute.Community),
                    label = strings.glanceCommunityLabel,
                    value = strings.glanceCommunityValue,
                    caption = strings.glanceCommunityCaption,
                    route = AppRoute.Community,
                )
            )
            // 考试那一格：表里有才画（读的是缓存里的考试表，与 `:app` 同一个键）
            state.stats[EXAM_KEY]?.let { exam ->
                add(
                    HomeGlanceItem(
                        icon = HomeHero.EXAM_ICON,
                        label = exam.detail?.substringBefore(" · ")?.ifBlank { null } ?: strings.glanceNextExam,
                        value = exam.value,
                        caption = exam.detail?.substringAfter(" · ", "")?.ifBlank { null },
                        tone = HomeTone.ACCENT,
                        route = AppRoute.Schedule,
                    )
                )
            }
        }

    override val stats: Map<String, HomeStat> get() = state.stats

    override val inbox: HomeInboxSummary? get() = inboxSummary

    /** 这一端真能打开的路由（见 [DESKTOP_OPENABLE_ROUTE_IDS]）—— 打不开的入口不画。 */
    override val openableRouteIds: Set<String>
        get() = if (desktopSettings.agentEnabled) DESKTOP_OPENABLE_ROUTE_IDS
        else DESKTOP_OPENABLE_ROUTE_IDS - AppRoute.Agent.id
    override val fitCardGroups: Boolean get() = true

    override fun onRoute(route: AppRoute) {
        onNavigate(DesktopTarget.App(route))
    }

    /** 电脑不能拨号，黄页的电话点了进黄页。 */
    override fun onOpenLink(link: String) {
        val route = if (link.startsWith("tel:")) AppRoute.YellowPage else openHomeLink(link)
        if (route != null) onRoute(route)
    }

    override fun onProfile() {
        onNavigate(DesktopTarget.Profile)
    }

    override fun onBulletinTap(bulletin: Bulletin) = bulletinHost.onTap(bulletin)

    /** 「查看详情」进站内公告详情页（与 `:app` 同一屏）：只有正文的公告也能看全。 */
    override fun onBulletinDetail(bulletin: Bulletin, source: SeamlessCardSource?) =
        onNavigate(DesktopTarget.App(AppRoute.NoticeDetail.of(bulletin)))

    override fun onBulletinDismiss(bulletin: Bulletin) = bulletinHost.dismissHero(bulletin)
}

/** 这一端真能打开的路由 id —— 首页宫格按它筛：打不开的入口不画 （与「点了会失败的按钮一个都不画」同一条纪律）。 */
internal val DESKTOP_OPENABLE_ROUTE_IDS: Set<String> = buildSet {
    DESKTOP_SUPPORTED_ROUTES.forEach { add(it.first.id) }
}

/** 「课表落地了」这条跨层信号在桌面上的落点 —— `:app` 那份是 `HomeSignals`（首页 Hero 靠它重读课表缓存）。 */
internal object DesktopHomeSignals {

    var scheduleVersion by singletonState { mutableIntStateOf(0) }
        private set

    /** 这次启动已经替哪些账号补过课表：有一项一直取不到时，不必每次回首页都再查。 */
    val filledAccounts = mutableSetOf<String?>()

    fun onScheduleSynced() {
        scheduleVersion++
    }
}
