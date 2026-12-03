package com.xjtu.toolbox.schedule


import androidx.lifecycle.repeatOnLifecycle
import com.xjtu.toolbox.ui.components.AppPullToRefresh
import androidx.compose.foundation.layout.height
import androidx.compose.ui.graphics.graphicsLayer
import com.xjtu.toolbox.ui.glass.CouiToolbarActionButton
import kotlinx.coroutines.delay
import com.xjtu.toolbox.auth.LocalAuthExpiry
import com.xjtu.toolbox.platform.BackHandler
import com.xjtu.toolbox.platform.showBriefMessage
import com.xjtu.toolbox.util.formatTwoDigits
import com.xjtu.toolbox.util.todayOnCampus
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.Surface
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.window.WindowDialog
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.overlay.OverlayListPopup
import top.yukonga.miuix.kmp.basic.ListPopupColumn
import top.yukonga.miuix.kmp.basic.DropdownImpl
import top.yukonga.miuix.kmp.basic.PopupPositionProvider
import top.yukonga.miuix.kmp.utils.overScrollVertical
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.key
import androidx.compose.runtime.DisposableEffect
import kotlinx.coroutines.flow.drop
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.material.icons.filled.GridView

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Group
import com.xjtu.toolbox.social.FriendTimetables
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.EventAvailable
import top.yukonga.miuix.kmp.basic.SnackbarDuration
import com.xjtu.toolbox.ui.components.AppSnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.material.icons.filled.Close
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.selection.SelectionContainer
import com.xjtu.toolbox.ui.components.AppSegmentedTabs
import com.xjtu.toolbox.ui.components.EmptyState
import com.xjtu.toolbox.ui.components.SkeletonList
import com.xjtu.toolbox.ui.components.ErrorState
import com.xjtu.toolbox.ui.components.GapNote
import com.xjtu.toolbox.ui.theme.SemanticColors
import top.yukonga.miuix.kmp.basic.VerticalDivider
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration.Companion.milliseconds
import com.xjtu.toolbox.util.CampusTimeZone
import com.xjtu.toolbox.nav.AppRoute
import androidx.lifecycle.viewmodel.compose.viewModel
import com.xjtu.toolbox.util.campusTimeHint

