package com.xjtu.toolbox.desktop

import com.xjtu.toolbox.shell.forwardToPidai
import com.xjtu.toolbox.shell.askPidaiAbout
import com.xjtu.toolbox.settings.SystemCalendarPanelContent
import com.xjtu.toolbox.settings.IcsPicker
import com.xjtu.toolbox.profile.CertificatesScreen
import com.xjtu.toolbox.platform.showFailure
import com.xjtu.toolbox.nav.showsBeforeLogin
import com.xjtu.toolbox.home.couponEntry
import com.xjtu.toolbox.home.HomeStatStore
import com.xjtu.toolbox.agent.AgentForward
import com.xjtu.toolbox.main.LoginGate
import com.xjtu.toolbox.auth.siteKey
import com.xjtu.toolbox.auth.LoginType
import com.xjtu.toolbox.auth.ensureSite
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.account.AccountManagerScreen
import com.xjtu.toolbox.account.DEMO_ACCOUNT_ID
import com.xjtu.toolbox.agent.AgentHost
import com.xjtu.toolbox.agent.AgentSettingsStandalone
import com.xjtu.toolbox.agent.PidaiAppearancePanel
import com.xjtu.toolbox.attendance.AppAttendanceSource
import com.xjtu.toolbox.attendance.AttendanceScreen
import com.xjtu.toolbox.auth.AccountType
import com.xjtu.toolbox.auth.SiteSession
import com.xjtu.toolbox.bulletin.NoticeDetailScreen
import com.xjtu.toolbox.bus.BusApi
import com.xjtu.toolbox.bus.BusSource
import com.xjtu.toolbox.calendar.SchoolCalendarApi
import com.xjtu.toolbox.calendar.SchoolCalendarSource
import com.xjtu.toolbox.card.AppCampusCardSource
import com.xjtu.toolbox.card.CampusCardScreen
import com.xjtu.toolbox.community.CommunityRepo
import com.xjtu.toolbox.community.GithubNetwork
import com.xjtu.toolbox.community.GithubOAuthDeviceAuthRepository
import com.xjtu.toolbox.community.SecureGithubSession
import com.xjtu.toolbox.coupon.CouponApi
import com.xjtu.toolbox.coupon.CouponScreen
import com.xjtu.toolbox.degree.AppDegreeSource
import com.xjtu.toolbox.degree.DegreeScreen
import com.xjtu.toolbox.degree.degreeCurrentCourses
import com.xjtu.toolbox.demo.*
import com.xjtu.toolbox.desktop.dzpz.DesktopTranscriptSaver
import com.xjtu.toolbox.desktop.jiaocai.DesktopJiaocaiTermTextbooks
import com.xjtu.toolbox.desktop.jiaocai1.DesktopJiaocai1ShelfStore
import com.xjtu.toolbox.desktop.jiaocai1.desktopCacheRoot
import com.xjtu.toolbox.desktop.l10n.DesktopStrings
import com.xjtu.toolbox.desktop.lms.DesktopLmsSaver
import com.xjtu.toolbox.desktop.media.DesktopDownloadedFilesHost
import com.xjtu.toolbox.desktop.media.DesktopDownloads
import com.xjtu.toolbox.desktop.media.DesktopVideoPlayerHost
import com.xjtu.toolbox.dzpz.TranscriptApi
import com.xjtu.toolbox.dzpz.TranscriptScreen
import com.xjtu.toolbox.emptyroom.AppEmptyRoomSource
import com.xjtu.toolbox.error.FriendlyError
import com.xjtu.toolbox.faculty.FacultyApiSource
import com.xjtu.toolbox.faculty.FacultySource
import com.xjtu.toolbox.feedback.AppFeedbackSource
import com.xjtu.toolbox.feedback.FeedbackScreen
import com.xjtu.toolbox.feedback.FeedbackStore
import com.xjtu.toolbox.fitness.FitnessApi
import com.xjtu.toolbox.game.hop.HopScreen
import com.xjtu.toolbox.home.AppServices
import com.xjtu.toolbox.iclassface.AppIclassfaceSource
import com.xjtu.toolbox.iclassface.IclassfaceScreen
import com.xjtu.toolbox.inbox.AppInboxSource
import com.xjtu.toolbox.inbox.InboxScreen
import com.xjtu.toolbox.jiaocai.AppJiaocaiSource
import com.xjtu.toolbox.jiaocai.TextbookScreen
import com.xjtu.toolbox.jiaocai1.AppJiaocai1Source
import com.xjtu.toolbox.jiaocai1.Jiaocai1LibraryScreen
import com.xjtu.toolbox.jiaocai1.Jiaocai1PageImages
import com.xjtu.toolbox.jiaocai1.Jiaocai1ReaderScreen
import com.xjtu.toolbox.jiaocai1.Jiaocai1ViewModel
import com.xjtu.toolbox.jiaocai1.StoreJiaocai1Cache
import com.xjtu.toolbox.judge.GraduateJudgeSource
import com.xjtu.toolbox.judge.GraduateQuestionnaire
import com.xjtu.toolbox.judge.JudgeListScreen
import com.xjtu.toolbox.judge.JudgeViewModel
import com.xjtu.toolbox.judge.QmsJudgeSource
import com.xjtu.toolbox.judge.QmsQuestionnaire
import com.xjtu.toolbox.jwapp.AppJwappScoreSource
import com.xjtu.toolbox.jwapp.JwappScoreScreen
import com.xjtu.toolbox.jwapp.StoreJwappScoreCache
import com.xjtu.toolbox.library.LibraryScreen
import com.xjtu.toolbox.lms.lmsSource
import com.xjtu.toolbox.lms.LmsDueCollector
import com.xjtu.toolbox.lms.LmsScreen
import com.xjtu.toolbox.lms.LocalLmsRoute
import com.xjtu.toolbox.lms.StoreLmsCache
import com.xjtu.toolbox.lms.requeryForUser
import com.xjtu.toolbox.media.DownloadManagerScreen
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.nav.appRouteOf
import com.xjtu.toolbox.notification.AppNoticeSource
import com.xjtu.toolbox.pay.PaymentCodeApi
import com.xjtu.toolbox.pay.PaymentCodeScreen
import com.xjtu.toolbox.pay.PaymentSelectionStore
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.platform.secureKeyValueStore
import com.xjtu.toolbox.platform.showBriefMessage
import com.xjtu.toolbox.schedule.AppSchoolCourseSource
import com.xjtu.toolbox.schedule.DataCourseLinkAccess
import com.xjtu.toolbox.schedule.ScheduleHost
import com.xjtu.toolbox.schedule.ScheduleScreen
import com.xjtu.toolbox.schedule.SchoolCourseScreen
import com.xjtu.toolbox.settings.AgentSettingsSections
import com.xjtu.toolbox.settings.SettingsScreen
import com.xjtu.toolbox.shell.AppCorePorts
import com.xjtu.toolbox.shell.CommunityPortConfig
import com.xjtu.toolbox.shell.EmptyRoomPortConfig
import com.xjtu.toolbox.shell.MatchPortConfig
import com.xjtu.toolbox.shell.NotificationPortConfig
import com.xjtu.toolbox.shell.ShellPageInsets
import com.xjtu.toolbox.shell.ShellPidaiReminderSection
import com.xjtu.toolbox.shell.ShellUnavailableScreen
import com.xjtu.toolbox.shell.WebVpnPortConfig
import com.xjtu.toolbox.shell.YellowPagePortConfig
import com.xjtu.toolbox.ss.SsActivityApi
import com.xjtu.toolbox.ss.SsActivityScreen
import com.xjtu.toolbox.tips.TipsScreen
import com.xjtu.toolbox.ui.l10n.CommonStrings
import com.xjtu.toolbox.venue.AppVenueSource
import com.xjtu.toolbox.venue.VenueScreen
import com.xjtu.toolbox.venue.VenueSlideCaptchaHost
import com.xjtu.toolbox.webvpn.WebVpnDenied
import com.xjtu.toolbox.webvpn.WebVpnUtil
import com.xjtu.toolbox.webvpn.asAsyncCodec
import com.xjtu.toolbox.yellowpage.YellowPageApi
import io.github.dzhz.ui.controls.PillButton
import io.github.dzhz.ui.controls.Text
import io.github.dzhz.ui.platform.BackHandler
import io.github.dzhz.ui.theme.DzhzTheme
import io.github.dzhz.ui.theme.TextSizes
import kotlinx.coroutines.Dispatchers

