package com.xjtu.toolbox.web

import com.xjtu.toolbox.schedule.TermWeeks
import com.xjtu.toolbox.sports.sportsScheduleTerm
import com.xjtu.toolbox.sports.SportsWriteStore
import com.xjtu.toolbox.sports.CampusSportsPages
import com.xjtu.toolbox.core.net.CampusSportsNetApi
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
import com.xjtu.toolbox.core.net.ApiMode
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
import com.xjtu.toolbox.fitness.FitnessScreen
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
    private val mode: ApiMode,
    private val serveAuthorized: Boolean,
    private val demo: DemoScheduleHost?,
    private val visibleRouteIds: Set<String>,
    private val session: WebGithubSession,
    private val agent: WebAgent,
    private val accountsPage: @Composable () -> Unit,
    private val settingsPage: @Composable () -> Unit,
    private val onNavigateTarget: (WebTarget) -> Unit,
) : AppCorePorts {
    override val onBack: () -> Unit = { onNavigateTarget(WebTarget.App(AppRoute.Schedule)) }
    override val onNavigate: (AppRoute) -> Unit = { onNavigateTarget(WebTarget.App(it)) }
    override val onGoHome: () -> Unit = { onNavigateTarget(WebTarget.App(AppRoute.Schedule)) }
    override fun openExternalUrl(url: String) = openInNewTab(url)

    override fun schoolCalendarSource(): SchoolCalendarSource =
        demo?.schoolCalendar ?: CampusSchoolCalendarApi(client, API_BASE, mode)
    override fun facultySource(): FacultySource = CampusFacultyApi(client, API_BASE, mode)
    override fun yellowPageConfig() = YellowPagePortConfig(
        api = CampusYellowPageApi(client, API_BASE, mode),
        errorText = { FriendlyError.of(it, WebStrings.current.appYellowPageLoad) },
    )
    override fun busSource(): BusSource? = when {
        demo != null -> DemoBusSource
        mode == ApiMode.SERVE -> CampusBusApi(client, API_BASE)
        else -> null
    }
    override fun emptyRoomConfig(): EmptyRoomPortConfig {
        val prefs = keyValueStore("empty_room")
        return EmptyRoomPortConfig(
            source = demo?.emptyRooms ?: CampusEmptyRoomApi(client, API_BASE, mode),
            accountType = null,
            showCdnTip = demo == null && !prefs.getBoolean("empty_room_cdn_tip", false),
            onCdnTipRead = { prefs.putBoolean("empty_room_cdn_tip", true) },
        )
    }
    override fun notificationConfig() = NotificationPortConfig(
        source = CampusNoticeApi(client, API_BASE, mode),
        preferences = demo?.let { keyValueStore("notification_sources_demo") },
        onNavigate = { r ->
            if (demo != null && r is AppRoute.Browser) {
                r.url.takeIf { it.startsWith("https://") || it.startsWith("http://") }?.let(::openInNewTab)
            } else onNavigateTarget(WebTarget.App(r))
        },
    )
    override fun communityConfig() = CommunityPortConfig(
        session = session,
        deviceAuth = WebGithubDeviceAuth(session),
    )
    override fun matchConfig() = MatchPortConfig(
        host = WebMatchHost(),
        scanner = WebMatchScanner(),
    )
    override fun webVpnConfig(): WebVpnPortConfig? =
        if (mode != ApiMode.SERVE) null
        else WebVpnPortConfig(
            codec = CampusWebVpnApi(client, API_BASE, mode),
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
            AppRoute.Schedule -> WebSchedulePage(client, mode, serveAuthorized, demo) { host ->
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
                mode = mode,
                demo = demo,
                insets = insets,
                visibleRouteIds = visibleRouteIds,
                onNavigate = onNavigateTarget,
            )
            AppRoute.Agent -> if (mode != ApiMode.SERVE) {
                WebServeOnlyScreen(title = strings.agentScreenTitle)
            } else {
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
            AppRoute.Fitness -> WebSportsPage(client, mode, onBack)
            AppRoute.CampusBus -> WebServeOnlyScreen(title = strings.appBusTitle)
            AppRoute.GameHop -> HopScreen(onBack = onBack, landmarkImages = rememberWebHopLandmarkImages())
            AppRoute.GameMerge -> WebGameMergeScreen(onBack = onBack)
            AppRoute.SchoolCourse -> SchoolCourseScreen(
                source = demo?.student?.schoolCourses ?: remember(client, mode) { CampusSchoolCourseApi(client, API_BASE, mode) },
                onBack = onBack,
            )
            AppRoute.Judge -> WebJudgeScreen(client, mode, onBack = onBack)
            AppRoute.Inbox -> InboxScreen(
                source = remember(client, mode) { CampusInboxApi(client, API_BASE, mode) },
                onBack = onBack,
                onOpen = { id ->
                    when (val r = appRouteOf(id)) {
                        is AppRoute.Browser -> openInNewTab(r.url)
                        null -> Unit
                        else -> onNavigateTarget(WebTarget.App(r))
                    }
                },
            )
            AppRoute.CampusCard -> CampusCardScreen(
                source = demo?.student?.campusCard ?: remember(client, mode) { CampusCardNetApi(client, API_BASE, mode) },
                onBack = onBack,
            )
            AppRoute.Venue -> WebVenueScreen(client = client, mode = mode, onBack = onBack)
            AppRoute.Library -> {
                val hintPrefs = remember { keyValueStore("feature_hints") }
                LibraryScreen(
                    demo = demo != null,
                    source = demo?.library ?: remember(client, mode) { CampusLibraryApi(client, API_BASE, mode) },
                    onBack = onBack,
                    showFirstUseHint = demo == null && !hintPrefs.getBoolean("library_hint_shown", false),
                    onFirstUseHintRead = { hintPrefs.putBoolean("library_hint_shown", true) },
                )
            }
            AppRoute.Transcript -> if (mode != ApiMode.SERVE) {
                WebServeOnlyScreen(title = strings.appTranscriptTitle)
            } else Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    TranscriptScreen(
                        source = remember(client, mode) { CampusTranscriptApi(client, API_BASE, mode) },
                        onBack = onBack,
                        saveSink = WebTranscriptSaveSink,
                    )
                }
            }
            AppRoute.Attendance -> if (demo == null && mode != ApiMode.SERVE) {
                WebServeOnlyScreen(title = strings.appAttendanceTitle)
            } else Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    AttendanceScreen(
                        source = demo?.student?.attendance ?: remember(client, mode) { CampusAttendanceApi(client, API_BASE, mode) },
                        onBack = onBack,
                        onOpenIclassface = null,
                    )
                }
            }
            AppRoute.Coupon -> if (mode != ApiMode.SERVE) {
                WebServeOnlyScreen(title = strings.appCouponTitle)
            } else Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    CouponScreen(source = remember(client, mode) { CampusCouponApi(client, API_BASE, mode) }, onBack = onBack)
                }
            }
            is AppRoute.Lms -> WebLmsPage(route, client, mode, demo, onBack)
            AppRoute.Jiaocai -> if (demo != null) {
                val textbooks = remember(demo) { DemoTextbooks(demo) }
                TextbookScreen(
                    source = textbooks,
                    termTextbooks = textbooks,
                    onBack = onBack,
                    onOpenBook = { ssno, title -> onNavigateTarget(WebTarget.App(AppRoute.Jiaocai1Reader(ssno, title))) },
                    onUnavailableLibrary = { showBriefMessage(DEMO_UNAVAILABLE) },
                )
            } else if (mode != ApiMode.SERVE) {
                WebServeOnlyScreen(title = strings.appJiaocaiTitle)
            } else Column(Modifier.fillMaxSize()) {
                val api = remember(client, mode) { ServeJiaocai1Api(client, API_BASE, mode) }
                Box(Modifier.weight(1f)) {
                    TextbookScreen(
                        source = remember(client, mode) { CampusJiaocaiApi(client, API_BASE, mode) },
                        termTextbooks = remember(client, mode) { WebJiaocaiTermTextbooks(CampusJwxtScheduleApi(client, API_BASE, mode)) },
                        jiaocai1Source = remember(api) { WebJiaocai1Source(api) },
                        jiaocai1Shelf = remember(api) { WebJiaocai1ShelfStore(api) },
                        jiaocai1Cache = null,
                        onBack = onBack,
                        onOpenBook = { ssno, title -> onNavigateTarget(WebTarget.App(AppRoute.Jiaocai1Reader(ssno, title))) },
                    )
                }
            }
            AppRoute.Jiaocai1 -> if (mode != ApiMode.SERVE) {
                WebServeOnlyScreen(title = strings.appJiaocai1Title)
            } else {
                val api = remember(client, mode) { ServeJiaocai1Api(client, API_BASE, mode) }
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
            is AppRoute.Jiaocai1Reader -> if (mode != ApiMode.SERVE) {
                WebServeOnlyScreen(title = strings.appJiaocai1ReaderTitle)
            } else {
                val api = remember(client, mode) { ServeJiaocai1Api(client, API_BASE, mode) }
                Jiaocai1ReaderScreen(
                    source = remember(api) { WebJiaocai1Source(api) },
                    shelfStore = remember(api) { WebJiaocai1ShelfStore(api) },
                    ssno = route.ssno,
                    fallbackTitle = route.title,
                    onBack = onBack,
                )
            }
            AppRoute.JwappScore -> if (demo == null && mode != ApiMode.SERVE) {
                WebServeOnlyScreen(title = strings.appScoreTitle)
            } else Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    val scoreSource = if (demo == null) remember(client, mode) { CampusJwappScoreApi(client, API_BASE, mode) } else null
                    JwappScoreScreen(
                        source = demo?.student?.scores ?: scoreSource,
                        onBack = onBack,
                        onOpenTranscript = null,
                        jwxt = if (demo != null) remember(demo) { DemoScoreSupplement(demo.student) } else scoreSource,
                        sampleReport = demo != null,
                        cache = null,
                    )
                }
            }
            AppRoute.DegreeProgress -> if (demo != null) {
                DegreeScreen(source = demo.degree, onBack = onBack)
            } else if (mode != ApiMode.SERVE) {
                WebServeOnlyScreen(title = strings.appDegreeTitle)
            } else {
                DegreeScreen(source = remember(client, mode) { CampusDegreeApi(client, API_BASE, mode) }, onBack = onBack)
            }
            AppRoute.Iclassface -> if (mode != ApiMode.SERVE) {
                WebServeOnlyScreen(title = strings.appIclassfaceTitle)
            } else Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    IclassfaceScreen(source = remember(client, mode) { CampusIclassfaceApi(client, API_BASE, mode) }, onBack = onBack)
                }
            }
            AppRoute.PaymentCode -> if (mode != ApiMode.SERVE) {
                WebServeOnlyScreen(title = strings.appPaymentCodeTitle)
            } else Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    PaymentCodeScreen(
                        source = remember(client, mode) { CampusPayApi(client, API_BASE, mode) },
                        selections = remember(AccountContext.safeSuffix()) {
                            PaymentSelectionStore(keyValueStore("payment_code" + AccountContext.safeSuffix()))
                        },
                        onDismiss = onBack,
                    )
                }
            }
            AppRoute.WebVpnConverter -> WebServeOnlyScreen(title = strings.appWebvpnTitle)
            AppRoute.Zyxf -> WebUnavailableScreen(title = strings.appZyxfTitle, why = strings.appZyxfWhy) {
                PillButton(strings.appZyxfOpen, onClick = { openInNewTab("https://zyxf.top") })
            }
            AppRoute.Feedback -> if (mode != ApiMode.SERVE && demo != null) {
                WebUnavailableScreen(title = strings.appFeedbackTitle, why = strings.appFeedbackWhy) {
                    PillButton(strings.appFeedbackOpen, onClick = { openInNewTab("https://github.com/xjtu-dzhz/dzhz/discussions") })
                }
            } else if (mode != ApiMode.SERVE) {
                WebServeOnlyScreen(title = strings.appFeedbackTitle)
            } else Column(Modifier.fillMaxSize()) {
                WebGapNote(strings.appFeedbackGapNote)
                Box(Modifier.weight(1f)) {
                    FeedbackScreen(
                        source = remember(client, mode) { CampusFeedbackApi(client, API_BASE, mode) },
                        store = if (demo != null) FeedbackStore.demo else FeedbackStore,
                        onOpenUrl = { openInNewTab(it) },
                        onBack = onBack,
                        onOpenCommunity = if (demo == null) ({ onNavigateTarget(WebTarget.App(AppRoute.Community)) }) else null,
                    )
                }
            }
            is AppRoute.DownloadManager -> if (mode != ApiMode.SERVE) {
                WebServeOnlyScreen(title = strings.appDownloadManagerTitle)
            } else {
                val host = remember(client, mode) { WebDownloadsHost(ServeDownloadsApi(client, API_BASE, mode)) }
                DownloadManagerScreen(host = host, onBack = onBack, dirInfo = host.dirInfo, files = null)
            }
            else -> unavailable(route)
        }
    }
}

