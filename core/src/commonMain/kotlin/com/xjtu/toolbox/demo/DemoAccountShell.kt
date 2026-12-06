package com.xjtu.toolbox.demo

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import com.xjtu.toolbox.attendance.AttendanceScreen
import com.xjtu.toolbox.account.*
import com.xjtu.toolbox.platform.showBriefMessage
import com.xjtu.toolbox.settings.SettingsScreen
import com.xjtu.toolbox.settings.SettingsStore
import com.xjtu.toolbox.shell.*
import androidx.compose.ui.unit.Dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import com.xjtu.toolbox.ui.glass.glassNavStyle
import com.xjtu.toolbox.auth.AccountType
import com.xjtu.toolbox.card.CampusCardScreen
import com.xjtu.toolbox.home.*
import com.xjtu.toolbox.jiaocai.*
import com.xjtu.toolbox.jwapp.JwappScoreScreen
import com.xjtu.toolbox.jwapp.JwxtScoreSupplement
import com.xjtu.toolbox.jwapp.CjcxScore
import androidx.compose.material.icons.filled.Home
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.schedule.*
import com.xjtu.toolbox.score.formatTwoDecimals
import com.xjtu.toolbox.ui.components.*
import com.xjtu.toolbox.ui.rememberCampusNow
import com.xjtu.toolbox.ui.isWideLayout

private const val UNAVAILABLE = "演示模式下该功能暂不可用"
private val demoRoutes = setOf(AppRoute.Main, AppRoute.Schedule, AppRoute.JwappScore,
    AppRoute.CampusCard, AppRoute.Attendance, AppRoute.SchoolCourse, AppRoute.Jiaocai, AppRoute.Accounts, AppRoute.Settings)

/** Installs sample-backed destinations in the shared application shell. */
@Composable
fun DemoAccountShell(
    host: DemoScheduleHost,
    options: DemoAccountSettings,
    accounts: AccountsController?,
    version: String,
    requestedRoute: AppRoute? = null,
    onRouteConsumed: () -> Unit = {},
    accountsRevision: Any? = null,
    forcedDeveloperOptions: Boolean? = null,
    onAppearanceChanged: () -> Unit = {},
    contentWindowInsets: WindowInsets = WindowInsets(0),
    bottomInset: Dp = 0.dp,
    accountNotice: String? = null,
    onRetryAccounts: (() -> Unit)? = null,
) {
    val home = ShellTarget.App(AppRoute.Main)
    val profile = ShellTarget.Custom("profile")
    var history by remember(host) { mutableStateOf(listOf<ShellTarget>(home)) }
    val target = history.last()
    val open: (AppRoute) -> Unit = { route ->
        if (route in demoRoutes) {
            val destination = ShellTarget.App(route)
            if (target != destination) history = history + destination
        } else showBriefMessage(UNAVAILABLE)
    }
    val back = {
        if (history.size > 1) history = history.dropLast(1)
    }
    LaunchedEffect(requestedRoute) {
        if (requestedRoute != null) {
            open(requestedRoute)
            onRouteConsumed()
        }
    }
    val tabs = remember {
        ShellTabs(listOf(
            ShellTab("home", "首页", Icons.Default.Home, home, drawsOwnTopBar = true),
            ShellTab("schedule", "日程", HomeIcons.of(AppRoute.Schedule), ShellTarget.App(AppRoute.Schedule), drawsOwnTopBar = true),
            ShellTab("agent", "小岱", HomeIcons.of(AppRoute.Agent), ShellTarget.App(AppRoute.Agent)),
            ShellTab("services", "学辅", HomeIcons.of(AppRoute.Zyxf), ShellTarget.App(AppRoute.Zyxf)),
            ShellTab("profile", "我的", Icons.Default.Person, profile),
        ))
    }
    val settings = remember { SettingsStore() }
    val guest = rememberGuestSettingsHost(version, onAppearanceChanged)
    val settingsHost = remember(guest, options, forcedDeveloperOptions) {
        guest.withDeveloperOptions(options, forcedDeveloperOptions)
    }
    val controller = remember(options, accounts) { options.accounts(accounts) }
    val nav = ShellNavState(tabs, target, onSelect = { tab ->
        val route = (tab.target as? ShellTarget.App)?.route
        if (route == null || route in demoRoutes) {
            history = if (tab.target == home) listOf(home) else listOf(home, tab.target)
        } else showBriefMessage(UNAVAILABLE)
    })
    AppShell(
        nav = nav,
        pageHost = ShellPageHost.CURRENT_ONLY,
        contentWindowInsets = contentWindowInsets,
        bottomInset = bottomInset,
        glassStyle = glassNavStyle(settings.navBarStyle, isWideLayout()),
        onBack = if (target == home) null else back,
        page = { page, insets ->
            when (val destination = page.target) {
                is ShellTarget.App -> when (destination.route) {
                    AppRoute.Accounts -> AccountManagerScreen(controller, DEMO_ACCOUNT_ID,
                        canAddAccount = false, canManageRealAccounts = false, accountsRevision = accountsRevision,
                        notice = accountNotice, onRetryNotice = onRetryAccounts, onBack = back)
                    AppRoute.Settings -> SettingsScreen(settings, settingsHost, onBack = back)
                    else -> DemoDestination(host, destination.route, open, back, insets)
                }
                profile -> AccountProfileContent(
                    host.student.name, host.student.studentId, host.student.department,
                    controller.accountList().size, insets.bottomBarReserve, open,
                    topPadding = insets.contentTopPadding,
                )
                else -> Unit
            }
        },
    )
}