/** 这一端真能画的路由（`:core` 里有屏 + 取数在 `:data`，两者缺一不可）。 */
internal val DESKTOP_SUPPORTED_ROUTES: List<Pair<AppRoute, String>>
    get() {
        val s = DesktopStrings.current
        return listOf(
            AppRoute.Main to s.routeMain,
            AppRoute.SchoolCalendar to s.routeSchoolCalendar,
            AppRoute.Library to s.routeLibrary,
            AppRoute.Fitness to s.routeFitness,
            AppRoute.SchoolCourse to s.routeSchoolCourse,
            AppRoute.Schedule to s.routeSchedule,
            AppRoute.Judge to s.routeJudge,
            AppRoute.CampusCard to s.routeCampusCard,
            AppRoute.EmptyRoom to s.routeEmptyRoom,
            AppRoute.Venue to s.routeVenue,
            AppRoute.Inbox to s.routeInbox,
            AppRoute.Notification to s.routeNotification,
            AppRoute.YellowPage to s.routeYellowPage,
            AppRoute.CampusBus to s.routeCampusBus,
            AppRoute.CampusMap() to s.routeCampusMap,
            AppRoute.Faculty to s.routeFaculty,
            AppRoute.Transcript to s.routeTranscript,
            AppRoute.Certificates to s.routeCertificates,
            AppRoute.Coupon to s.routeCoupon,
            AppRoute.DownloadManager() to s.routeDownloadManager,
            AppRoute.Attendance to s.routeAttendance,
            AppRoute.Lms() to s.routeLms,
            AppRoute.JwappScore to s.routeJwappScore,
            AppRoute.Iclassface to s.routeIclassface,
            AppRoute.Community to s.routeCommunity,
            AppRoute.Feedback to s.routeFeedback,
            AppRoute.Jiaocai to s.routeJiaocai,
            AppRoute.Jiaocai1 to s.routeJiaocai1,
            AppRoute.Games to s.routeGames,
            AppRoute.Game2048 to "GPA 2048",
            AppRoute.GameBlocks to s.routeGameBlocks,
            AppRoute.GameGomoku to s.routeGameGomoku,
            AppRoute.GameHop to s.routeGameHop,
            AppRoute.GameGo to s.routeGameGo,
            AppRoute.GameXiangqi to s.routeGameXiangqi,
            AppRoute.GameMerge to s.routeGameMerge,
            AppRoute.PaymentCode to s.routePaymentCode,
            AppRoute.WebVpnConverter to s.routeWebvpnConverter,
            AppServices.XJTU_LINKS to s.routeXjtuLinks,
            AppRoute.DegreeProgress to s.routeDegreeProgress,
            AppRoute.Settings to s.routeSettings,
            AppRoute.Tips to s.routeTips,
            AppRoute.SsActivity to s.routeSsActivity,
            AppRoute.TermReport to s.routeTermReport,
            AppRoute.Zyxf to s.routeZyxf,
            AppRoute.Accounts to s.routeAccounts,
            AppRoute.Agent to s.routeAgent,
            AppRoute.Match to s.routeMatch,
        )
    }

