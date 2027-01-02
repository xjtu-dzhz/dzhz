package com.xjtu.toolbox.web

import com.xjtu.toolbox.shell.forwardToPidai
import com.xjtu.toolbox.shell.askPidaiAbout
import com.xjtu.toolbox.auth.AccountType
import com.xjtu.toolbox.agent.AgentForward
import com.xjtu.toolbox.schedule.TermWeeks
import com.xjtu.toolbox.sports.sportsScheduleTerm
import com.xjtu.toolbox.sports.SportsWriteStore
import com.xjtu.toolbox.sports.CampusSportsPages
import com.xjtu.toolbox.core.net.CampusSportsNetApi
import com.xjtu.toolbox.ui.l10n.CommonStrings
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.attendance.AttendanceScreen
import com.xjtu.toolbox.bus.BusSource
import com.xjtu.toolbox.bus.CampusBusApi
import com.xjtu.toolbox.calendar.SchoolCalendarSource
import com.xjtu.toolbox.card.CampusCardScreen
import com.xjtu.toolbox.core.net.CampusAttendanceApi
import com.xjtu.toolbox.core.net.CampusCardNetApi
import com.xjtu.toolbox.core.net.CampusCouponApi
import com.xjtu.toolbox.core.net.CampusDegreeApi
import com.xjtu.toolbox.core.net.CampusEmptyRoomApi
import com.xjtu.toolbox.core.net.CampusFacultyApi
import com.xjtu.toolbox.core.net.CampusFeedbackApi
import com.xjtu.toolbox.core.net.CampusFitnessApi
import com.xjtu.toolbox.core.net.CampusIclassfaceApi
import com.xjtu.toolbox.core.net.CampusInboxApi
import com.xjtu.toolbox.core.net.CampusJiaocaiApi
import com.xjtu.toolbox.core.net.CampusJwappScoreApi
import com.xjtu.toolbox.core.net.CampusJwxtScheduleApi
import com.xjtu.toolbox.core.net.CampusLibraryApi
import com.xjtu.toolbox.core.net.CampusLmsApi
import com.xjtu.toolbox.core.net.CampusNoticeApi
import com.xjtu.toolbox.core.net.CampusPayApi
import com.xjtu.toolbox.core.net.CampusSchoolCalendarApi
import com.xjtu.toolbox.core.net.CampusSchoolCourseApi
import com.xjtu.toolbox.core.net.CampusTranscriptApi
import com.xjtu.toolbox.core.net.CampusWebVpnApi
import com.xjtu.toolbox.core.net.CampusYellowPageApi
import com.xjtu.toolbox.coupon.CouponScreen
import com.xjtu.toolbox.degree.DegreeScreen
import com.xjtu.toolbox.demo.DEMO_UNAVAILABLE
import com.xjtu.toolbox.demo.DemoBusSource
import com.xjtu.toolbox.demo.DemoScheduleHost
import com.xjtu.toolbox.demo.DemoScoreSupplement
import com.xjtu.toolbox.demo.DemoTextbooks
import com.xjtu.toolbox.demo.demoTipRouteIds
import com.xjtu.toolbox.dzpz.TranscriptScreen
import com.xjtu.toolbox.error.FriendlyError
import com.xjtu.toolbox.faculty.FacultySource
import com.xjtu.toolbox.feedback.FeedbackScreen
import com.xjtu.toolbox.feedback.FeedbackStore
import com.xjtu.toolbox.game.hop.HopScreen
import com.xjtu.toolbox.iclassface.IclassfaceScreen
import com.xjtu.toolbox.inbox.InboxScreen
import com.xjtu.toolbox.jiaocai.TextbookScreen
import com.xjtu.toolbox.jiaocai1.Jiaocai1LibraryScreen
import com.xjtu.toolbox.jiaocai1.Jiaocai1PageImages
import com.xjtu.toolbox.jiaocai1.Jiaocai1ReaderScreen
import com.xjtu.toolbox.jiaocai1.Jiaocai1ViewModel
import com.xjtu.toolbox.jiaocai1.ServeJiaocai1Api
import com.xjtu.toolbox.jwapp.JwappScoreScreen
import com.xjtu.toolbox.library.LibraryScreen
import com.xjtu.toolbox.lms.LmsScreen
import com.xjtu.toolbox.media.DownloadManagerScreen
import com.xjtu.toolbox.media.ServeDownloadsApi
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.nav.appRouteOf
import com.xjtu.toolbox.pay.PaymentCodeScreen
import com.xjtu.toolbox.pay.PaymentSelectionStore
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.platform.showBriefMessage
import com.xjtu.toolbox.schedule.ScheduleScreen
import com.xjtu.toolbox.schedule.SchoolCourseScreen
import com.xjtu.toolbox.shell.AppCorePorts
import com.xjtu.toolbox.shell.CommunityPortConfig
import com.xjtu.toolbox.shell.EmptyRoomPortConfig
import com.xjtu.toolbox.shell.MatchPortConfig
import com.xjtu.toolbox.shell.NotificationPortConfig
import com.xjtu.toolbox.shell.ShellPageInsets
import com.xjtu.toolbox.shell.WebVpnPortConfig
import com.xjtu.toolbox.shell.YellowPagePortConfig
import com.xjtu.toolbox.tips.TipsScreen
import com.xjtu.toolbox.web.l10n.WebStrings
import com.xjtu.toolbox.webvpn.WebVpnDenied
import io.github.dzhz.ui.controls.PillButton
import io.ktor.client.HttpClient