@Composable
fun ScheduleScreen(
    /** 宿主槽位（见 [ScheduleHost]）：本地落盘、教务会话、分享面板，以及考勤 / 思源学堂 / 教室座位数那几档「只有某些端才有」的能力。 */
    host: ScheduleHost,
    onBack: () -> Unit = {},  // 用于 catch AuthExpired 时退出
    onActionsChange: ((@Composable androidx.compose.foundation.layout.RowScope.() -> Unit)?) -> Unit = {},
    onBottomContentChange: ((@Composable () -> Unit)?) -> Unit = {},
    contentBottomPadding: androidx.compose.ui.unit.Dp = 0.dp,
    /**
     * 顶栏盖在内容上面时（首页日程 tab 的玻璃顶栏，plan2 Y2）顶栏的总高度。
     * 各栏的滚动内容把它当作顶部留白，从顶栏下面穿过；0 = 顶栏不盖内容，和原来一样。
     */
    contentTopPadding: androidx.compose.ui.unit.Dp = 0.dp,
    /** 首页日程 tab 的顶栏折叠行为（顶栏在 MainScreen 里），交给各栏的下拉刷新协调。 */
    topAppBarScrollBehavior: com.xjtu.toolbox.ui.glass.CouiTopBarScrollBehavior? = null,
    /** 课程详情面板里的下钻入口（教材全文 / 课程回放 / 考勤）要能跳到别的功能页。 */
    onNavigate: (AppRoute) -> Unit = {},
    /** 课表壁纸取景页（只有能设壁纸的端传）：参数是全部课程、要画的周次和关闭回调。 */
    wallpaperEditor: (@Composable (courses: List<CourseItem>, week: Int, onDismiss: () -> Unit) -> Unit)? = null,
    /** 系统日历开关与 ICS 导入面板（只有能读系统日历的端传）：选中的 ICS 正文交给 [onIcs]。 */
    systemCalendarPanel: (@Composable (onIcs: (String) -> Unit, onDismiss: () -> Unit) -> Unit)? = null,
) {
    // 大屏适配由屏内 Composable 自己根据 currentWindowSize() 判断
    val isWideLayout = com.xjtu.toolbox.ui.isWideLayout()
    // 「会话过期」走 :core 既有的那条缝（`:app` 在 AppRoot 顶层注入过一次），本屏不另造一格。
    val authExpiry = LocalAuthExpiry.current
    val campusNow = com.xjtu.toolbox.ui.rememberCampusNow()
    val scope = rememberCoroutineScope()
    val haptics = com.xjtu.toolbox.ui.rememberHaptics()
    val vm: ScheduleViewModel = viewModel(key = "schedule") { ScheduleViewModel(host) }
    LaunchedEffect(campusNow.date, vm.startOfTerm, vm.totalWeeks) { vm.refreshClock(campusNow.date) }
    // 系统日历（设置里打开才有）：进页面、跨天时重读；从设置或日历 App 回来时 onResume 也会重读
    LaunchedEffect(campusNow.date) { vm.refreshSystemCalendar(campusNow.date) }
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(vm) {
        vm.events.collect { event ->
            when (event) {
                ScheduleEvent.AuthExpired -> authExpiry.onAuthExpired(AppRoute.Schedule, onBack)
                ScheduleEvent.Loaded -> haptics.success()
                is ScheduleEvent.Message -> snackbarHostState.showSnackbar(
                    event.text, duration = if (event.long) SnackbarDuration.Long else SnackbarDuration.Short,
                )
            }
        }
    }
    LaunchedEffect(host.login.accountId, host.session.source, host.login.studentId) { vm.bind() }
    LaunchedEffect(vm.activeSource, host.login.hasCredentials) { vm.autoLoginIfNeeded() }
    // 从设置页回来时检查课表来源有没有换
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) vm.onResume()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    // 系统日历：页面在前台时监听日历库（日历 App 里增删改、账户同步完），变了就重读；退到后台即注销
    var showCalendarPanel by remember { mutableStateOf(false) }
    var calendarWatch by remember { mutableIntStateOf(0) }
    LaunchedEffect(vm, lifecycleOwner, calendarWatch) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) { vm.watchSystemCalendar() }
    }
    var openedEvent by remember { mutableStateOf<SystemCalendarEvent?>(null) }

    var showAddCourseDialog by remember { mutableStateOf(false) }
    var editingCourse by remember { mutableStateOf<CustomCourse?>(null) }
    // 默认落在今日（设置里打开「默认打开周视图」则落在周视图，#610）；本次会话里切走再回来还停在自己选的那栏
    var selectedTab by rememberSaveable { mutableIntStateOf(if (host.openWeekViewByDefault) 1 else 0) }
    /** 今日 / 学期两级点课后要弹的详情。周视图有自己那份，见 ScheduleTabContent。 */
    var unifiedSelectedCourse by remember { mutableStateOf<CourseItem?>(null) }
    /** 今日那一级点课时带上今天；学期那一级说不出是哪一次，保持 null。 */
    var unifiedOccurrence by remember { mutableStateOf<Occurrence?>(null) }
    fun selectCourse(course: CourseItem, occurrence: Occurrence?) {
        val custom = vm.customCourses.firstOrNull { it.toCourseItem().courseCode == course.courseCode }
        if (custom != null) editingCourse = custom
        else {
            unifiedOccurrence = occurrence
            unifiedSelectedCourse = course
        }
    }
    var showWeekPicker by remember { mutableStateOf(false) }
    var showExportMenu by remember { mutableStateOf(false) }

    /** tab 序号 → 这一页放什么：固定今日 / 周视图 / 学期三格。 */
    fun contentOf(tab: Int): String = when (tab) { 0 -> "today"; 1 -> "week"; else -> "semester" }
    // 看的不是本学期时没有「今日」：标签与翻页都从周视图开始，[selectedTab] 仍按三格计
    val viewingCurrentTerm = vm.selectedTermCode.isEmpty() || vm.selectedTermCode == vm.currentTermCode
    val firstTab = if (viewingCurrentTerm) 0 else 1
    LaunchedEffect(firstTab) { if (selectedTab < firstTab) selectedTab = firstTab }
    val weekTabIndex = 1 - firstTab
    val currentContent = contentOf(selectedTab.coerceAtLeast(firstTab))

    // 教务课程 + 自定义日程，剔除命中法定节假日的周次
    val mergedCourses = remember(vm.courses, vm.customCourses) { vm.courses + vm.customCourses.map { it.toCourseItem() } }
    val filteredMergedCourses = remember(mergedCourses, vm.startOfTerm, vm.holidayDates) {
        ScheduleCache.filterByHolidays(mergedCourses, vm.startOfTerm, vm.holidayDates)
    }
    // 考试周可能落在教务课表周数之外（考试周排在第 N+1 周），页数要能翻到那一周。
    val pageWeeks = maxOf(
        vm.totalWeeks,
        filteredMergedCourses.maxOfOrNull { it.weekBits.length } ?: 0,
        ExamSchedule.maxWeekOf(vm.exams, vm.startOfTerm),
    ).takeIf { it > 0 }
        ?: TermWeeks.DEFAULT_TOTAL_WEEKS
    val allCourseNames = remember(filteredMergedCourses) {
        filteredMergedCourses.map { it.courseName }.distinct().sorted()
    }
    // 「接下来」：今日两处 TodayTimeline（窄屏 tab、宽屏常驻栏）共用
    // 取 dev 那一份（它把 `campusNow` 带进了 buildUpcoming / ExamCountdown），
    // 并保留 parity 那一条新加的「作业截止没接就带一句缺口说明」
    val calendarEvents = remember(vm.systemCalendarEvents, vm.customCourses, vm.startOfTerm) {
        vm.systemCalendarEvents.withoutSaved(vm.customCourses, vm.startOfTerm)
    }
    val upcomingItems = remember(vm.exams, vm.homeworkDue, calendarEvents, campusNow.date, campusNow.hour, campusNow.minute) {
        buildUpcoming(vm.exams, vm.homeworkDue, campusNow, calendarEvents)
    }
    // 作业截止这一档没接的端，「接下来」里永远没有作业；把宿主的那一句带到时间轴底下。
    val dueHomeworkGap = remember(host) {
        if (ScheduleCapability.DUE_HOMEWORK in host.honored) null else host.gapNote(ScheduleCapability.DUE_HOMEWORK)
    }
    val nextExam = remember(vm.exams, campusNow.date, campusNow.hour, campusNow.minute) { ExamCountdown.next(vm.exams, campusNow) }

    // 考勤状态（周视图角标 + 今日已上课文字状态共用）：默认开、旁路加载，课表先出、考勤后补。
    val attendanceBadgeEnabled = ScheduleCapability.ATTENDANCE in host.honored && host.attendanceBadgeEnabled
    var attendanceState by remember { mutableStateOf<AttendanceLoadState?>(null) }
    LaunchedEffect(attendanceBadgeEnabled, vm.selectedTermCode, vm.startOfTerm, vm.totalWeeks) {
        val links = host.courseLinks
        if (!attendanceBadgeEnabled || links == null) {
            attendanceState = null
            return@LaunchedEffect
        }
        attendanceState = AttendanceLoadState.Loading
        val loaded = links.attendanceMarks(
            termCode = vm.selectedTermCode,
            finishedTerms = listOfNotNull(
                vm.selectedTermCode.takeIf {
                    ScheduleCache.isFinishedByDate(vm.startOfTerm, vm.totalWeeks)
                },
            ),
        )
        attendanceState = if (loaded != null) {
            AttendanceLoadState.Ready(loaded)
        } else {
            AttendanceLoadState.Failed
        }
    }
    val attendanceMarks = (attendanceState as? AttendanceLoadState.Ready)?.marks
    val attendanceFailed = attendanceState is AttendanceLoadState.Failed

    vm.pendingSave?.let { (entity, conflicts) ->
        val lines = conflicts.joinToString("\n") { other ->
            val weeks = CustomCourseConflicts.sharedWeeks(entity.weekBits, other.weekBits)
            "「${other.courseName}」：${CustomCourseConflicts.describeWeeks(weeks)}"
        }
        // Window* 自带窗口，不依赖外层 Scaffold 宿主
        BackHandler { vm.pendingSave = null }
        WindowDialog(
            show = true,
            title = "时间冲突",
            summary = "「${entity.courseName}」与以下日程在同一时段重叠：\n$lines",
            onDismissRequest = { vm.pendingSave = null },
        ) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    text = "都保留",
                    onClick = { vm.commitCustomCourse(entity, emptyList()) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                )
                TextButton(
                    text = "替换原有日程",
                    onClick = { vm.commitCustomCourse(entity, conflicts) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = com.xjtu.toolbox.ui.components.appTonalTextButtonColors(),
                )
                TextButton(text = "取消", onClick = { vm.pendingSave = null }, modifier = Modifier.fillMaxWidth())
            }
        }
    }

    openedEvent?.let { event ->
        SystemCalendarEventDialog(
            event = event,
            onOpen = { if (!host.openSystemCalendar(event)) showBriefMessage("没有能打开这条日程的日历应用") },
            onSave = {
                openedEvent = null
                if (vm.draftFromCalendar(event)) showAddCourseDialog = true
                else showBriefMessage("全天、跨天或不在本学期的日程存不了")
            }.takeIf { ScheduleCapability.CUSTOM_COURSE_EDIT in host.honored && !event.allDay },
            onDismiss = { openedEvent = null },
        )
    }
    if (showCalendarPanel) systemCalendarPanel?.invoke(vm::previewIcs) {
        showCalendarPanel = false
        // 面板里可能刚打开开关、换了要显示的日历：重读，并重新挂上监听
        vm.refreshSystemCalendar(campusNow.date)
        calendarWatch++
    }
    vm.icsPreview?.let { preview ->
        val dismiss = { vm.icsPreview = null }
        BackHandler(onBack = dismiss)
        WindowDialog(
            show = true,
            title = "导入 ${preview.courses.size} 条日程",
            summary = preview.courses.take(6).joinToString("\n") { "· ${it.courseName}" } +
                (if (preview.courses.size > 6) "\n…" else "") +
                (if (preview.skipped > 0) "\n\n另有 ${preview.skipped} 条全天、跨天或已有的跳过" else ""),
            onDismissRequest = dismiss,
        ) {
            Row(Modifier.fillMaxWidth()) {
                TextButton(text = "取消", onClick = dismiss, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(20.dp))
                TextButton(
                    text = "导入",
                    onClick = vm::importIcs,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                )
            }
        }
    }

    // 自定义日程弹窗
    if (showAddCourseDialog) {
        val showAddCourseState = remember { mutableStateOf(true) }
        CustomCourseDialog(
            show = showAddCourseState,
            termCode = vm.selectedTermCode,
            totalWeeks = vm.editableWeeks(),
            draft = vm.addScheduleDraft,
            onAutoSave = { vm.addScheduleDraft = it },
            onSave = vm::saveCustomCourse,
            onDismiss = { showAddCourseDialog = false }
        )
    }
    editingCourse?.let { entity ->
        val showEditCourseState = remember { mutableStateOf(true) }
        CustomCourseDialog(
            show = showEditCourseState,
            existing = entity,
            termCode = vm.selectedTermCode,
            totalWeeks = vm.editableWeeks(),
            onSave = vm::saveCustomCourse,
            onDelete = vm::deleteCustomCourse,
            onDismiss = { editingCourse = null }
        )
    }

    // 好友课表（匹配页存下的）：周视图可以挑一位叠上去，只叠同一学期的
    // 读存储 + 反序列化全部好友课表放到后台：日程常是启动页，不该在首次组合里同步做
    val friends by androidx.compose.runtime.produceState(
        emptyList<com.xjtu.toolbox.social.FriendTimetable>(),
        FriendTimetables.revision,
        host.login.accountId,
    ) { value = withContext(kotlinx.coroutines.Dispatchers.Default) { FriendTimetables.all() } }
    val overlayFriend = remember(friends) { FriendTimetables.overlayId?.let { id -> friends.firstOrNull { it.id == id } } }
    val friendCourses = remember(overlayFriend, vm.selectedTermCode, vm.startOfTerm, vm.holidayDates) {
        overlayFriend?.takeIf { it.term == vm.selectedTermCode }
            ?.let { ScheduleCache.filterByHolidays(it.courses, vm.startOfTerm, vm.holidayDates) }
            .orEmpty()
    }
    val pidaiScheduleState = androidx.compose.runtime.rememberUpdatedState(
        listOf(currentContent, filteredMergedCourses, upcomingItems, nextExam, overlayFriend, unifiedSelectedCourse, campusNow.date),
    )
    com.xjtu.toolbox.ui.components.ReportToPidai("日程", hint = "要我帮你看看今天和这周的安排吗？") {
        pidaiScheduleState.value
        if (vm.isLoading) return@ReportToPidai null
        val dowNames = listOf("", "一", "二", "三", "四", "五", "六", "日")
        fun courseLine(c: CourseItem): String {
            val day = dowNames.getOrNull(c.dayOfWeek)?.let { "周$it " }.orEmpty()
            val sec = if (c.startSection > 0) "${c.startSection}-${c.endSection}节" else ""
            val loc = c.location.takeIf { it.isNotBlank() }?.let { " @ $it" }.orEmpty()
            return "$day$sec ${c.courseName}$loc"
        }
        com.xjtu.toolbox.ui.components.pidaiSnapshot {
            val tabName = when (currentContent) { "today" -> "今日"; "week" -> "周视图"; else -> "学期" }
            filter("视图", tabName)
            filter("学期", vm.termLabel(vm.selectedTermCode).takeIf { it.isNotBlank() })
            filter("周次", if (vm.showAllWeeks) "全学期" else "第${vm.currentWeek}周")
            nextExam?.let { note("最近考试：${it.exam.courseName}（${it.label}，${it.exam.examDate} ${it.exam.examTime} ${it.exam.location}）") }
            unifiedSelectedCourse?.let { note("正在看课程详情：${courseLine(it)}") }
            when (currentContent) {
                "today" -> {
                    val todayDow = campusNow.date.dayOfWeek.ordinal + 1
                    val todayList = filteredMergedCourses
                        .filter { it.isInWeek(vm.realCurrentWeek) && it.dayOfWeek == todayDow }
                        .sortedBy { it.startSection }
                    section("今日课程（第${vm.realCurrentWeek}周）", todayList, max = 20, line = ::courseLine)
                    if (upcomingItems.isNotEmpty()) {
                        section("接下来", upcomingItems, max = 15) { "${it.title}｜${it.subtitle}" }
                    }
                    if (vm.homeworkDue.isNotEmpty()) {
                        section("待交作业", vm.homeworkDue, max = 15) { "${it.courseName}：${it.title}（截止 ${it.deadline}）" }
                    }
                }
                "week" -> {
                    overlayFriend?.let { note("叠加好友课表：${it.name}") }
                    val weekCourses = (if (vm.showAllWeeks) filteredMergedCourses else filteredMergedCourses.filter { it.isInWeek(vm.currentWeek) })
                        .sortedWith(compareBy({ it.dayOfWeek }, { it.startSection }))
                    section(if (vm.showAllWeeks) "全学期课程" else "第${vm.currentWeek}周课程", weekCourses, max = 40, line = ::courseLine)
                }
                else -> {
                    val distinct = filteredMergedCourses.distinctBy { it.courseCode.ifBlank { it.courseName } }
                    section("本学期课程", distinct, max = 35) {
                        listOfNotNull(it.courseName, it.teacher.takeIf(String::isNotBlank), it.location.takeIf(String::isNotBlank)).joinToString("｜")
                    }
                    if (vm.exams.isNotEmpty()) {
                        section("考试安排", vm.exams, max = 20) { "${it.courseName}｜${it.examDate} ${it.examTime}｜${it.location}" }
                    }
                }
            }
        }
    }

    var showWallpaper by remember { mutableStateOf(false) }
    if (showWallpaper) wallpaperEditor?.invoke(filteredMergedCourses, vm.currentWeek) { showWallpaper = false }

    // 学期栏要教材：没加载过就拉；教务会话晚到时随 api 变化补上
    LaunchedEffect(selectedTab, vm.selectedTermCode, vm.textbooksLoaded, vm.activeSource) {
        if (contentOf(selectedTab) == "semester") vm.ensureTextbooks()
    }

    // 注入 TopAppBar actions：[+] [⋮] 两个独立按钮
    val headerActionsContent: (@Composable androidx.compose.foundation.layout.RowScope.() -> Unit) = {
        androidx.compose.foundation.layout.Row(
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(2.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        ) {
        // 添加日程（独立按钮）
        if (currentContent == "week" && ScheduleCapability.CUSTOM_COURSE_EDIT in host.honored) {
            // 一直可点。学期代码还没拿到时（教务接口失败、首装无缓存）别灰掉——用户
            // 只看到一个按不动的加号，不知道为什么；先按日期推一个学期，实在推不出再说明。
            CouiToolbarActionButton(
                onClick = {
                    if (vm.ensureTermForAdd()) {
                        showAddCourseDialog = true
                    } else {
                        scope.launch {
                            snackbarHostState.showSnackbar("还没拿到学期信息，下拉刷新后再添加", duration = SnackbarDuration.Short)
                        }
                    }
                },
            ) {
                Icon(Icons.Default.Add, contentDescription = "添加日程")
            }
        }
        // 周视图/全部周叠加的切换在标签行「第 N 周」那一格的选周里，
        // 这里不再放一个意思含糊的按钮。
        Box {
            // 主菜单
            com.xjtu.toolbox.ui.glass.CouiIconMenu(
                expanded = showExportMenu,
                onExpandedChange = { showExportMenu = it },
                icon = { Icon(Icons.Default.MoreVert, contentDescription = "更多") },
            ) {
                // 视图切换已经提到工具栏上了，这里不再重复一份——
                // 同一个开关两个入口，用户按了哪个都得再确认一次状态。
                // 课表壁纸：先进取景页预览，再设锁屏 / 桌面或存相册
                if (wallpaperEditor != null) {
                    option("课表壁纸", icon = Icons.Default.Schedule) { showWallpaper = true }
                }
                if (friends.isNotEmpty()) {
                    submenu(title = "好友课表", icon = Icons.Default.Group) {
                        option(text = "不叠加", selected = overlayFriend == null) { FriendTimetables.overlayId = null }
                        friends.forEach { f ->
                            val label = if (f.term == vm.selectedTermCode) f.name else "${f.name}（${vm.termLabel(f.term)}）"
                            option(text = label, selected = f.id == overlayFriend?.id) {
                                FriendTimetables.overlayId = f.id
                                selectedTab = 1
                            }
                        }
                    }
                }
                if (systemCalendarPanel != null) {
                    option("系统日历与导入", icon = Icons.Default.Event) { showCalendarPanel = true }
                }
                // 上课自动勿扰：开 / 关直接用菜单项的「选中」样式表示（高亮 + 主题色），
                // 不再在标题后面写「已开启 / 已关闭」。没授权时点它是去系统权限页。
                host.autoDnd?.takeIf { ScheduleCapability.AUTO_DND in host.honored }?.let { dnd ->
                    option(
                        text = "上课、在馆自动勿扰",
                        selected = dnd.granted && dnd.enabled,
                        icon = Icons.Default.Notifications,
                    ) {
                        if (dnd.granted) dnd.setEnabled(!dnd.enabled) else dnd.openAccessSettings()
                    }
                }
                // 本端交不出文件（见 ScheduleCapability.SHARE_FILE）时，这一项点了只说明缺什么。
                val shareGap = if (ScheduleCapability.SHARE_FILE in host.honored) null else host.gapNote(ScheduleCapability.SHARE_FILE)
                if (shareGap != null) {
                    option("导出日历 (ICS)", icon = Icons.Default.Event) { showBriefMessage(shareGap) }
                } else if (ScheduleCapability.SHARE_FILE in host.honored) {
                    option("导出日历 (ICS)", icon = Icons.Default.Event) {
                        val term = vm.selectedTermCode
                        val error = vm.errorMessage
                        if (error != null && filteredMergedCourses.isEmpty()) {
                            showBriefMessage(error)
                            return@option
                        }
                        val st = vm.startOfTerm
                        if (st == null) {
                            showBriefMessage("缺少开学日期，下拉刷新后再导出")
                            return@option
                        }
                        scope.launch {
                            showBriefMessage("正在导出日历…")
                            try {
                                val holidays = host.holidays
                                    .refresh(host.cache(host.login.accountId.ifEmpty { null })).keys
                                val ics = ScheduleExport.generateIcs(filteredMergedCourses, st, term, holidays)
                                host.shareFile(ics, "${term}_日程.ics", "text/calendar")
                            } catch (e: Exception) {
                                showBriefMessage("节假日获取失败，已按普通课表导出")
                                val ics = ScheduleExport.generateIcs(filteredMergedCourses, st, term, emptySet())
                                host.shareFile(ics, "${term}_日程.ics", "text/calendar")
                            }
                        }
                    }
                }
                // 切换学期放在最后一行：当前学期在子项里有勾选，标题只写「切换学期」四个字，
                // 不再在标题后面拼「· <学年学期>」那一长串。
                if (vm.termList.isNotEmpty()) {
                    submenu(
                        title = "切换学期",
                        icon = Icons.Default.SwapHoriz,
                    ) {
                        vm.termList.forEach { term ->
                            option(text = vm.termLabel(term), selected = term == vm.selectedTermCode) {
                                vm.switchTerm(term)
                            }
                        }
                    }
                }
            }
        }
        }
    }
    val headerBottomContent: (@Composable () -> Unit) = {
        Column {
            // 中间一格直接写看的是哪一周；已选中时再点弹出选周，不另占位置
            val weekLabel = if (vm.showAllWeeks) "全学期" else "第${vm.currentWeek}周"
            val showWeekArrows = currentContent == "week" && !vm.showAllWeeks &&
                (filteredMergedCourses.isNotEmpty() || vm.startOfTerm != null)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                ScheduleWeekArrow(showWeekArrows, Icons.Default.ChevronLeft, "上一周", vm.currentWeek > 1) {
                    if (vm.currentWeek > 1) vm.currentWeek--
                }
                BoxWithConstraints(Modifier.weight(1f)) {
                    AppSegmentedTabs(
                        // 今日 / 周 / 学期三格；非本学期去掉今日
                        tabs = listOf("今日", if (selectedTab == 1) "$weekLabel ▾" else weekLabel, "学期").drop(firstTab),
                        selectedTabIndex = (selectedTab - firstTab).coerceAtLeast(0),
                        // 原版分段控件不重复回调已选中项；选周要靠「第 N 周」二次点击，这里打开
                        reselectable = true,
                        onTabSelected = { index ->
                            val tab = index + firstTab
                            if (tab == selectedTab) {
                                // 已经在这一格：再点才弹选周（其它格没有二次动作）
                                if (tab == 1) showWeekPicker = true
                                return@AppSegmentedTabs
                            }
                            selectedTab = tab
                            // 学期栏第一次打开时才加载教材，别的栏用不上。
                            if (tab == 2) vm.ensureTextbooks(requireApi = false)
                        },
                    )
                    // 和控件同一套几何：外边 16dp + 控件内部 4dp 内边距，再等分；菜单居中挂在那一格下面
                    val segmentCount = 3 - firstTab
                    val trackInset = 16.dp + 4.dp
                    val segmentWidth = (maxWidth - trackInset * 2) / segmentCount
                    Box(
                        Modifier
                            .offset(x = trackInset + segmentWidth * weekTabIndex)
                            .width(segmentWidth),
                    ) {
                        com.xjtu.toolbox.ui.components.AppDropdownMenu(
                            expanded = showWeekPicker,
                            onDismissRequest = { showWeekPicker = false },
                            morph = com.xjtu.toolbox.ui.components.MenuMorph.FromTab,
                        ) {
                            WeekPickerMenu(
                                totalWeeks = pageWeeks,
                                selectedWeek = vm.currentWeek.takeUnless { vm.showAllWeeks },
                                thisWeek = vm.realCurrentWeek.takeIf { viewingCurrentTerm && it in 1..pageWeeks },
                                hasCourse = { week ->
                                    filteredMergedCourses.any { it.isInWeek(week) } ||
                                        ExamSchedule.hasExamInWeek(vm.exams, vm.startOfTerm, week)
                                },
                                onPickWeek = { week ->
                                    haptics.tick()
                                    vm.showAllWeeks = false
                                    vm.currentWeek = week
                                    showWeekPicker = false
                                },
                                onOverview = {
                                    haptics.tick()
                                    vm.showAllWeeks = true
                                    showWeekPicker = false
                                },
                            )
                        }
                    }
                }
                ScheduleWeekArrow(showWeekArrows, Icons.Default.ChevronRight, "下一周", vm.currentWeek < pageWeeks) {
                    if (vm.currentWeek < pageWeeks) vm.currentWeek++
                }
            }
            campusTimeHint()?.let {
                Text(
                    it,
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp),
                )
            }
        }
    }

    // 顶栏按钮、标签行交给外层顶栏去画。交出去的是固定的转发，转发时读本页最新那一版：
    // 直接交出闭包的话，外层拿着的是交出那一刻的值（currentContent、vm.api 之类都是旧的）。
    // 最新版变了只让外层读它的那块重画，不回头重组本页
    val latestActions by rememberUpdatedState(headerActionsContent)
    val latestBottom by rememberUpdatedState(headerBottomContent)
    DisposableEffect(Unit) {
        onActionsChange { latestActions(this) }
        onBottomContentChange { latestBottom() }
        onDispose {
            onActionsChange(null)
            onBottomContentChange(null)
        }
    }

    Scaffold(
        snackbarHost = {
            Box(Modifier.padding(bottom = contentBottomPadding)) {
                AppSnackbarHost(snackbarHostState)
            }
        },
    ) { _ ->
        // 顶栏在宿主 MainScreen 里，这里不吃 Scaffold 的 padding
        val contentPadding = PaddingValues(0.dp)
        // 宽屏：课表区右侧挂一栏常驻详情。窄屏时 Row 里只剩一个 weight(1f) 的孩子，
        // 等价于改造前那一个 Column。
        Row(
            Modifier
                .fillMaxSize()
                .padding(contentPadding)
                .background(MiuixTheme.colorScheme.surface)
        ) {
        Column(Modifier.weight(1f).fillMaxHeight()) {
            // 嵌入式 header 已迁移到 MainScreen TopAppBar.actions / bottomContent slot

            // 顶栏是玻璃、盖在内容上面时（contentTopPadding > 0）：
            // 下面几条不滚动的横幅（缓存提示、切周进度条、考试倒计时）出现时，横幅本身先让出顶栏高度，
            // 列表就不用再留；没有横幅时把留白交给各栏的滚动内容，内容才会从顶栏下面滚过去。
            // 自动勿扰提示是页面内的横幅（不进顶栏），和其他横幅一样让出顶栏高度
            val dndPrompt = host.autoDnd?.takeIf {
                ScheduleCapability.AUTO_DND in host.honored && filteredMergedCourses.isNotEmpty() && it.shouldPrompt()
            }
            // 每条横幅的显示条件只在这里算一次，下面渲染直接读这几个值：新增横幅必须加进 staticHeaderShown，
            // 否则它会画在玻璃顶栏底下、列表还多留一截空白（#517 就是漏了「未排课程」那条）
            val ready = !vm.isLoading && vm.errorMessage == null
            val showStale = vm.showingStaleData && !vm.isLoading
            val showSwitching = ready && currentContent == "week" && vm.isSwitching
            val examBanner = nextExam?.takeIf { ready }
            val unscheduled = vm.pendingUnscheduled.takeIf { ready && it.isNotEmpty() }
            val staticHeaderShown = showStale || dndPrompt != null || showSwitching ||
                examBanner != null || unscheduled != null
            if (staticHeaderShown && contentTopPadding > 0.dp) Spacer(Modifier.height(contentTopPadding))
            val listTopPadding = if (staticHeaderShown) 0.dp else contentTopPadding
            dndPrompt?.let {
                AutoDndPromptCard(it, onDismissed = {
                    scope.launch {
                        snackbarHostState.showSnackbar("好，不再提醒自动勿扰了")
                    }
                })
            }

            // 缓存数据提示：刷新失败但有缓存时，顶部一条小 banner 告知用户「这可能是旧数据」
            if (showStale) {
                Surface(
                    color = MiuixTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Outlined.CloudOff,
                            contentDescription = null,
                            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "网络异常，正在展示缓存数据",
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            style = MiuixTheme.textStyles.footnote1,
                            modifier = Modifier.weight(1f),
                        )
                        androidx.compose.foundation.layout.Box(
                            modifier = Modifier
                                .height(20.dp)
                                .clickable { vm.refreshSchedule() }
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                            contentAlignment = androidx.compose.ui.Alignment.Center,
                        ) {
                            Text("重试", style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.primary)
                        }
                    }
                }
            }
            if (vm.isLoading) {
                SkeletonList(Modifier.fillMaxSize().semantics { contentDescription = "正在加载日程" })
            } else if (vm.errorMessage != null) {
                ErrorState(
                    message = vm.errorMessage!!,
                    onRetry = vm::retry,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                if (showSwitching) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        height = 2.dp
                    )
                }
                // 没有独立的「考试」tab，改成常驻横幅——功能不能因为改版就消失。
                // 点开是完整考试列表。
                var showExamSheet by remember { mutableStateOf(false) }
                examBanner?.let { n ->
                    ExamCountdownBanner(
                        n,
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                            .clickable { showExamSheet = true },
                    )
                }
                LaunchedEffect(vm.selectedTermCode, vm.isLoading) { if (!vm.isLoading) vm.loadUnscheduled() }
                unscheduled?.let { pending ->
                    UnscheduledBanner(
                        pending,
                        onDismiss = { vm.dismissUnscheduled(it.id) },
                        onFill = { vm.draftFromUnscheduled(it); showAddCourseDialog = true },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                }
                if (showExamSheet) {
                    val examSheetShow = remember { mutableStateOf(true) }
                    ExamListSheet(
                        show = examSheetShow,
                        exams = vm.exams,
                        onDismiss = { showExamSheet = false },
                    )
                }
                // 周视图把横向手势留给切周，点击顶栏标签仍可切栏。
                com.xjtu.toolbox.ui.components.AppTabPager(
                    pageCount = 3 - firstTab,
                    selectedTabIndex = (selectedTab - firstTab).coerceAtLeast(0),
                    onTabSelected = { index ->
                        val tab = index + firstTab
                        selectedTab = tab
                        // 学期栏第一次打开时才加载教材，别的栏用不上（和点标签行的逻辑一致）
                        if (tab == 2) vm.ensureTextbooks(requireApi = false)
                    },
                    modifier = Modifier.fillMaxSize(),
                    swipeDisabledPage = weekTabIndex,
                ) { page ->
                    when (contentOf(page + firstTab)) {
                        "week" -> {
                            val weekTopPadding = listTopPadding
                            AppPullToRefresh(
                                isRefreshing = vm.isRefreshingFromNetwork,
                                // 考试倒计时横幅在每个 tab 上都常驻，下拉刷新时顺带把它也刷了。
                                onRefresh = { vm.refreshSchedule(); vm.refreshExams() },
                                scrollBehavior = topAppBarScrollBehavior,
                                topPadding = weekTopPadding,
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                ScheduleTabContent(
                                    host = host,
                                    courses = filteredMergedCourses,
                                    exams = vm.exams,
                                    currentWeek = vm.currentWeek,
                                    totalWeeks = vm.totalWeeks,
                                    pageWeeks = pageWeeks,
                                    showAllWeeks = vm.showAllWeeks,
                                    weekNote = vm.weekNote,
                                    realCurrentWeek = vm.realCurrentWeek,
                                    selectedTermCode = vm.selectedTermCode,
                                    startOfTerm = vm.startOfTerm,
                                    currentTermCode = vm.currentTermCode,
                                    onWeekChange = { vm.currentWeek = it },
                                    onOpenExamList = { showExamSheet = true },
                                    holidayDates = vm.holidayDates,
                                    customCourses = vm.customCourses,
                                    friendName = overlayFriend?.name,
                                    friendCourses = friendCourses,
                                    friendOtherTerm = overlayFriend != null && overlayFriend.term != vm.selectedTermCode,
                                    onClearFriend = { FriendTimetables.overlayId = null },
                                    onEditCustomCourse = { editingCourse = it },
                                    bottomPadding = contentBottomPadding,
                                    topPadding = weekTopPadding,
                                    textbooks = vm.textbooks,
                                    textbooksProblem = vm.textbooksBackgroundError,
                                    onRequestTextbooks = vm::requestTextbooksInBackground,
                                    onNavigate = onNavigate,
                                    calendarRevision = vm.calendarRevision,
                                    onCalendarClick = { openedEvent = it },
                                    attendanceMarks = attendanceMarks,
                                    // 宽屏：周视图点课不再弹窗，写进与今日 / 学期两级同一份选中状态，
                                    // 由右栏展示。三个入口一个面板。
                                    onCourseSelected = if (isWideLayout) {
                                        { course, occurrence ->
                                            selectCourse(course, occurrence)
                                        }
                                    } else {
                                        null
                                    },
                                )
                            }
                        }
                        "today" -> {
                            AppPullToRefresh(
                                isRefreshing = vm.isRefreshingFromNetwork,
                                onRefresh = { vm.refreshSchedule(); vm.refreshExams() },
                                scrollBehavior = topAppBarScrollBehavior,
                                topPadding = listTopPadding,
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                TodayTimeline(
                                    courses = remember(filteredMergedCourses, vm.realCurrentWeek) {
                                        filteredMergedCourses.filter { it.isInWeek(vm.realCurrentWeek) }
                                    },
                                    exams = vm.exams,
                                    today = campusNow.date,
                                    allCourseNames = allCourseNames,
                                    onCourseClick = {
                                        selectCourse(it, Occurrence(campusNow.date, vm.realCurrentWeek))
                                    },
                                    bottomPadding = contentBottomPadding,
                                    topPadding = listTopPadding,
                                    upcoming = upcomingItems,
                                    todayHomework = vm.homeworkDue,
                                    dueHomeworkGap = dueHomeworkGap,
                                    onAddPlan = vm::addPlanItems,
                                    onNavigate = onNavigate,
                                    calendarEvents = calendarEvents,
                                    onCalendarClick = { openedEvent = it },
                                    currentWeek = vm.realCurrentWeek,
                                    attendanceMarks = attendanceMarks,
                                    attendanceFailed = attendanceFailed,
                                )
                            }
                        }
                        "semester" -> {
                            AppPullToRefresh(
                                isRefreshing = vm.textbooksRefreshing,
                                onRefresh = {
                                    vm.refreshExams()
                                    vm.reloadTextbooks()
                                },
                                scrollBehavior = topAppBarScrollBehavior,
                                topPadding = listTopPadding,
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                SemesterCourseList(
                                    courses = filteredMergedCourses,
                                    textbooks = vm.textbooks,
                                    // 分级布局没有独立的「考试」页，整学期的考试就落在这一级——
                                    // 「这学期还有哪些考试」本来就是学期尺度的问题。
                                    exams = vm.exams,
                                    // 学期一级一行代表整学期，说不出是哪一次课，
                                    // 所以不给回放也不给本次考勤。
                                    onCourseClick = {
                                        selectCourse(it, null)
                                    },
                                    // 只有看本学期时才分得出哪些课已经上完
                                    currentWeek = if (viewingCurrentTerm) vm.realCurrentWeek else 0,
                                    bottomPadding = contentBottomPadding,
                                    topPadding = listTopPadding,
                                )
                            }
                        }
                    }
                }
            }
        }

            // 宽屏常驻详情栏。选中的课来自周视图 / 今日 / 学期三个入口的**同一份**状态，
            // 没选中时展示「今天的课」，点一下就是选中。
            if (isWideLayout) {
                VerticalDivider()
                Column(
                    Modifier
                        .width(360.dp)
                        .fillMaxHeight()
                        .background(MiuixTheme.colorScheme.surface)
                        .padding(top = contentTopPadding),
                ) {
                    // 「今日」栏左边已经是今天的时间轴，右栏再放一遍「今天的课」就是纯重复。
                    // 这时右栏自动选中现在或下一节课、直接给出它的详情（教材、考勤、回放入口）；
                    // 今天的课都上完了或者今天没课，就给本周概览。「周视图」「学期」两栏照旧：右栏放今天的课是补充。
                    val weekCourses = remember(filteredMergedCourses, vm.realCurrentWeek) {
                        filteredMergedCourses.filter { it.isInWeek(vm.realCurrentWeek) }
                    }
                    val onTodayTab = currentContent == "today"
                    val todayFocus = if (unifiedSelectedCourse == null && onTodayTab) {
                        remember(weekCourses, campusNow.date, campusNow.hour, campusNow.minute) { focusCourseOf(weekCourses, campusNow.date, campusNow.time) }
                    } else {
                        null
                    }
                    val picked = unifiedSelectedCourse ?: todayFocus?.course
                    if (picked != null) {
                        Column(
                            Modifier
                                .fillMaxSize()
                                .overScrollVertical()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                        ) {
                            if (todayFocus != null) {
                                Text(
                                    if (todayFocus.ongoing) "正在上" else "下一节",
                                    style = MiuixTheme.textStyles.footnote1,
                                    fontWeight = FontWeight.Bold,
                                    color = MiuixTheme.colorScheme.primary,
                                    modifier = Modifier.padding(bottom = 6.dp),
                                )
                            }
                            CourseDetailContent(
                                host = host,
                                course = picked,
                                allCourseNames = allCourseNames,
                                textbooks = vm.textbooks,
                                textbooksProblem = vm.textbooksBackgroundError,
                                termCode = vm.selectedTermCode,
                                occurrence = if (todayFocus != null) {
                                    Occurrence(campusNow.date, vm.realCurrentWeek)
                                } else {
                                    unifiedOccurrence
                                },
                                onRequestTextbooks = vm::requestTextbooksInBackground,
                                onNavigate = onNavigate,
                            )
                        }
                    } else if (onTodayTab) {
                        WeekGlance(courses = weekCourses, today = campusNow.date)
                    } else if (!viewingCurrentTerm) {
                        Text(
                            "点一门课查看详情",
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(16.dp),
                        )
                    } else {
                        Text(
                            "今天的课",
                            style = MiuixTheme.textStyles.subtitle,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                        TodayTimeline(
                            courses = weekCourses,
                            exams = vm.exams,
                            today = campusNow.date,
                            allCourseNames = allCourseNames,
                            onCourseClick = {
                                selectCourse(it, Occurrence(campusNow.date, vm.realCurrentWeek))
                            },
                            bottomPadding = contentBottomPadding,
                            upcoming = upcomingItems,
                            todayHomework = vm.homeworkDue,
                            dueHomeworkGap = dueHomeworkGap,
                            onAddPlan = vm::addPlanItems,
                            onNavigate = onNavigate,
                            calendarEvents = calendarEvents,
                            onCalendarClick = { openedEvent = it },
                            currentWeek = vm.realCurrentWeek,
                            attendanceMarks = attendanceMarks,
                            attendanceFailed = attendanceFailed,
                        )
                    }
                }
            }
        }
    }

    // 宽屏选中的课长在常驻右栏里，不算一层页面：返回直接走页面自己的返回逻辑，
    // 不先清选中（和教师主页同一个约定）。

    // 今日 / 学期两级点课打开的详情，用的是跟周视图完全同一个弹窗——
    // 下钻能力不能因为从哪一级点进来而不同。
    // 宽屏不走这一支：右栏已经在展示同一份选中，再弹一次就是两份。
    if (!isWideLayout) unifiedSelectedCourse?.let { course ->
        val showDetail = remember(course) { mutableStateOf(true) }
        CourseDetailDialog(
            host = host,
            show = showDetail,
            course = course,
            allCourseNames = allCourseNames,
            onDismiss = { unifiedSelectedCourse = null },
            textbooks = vm.textbooks,
            textbooksProblem = vm.textbooksBackgroundError,
            termCode = vm.selectedTermCode,
            occurrence = unifiedOccurrence,
            onRequestTextbooks = vm::requestTextbooksInBackground,
            onNavigate = onNavigate,
        )
    }
}

