package com.xjtu.toolbox.demo

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import com.xjtu.toolbox.attendance.AttendanceScreen
import com.xjtu.toolbox.auth.AccountType
import com.xjtu.toolbox.card.CampusCardScreen
import com.xjtu.toolbox.home.*
import com.xjtu.toolbox.jiaocai.*
import com.xjtu.toolbox.jwapp.JwappScoreScreen
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.platform.BackHandler
import com.xjtu.toolbox.schedule.*
import com.xjtu.toolbox.score.formatTwoDecimals
import com.xjtu.toolbox.ui.components.*
import com.xjtu.toolbox.ui.glass.GlassTopAppBar
import com.xjtu.toolbox.ui.glass.rememberCouiTopAppBarScrollBehavior
import com.xjtu.toolbox.ui.rememberCampusNow
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton

/** The demo root owns navigation and never receives a normal host or a real account. */
@Composable
fun DemoApp(
    host: DemoScheduleHost,
    onExit: () -> Unit,
    requestedRoute: AppRoute? = null,
    onRouteConsumed: () -> Unit = {},
) {
    var route by remember(host) { mutableStateOf<AppRoute>(AppRoute.Main) }
    var showReport by remember(host) { mutableStateOf(false) }
    val back = {
        when {
            showReport -> showReport = false
            route != AppRoute.Main -> route = AppRoute.Main
            else -> onExit()
        }
    }
    val open: (AppRoute) -> Unit = { route = it }
    LaunchedEffect(requestedRoute) {
        if (requestedRoute != null) {
            showReport = false
            open(requestedRoute)
            onRouteConsumed()
        }
    }
    BackHandler(onBack = back)
    val owner = remember(host, route, showReport) {
        object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }
    }
    DisposableEffect(owner) { onDispose { owner.viewModelStore.clear() } }
    CompositionLocalProvider(LocalViewModelStoreOwner provides owner, LocalUseSavedCourseColors provides false,
        LocalReportToPidaiEnabled provides false) {
        val student = host.student
        when (route) {
            AppRoute.Main -> DemoHome(host, open, onExit)
            AppRoute.Schedule -> DemoScheduleScreen(host, onExit = back)
            AppRoute.JwappScore -> if (showReport) {
                val rows = remember(student) { mutableStateOf(emptyList<com.xjtu.toolbox.score.ReportedGrade>()) }
                LaunchedEffect(student) { rows.value = student.gradeReport() }
                DemoPage("样例成绩报表", back) { padding ->
                    LazyColumn(contentPadding = padding) {
                        items(rows.value) { grade ->
                            Text("${grade.term} · ${grade.courseName} · ${grade.score} 分 · ${grade.coursePoint} 学分", Modifier.padding(16.dp))
                        }
                    }
                }
            } else JwappScoreScreen(source = student.scores, onBack = back, onOpenTranscript = { showReport = true })
            AppRoute.CampusCard -> CampusCardScreen(source = student.campusCard, onBack = back)
            AppRoute.Attendance -> AttendanceScreen(source = student.attendance, onBack = back)
            AppRoute.SchoolCourse -> SchoolCourseScreen(source = student.schoolCourses, onBack = back)
            AppRoute.Accounts -> DemoPage("演示个人资料", back) { padding ->
                Column(Modifier.padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(student.name)
                    Text(student.studentId)
                    Text("本科生 · ${student.department} · 计算机示例班")
                }
            }
            AppRoute.Agent -> DemoAssistantPage(host, back)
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
                TextbookScreen(source, source, onBack = back, onOpenBook = { _, _ -> })
            }
            else -> DemoPage("演示模式不可用", back) { padding ->
                Text("此功能需要真实账号，退出演示后可使用。", Modifier.padding(padding).padding(16.dp))
            }
        }
    }
}

@Composable
private fun DemoHome(host: DemoScheduleHost, open: (AppRoute) -> Unit, exit: () -> Unit) {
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
    DemoPage("岱宗盒子 · 演示", exit, actions = {
        TextButton(text = "小岱", onClick = { open(AppRoute.Agent) })
        TextButton(text = "资料", onClick = { open(AppRoute.Accounts) })
    }) { padding -> HomeScreen(home, modifier = Modifier.fillMaxSize().padding(padding), useSavedLayout = false) }
}

@Composable
internal fun DemoPage(title: String, back: () -> Unit, actions: @Composable RowScope.() -> Unit = {}, content: @Composable (PaddingValues) -> Unit) {
    val scroll = rememberCouiTopAppBarScrollBehavior()
    AppPageScaffold(topBar = { GlassTopAppBar(title, null, scroll, back, actions = actions) }, content = content)
}