/** Desktop implementation of [AppCorePorts] consumed by `:core`'s [com.xjtu.toolbox.shell.AppCoreRouteContent]. */
internal class DesktopAppCorePorts(
    private val auth: DesktopAuth,
    private val options: DemoAccountSettings,
    private val demo: DemoScheduleHost?,
    private val bulletins: DesktopBulletins,
    private val agentHost: AgentHost,
    private val onAppearanceChanged: () -> Unit,
    override val onBack: () -> Unit,
    private val onNavigateTarget: (DesktopTarget) -> Unit,
) : AppCorePorts {
    override val onNavigate: (AppRoute) -> Unit = { onNavigateTarget(DesktopTarget.App(it)) }
    override fun canOpenGame(route: AppRoute): Boolean = route.id in DESKTOP_OPENABLE_ROUTE_IDS
    override fun openExternalUrl(url: String) = openInBrowser(url)
    override fun openNoticeUrl(url: String) {
        desktopBrowserTarget(url)?.let { openInBrowser(it) }
    }

    override fun schoolCalendarSource(): SchoolCalendarSource = demo?.schoolCalendar ?: SchoolCalendarApi()
    override fun facultySource(): FacultySource = FacultyApiSource()
    override fun yellowPageConfig() = YellowPagePortConfig(
        api = YellowPageApi(yellowPageClient),
        errorText = { FriendlyError.of(it, DesktopStrings.current.actionLoadYellowPage) },
    )
    override val mapCacheRoot: suspend () -> String = { desktopCacheRoot().path }
    override fun busSource(): BusSource = if (demo != null) DemoBusSource else BusApi(yellowPageClient)
    override fun emptyRoomConfig(): EmptyRoomPortConfig {
        val prefs = keyValueStore("empty_room")
        return EmptyRoomPortConfig(
            source = demo?.emptyRooms ?: AppEmptyRoomSource(auth.sessionManager),
            accountType = AccountContext.activeAccountType,
            showCdnTip = demo == null && !prefs.getBoolean("empty_room_cdn_tip", false),
            onCdnTipRead = { prefs.putBoolean("empty_room_cdn_tip", true) },
        )
    }
    override fun notificationConfig() = NotificationPortConfig(
        source = AppNoticeSource(),
        preferences = demo?.let { keyValueStore("notification_sources_demo") },
        onNavigate = { r ->
            when (r) {
                is AppRoute.Browser -> desktopBrowserTarget(r.url)?.let { openInBrowser(it) }
                else -> onNavigateTarget(DesktopTarget.App(r))
            }
        },
        onAskAgent = forwardToPidai(onNavigate),
    )
    override fun communityConfig() = CommunityPortConfig(
        session = SecureGithubSession.get(),
        deviceAuth = GithubOAuthDeviceAuthRepository(GithubNetwork.client, CommunityRepo.CLIENT_ID),
    )
    override fun matchConfig() = MatchPortConfig(
        host = DesktopMatchHost(auth),
        scanner = null,
        gapNote = DesktopStrings.current.matchDesktopGapNote,
    )
    override fun webVpnConfig() = WebVpnPortConfig(
        codec = WebVpnUtil.asAsyncCodec(),
        onOpenWithWebVpn = { url -> openInBrowser(url) },
        onOpenApply = { openInBrowser(WebVpnDenied.APPLY_URL) },
    )

    @Composable
    override fun unavailable(route: AppRoute) = NotPortedScreen(onNavigateTarget)

    @Composable
    override fun renderHostRoute(route: AppRoute, insets: ShellPageInsets) {
        val strings = DesktopStrings.current
        when (route) {
            AppRoute.Main -> DesktopHomeScreen(auth = auth, demo = demo, bulletins = bulletins, bottomPadding = insets.bottomBarReserve, onNavigate = onNavigateTarget)
            AppRoute.Schedule -> DesktopSchedulePage(auth, demo, insets.bottomBarReserve, onBack, onNavigateTarget)
            AppRoute.Agent -> DesktopAgentScreen(agentHost, demo != null, insets.bottomBarReserve, onNavigateTarget)
            AppRoute.Zyxf -> DesktopZyxfPage(auth, insets.bottomBarReserve)
            AppRoute.Settings -> SettingsScreen(
                store = desktopSettings,
                host = remember(demo) {
                    DesktopSettingsHost(
                        notifyAppearanceChanged = onAppearanceChanged,
                        notifyNetworkModeChanged = { auth.detectAccessMode() },
                        agentSections = AgentSettingsSections(
                            modelPage = { title, close -> AgentSettingsStandalone(agentHost, title, close) },
                            appearance = { PidaiAppearancePanel() },
                            reminders = { ShellPidaiReminderSection() },
                            showPreferences = demo == null,
                        ),
                        readFullName = auth::savedFullName,
                    ).withDeveloperOptions(options).let { if (demo != null) it.withDemoCapabilities() else it }
                },
                onBack = onBack,
            )
            AppRoute.Accounts -> AccountManagerScreen(
                accountManager = options.accounts(rememberDesktopAccounts(auth)),
                accountsRevision = options.added,
                activeAccountId = if (demo == null) auth.activeAccountId else DEMO_ACCOUNT_ID,
                canAddAccount = demo == null,
                canManageRealAccounts = demo == null,
                onBack = onBack,
            )
            AppRoute.Tips -> DesktopTipsPage(demo, bulletins, onBack, onNavigateTarget)
            AppRoute.Library -> if (demo != null) {
                LibraryScreen(source = demo.library, onBack = onBack, demo = true)
            } else DesktopSiteGate(auth, LoginType.LIBRARY) { site ->
                val hintPrefs = remember { keyValueStore("feature_hints") }
                LibraryScreen(
                    source = remember(site) { auth.librarySource },
                    onBack = onBack,
                    reAuthenticate = { auth.reAuthenticate(DesktopAuth.LIBRARY_SITE_KEY) },
                    showFirstUseHint = !hintPrefs.getBoolean("library_hint_shown", false),
                    onFirstUseHintRead = { hintPrefs.putBoolean("library_hint_shown", true) },
                )
            }
            AppRoute.Fitness -> DesktopSiteGate(auth, LoginType.FITNESS) { site ->
                val account = AccountContext.activeAccountId.orEmpty()
                val epoch = AccountContext.switchEpoch
                val calendar = remember(account, epoch) {
                    val session = com.xjtu.toolbox.schedule.DataScheduleSession({ auth.sessionManager })
                    com.xjtu.toolbox.sports.SportsScheduleCalendar(
                        desktopAccountCache(account), { session.ensureLogin(userInitiated = false) }, { AccountContext.switchEpoch == epoch },
                    )
                }
                com.xjtu.toolbox.sports.CampusSportsPages(
                    source = remember(site, account, epoch) { com.xjtu.toolbox.fitness.CampusSportsApi(site) },
                    fitnessSource = remember(site, account, epoch) { FitnessApi(site) },
                    accountKey = "${account}_$epoch",
                    writeStore = remember(account) {
                        com.xjtu.toolbox.sports.SportsWriteStore(com.xjtu.toolbox.sports.KeyValueSportsWriteJournal(account))
                    },
                    onBack = onBack,
                    onOpenWeb = { openInBrowser(it) },
                    loadTermStart = calendar::start,
                )
            }
            AppRoute.SchoolCourse -> DesktopSchoolCoursePage(auth, demo, onBack)
            AppRoute.Judge -> if (AccountContext.activeAccountType == AccountType.POSTGRADUATE) {
                val source = remember { GraduateJudgeSource(auth.sessionManager) }
                val vm: JudgeViewModel<GraduateQuestionnaire> = viewModel(key = "judge-postgraduate") { JudgeViewModel(source) }
                JudgeListScreen(strings.routeJudge, vm, onBack)
            } else DesktopSiteGate(auth, LoginType.QMS) { site ->
                val source = remember { QmsJudgeSource(site) }
                val vm: JudgeViewModel<QmsQuestionnaire> = viewModel(key = "judge-qms") { JudgeViewModel(source) }
                JudgeListScreen(strings.routeJudge, vm, onBack)
            }
            AppRoute.CampusCard -> DesktopCampusCardPage(auth, demo, onBack) { onNavigate(AppRoute.Coupon) }
            AppRoute.PaymentCode -> DesktopSiteGate(auth, LoginType.CAMPUS_CARD) { site ->
                PaymentCodeScreen(
                    source = remember(site) { PaymentCodeApi(site) },
                    selections = remember(AccountContext.safeSuffix()) {
                        PaymentSelectionStore(secureKeyValueStore("payment_code" + AccountContext.safeSuffix()))
                    },
                    onDismiss = onBack,
                )
            }
            AppRoute.Venue -> DesktopSiteGate(auth, LoginType.VENUE) { site ->
                val hintPrefs = remember { keyValueStore("feature_hints") }
                VenueScreen(
                    source = remember(site) { AppVenueSource(site, canBook = true) },
                    onBack = onBack,
                    onOpenBrowser = { url, _ -> desktopBrowserTarget(url)?.let { openInBrowser(it) } },
                    captchaHost = remember { VenueSlideCaptchaHost },
                    payHint = strings.venuePayHint,
                    showFirstUseHint = !hintPrefs.getBoolean("venue_hint_shown", false),
                    onFirstUseHintRead = { hintPrefs.putBoolean("venue_hint_shown", true) },
                )
            }
            AppRoute.Inbox -> DesktopInboxPage(auth, onBack, onNavigateTarget)
            AppRoute.Coupon -> DesktopSiteGate(auth, LoginType.COUPON) { site ->
                val account = remember(site) { com.xjtu.toolbox.account.AccountContext.activeAccountId }
                CouponScreen(
                    source = remember(site) { CouponApi(site) },
                    onBack = onBack,
                    onLoaded = { filter, records -> com.xjtu.toolbox.home.CouponStatus.publish(filter, records, account) },
                )
            }
            AppRoute.Transcript -> DesktopSiteGate(auth, LoginType.DZPZ) { site ->
                TranscriptScreen(source = remember(site) { TranscriptApi(site) }, onBack = onBack, saveSink = DesktopTranscriptSaver)
            }
            AppRoute.Certificates -> CertificatesScreen(
                accountType = AccountContext.activeAccountType,
                onBack = onBack,
                onOpenExternal = { url -> openInBrowser(url) },
                onNavigate = onNavigate,
            )
            AppRoute.Attendance -> DesktopAttendancePage(auth, demo, onBack, onNavigateTarget)
            is AppRoute.Lms -> DesktopLmsPage(auth, demo, route, onBack, forwardToPidai(onNavigate))
            AppRoute.JwappScore -> DesktopJwappScorePage(auth, demo, onBack, onNavigateTarget)
            AppRoute.Iclassface -> DesktopSiteGate(auth, LoginType.ICLASSFACE) { site ->
                IclassfaceScreen(source = remember(site) { AppIclassfaceSource(site) }, onBack = onBack)
            }
            AppRoute.Feedback -> FeedbackScreen(
                source = remember { AppFeedbackSource },
                store = if (demo != null) FeedbackStore.demo else FeedbackStore,
                onOpenUrl = { url -> if (url.isNotBlank()) openInBrowser(url) },
                onBack = onBack,
                onOpenCommunity = if (demo == null) ({ onNavigateTarget(DesktopTarget.App(AppRoute.Community)) }) else null,
            )
            AppRoute.Jiaocai -> DesktopJiaocaiPage(auth, demo, onBack, onNavigateTarget)
            AppRoute.Jiaocai1 -> DesktopSiteGate(auth, LoginType.JIAOCAI, route) { site ->
                val source = remember(site) { AppJiaocai1Source(site, desktopCacheRoot()) }
                val shelf = remember { DesktopJiaocai1ShelfStore() }
                val vm: Jiaocai1ViewModel = viewModel(key = "jiaocai1-library") { Jiaocai1ViewModel(source, shelf) }
                vm.bind()
                Jiaocai1LibraryScreen(
                    vm = vm,
                    images = remember(source) { Jiaocai1PageImages(source) },
                    onBack = onBack,
                    onOpenBook = { ssno, title -> onNavigateTarget(DesktopTarget.App(AppRoute.Jiaocai1Reader(ssno, title))) },
                )
            }
            is AppRoute.Jiaocai1Reader -> DesktopSiteGate(auth, LoginType.JIAOCAI) { site ->
                Jiaocai1ReaderScreen(
                    source = remember(site) { AppJiaocai1Source(site, desktopCacheRoot()) },
                    shelfStore = remember { DesktopJiaocai1ShelfStore() },
                    ssno = route.ssno,
                    fallbackTitle = route.title,
                    onBack = onBack,
                )
            }
            is AppRoute.DownloadManager -> DownloadManagerScreen(
                host = DesktopDownloads.manager,
                onBack = onBack,
                dirInfo = DesktopDownloads.dirInfo,
                files = DesktopDownloadedFilesHost,
                onPlayTask = { task -> DesktopDownloads.openDownloadedFile(task.filePath) },
                focusFileUri = route.focusFileUri,
            )
            AppRoute.GameHop -> HopScreen(onBack = onBack)
            AppRoute.GameMerge -> DesktopMergeGameScreen(onBack = onBack)
            is AppRoute.Browser -> DesktopBrowserScreen(url = route.url, then = route.then, codec = WebVpnUtil, onNavigate = onNavigateTarget)
            AppRoute.DegreeProgress -> if (demo != null) {
                DegreeScreen(source = demo.degree, onBack = onBack)
            } else DesktopSiteGate(auth, LoginType.JWXT) { _ ->
                val source = remember(auth) {
                    AppDegreeSource(auth.sessionManager) {
                        degreeCurrentCourses(auth.sessionManager, DesktopScheduleHost(auth).cache(AccountContext.activeAccountId))
                    }
                }
                DegreeScreen(source = source, onBack = onBack, onAskAgent = forwardToPidai(onNavigate))
            }
            AppRoute.FaceCheckIn -> HostUnavailableScreen(strings.faceCheckInDesktopTitle, listOf(strings.faceCheckInDesktopBody), onNavigateTarget)
            AppRoute.SsActivity -> DesktopSiteGate(auth, LoginType.SS) { site ->
                SsActivityScreen(
                    source = remember(site) { SsActivityApi(site) },
                    onBack = onBack,
                    onOpenWeb = { url -> desktopBrowserTarget(url)?.let { openInBrowser(it) } },
                )
            }
            AppRoute.TermReport -> DesktopTermReportScreen(auth, onBack)
            AppRoute.Plugins,
            is AppRoute.PluginDetail,
            is AppRoute.PluginTools,
            is AppRoute.PluginWeb,
            is AppRoute.Plugin -> DesktopPluginNavigation(route) { page ->
                DesktopPluginsPage(
                    route = page,
                    onBack = onBack,
                    onNavigate = onNavigate,
                    onOpenUrl = { url -> desktopBrowserTarget(url)?.let { openInBrowser(it) } },
                )
            }
            else -> unavailable(route)
        }
    }
}