/** 系统日历的一条：看时间地点，去系统日历里改，或存成自建日程（[onSave] 为 null 时不能存）。 */
@Composable
private fun SystemCalendarEventDialog(
    event: SystemCalendarEvent,
    onOpen: () -> Unit,
    onSave: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val from = event.begin.toLocalDateTime(CampusTimeZone)
    val to = event.end.toLocalDateTime(CampusTimeZone)
    fun day(d: LocalDate) = "${d.monthNumber} 月 ${d.dayOfMonth} 日"
    val whenText = when {
        // 全天的结束是最后一天的次日 0 点
        event.allDay -> {
            val last = (event.end - 1.milliseconds).toLocalDateTime(CampusTimeZone).date
            if (last > from.date) "${day(from.date)}–${day(last)} 全天" else "${day(from.date)} 全天"
        }
        else -> "${day(from.date)} ${formatMinute(from.hour * 60 + from.minute)}" + when {
            event.end <= event.begin -> ""
            to.date == from.date -> "–" + formatMinute(to.hour * 60 + to.minute)
            else -> " 至 ${day(to.date)} ${formatMinute(to.hour * 60 + to.minute)}"
        }
    }
    BackHandler(onBack = onDismiss)
    WindowDialog(
        show = true,
        title = event.title,
        summary = listOf(whenText, event.location, event.calendarName.takeIf { it.isNotBlank() }?.let { "来自系统日历「$it」" }.orEmpty())
            .filter { it.isNotBlank() }.joinToString("\n"),
        onDismissRequest = onDismiss,
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(
                text = "在系统日历中打开",
                onClick = { onDismiss(); onOpen() },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.textButtonColorsPrimary(),
            )
            if (onSave != null) {
                TextButton(
                    text = "存为自建日程",
                    onClick = onSave,
                    modifier = Modifier.fillMaxWidth(),
                    colors = com.xjtu.toolbox.ui.components.appTonalTextButtonColors(),
                )
            }
            TextButton(text = "关闭", onClick = onDismiss, modifier = Modifier.fillMaxWidth())
        }
    }
}