/** 校园体育：只读，选课在手机或桌面上办；campus-api 形态只有体测成绩。 */
@Composable
private fun WebSportsPage(client: HttpClient, mode: ApiMode, back: () -> Unit) {
    val fitness = remember(client, mode) { CampusFitnessApi(client, API_BASE, mode) }
    if (mode != ApiMode.SERVE) return FitnessScreen(source = fitness, onBack = back)
    val schedule = remember(client, mode) { CampusJwxtScheduleApi(client, API_BASE, mode) }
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
    mode: ApiMode,
    demo: DemoScheduleHost?,
    back: () -> Unit,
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
    } else if (mode != ApiMode.SERVE) {
        WebServeOnlyScreen(title = WebStrings.current.appLmsTitle)
    } else {
        val hintPrefs = remember { keyValueStore("feature_hints") }
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) {
                LmsScreen(
                    source = remember(client, mode) { CampusLmsApi(client, API_BASE, mode) },
                    onBack = back,
                    initialCourseId = route.courseId,
                    initialActivityId = route.activityId,
                    initialBulletinId = route.bulletinId,
                    initialMessages = route.messages,
                    cacheStore = null,
                    showFirstUseHint = !hintPrefs.getBoolean("lms_hint_shown", false),
                    onFirstUseHintRead = { hintPrefs.putBoolean("lms_hint_shown", true) },
                    videoPlayer = null,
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
        PillButton(text = strings.appBack, onClick = { onNavigate(WebTarget.App(AppRoute.Schedule)) }, primary = true)
    }
}