/** 要登录的页面：等待、超时、冷却和重试都走公共的 [LoginGate]，登上了把站点会话交给页面。 */
@Composable
private fun DesktopSiteGate(auth: DesktopAuth, type: LoginType, route: AppRoute? = null, content: @Composable (SiteSession) -> Unit) {
    // 有上次内容可看的页面先显示旧内容，登录放在后台
    val cached = remember(route, auth.hasCredentials) { route?.showsBeforeLogin(auth.hasCredentials, desktopOnline()) == true }
    LoginGate(type, title = type.label, loginState = auth, cached = cached) {
        content(auth.sessionManager.getSite(type.siteKey()))
    }
}

/** 桌面壳仅保留一级返回目标。历史详情留在小贴士页内，避免丢掉历史列表和原入口。 */
internal class DesktopTipsNavigation {
    var notice by mutableStateOf<AppRoute.NoticeDetail?>(null)
        private set

    fun open(route: AppRoute, navigate: (DesktopTarget) -> Unit) {
        if (route is AppRoute.NoticeDetail) notice = route else navigate(DesktopTarget.App(route))
    }

    fun closeNotice() {
        notice = null
    }
}

@Composable
private fun DesktopTipsPage(
    demo: DemoScheduleHost?,
    bulletins: DesktopBulletins,
    back: () -> Unit,
    onNavigate: (DesktopTarget) -> Unit,
) {
    val navigation = remember(demo) { DesktopTipsNavigation() }
    val pages = rememberSaveableStateHolder()
    val notice = navigation.notice
    if (notice == null) {
        pages.SaveableStateProvider("tips") {
            TipsScreen(
                onBack = back,
                history = if (demo == null) bulletins.history else null,
                onRoute = { navigation.open(it, onNavigate) },
                openableRouteIds = if (demo != null) demoTipRouteIds() else DESKTOP_OPENABLE_ROUTE_IDS,
            )
        }
    } else {
        BackHandler(onBack = navigation::closeNotice)
        NoticeDetailScreen(
            notice = notice,
            onBack = navigation::closeNotice,
            onOpenUrl = { url -> desktopBrowserTarget(url)?.let { openInBrowser(it) } },
        )
    }
}