/** 没有独立的「考试」tab，全列表从倒计时横幅点开。用的是与学期栏同一套卡片和排序（ExamList.kt）。 */
@Composable
private fun ExamListSheet(
    show: MutableState<Boolean>,
    exams: List<ExamItem>,
    onDismiss: () -> Unit,
) {
    BackHandler(enabled = show.value) { show.value = false; onDismiss() }
    val examData = remember(exams) { sortExamsForList(exams) }
    var endedExpanded by rememberSaveable { mutableStateOf(false) }
    OverlayBottomSheet(
        show = show.value,
        title = "考试安排",
        onDismissRequest = { show.value = false; onDismiss() },
    ) {
        Box(Modifier.fillMaxWidth().heightIn(max = 520.dp)) {
            if (examData.total == 0) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        Icons.Outlined.EventAvailable, contentDescription = null,
                        modifier = Modifier.size(56.dp),
                        tint = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.5f),
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "本学期暂无考试安排",
                        style = MiuixTheme.textStyles.body1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            } else {
                LazyColumn(
                    Modifier.fillMaxSize().overScrollVertical().padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp),
                ) {
                    examListItems(examData, endedExpanded, { endedExpanded = !endedExpanded })
                }
            }
        }
    }
}

/** 考勤索引旁路加载状态：区分「加载中 / 成功（含无记录）/ 拉取失败」。 */
private sealed interface AttendanceLoadState {
    data object Loading : AttendanceLoadState
    data class Ready(val marks: AttendanceMarks) : AttendanceLoadState
    data object Failed : AttendanceLoadState
}