@Composable
private fun DemoDestination(host: DemoScheduleHost, route: AppRoute, open: (AppRoute) -> Unit, back: () -> Unit,
    insets: ShellPageInsets,
) {
    val owner = remember(host, route) {
        object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }
    }
    DisposableEffect(owner) { onDispose { owner.viewModelStore.clear() } }
    CompositionLocalProvider(LocalViewModelStoreOwner provides owner, LocalUseSavedCourseColors provides false,
        LocalReportToPidaiEnabled provides false) {
        val student = host.student
        when (route) {
            AppRoute.Main -> DemoHome(host, open, insets)
            AppRoute.Schedule -> DemoScheduleScreen(host, onExit = back)
            AppRoute.JwappScore -> {
                val supplement = remember(student) {
                    object : JwxtScoreSupplement {
                        override suspend fun preciseScores(): List<CjcxScore> = emptyList()
                        override suspend fun reportedGrades() = student.gradeReport()
                    }
                }
                JwappScoreScreen(student.scores, back, jwxt = supplement, sampleReport = true)
            }
            AppRoute.CampusCard -> CampusCardScreen(
                source = student.campusCard,
                onBack = back,
                onOpenCoupon = { open(AppRoute.Coupon) },
                couponStat = { null },
            )
            AppRoute.Attendance -> AttendanceScreen(source = student.attendance, onBack = back)
            AppRoute.SchoolCourse -> SchoolCourseScreen(source = student.schoolCourses, onBack = back)
            AppRoute.Jiaocai -> {
                val source = remember(host) {
                    object : JiaocaiSource, JiaocaiTermTextbooks {
                        private suspend fun books() = host.session.source!!.textbooks(student.studentId)
                        override suspend fun currentTerm() = books().toJiaocaiTermTextbooks()
                        override suspend fun search(keyword: String) = books().filter {
                            it.textbookName.contains(keyword, true) || it.courseName.contains(keyword, true) || it.author.contains(keyword, true)
                        }.map { JiaocaiBook(id = it.courseCode, title = it.textbookName, author = it.author, summary = it.courseName) }
                        override suspend fun fetchSsno(book: JiaocaiBook): String? = null
                    }
                }
                TextbookScreen(source, source, onBack = back, onOpenBook = { _, _ -> showBriefMessage(UNAVAILABLE) })
            }
            else -> Unit
        }
    }
}

@Composable
private fun DemoHome(host: DemoScheduleHost, open: (AppRoute) -> Unit, insets: ShellPageInsets) {
    val now = rememberCampusNow()
    val schedule = remember(host) { host.currentSchedule() }
    val student = host.student
    val home = object : HomeHost {
        override val honoredCards = setOf(HomeCard.GREETING, HomeCard.WEEK_NUMBER, HomeCard.NEXT_UP, HomeCard.GLANCE, HomeCard.CATEGORY_STATS, HomeCard.QUICK_ACTIONS, HomeCard.SERVICE_GRID)
        override val useSavedAppearance = false
        override val audience = AccountType.UNDERGRADUATE
        override val greetingName = student.name
        override val dateLabel = "${now.date} · 演示模式"
        override val weekNumber = HomeHero.weekNumber(schedule.start, now.date)
        override val nextUp = HomeHero.find(schedule.courses, schedule.start, now = now, route = AppRoute.Schedule)
        override val glances = listOfNotNull(
            HomeGlanceItem(HomeIcons.of(AppRoute.CampusCard), "校园卡", "¥${formatTwoDecimals(student.cardInfo.balance)}", route = AppRoute.CampusCard),
            ExamCountdown.next(schedule.exams, now)?.let { HomeGlanceItem(HomeIcons.of(AppRoute.Schedule), "下一场考试", it.label, it.exam.courseName, route = AppRoute.Schedule) },
        )
        override val quickRoutes: List<AppRoute> = listOf(AppRoute.Schedule, AppRoute.JwappScore, AppRoute.CampusCard, AppRoute.Attendance, AppRoute.Jiaocai, AppRoute.SchoolCourse)
        override fun onRoute(route: AppRoute) = open(route)
        override fun onProfile() = open(AppRoute.Accounts)
    }
    HomeScreen(home, extraBottomPadding = insets.bottomBarReserve, contentTopPadding = insets.contentTopPadding,
        contentTopShift = insets.contentTopShift, useSavedLayout = false)
}