/** 五个插件路由共用这一层。进入详情时保留管理页状态，离开插件后释放。 */
@Composable
internal fun DesktopPluginNavigation(route: AppRoute, page: @Composable (AppRoute) -> Unit) {
    val pages = rememberSaveableStateHolder()
    if (route == AppRoute.Plugins) {
        pages.SaveableStateProvider(AppRoute.Plugins.id) { page(route) }
    } else {
        page(route)
    }
}

@Composable
private fun DesktopInboxPage(auth: DesktopAuth, back: () -> Unit, onNavigate: (DesktopTarget) -> Unit) {
    val source = remember {
        AppInboxSource(auth.sessionManager, requeryHomework = { interactive ->
            AccountContext.activeAccountId?.let { LmsDueCollector.requeryForUser(it, auth.sessionManager, interactive) }
        })
    }
    val account = AccountContext.activeAccountId?.takeIf { it.isNotBlank() }
    var failure by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(source) {
        failure = runCatching {
            if (source.isDue(account, System.currentTimeMillis())) source.refresh(account)
        }.exceptionOrNull()?.let { FriendlyError.of(it, DesktopStrings.current.actionRefreshInbox) }
    }
    Column(Modifier.fillMaxSize()) {
        failure?.let { msg ->
            Text(msg, color = DzhzTheme.colors.danger, fontSize = TextSizes.Note, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
        }
        Box(Modifier.weight(1f)) {
            InboxScreen(
                source = source,
                onBack = back,
                onOpen = { id ->
                    when (val r = appRouteOf(id)) {
                        is AppRoute.Browser -> desktopBrowserTarget(r.url)?.let { openInBrowser(it) }
                        null -> Unit
                        else -> onNavigate(DesktopTarget.App(r))
                    }
                },
                account = account,
                onAskPidai = askPidaiAbout { onNavigate(DesktopTarget.App(it)) },
                onForwardToAgent = forwardToPidai { onNavigate(DesktopTarget.App(it)) },
            )
        }
    }
}

@Composable
private fun DesktopSchoolCoursePage(auth: DesktopAuth, demo: DemoScheduleHost?, back: () -> Unit) =
    if (demo != null) {
        SchoolCourseScreen(source = demo.student.schoolCourses, onBack = back)
    } else DesktopSiteGate(auth, LoginType.JWXT) { site ->
        SchoolCourseScreen(source = remember(site) { AppSchoolCourseSource(site) }, onBack = back)
    }

@Composable
private fun DesktopSchedulePage(
    auth: DesktopAuth,
    demo: DemoScheduleHost?,
    bottomPadding: Dp,
    back: () -> Unit,
    onNavigate: (DesktopTarget) -> Unit,
) {
    val screen: @Composable (ScheduleHost) -> Unit = { host ->
        ScheduleScreen(
            host = host,
            onBack = back,
            contentBottomPadding = bottomPadding,
            onNavigate = { r ->
                if (demo != null) onNavigate(DesktopTarget.App(r))
                else when (r) {
                    is AppRoute.Browser -> desktopBrowserTarget(r.url)?.let { openInBrowser(it) }
                    else -> onNavigate(DesktopTarget.App(r))
                }
            },
            // 电脑读不了系统日历，这个面板里只有导入和导出日历文件
            systemCalendarPanel = if (demo != null) null else { onIcs, onExport, onDismiss ->
                SystemCalendarPanelContent(
                    onIcs = onIcs,
                    onDismiss = onDismiss,
                    onExport = onExport,
                    rememberPicker = { onLoaded -> IcsPicker { pickDesktopIcs()?.let(onLoaded) } },
                )
            },
        )
    }
    if (demo != null) screen(demo)
    else DesktopSiteGate(auth, LoginType.JWXT, AppRoute.Schedule) {
        screen(remember(auth) { DesktopScheduleHost(auth) })
    }
}

@Composable
private fun DesktopCampusCardPage(auth: DesktopAuth, demo: DemoScheduleHost?, back: () -> Unit, openCoupon: () -> Unit) =
    if (demo != null) {
        CampusCardScreen(source = demo.student.campusCard, onBack = back)
    } else DesktopSiteGate(auth, LoginType.CAMPUS_CARD) { site ->
        val account = auth.activeAccountId
        CampusCardScreen(
            source = remember(site) { AppCampusCardSource(site) },
            onBack = back,
            onOpenCoupon = openCoupon,
            couponStat = { HomeStatStore(desktopAccountCache(account)).couponEntry() },
            mealReportExport = DesktopMealReportExport,
        )
    }

@Composable
private fun DesktopLmsPage(
    auth: DesktopAuth,
    demo: DemoScheduleHost?,
    route: AppRoute.Lms,
    back: () -> Unit,
    onAskAgent: ((AgentForward) -> Unit)?,
) =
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
        val manager = auth.sessionManager
        val hintPrefs = remember { keyValueStore("feature_hints") }
        CompositionLocalProvider(LocalLmsRoute provides route) {
            LmsScreen(
                // 第一次取数时才登录，页面先显示缓存
                source = remember(manager, auth.activeAccountId) {
                    lmsSource({ manager.ensureSite(LoginType.LMS, userInitiated = true) }, DesktopLmsSaver)
                },
                initialCourseId = route.courseId,
                initialActivityId = route.activityId,
                initialBulletinId = route.bulletinId,
                initialMessages = route.messages,
                onBack = back,
                cacheStore = remember(auth.activeAccountId) { StoreLmsCache(desktopAccountCache(auth.activeAccountId), Dispatchers.IO) },
                showFirstUseHint = !hintPrefs.getBoolean("lms_hint_shown", false),
                onFirstUseHintRead = { hintPrefs.putBoolean("lms_hint_shown", true) },
                videoPlayer = DesktopVideoPlayerHost,
                onAskAgent = onAskAgent,
                onOpenUrl = { url -> desktopBrowserTarget(url)?.let { openInBrowser(it) } },
                files = DesktopDownloadedFilesHost,
            )
        }
    }