@Composable
private fun ScheduleTabContent(
    /** 宿主槽位：考勤角标那一档从它来（见 ScheduleCapability.ATTENDANCE）。 */
    host: ScheduleHost,
    courses: List<CourseItem>, currentWeek: Int, totalWeeks: Int, pageWeeks: Int,
    showAllWeeks: Boolean, weekNote: String? = null,
    realCurrentWeek: Int = 0, selectedTermCode: String = "", startOfTerm: LocalDate? = null, currentTermCode: String = "",
    onWeekChange: (Int) -> Unit,
    exams: List<ExamItem> = emptyList(),
    onOpenExamList: () -> Unit = {},
    customCourses: List<CustomCourse> = emptyList(),
    holidayDates: Map<LocalDate, String> = emptyMap(),
    /** 叠加对比的好友：null = 不叠。[friendCourses] 已按学期和节假日筛过。 */
    friendName: String? = null,
    friendCourses: List<CourseItem> = emptyList(),
    /** 选的好友课表是别的学期的，叠不上。 */
    friendOtherTerm: Boolean = false,
    onClearFriend: () -> Unit = {},
    onEditCustomCourse: (CustomCourse) -> Unit = {},
    bottomPadding: androidx.compose.ui.unit.Dp = 0.dp,
    topPadding: androidx.compose.ui.unit.Dp = 0.dp,
    textbooks: List<TextbookItem> = emptyList(),
    /** 教材没取到时的原因，null 表示没问题。见 CourseLinkSections。 */
    textbooksProblem: String? = null,
    onRequestTextbooks: () -> Unit = {},
    onNavigate: (AppRoute) -> Unit = {},
    /**
     * 宽屏：点课不再弹详情，而是把选中送给课表右侧的常驻详情栏（由调用方持有）。
     * 窄屏传 null，走下面的本地选中 + 弹窗，行为与改造前一致。
     */
    onCourseSelected: ((CourseItem, Occurrence?) -> Unit)? = null,
    /** 系统日历每重读一次就换一个值：变了周视图就重读正在看的那一周。 */
    calendarRevision: Int = 0,
    onCalendarClick: (SystemCalendarEvent) -> Unit = {},
    attendanceMarks: AttendanceMarks? = null,
) {
    val allNames = remember(courses) { courses.map { it.courseName }.distinct().sorted() }
    var selectedCourse by remember { mutableStateOf<CourseItem?>(null) }
    var selectedOccurrence by remember { mutableStateOf<Occurrence?>(null) }
    var selectedExam by remember { mutableStateOf<ExamItem?>(null) }
    // PR T：这是独立于 ScheduleScreen 的私有 Composable，haptics 不能从外层直接闭包过来，本地再取一份。
    val haptics = com.xjtu.toolbox.ui.rememberHaptics()
    /** 两个点击入口共用：宽屏交给右栏，窄屏落回本地状态。 */
    fun selectCourse(course: CourseItem, occurrence: Occurrence?) {
        if (onCourseSelected != null) {
            onCourseSelected(course, occurrence)
        } else {
            selectedOccurrence = occurrence
            selectedCourse = course
        }
    }

    // 考勤角标。三条约束都是"别因为考勤把课表拖坏"：默认开、旁路加载、失败即无角标。
    val attendanceColors = SemanticColors.current
    val neutralAttendanceColor = MiuixTheme.colorScheme.onSurfaceVariantSummary
    fun badgeOf(slot: com.xjtu.toolbox.schedule.ScheduleSlot, week: Int): com.xjtu.toolbox.schedule.SlotMark? {
        if ((slot as? CourseItem)?.isExam == true) return null
        val idx = attendanceMarks ?: return null
        return when (idx.statusOf(week, slot.slotDayOfWeek, slot.slotStartSection)) {
            com.xjtu.toolbox.attendance.WaterType.ABSENCE -> com.xjtu.toolbox.schedule.SlotMark(attendanceColors.danger.foreground)
            com.xjtu.toolbox.attendance.WaterType.LATE -> com.xjtu.toolbox.schedule.SlotMark(attendanceColors.warning.foreground)
            com.xjtu.toolbox.attendance.WaterType.LEAVE -> com.xjtu.toolbox.schedule.SlotMark(neutralAttendanceColor)
            // 正常出勤也标，用中性色。只标异常的话，全勤的人整学期一个点都看不到；
            // 而这个点本身有信息——这节课已经上过且记了考勤，没点的就是还没上。
            com.xjtu.toolbox.attendance.WaterType.NORMAL -> com.xjtu.toolbox.schedule.SlotMark()
            // 未识别状态：标出来但不判定好坏，用中性色提示"有记录但看不懂"。
            com.xjtu.toolbox.attendance.WaterType.UNKNOWN -> com.xjtu.toolbox.schedule.SlotMark(neutralAttendanceColor)
            // 查无此格（未来的课、或没有考勤的课）不标。
            null -> null
        }
    }

    // 顶栏是玻璃、盖在内容上时：有「学期已结束 / 距开学」这条提示，就由提示先让出顶栏高度，
    // 网格不再重复留；没有提示时，留白交给网格的纵向滚动，网格才能从顶栏下面滚过去。
    // 以前漏了这一条，提示整条被压在玻璃顶栏后面。
    val friendBar = friendName?.takeIf { !showAllWeeks }
    val hasBanner = weekNote != null || friendBar != null
    val gridTopPadding = if (hasBanner) 0.dp else topPadding
    Column(Modifier.fillMaxSize().overScrollVertical()) {
        if (hasBanner && topPadding > 0.dp) Spacer(Modifier.height(topPadding))
        friendBar?.let { FriendOverlayBar(it, friendOtherTerm, onClearFriend) }
        // 学期状态提示（未开学/已结束）
        if (weekNote != null) {
            Surface(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
                shape = RoundedCornerShape(8.dp),
                color = MiuixTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
            ) {
                Text(
                    weekNote,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onPrimaryContainer
                )
            }
        }

        // 一节课都没有（暑假、还没选课）。0 页 Pager 会崩，20 页空网格是原来的毛病。
        // 判的是 courses（含自定义日程）而不是 totalWeeks：后者只数教务课表，
        // 教务为空时用户自己加的日程也会被这一句挡住，加了等于没加。
        // 知道开学日期时照样按周翻：系统日历的日程要按周画上去（#462），没课的周由下面的「这周没课」兜底。
        // 总览里的考试块：按周拼好，weekBits 标出是哪一周
        val termExam = remember(exams, startOfTerm) { ExamSchedule.termExams(exams, startOfTerm) }
        val nothingToShow = courses.isEmpty() &&
            (if (showAllWeeks) termExam.slots.isEmpty() else exams.isEmpty() && startOfTerm == null)
        if (nothingToShow) {
            // 空状态也要能下拉刷新（副文案就是这么引导的）：PullToRefresh 的拖动量
            // 全靠嵌套滚动分发，内容不满一屏又没有滚动容器时手势根本传不到它，
            // 垫一层 verticalScroll 只为建立滚动链，内容没有可滚的距离、视觉无变化。
            val emptyScroll = rememberScrollState()
            com.xjtu.toolbox.ui.glass.ReportScrollPosition(emptyScroll)
            EmptyState(
                title = "本学期没有课程",
                subtitle = "可下拉刷新、在「更多」里切换学期，或点 + 添加日程",
                modifier = Modifier.fillMaxSize().verticalScroll(emptyScroll).padding(top = gridTopPadding, bottom = bottomPadding)
            )
            return@Column
        }
        // 主体：每周用 Pager 横滑切周；总览单页
        if (!showAllWeeks) {
            key(selectedTermCode, realCurrentWeek) {
                val targetPage = (currentWeek - 1).coerceIn(0, pageWeeks - 1)
                val pagerState = rememberPagerState(initialPage = targetPage, pageCount = { pageWeeks })
                val selectWeek by rememberUpdatedState(onWeekChange)
                LaunchedEffect(pagerState, targetPage, pageWeeks) {
                    // 箭头和选周菜单立即定位，随后只把已经停稳的手势翻页写回周次。
                    if (pagerState.settledPage != targetPage || pagerState.isScrollInProgress) {
                        pagerState.scrollToPage(targetPage)
                    }
                    snapshotFlow { pagerState.settledPage }
                        .drop(1)
                        .collect { page ->
                            haptics.tick()
                            selectWeek(page + 1)
                        }
                }
                HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
                    val weekN = page + 1
                    val weekCourses = remember(courses, weekN) { courses.filter { it.isInWeek(weekN) } }
                    val weekFriend = remember(friendCourses, weekN) { friendCourses.filter { it.isInWeek(weekN) } }
                    val weekDates = remember(startOfTerm, weekN) {
                        if (startOfTerm != null && weekN > 0) {
                            // 第 1 周的周一是开学那一周的周一（与 TermWeeks.dateOf 同一个锚点），
                            // kotlinx-datetime 没有 plusWeeks/plusDays，按距 1970 的天数走。
                            val monday = civilFromEpochDay(startOfTerm.toEpochDays().toLong() + (weekN - 1) * 7L)
                            (0..6).map { civilFromEpochDay(monday.toEpochDays().toLong() + it) }
                        } else null
                    }
                    // 系统日历（#462）：按这一周去读，翻到哪周读哪周；日历库变了（calendarRevision 换了）也重读
                    val weekEvents by produceState(emptyList<SystemCalendarEvent>(), weekDates, calendarRevision) {
                        val days = weekDates
                        value = if (days == null) emptyList() else {
                            val (from, to) = SystemCalendarRules.queryWindow(days.first(), 7)
                            try {
                                kotlinx.coroutines.withContext(host.io) { host.systemCalendarEvents(from, to) }
                            } catch (e: kotlinx.coroutines.CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                emptyList()
                            }
                        }
                    }
                    val weekCal = remember(weekEvents, weekDates, weekN, customCourses, startOfTerm) {
                        weekDates?.let { weekCalendar(it, weekN, weekEvents.withoutSaved(customCourses, startOfTerm)) }
                            ?: WeekCalendar(emptyList(), emptyMap())
                    }
                    val weekExam = remember(exams, weekDates, weekN) {
                        weekDates?.let { ExamSchedule.weekExams(it, weekN, exams) }
                            ?: WeekExams(emptyList(), emptyMap(), emptyMap())
                    }
                    val weekAllDay = remember(weekCal.allDay, weekExam.allDay) {
                        if (weekExam.allDay.isEmpty()) weekCal.allDay
                        else if (weekCal.allDay.isEmpty()) weekExam.allDay
                        else buildMap {
                            (weekCal.allDay.keys + weekExam.allDay.keys).forEach { day ->
                                put(day, weekExam.allDay[day].orEmpty() + weekCal.allDay[day].orEmpty())
                            }
                        }
                    }
                    val weekSlots = remember(weekCourses, weekCal, weekExam) { weekCourses + weekCal.slots + weekExam.slots }
                    if (weekSlots.isEmpty() && weekFriend.isEmpty() && weekAllDay.isEmpty()) {
                        val emptyScroll = rememberScrollState()
                        com.xjtu.toolbox.ui.glass.ReportScrollPosition(emptyScroll)
                        EmptyState(
                            title = "这周没课",
                            subtitle = "第 $weekN 周，课表留白",
                            // 同上：整周空着时页面没有滚动容器，PullToRefresh 收不到拖动量
                            modifier = Modifier.fillMaxSize().verticalScroll(emptyScroll).padding(top = gridTopPadding, bottom = bottomPadding)
                        )
                    } else {
                        ScheduleGrid(
                            weekSlots, allNames,
                            isCurrentWeek = (weekN == realCurrentWeek && selectedTermCode == currentTermCode),
                            weekDates = weekDates,
                            holidayNames = holidayDates,
                            allDayEvents = weekAllDay,
                            bottomPadding = bottomPadding,
                            topPadding = gridTopPadding,
                            slotBadge = { badgeOf(it, weekN) },
                            overlaySlots = weekFriend,
                            onOverlayClick = { c ->
                                showBriefMessage("$friendName：${c.courseName}" + c.location.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty())
                            },
                            onSlotClick = { item ->
                                val course = item as? CourseItem ?: return@ScheduleGrid
                                // 考试条目：弹出考试详情卡片，不走课程详情或自定义日程编辑
                                if (course.isExam) {
                                    weekExam.slotToExam[course.courseCode]?.let { selectedExam = it }
                                    return@ScheduleGrid
                                }
                                if (course.isSystemCalendar) {
                                    weekCal.events[course.courseCode]?.let(onCalendarClick)
                                    return@ScheduleGrid
                                }
                                val customEntity = customCourses.find { it.toCourseItem().courseCode == course.courseCode }
                                if (customEntity != null) onEditCustomCourse(customEntity)
                                else {
                                    // 周视图知道是第几周、哪一天，详情面板据此只给这一次的数据。
                                    selectCourse(
                                        course,
                                        weekDates?.getOrNull(course.dayOfWeek - 1)
                                            ?.let { Occurrence(it, weekN) },
                                    )
                                }
                            }
                        )
                    }
                }
            }
        } else {
            // 整学期的系统日历一次读完，同一格的合在一起
            val termCal by produceState(WeekCalendar(emptyList(), emptyMap()), startOfTerm, pageWeeks, calendarRevision, customCourses) {
                value = if (startOfTerm == null) WeekCalendar(emptyList(), emptyMap()) else {
                    val (from, to) = SystemCalendarRules.queryWindow(TermWeeks.dateOf(startOfTerm, 1, 1), pageWeeks * 7)
                    try {
                        kotlinx.coroutines.withContext(host.io) {
                            termCalendar(startOfTerm, pageWeeks, host.systemCalendarEvents(from, to).withoutSaved(customCourses, startOfTerm))
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        WeekCalendar(emptyList(), emptyMap())
                    }
                }
            }
            val overviewSlots = remember(courses, termExam, termCal) { courses + termExam.slots + termCal.slots }
            ScheduleGrid(
                overviewSlots, allNames,
                showWeeks = true,
                bottomPadding = bottomPadding,
                        topPadding = gridTopPadding,
                onSlotClick = { item ->
                    val course = item as? CourseItem ?: return@ScheduleGrid
                    if (course.isExam) {
                        termExam.slotToExam[course.courseCode]?.let { selectedExam = it }
                        return@ScheduleGrid
                    }
                    if (course.isSystemCalendar) {
                        termCal.events[course.courseCode]?.let(onCalendarClick)
                        return@ScheduleGrid
                    }
                    val customEntity = customCourses.find { it.toCourseItem().courseCode == course.courseCode }
                    if (customEntity != null) onEditCustomCourse(customEntity)
                    else {
                        // 全部周叠加一格代表很多周，说不出是哪一次。
                        selectCourse(course, null)
                    }
                }
            )
        }

    }

    // 课程详情弹窗（仅普通课程；自定义课程已在点击时分流到编辑弹窗）
    selectedCourse?.let { course ->
        val showCourseDetail = remember(course) { mutableStateOf(true) }
        CourseDetailDialog(
            host = host,
            show = showCourseDetail,
            course = course,
            allCourseNames = allNames,
            onDismiss = { selectedCourse = null },
            textbooks = textbooks,
            textbooksProblem = textbooksProblem,
            termCode = selectedTermCode,
            occurrence = selectedOccurrence,
            onRequestTextbooks = onRequestTextbooks,
            onNavigate = onNavigate,
        )
    }

    // 考试详情弹窗（从周视图点击考试格子弹出）
    selectedExam?.let { exam ->
        val closeExam = { selectedExam = null }
        BackHandler(enabled = true) { closeExam() }
        OverlayBottomSheet(
            show = true,
            title = "考试安排",
            onDismissRequest = closeExam,
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(top = 4.dp, bottom = 16.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ExamCard(exam)
                if (exams.size > 1) {
                    TextButton(
                        text = "查看全部考试",
                        onClick = {
                            closeExam()
                            onOpenExamList()
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = com.xjtu.toolbox.ui.components.appTonalTextButtonColors(),
                    )
                }
            }
        }
    }
}

@Composable
internal fun RowScope.ScheduleWeekArrow(
    visible: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    // 让箭头占位和中间分段控件的实测宽度同步变化，选周弹窗也跟着重算锚点。
    // 时长和通用 AppSegmentedTabs 的选中指示器一致。
    val durationMillis = 240
    AnimatedVisibility(
        visible = visible,
        modifier = if (visible) Modifier else Modifier.clearAndSetSemantics { },
        enter = expandHorizontally(tween(durationMillis), expandFrom = Alignment.CenterHorizontally) +
            fadeIn(tween(durationMillis)),
        exit = shrinkHorizontally(tween(durationMillis), shrinkTowards = Alignment.CenterHorizontally) +
            fadeOut(tween(durationMillis)),
    ) {
        Box(
            modifier = Modifier.size(44.dp).clip(CircleShape).clickable(enabled = visible && enabled, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                contentDescription = label,
                tint = if (enabled) MiuixTheme.colorScheme.onSurface
                    else MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.35f),
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/** 叠着好友课表时网格上方那一条：说清怎么读，随手能关。 */
@Composable
private fun FriendOverlayBar(name: String, otherTerm: Boolean, onClear: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
        shape = RoundedCornerShape(8.dp),
        color = MiuixTheme.colorScheme.secondaryContainer,
    ) {
        Row(Modifier.padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (otherTerm) "$name 的课表不是这学期的"
                else "叠加 $name：灰底他有课，虚线框都有课",
                modifier = Modifier.weight(1f).padding(vertical = 6.dp),
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSecondaryContainer,
            )
            com.xjtu.toolbox.ui.components.TextLink(text = "关闭", onClick = onClear)
        }
    }
}

/** 选周菜单：总览在上，周按六列排；选中的实心，本周浅底，没课的周变淡。 */
@Composable
private fun WeekPickerMenu(
    totalWeeks: Int,
    selectedWeek: Int?,
    thisWeek: Int?,
    hasCourse: (Int) -> Boolean,
    onPickWeek: (Int) -> Unit,
    onOverview: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val overview = selectedWeek == null
    Column(Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) {
        WeekPickerAction(Icons.Default.GridView, "全学期总览", overview, Modifier.fillMaxWidth(), onOverview)
        if (thisWeek != null && thisWeek != selectedWeek) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                com.xjtu.toolbox.ui.components.TextLink(text = "回本周", onClick = {
                    onPickWeek(thisWeek)
                })
            }
        }
        Spacer(Modifier.height(8.dp))
        (1..totalWeeks).chunked(6).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(bottom = 4.dp)) {
                row.forEach { week ->
                    val selected = week == selectedWeek
                    val current = week == thisWeek
                    Box(
                        Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                when {
                                    selected -> colors.primary
                                    current -> colors.primary.copy(alpha = 0.12f)
                                    else -> androidx.compose.ui.graphics.Color.Transparent
                                },
                            )
                            .clickable { onPickWeek(week) }
                            .alpha(if (selected || hasCourse(week)) 1f else com.xjtu.toolbox.ui.components.ExpiredStyle.CONTENT_ALPHA),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "$week",
                            style = MiuixTheme.textStyles.body2,
                            fontWeight = if (selected || current) FontWeight.Bold else FontWeight.Medium,
                            color = when {
                                selected -> colors.onPrimary
                                current -> colors.primary
                                else -> colors.onSurfaceContainer
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WeekPickerAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    selected: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val fg = if (selected) colors.onPrimary else colors.primary
    Row(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) colors.primary else colors.primary.copy(alpha = 0.12f))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, Modifier.size(16.dp), tint = fg)
        Spacer(Modifier.width(4.dp))
        Text(label, style = MiuixTheme.textStyles.footnote1, fontWeight = FontWeight.SemiBold, color = fg, maxLines = 1)
    }
}