/** Web implementation of [AppCorePorts] consumed by `:core`'s [com.xjtu.toolbox.shell.AppCoreRouteContent]. */
internal class WebAppCorePorts(
    private val client: HttpClient,
    private val serveAuthorized: Boolean,
    private val demo: DemoScheduleHost?,
    private val visibleRouteIds: Set<String>,
    private val session: WebGithubSession,
    private val agent: WebAgent,
    private val accountsPage: @Composable () -> Unit,
    private val settingsPage: @Composable () -> Unit,
    private val onNavigateTarget: (WebTarget) -> Unit,
    /** 服务端当前账号的身份；还没读到、没登录按本科生算。 */
    private val accountType: () -> AccountType,
) : AppCorePorts {
    /** 有上一页就走浏览器的后退，直接打开的那一页没有上一页，回日程。 */
    override val onBack: () -> Unit = {
        if (browserRouteIndex() > 0) browserGo(-1) else onNavigateTarget(WebTarget.App(AppRoute.Schedule))
    }
    override val onNavigate: (AppRoute) -> Unit = { onNavigateTarget(WebTarget.App(it)) }
    override val onGoHome: () -> Unit = { onNavigateTarget(WebTarget.App(AppRoute.Schedule)) }
    override fun openExternalUrl(url: String) = openInNewTab(url)

    override fun schoolCalendarSource(): SchoolCalendarSource =
        demo?.schoolCalendar ?: CampusSchoolCalendarApi(client, API_BASE)
    override fun facultySource(): FacultySource = CampusFacultyApi(client, API_BASE)
    override fun yellowPageConfig() = YellowPagePortConfig(
        api = CampusYellowPageApi(client, API_BASE),
        errorText = { FriendlyError.of(it, WebStrings.current.appYellowPageLoad) },
    )
    override fun busSource(): BusSource? = if (demo != null) DemoBusSource else CampusBusApi(client, API_BASE)
    override fun emptyRoomConfig(): EmptyRoomPortConfig {
        val prefs = keyValueStore("empty_room")
        return EmptyRoomPortConfig(
            source = demo?.emptyRooms ?: CampusEmptyRoomApi(client, API_BASE),
            accountType = null,
            showCdnTip = demo == null && !prefs.getBoolean("empty_room_cdn_tip", false),
            onCdnTipRead = { prefs.putBoolean("empty_room_cdn_tip", true) },
        )
    }
    override fun notificationConfig() = NotificationPortConfig(
        source = CampusNoticeApi(client, API_BASE),
        preferences = demo?.let { keyValueStore("notification_sources_demo") },
        onNavigate = { r ->
            if (demo != null && r is AppRoute.Browser) {
                r.url.takeIf { it.startsWith("https://") || it.startsWith("http://") }?.let(::openInNewTab)
            } else onNavigateTarget(WebTarget.App(r))
        },
        onAskAgent = askAgent(),
    )
    /** 小岱要登录服务端才能用，打不开时页面上不给入口。 */
    private fun askAgent() = if (AppRoute.Agent.id in visibleRouteIds) forwardToPidai(onNavigate) else null
    override fun communityConfig() = CommunityPortConfig(
        session = session,
        deviceAuth = WebGithubDeviceAuth(session),
    )
    override fun matchConfig() = MatchPortConfig(
        host = WebMatchHost(),
        scanner = WebMatchScanner(),
    )
    override fun webVpnConfig(): WebVpnPortConfig? =
        WebVpnPortConfig(
            codec = CampusWebVpnApi(client, API_BASE),
            onOpenWithWebVpn = { openInNewTab(it) },
            onOpenApply = { openInNewTab(WebVpnDenied.APPLY_URL) },
        )

    @Composable
    override fun unavailable(route: AppRoute) {
        if (WebSupport.isOpenable(route)) WebSupportMismatchScreen(route, onNavigateTarget)
        else NotPortedScreen(onNavigateTarget)
    }

    @Composable
    override fun renderHostRoute(route: AppRoute, insets: ShellPageInsets) {
        val strings = WebStrings.current
        when (route) {
            AppRoute.Accounts -> accountsPage()
            AppRoute.Settings -> settingsPage()
            AppRoute.Schedule -> WebSchedulePage(client, serveAuthorized, demo) { host ->
                Box(Modifier.weight(1f)) {
                    ScheduleScreen(
                        host = host,
                        onBack = {},
                        contentBottomPadding = insets.bottomBarReserve,
                        onNavigate = { r ->
                            when (r) {
                                is AppRoute.Browser -> if (demo != null) onNavigateTarget(WebTarget.App(r))
                                else if (r.url.isNotBlank()) navigateSameTab(r.url)
                                else -> onNavigateTarget(WebTarget.App(r))
                            }
                        },
                    )
                }
            }
            AppRoute.Main -> WebHomeScreen(
                client = client,
                serveAuthorized = serveAuthorized,
                demo = demo,
                insets = insets,
                visibleRouteIds = visibleRouteIds,
                audience = accountType(),
                onNavigate = onNavigateTarget,
            )
            AppRoute.Agent -> {
                WebAgentScreen(agent = agent, demo = demo != null, bottomPadding = insets.bottomBarReserve, onNavigate = onNavigateTarget)
            }
            AppRoute.Tips -> TipsScreen(
                onBack = onBack,
                onRoute = { onNavigateTarget(WebTarget.App(it)) },
                openableRouteIds = demo?.let { demoTipRouteIds().intersect(visibleRouteIds) },
            )
            is AppRoute.Browser -> {
                val safeUrl = sanitizeExternalUrl(route.url)
                if (safeUrl != null) {
                    WebUnavailableScreen(title = strings.appExternalLinkTitle, why = safeUrl) {
                        PillButton(text = strings.appExternalLinkOpen, onClick = { openInNewTab(safeUrl) }, primary = true)
                    }
                } else {
                    WebUnavailableScreen(title = strings.appUnsupportedLinkTitle, why = strings.appUnsupportedLinkWhy) {
                        PillButton(text = strings.appBackSchedule, onClick = onBack, primary = true)
                    }
                }
            }
            AppRoute.Fitness -> WebSportsPage(client, onBack)
            AppRoute.GameHop -> HopScreen(onBack = onBack, landmarkImages = rememberWebHopLandmarkImages())
            AppRoute.GameMerge -> WebGameMergeScreen(onBack = onBack)
            AppRoute.SchoolCourse -> SchoolCourseScreen(
                source = demo?.student?.schoolCourses ?: remember(client) { CampusSchoolCourseApi(client, API_BASE) },
                onBack = onBack,
            )
            AppRoute.Judge -> if (accountType() == AccountType.POSTGRADUATE) {
                // 服务端只接了本科的评教系统
                WebUnavailableScreen(title = strings.judgeTitle, why = strings.judgePostgraduateWhy) {
                    PillButton(text = CommonStrings.current.back, onClick = onBack, primary = true)
                }
            } else WebJudgeScreen(client, onBack = onBack)
            AppRoute.Inbox -> InboxScreen(
                source = remember(client) { CampusInboxApi(client, API_BASE) },
                onBack = onBack,
                onOpen = { id ->
                    when (val r = appRouteOf(id)) {
                        is AppRoute.Browser -> openInNewTab(r.url)
                        null -> Unit
                        else -> onNavigateTarget(WebTarget.App(r))
                    }
                },
                onAskPidai = if (AppRoute.Agent.id in visibleRouteIds) askPidaiAbout(onNavigate) else null,
                onForwardToAgent = askAgent(),
            )
            AppRoute.CampusCard -> CampusCardScreen(
                source = demo?.student?.campusCard ?: remember(client) { CampusCardNetApi(client, API_BASE) },
                onBack = onBack,
                onOpenCoupon = { onNavigate(AppRoute.Coupon) },
                // 网页没有加餐券的本机摘要，入口照给，不带数字
                couponStat = if (demo == null) { { null } } else null,
            )
            AppRoute.Venue -> WebVenueScreen(client = client, onBack = onBack)
            AppRoute.Library -> {
                val hintPrefs = remember { keyValueStore("feature_hints") }
                LibraryScreen(
                    demo = demo != null,
                    source = demo?.library ?: remember(client) { CampusLibraryApi(client, API_BASE) },
                    onBack = onBack,
                    showFirstUseHint = demo == null && !hintPrefs.getBoolean("library_hint_shown", false),
                    onFirstUseHintRead = { hintPrefs.putBoolean("library_hint_shown", true) },
                )
            }
            AppRoute.Transcript -> Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    TranscriptScreen(
                        source = remember(client) { CampusTranscriptApi(client, API_BASE) },
                        onBack = onBack,
                        saveSink = WebTranscriptSaveSink,
                    )
                }
            }
            AppRoute.Attendance -> Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    AttendanceScreen(
                        source = demo?.student?.attendance ?: remember(client) { CampusAttendanceApi(client, API_BASE) },
                        onBack = onBack,
                        onOpenIclassface = if (demo == null) { { onNavigate(AppRoute.Iclassface) } } else null,
                    )
                }
            }
            AppRoute.Coupon -> Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    CouponScreen(source = remember(client) { CampusCouponApi(client, API_BASE) }, onBack = onBack)
                }
            }
            is AppRoute.Lms -> WebLmsPage(route, client, demo, onBack, askAgent())
            AppRoute.Jiaocai -> if (demo != null) {
                val textbooks = remember(demo) { DemoTextbooks(demo) }
                TextbookScreen(
                    source = textbooks,
                    termTextbooks = textbooks,
                    onBack = onBack,
                    onOpenBook = { ssno, title -> onNavigateTarget(WebTarget.App(AppRoute.Jiaocai1Reader(ssno, title))) },
                    onUnavailableLibrary = { showBriefMessage(DEMO_UNAVAILABLE) },
                )
            } else Column(Modifier.fillMaxSize()) {
                val api = remember(client) { ServeJiaocai1Api(client, API_BASE) }
                Box(Modifier.weight(1f)) {
                    TextbookScreen(
                        source = remember(client) { CampusJiaocaiApi(client, API_BASE) },
                        termTextbooks = remember(client) { WebJiaocaiTermTextbooks(CampusJwxtScheduleApi(client, API_BASE)) },
                        jiaocai1Source = remember(api) { WebJiaocai1Source(api) },
                        jiaocai1Shelf = remember(api) { WebJiaocai1ShelfStore(api) },
                        jiaocai1Cache = null,
                        onBack = onBack,
                        onOpenBook = { ssno, title -> onNavigateTarget(WebTarget.App(AppRoute.Jiaocai1Reader(ssno, title))) },
                    )
                }
            }
            AppRoute.Jiaocai1 -> {
                val api = remember(client) { ServeJiaocai1Api(client, API_BASE) }
                val source = remember(api) { WebJiaocai1Source(api) }
                val shelf = remember(api) { WebJiaocai1ShelfStore(api) }
                val vm: Jiaocai1ViewModel = viewModel(key = "jiaocai1-library-web") { Jiaocai1ViewModel(source, shelf) }
                vm.bind()
                Jiaocai1LibraryScreen(
                    vm = vm,
                    images = remember(source) { Jiaocai1PageImages(source) },
                    onBack = onBack,
                    onOpenBook = { ssno, title -> onNavigateTarget(WebTarget.App(AppRoute.Jiaocai1Reader(ssno, title))) },
                )
            }
            is AppRoute.Jiaocai1Reader -> {
                val api = remember(client) { ServeJiaocai1Api(client, API_BASE) }
                Jiaocai1ReaderScreen(
                    source = remember(api) { WebJiaocai1Source(api) },
                    shelfStore = remember(api) { WebJiaocai1ShelfStore(api) },
                    ssno = route.ssno,
                    fallbackTitle = route.title,
                    onBack = onBack,
                )
            }
            AppRoute.JwappScore -> Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    val scoreSource = if (demo == null) remember(client) { CampusJwappScoreApi(client, API_BASE) } else null
                    JwappScoreScreen(
                        source = demo?.student?.scores ?: scoreSource,
                        onBack = onBack,
                        onOpenTranscript = if (demo == null && accountType() == AccountType.UNDERGRADUATE) { { onNavigate(AppRoute.Transcript) } } else null,
                        jwxt = if (demo != null) remember(demo) { DemoScoreSupplement(demo.student) } else scoreSource,
                        sampleReport = demo != null,
                        cache = null,
                    )
                }
            }
            AppRoute.DegreeProgress -> if (demo != null) {
                DegreeScreen(source = demo.degree, onBack = onBack)
            } else {
                DegreeScreen(source = remember(client) { CampusDegreeApi(client, API_BASE) }, onBack = onBack, onAskAgent = askAgent())
            }
            AppRoute.Iclassface -> Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    IclassfaceScreen(source = remember(client) { CampusIclassfaceApi(client, API_BASE) }, onBack = onBack)
                }
            }
            AppRoute.PaymentCode -> Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    PaymentCodeScreen(
                        source = remember(client) { CampusPayApi(client, API_BASE) },
                        selections = remember(AccountContext.safeSuffix()) {
                            PaymentSelectionStore(keyValueStore("payment_code" + AccountContext.safeSuffix()))
                        },
                        onDismiss = onBack,
                    )
                }
            }
            AppRoute.Zyxf -> WebUnavailableScreen(title = strings.appZyxfTitle, why = strings.appZyxfWhy) {
                PillButton(strings.appZyxfOpen, onClick = { openInNewTab("https://zyxf.top") })
            }
            AppRoute.Feedback -> Column(Modifier.fillMaxSize()) {
                WebGapNote(strings.appFeedbackGapNote)
                Box(Modifier.weight(1f)) {
                    FeedbackScreen(
                        source = remember(client) { CampusFeedbackApi(client, API_BASE) },
                        store = if (demo != null) FeedbackStore.demo else FeedbackStore,
                        onOpenUrl = { openInNewTab(it) },
                        onBack = onBack,
                        onOpenCommunity = if (demo == null) ({ onNavigateTarget(WebTarget.App(AppRoute.Community)) }) else null,
                    )
                }
            }
            is AppRoute.DownloadManager -> {
                val host = remember(client) { WebDownloadsHost(ServeDownloadsApi(client, API_BASE)) }
                DownloadManagerScreen(host = host, onBack = onBack, dirInfo = host.dirInfo, files = null)
            }
            else -> unavailable(route)
        }
    }
}