@Composable
private fun DesktopAttendancePage(auth: DesktopAuth, demo: DemoScheduleHost?, back: () -> Unit, onNavigate: (DesktopTarget) -> Unit) =
    if (demo != null) {
        AttendanceScreen(source = demo.student.attendance, onBack = back, onOpenIclassface = { onNavigate(DesktopTarget.App(AppRoute.Iclassface)) })
    } else DesktopSiteGate(auth, LoginType.ATTENDANCE) { site ->
        AttendanceScreen(
            source = remember(site) { AppAttendanceSource(site) },
            onBack = back,
            onOpenIclassface = { onNavigate(DesktopTarget.App(AppRoute.Iclassface)) },
            replayLinks = remember(auth.sessionManager, auth.loginAccountType) { DataCourseLinkAccess(auth.sessionManager, auth.loginAccountType) },
            onNavigate = { onNavigate(DesktopTarget.App(it)) },
        )
    }

@Composable
private fun DesktopJwappScorePage(auth: DesktopAuth, demo: DemoScheduleHost?, back: () -> Unit, onNavigate: (DesktopTarget) -> Unit) =
    if (demo != null) {
        JwappScoreScreen(
            source = demo.student.scores,
            onBack = back,
            onOpenTranscript = { onNavigate(DesktopTarget.App(AppRoute.Transcript)) },
            jwxt = remember(demo) { DemoScoreSupplement(demo.student) },
            sampleReport = true,
        )
    } else DesktopSiteGate(auth, LoginType.JWAPP, AppRoute.JwappScore) { _ ->
        val source = remember(auth) { AppJwappScoreSource(auth.sessionManager) }
        JwappScoreScreen(
            source = source,
            onBack = back,
            onOpenTranscript = if (AccountContext.activeAccountType == AccountType.UNDERGRADUATE) {
                { onNavigate(DesktopTarget.App(AppRoute.Transcript)) }
            } else null,
            jwxt = source,
            cache = remember(auth.activeAccountId) { StoreJwappScoreCache(desktopAccountCache(auth.activeAccountId), Dispatchers.IO) },
            newGrades = remember(auth.activeAccountId) { com.xjtu.toolbox.notification.CursorNewGradeMarks(auth.activeAccountId) },
        )
    }