/**
 * 课表有内容、还没开自动勿扰时在顶部提示一次。开启是说明文字末尾的一个链接，不再占一行按钮；
 * 右上角 ✕ 即「不再提示」，关掉后由 [onDismissed] 告诉用户以后去哪儿找。
 */
@Composable
private fun AutoDndPromptCard(dnd: AutoDndAccess, onDismissed: () -> Unit) {
    var hidden by remember { mutableStateOf(false) }
    if (hidden) return
    val summary = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val primary = MiuixTheme.colorScheme.primary
    val description = buildAnnotatedString {
        val window = "课前 3 分钟到课后 3 分钟、图书馆签到入座期间自动切换"
        append(if (dnd.granted) "$window。" else "$window，需要在系统里授权一次。")
        withLink(
            LinkAnnotation.Clickable(
                tag = "auto_dnd",
                styles = TextLinkStyles(SpanStyle(color = primary, fontWeight = FontWeight.Medium, textDecoration = TextDecoration.Underline)),
            ) {
                if (dnd.granted) dnd.setEnabled(true) else dnd.openAccessSettings()
                hidden = true
            },
        ) { append(if (dnd.granted) "开启" else "去授权") }
    }
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        cornerRadius = 14.dp,
    ) {
        Box {
            Column(Modifier.padding(start = 14.dp, end = 40.dp, top = 10.dp, bottom = 10.dp)) {
                Text("上课时自动开启勿扰？", style = MiuixTheme.textStyles.body1, color = MiuixTheme.colorScheme.onSurfaceContainer)
                androidx.compose.foundation.text.BasicText(description, style = MiuixTheme.textStyles.footnote1.copy(color = summary))
            }
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .size(36.dp)
                    .clip(CircleShape)
                    .clickable { dnd.dismissPrompt(); hidden = true; onDismissed() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Default.Close, contentDescription = "不再提示", modifier = Modifier.size(16.dp), tint = summary)
            }
        }
    }
}