/** 校园体育：只读，选课在手机或桌面上办。 */
@Composable
private fun WebSportsPage(client: HttpClient, back: () -> Unit) {
    val fitness = remember(client) { CampusFitnessApi(client, API_BASE) }
    val schedule = remember(client) { WebScheduleSource(client) }
    CampusSportsPages(
        source = remember(client) { CampusSportsNetApi(client, API_BASE) },
        fitnessSource = fitness,
        accountKey = "web_$serveIdentityGeneration",
        writeStore = remember { SportsWriteStore() },
        onBack = back,
        onOpenWeb = { openInNewTab(it) },
        loadTermStart = { term -> sportsScheduleTerm(term.name)?.let { TermWeeks.dateOf(schedule.termStartDate(it), 1, 1) } },
    )
}

@Composable
private fun WebLmsPage(
    route: AppRoute.Lms,
    client: HttpClient,
    demo: DemoScheduleHost?,
    back: () -> Unit,
    onAskAgent: ((AgentForward) -> Unit)?,
) {
    if (demo != null) {
        LmsScreen(
            source = demo.lms,
            initialCourseId = route.courseId,
            initialActivityId = route.activityId,
            initialBulletinId = route.bulletinId,
            initialMessages = route.messages,
            onBack = back,
        )
    } else {
        val hintPrefs = remember { keyValueStore("feature_hints") }
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) {
                LmsScreen(
                    source = remember(client) { CampusLmsApi(client, API_BASE) },
                    onBack = back,
                    initialCourseId = route.courseId,
                    initialActivityId = route.activityId,
                    initialBulletinId = route.bulletinId,
                    initialMessages = route.messages,
                    cacheStore = null,
                    showFirstUseHint = !hintPrefs.getBoolean("lms_hint_shown", false),
                    onFirstUseHintRead = { hintPrefs.putBoolean("lms_hint_shown", true) },
                    videoPlayer = null,
                    onAskAgent = onAskAgent,
                    onOpenUrl = { url -> navigateSameTab(url) },
                )
            }
        }
    }
}

@Composable
private fun NotPortedScreen(onNavigate: (WebTarget) -> Unit) {
    val strings = WebStrings.current
    WebUnavailableScreen(title = strings.appNotPortedTitle, why = strings.appNotPortedWhy) {
        PillButton(text = CommonStrings.current.back, onClick = { onNavigate(WebTarget.App(AppRoute.Schedule)) }, primary = true)
    }
}