@Composable
private fun DesktopJiaocaiPage(auth: DesktopAuth, demo: DemoScheduleHost?, back: () -> Unit, onNavigate: (DesktopTarget) -> Unit) =
    if (demo != null) {
        val textbooks = remember(demo) { DemoTextbooks(demo) }
        TextbookScreen(
            source = textbooks,
            termTextbooks = textbooks,
            onBack = back,
            onOpenBook = { ssno, title -> onNavigate(DesktopTarget.App(AppRoute.Jiaocai1Reader(ssno, title))) },
            onUnavailableLibrary = { showBriefMessage(DEMO_UNAVAILABLE) },
        )
    } else DesktopSiteGate(auth, LoginType.JIAOCAI, AppRoute.Jiaocai) { site ->
        TextbookScreen(
            source = remember(site) { AppJiaocaiSource(site) },
            termTextbooks = remember(auth) { DesktopJiaocaiTermTextbooks(auth) },
            jiaocai1Source = remember(site) { AppJiaocai1Source(site, desktopCacheRoot()) },
            jiaocai1Shelf = remember { DesktopJiaocai1ShelfStore() },
            jiaocai1Cache = remember(auth.activeAccountId) { StoreJiaocai1Cache(desktopAccountCache(auth.activeAccountId)) },
            onBack = back,
            onOpenBook = { ssno, title -> onNavigate(DesktopTarget.App(AppRoute.Jiaocai1Reader(ssno, title))) },
            initialTab = 0,
            authExpiredRoute = AppRoute.Jiaocai,
        )
    }