/**
 * 课程详情的**内容**，不含容器。
 *
 * 手机上被 [CourseDetailDialog] 包在 OverlayBottomSheet 里（行为与抽出前一致），
 * 宽屏下直接长在课表右侧的常驻详情栏里。
 *
 * 不再有底部的「知道了」：弹窗下滑、点外面、返回键都能关，多一颗按钮只占高度。
 */
@Composable
private fun CourseDetailContent(
    /** 宿主槽位：教室座位数与下钻区都从它来。 */
    host: ScheduleHost,
    course: CourseItem,
    /** 同屏全部课程名，默认配色按它排序取色。 */
    allCourseNames: List<String>,
    textbooks: List<TextbookItem> = emptyList(),
    /** 教材没取到时的原因，null 表示没问题。 */
    textbooksProblem: String? = null,
    termCode: String = "",
    /** 这一次课是哪天、第几周；学期总览给不出，传 null。 */
    occurrence: Occurrence? = null,
    onRequestTextbooks: () -> Unit = {},
    onNavigate: (AppRoute) -> Unit = {},
) {
    val isAgenda = course.courseType == "日程"
        // 异步获取教室座位数。只有本端真接了这一档才去问（见 ScheduleCapability.SEAT_COUNT）：
        // 空闲教室那套取数在 `:data`、要站点会话，桌面还没接。
        var seatCount by remember { mutableStateOf<Int?>(null) }
        LaunchedEffect(course.location) {
            if (course.location.isNotEmpty() && ScheduleCapability.SEAT_COUNT in host.honored) {
                seatCount = kotlinx.coroutines.withContext(host.io) {
                    try { host.roomSeatCount(course.location) } catch (_: Exception) { null }
                }
            }
        }
        // 标题一段、信息一块、下钻一块。原来是所有行平铺、统一 8dp，
        // 标题、地点、时间、教材、回放一视同仁地排下来，看不出哪些是一组的。
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        course.courseName,
                        style = MiuixTheme.textStyles.headline2,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    var pickColor by remember { mutableStateOf(false) }
                    val color = rememberCourseColors(allCourseNames).colorOf(course.courseName)
                    Box(
                        Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(color)
                            .clickable { pickColor = true }
                    )
                    if (pickColor) CourseColorDialog(course.courseName, color, agenda = isAgenda) { pickColor = false }
                }
                course.courseType.takeIf { it.isNotBlank() && !isAgenda }?.let {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        it,
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
            // 压成两行：谁在哪、什么时候。原来五行图标各占一行，一加下钻区就爆。
            val dayName = when (course.dayOfWeek) {
                1 -> "一"; 2 -> "二"; 3 -> "三"; 4 -> "四"
                5 -> "五"; 6 -> "六"; 7 -> "日"; else -> "?"
            }
            val timeText = if (isAgenda) {
                val summer = XjtuTime.isSummerTime((occurrence?.date ?: todayOnCampus()).monthNumber)
                val (start, end) = course.clockMinutes(summer)
                "星期$dayName ${formatTwoDigits(start / 60)}:${formatTwoDigits(start % 60)}-${formatTwoDigits(end / 60)}:${formatTwoDigits(end % 60)}"
            } else {
                "星期$dayName 第${course.startSection}-${course.endSection}节"
            }
            // 具体到某一次时直接报日期，比让人自己数第几周有用。
            val dateText = occurrence?.let {
                "${it.date.monthNumber}/${it.date.dayOfMonth} · 第${it.week}周"
            } ?: course.getWeeks().takeIf { it.isNotEmpty() }?.let { "${TermWeeks.formatRanges(it, sep = ", ")}周" }

            // 两行元信息合进一张卡：它们回答的是同一个问题（这门课在哪、什么时候），
            // 裸排在弹窗底色上时和下面的下钻入口分不开。
            // 底色不能用 surfaceVariant：miuix 深色主题里它和弹窗底色同为 #242424，卡片等于隐形。
            Card(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 14.dp,
                colors = CardDefaults.defaultColors(color = courseDetailTileColor()),
            ) {
            Column(
                Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
            if (course.teacher.isNotEmpty() || course.location.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (course.location.isNotEmpty()) Icons.Default.Place else Icons.Default.Person,
                        null, Modifier.size(17.dp), tint = MiuixTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.width(8.dp))
                    SelectionContainer {
                        Text(
                            listOfNotNull(
                                course.location.takeIf { it.isNotEmpty() },
                                course.teacher.takeIf { it.isNotEmpty() },
                            ).joinToString("  ·  "),
                            style = MiuixTheme.textStyles.body2,
                        )
                    }
                    if (seatCount != null) {
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = MiuixTheme.colorScheme.secondaryContainer,
                        ) {
                            Text(
                                "${seatCount}座",
                                Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                style = MiuixTheme.textStyles.footnote2,
                                color = MiuixTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.CalendarMonth, null, Modifier.size(17.dp),
                    tint = MiuixTheme.colorScheme.primaryVariant,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    listOfNotNull(timeText, dateText).joinToString("  ·  "),
                    style = MiuixTheme.textStyles.body2,
                )
            }
            }
            }
            // 座位数是信息卡里的一行，不是下钻项：没这一档就在卡片下面交代一句。
            if (ScheduleCapability.SEAT_COUNT !in host.honored) {
                host.gapNote(ScheduleCapability.SEAT_COUNT)?.let { GapNote(it) }
            }
            // 下钻区：教材 → 全文、思源学堂、课程回放、本课考勤。见 CourseLinkSections。
            CourseLinkSections(
                host = host,
                course = course,
                textbooks = textbooks,
                textbooksProblem = textbooksProblem,
                termCode = termCode,
                occurrence = occurrence,
                onRequestTextbooks = onRequestTextbooks,
                onNavigate = onNavigate,
            )
        }
        Spacer(Modifier.height(16.dp))
        Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
}