@Composable
private fun NotPortedScreen(onNavigate: (DesktopTarget) -> Unit) {
    val strings = DesktopStrings.current
    HostUnavailableScreen(strings.notPortedTitle, listOf(strings.notPortedSubtitle), onNavigate)
}

@Composable
private fun HostUnavailableScreen(title: String, lines: List<String>, onNavigate: (DesktopTarget) -> Unit) {
    ShellUnavailableScreen(
        title = title,
        lines = lines,
        modifier = Modifier.background(DzhzTheme.colors.card),
        scrollable = false,
    ) {
        PillButton(text = CommonStrings.current.back, onClick = { onNavigate(DesktopTarget.App(AppRoute.Main)) }, primary = true)
    }
}

/** 选一个日历文件读出正文，取消是 null。超过 2 MB 的不是课表导出的那种文件，不读。 */
private fun pickDesktopIcs(): String? {
    val file = DesktopFileDialogs.pickFiles(DesktopStrings.current.icsPickTitle, multi = false, extensions = listOf("ics")).firstOrNull() ?: return null
    if (file.length() > MAX_ICS_BYTES) {
        showFailure(DesktopStrings.current.icsTooLarge)
        return null
    }
    return file.readText()
}

private const val MAX_ICS_BYTES = 2L * 1024 * 1024