@Composable
private fun CourseDetailDialog(
    /** 宿主槽位，原样交给 [CourseDetailContent] 的下钻区。 */
    host: ScheduleHost,
    show: MutableState<Boolean>,
    course: CourseItem,
    allCourseNames: List<String>,
    onDismiss: () -> Unit,
    textbooks: List<TextbookItem> = emptyList(),
    /** 教材没取到时的原因，null 表示没问题。 */
    textbooksProblem: String? = null,
    termCode: String = "",
    /** 这一次课是哪天、第几周；学期总览给不出，传 null。 */
    occurrence: Occurrence? = null,
    onRequestTextbooks: () -> Unit = {},
    onNavigate: (AppRoute) -> Unit = {},
) {
    val close = { show.value = false; onDismiss() }
    BackHandler(enabled = show.value) { close() }
    OverlayBottomSheet(
        show = show.value,
        onDismissRequest = close,
    ) {
        CourseDetailContent(
            host = host,
            course = course,
            allCourseNames = allCourseNames,
            textbooks = textbooks,
            textbooksProblem = textbooksProblem,
            termCode = termCode,
            occurrence = occurrence,
            onRequestTextbooks = onRequestTextbooks,
            // 下钻跳转前先关弹窗，行为与抽出前一致。
            onNavigate = { route -> close(); onNavigate(route) },
        )
    }
}

/** 没排时间地点的课（#360），常驻页面顶部：每门课可忽略，或填时间地点存成自定义日程。 */
@Composable
private fun UnscheduledBanner(
    courses: List<UnscheduledCourse>,
    onDismiss: (UnscheduledCourse) -> Unit,
    onFill: (UnscheduledCourse) -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = MiuixTheme.colorScheme.primary
    Surface(modifier = modifier, shape = RoundedCornerShape(12.dp), color = accent.copy(alpha = 0.08f)) {
        Column(Modifier.padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 4.dp)) {
            Text(
                "${courses.size} 门课没排时间地点",
                style = MiuixTheme.textStyles.body2,
                fontWeight = FontWeight.Bold,
                color = accent,
            )
            courses.forEach { u ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                        Text(u.name, style = MiuixTheme.textStyles.body2, maxLines = 1)
                        val detail = listOfNotNull(
                            u.teacher.takeIf { it.isNotEmpty() },
                            u.weeksText.takeIf { it.isNotEmpty() },
                            u.credit.takeIf { it.isNotEmpty() }?.let { "$it 学分" },
                        ).joinToString(" · ")
                        if (detail.isNotEmpty()) {
                            Text(detail, style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, maxLines = 1)
                        }
                    }
                    // 文字链接而不是按钮：横幅本身已经是一块色底，再叠按钮底太重（#564）
                    com.xjtu.toolbox.ui.components.TextLink(
                        text = "忽略",
                        onClick = { onDismiss(u) },
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    com.xjtu.toolbox.ui.components.TextLink(text = "填时间", onClick = { onFill(u) })
                }
            }
        }
    }
}

/**
 * 下一场考试的倒计时条。常驻在页面顶部，点开是完整考试列表（ExamListSheet）。
 */
@Composable
fun ExamCountdownBanner(next: ExamCountdown.Next, modifier: Modifier = Modifier) {
    // 三天以内才转成警示色。整学期都红着，红色就不再是信号了。
    val urgent = next.daysLeft <= 3
    val accent = if (urgent) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.primary
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = accent.copy(alpha = 0.12f),
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 考试就在明天或今天：图标每隔 4 秒轻晃一下，一共三次就停，提醒到了就不再打扰
            val wiggle = remember { androidx.compose.animation.core.Animatable(0f) }
            if (next.daysLeft <= 1) {
                LaunchedEffect(next.exam.courseName) {
                    repeat(3) {
                        delay(if (it == 0) 800L else 4_000L)
                        for (angle in listOf(14f, -12f, 8f, -5f, 0f)) {
                            wiggle.animateTo(angle, androidx.compose.animation.core.tween(70))
                        }
                    }
                }
            }
            Icon(
                Icons.Default.Schedule, null,
                Modifier.size(18.dp).graphicsLayer { rotationZ = wiggle.value },
                tint = accent,
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // 天数变化时翻牌：旧的往上走、新的从下面上来
                    androidx.compose.animation.AnimatedContent(
                        targetState = next.label,
                        transitionSpec = {
                            (androidx.compose.animation.slideInVertically { it } + androidx.compose.animation.fadeIn()) togetherWith
                                (androidx.compose.animation.slideOutVertically { -it } + androidx.compose.animation.fadeOut())
                        },
                        label = "examDays",
                    ) { label ->
                        Text(label, style = MiuixTheme.textStyles.body2, fontWeight = FontWeight.Bold, color = accent, maxLines = 1)
                    }
                    Text(
                        " · ${next.exam.courseName}",
                        style = MiuixTheme.textStyles.body2,
                        fontWeight = FontWeight.Bold,
                        color = accent,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                }
                val detail = listOfNotNull(
                    next.exam.examDate.takeIf { it.isNotBlank() },
                    next.exam.examTime.takeIf { it.isNotBlank() },
                    next.exam.location.takeIf { it.isNotBlank() },
                ).joinToString("  ")
                if (detail.isNotBlank()) {
                    Text(
                        detail,
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
