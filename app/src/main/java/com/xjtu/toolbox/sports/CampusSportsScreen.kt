package com.xjtu.toolbox.sports

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Alignment
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.automirrored.outlined.DirectionsRun
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.background
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.xjtu.toolbox.auth.LocalAuthExpiry
import com.xjtu.toolbox.fitness.*
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.ui.components.*
import com.xjtu.toolbox.ui.glass.*
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.window.WindowDialog

private data class SportsNavigationFrame(
    val destination: SportsDestination,
    val depth: Int,
    val visit: Int,
    val savedStates: SaveableStateHolder,
    val liveRun: Boolean = false,
) {
    val key: Pair<Int, String> get() = visit to if (liveRun) "live_run" else destination.panelKey()
}

@Composable
fun CampusSportsScreen(
    source: CampusSportsSource,
    fitnessSource: FitnessSource,
    accountKey: String,
    onBack: () -> Unit,
    onScoreLoaded: (FitnessYear, FitnessScore) -> Unit,
    onOpenWeb: (String) -> Unit,
    loadTermStart: suspend (SportsTerm) -> kotlinx.datetime.LocalDate? = { null },
    runningAccountId: String = accountKey,
    runningWebSession: com.xjtu.toolbox.auth.SiteSession? = null,
) {
    val context = LocalContext.current
    val writeStore = remember(runningAccountId) { SportsWriteStore.forAccount(context, runningAccountId) }
    val vm: CampusSportsViewModel = viewModel(
        key = "campus_sports_$accountKey",
        factory = remember(source, loadTermStart, writeStore) {
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = CampusSportsViewModel(source, writeStore, loadTermStart) as T
            }
        },
    )
    LaunchedEffect(vm, source, vm.busy) {
        if (!vm.busy) vm.updateSource(source)
    }
    val authExpiry = LocalAuthExpiry.current
    LaunchedEffect(vm.authExpired) {
        if (vm.authExpired) {
            vm.consumeAuthExpiry()
            authExpiry.onAuthExpired(AppRoute.Fitness, onBack)
        }
    }
    var liveRun by rememberSaveable(accountKey) { mutableStateOf(false) }
    val directoryStates = rememberSaveableStateHolder()
    val moduleStates = key(vm.moduleVisit) { rememberSaveableStateHolder() }
    BackHandler { if (liveRun) liveRun = false else vm.back(onBack) }
    val target = vm.destination
    val directory = target == SportsDestination.Home || target == SportsDestination.FitnessHome
    // Capture the holder with the destination: outgoing pages retain their own visit state.
    val frame = SportsNavigationFrame(target, vm.navigationDepth + if (liveRun) 1 else 0, if (directory) 0 else vm.moduleVisit,
        if (directory) directoryStates else moduleStates, liveRun)
    AnimatedContent(frame, modifier = Modifier.fillMaxSize(), transitionSpec = {
        if (initialState.liveRun || targetState.liveRun) {
            // Alpha transitions around a WebGL WebView can expose an unpainted surface.
            EnterTransition.None togetherWith ExitTransition.None
        } else {
            val direction = if (targetState.depth < initialState.depth) -1 else 1
            fadeIn(tween(220)) + slideInHorizontally(tween(220)) { it / 12 * direction } togetherWith
                fadeOut(tween(150)) + slideOutHorizontally(tween(220)) { -it / 12 * direction }
        }
    }, contentKey = { it.key }, label = "sportsPage") { shown ->
        shown.savedStates.SaveableStateProvider(if (shown.liveRun) "live_run" else shown.destination.panelKey()) {
            if (shown.liveRun) {
                key(accountKey) {
                    SportsRunWebScreen(runningWebSession, runningAccountId) { ran -> liveRun = false; if (ran) vm.load(refresh = true) }
                }
            } else if (shown.destination == SportsDestination.Fitness) {
                FitnessScreen(fitnessSource, { vm.back(onBack) }, onScoreLoaded,
                    onItemClick = { year, item -> vm.open(SportsDestination.FitnessItem(year.yearNum, item)) })
            } else {
                SportsPageScaffold(vm, shown.destination, onBack, onOpenWeb, onStartRun = { liveRun = true })
            }
        }
    }
}

@Composable
internal fun SportsPageScaffold(vm: CampusSportsViewModel, target: SportsDestination, onBack: () -> Unit, onOpenWeb: (String) -> Unit = {},
    onStartRun: () -> Unit = {}) {
    // Lazy items may remain composed during navigation. Keep their data and destination paired.
    val state = vm.stateFor(target)
    val runTerm = (state.data as? SportsPage.Run)?.term ?: (target as? SportsDestination.Run)?.term.orEmpty()
    var runKind by rememberSaveable(runTerm) { mutableStateOf<SportsRunKind?>(null) }
    var runMonth by rememberSaveable(runTerm) { mutableStateOf("") }
    var standardSex by rememberSaveable(target.panelKey()) { mutableStateOf(FitnessStandardSex.MALE) }
    var standardYear by rememberSaveable(target.panelKey()) { mutableStateOf(FitnessStandardYear.JUNIOR) }
    var directoryQuery by rememberSaveable(target.panelKey()) { mutableStateOf("") }
    var releaseCandidate by remember(vm) { mutableStateOf<PendingSportsWrite?>(null) }
    var schoolRecordsChecked by remember(vm, releaseCandidate) { mutableStateOf(false) }
    var releaseRiskAccepted by remember(vm, releaseCandidate) { mutableStateOf(false) }
    val scroll = rememberCouiTopAppBarScrollBehavior()
    val glass = rememberPageGlass()
    val listState = if (target is SportsDestination.Run) {
        val lists = key(runTerm) { rememberLazyListState() to rememberLazyListState() }
        (if (target.records) lists.second else lists.first).also { ReportScrollPosition(it, scroll) }
    } else rememberReportedLazyListState(scroll)
    Scaffold(topBar = {
        GlassTopAppBar(
            title = target.title(), glass = glass, scrollBehavior = scroll,
            onBack = { vm.back(onBack) },
        )
    }) { padding ->
        val top = padding.glassTop(glass)
        AppPullToRefresh(
            isRefreshing = state.loading && !state.loadingMore && state.data != null,
            onRefresh = { vm.load(refresh = true) },
            scrollBehavior = scroll, topPadding = top,
            modifier = Modifier.fillMaxSize().padding(padding.withoutTop(glass)).glassSource(glass),
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().overScrollVertical(),
                contentPadding = tabContentPadding(PaddingValues(start = 16.dp, end = 16.dp, top = top + 12.dp, bottom = 24.dp)),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (vm.writeUncertain) item("pending-write") {
                    SportsCard {
                        Text("上次操作结果尚未确认", fontWeight = FontWeight.SemiBold)
                        Text(
                            if (vm.unknownWrite) "办理标识无法读取，请先核对学校平台记录或联系学校。刷新相关列表不能证明学校已停止处理。"
                            else "请先刷新学校记录并核实结果。记录相同或未变化，都不能证明学校已停止处理。",
                            style = MiuixTheme.textStyles.body2,
                        )
                        if (vm.writeReleaseCandidate != null) TextButton(
                            if (vm.unknownWrite) "恢复损坏日志" else "手动解除本地限制",
                            { releaseCandidate = vm.writeReleaseCandidate },
                        )
                    }
                }
                if (target == SportsDestination.Home) {
                    sportsServiceDirectory(sportsHomeGroups(vm, onOpenWeb), directoryQuery, { directoryQuery = it }, !vm.busy)
                }
                if (target == SportsDestination.Booking) {
                    item { SportsChoice("体测成绩", "查看各学年体测成绩及分项", { vm.open(SportsDestination.Fitness) }) }
                    item { SportsChoice("我的预约", onClick = { vm.open(SportsDestination.MyBookings) }) }
                }
                if (target == SportsDestination.ExemptionForm) item {
                    SportsChoice("申请记录", onClick = { vm.open(SportsDestination.Exemptions) }, enabled = !vm.busy,
                        icon = Icons.Outlined.History)
                }
                if (target == SportsDestination.Standards) {
                    sportsFitnessStandards(standardSex, standardYear, { standardSex = it }, { standardYear = it })
                }
                if (target == SportsDestination.FitnessHome) {
                    sportsServiceDirectory(sportsFitnessGroups(vm, (state.data as? SportsPage.Modules)?.value.orEmpty(), onOpenWeb),
                        directoryQuery, { directoryQuery = it }, !vm.busy)
                }
                if (target is SportsDestination.Courses) {
                    sportsCourseFilters((state.data as? SportsPage.Courses)?.value ?: vm.courseOptions(), target, vm)
                }
                if (target is SportsDestination.Run) {
                    sportsRunFilters(state.data as? SportsPage.Run ?: vm.runOptions(), target, vm)
                    if (!target.records) item("live-run") {
                        Button(onClick = onStartRun, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                            colors = ButtonDefaults.buttonColorsPrimary()) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.AutoMirrored.Outlined.DirectionsRun, null, Modifier.size(20.dp),
                                    tint = MiuixTheme.colorScheme.onPrimary)
                                Text("开始实时乐跑", color = MiuixTheme.colorScheme.onPrimary)
                            }
                        }
                    }
                }
                if (target is SportsDestination.Slots) {
                    sportsSlotFilters((state.data as? SportsPage.Slots)?.value?.dates ?: vm.slotDates(target), target, vm)
                }
                if (state.loading && state.data == null) item("loading") {
                    SkeletonList(Modifier.semantics { contentDescription = "正在加载体育栏目" }, rows = 4, rowHeight = 96.dp)
                }
                state.error?.let { message ->
                    item { ErrorState(message, { vm.load(refresh = true) }) }
                }
                vm.notice?.let { message -> item { SportsCard { Text(message, style = MiuixTheme.textStyles.body2) } } }
                when (val page = state.data) {
                    is SportsPage.Modules -> Unit
                    is SportsPage.Notices -> if (target is SportsDestination.Notices) sportsFitnessNotices(page.value, target, vm)
                    is SportsPage.Document -> item { SportsDocument(page.value, onOpenWeb) }
                    is SportsPage.QrCode -> item { SportsQrCode(page.value) }
                    is SportsPage.ExemptionForm -> item { SportsExemptionForm(page.value, vm) }
                    is SportsPage.Exemptions -> sportsExemptions(page.value, vm)
                    is SportsPage.Exemption -> {
                        item { SportsDocument(page.value.document, onOpenWeb) }
                        if (page.value.canCancel && target is SportsDestination.Exemption) item {
                            TextButton("取消申请", { vm.confirmExemptionCancellation(target.id) }, enabled = !vm.busy && !vm.writeUncertain)
                        }
                    }
                    is SportsPage.Courses -> if (target is SportsDestination.Courses) sportsCourses(page.value, target, vm)
                    is SportsPage.Course -> sportsCourse(page.value, vm)
                    is SportsPage.Information -> item {
                        if (target == SportsDestination.RunRules || target is SportsDestination.RunRecord)
                            RunInformation(page.value, rules = target == SportsDestination.RunRules)
                        else SportsFields(page.value.fields, page.value.title)
                    }
                    is SportsPage.Run -> if (target is SportsDestination.Run)
                        sportsRun(page, target, vm, runKind, { runKind = it }, runMonth, { runMonth = it })
                    is SportsPage.Plan -> sportsPlan(page.value, vm)
                    is SportsPage.Slots -> if (target is SportsDestination.Slots) sportsSlots(page.value, vm)
                    is SportsPage.Bookings -> sportsBookings(page.value, vm)
                    is SportsPage.BookingDetail -> sportsBookingDetail(page.value, vm)
                    null -> Unit
                }
            }
        }
        SportsConfirmationDialog(vm)
        WindowDialog(show = releaseCandidate != null, title = "解除本机办理限制？",
            onDismissRequest = { releaseCandidate = null }) {
            Column(Modifier.fillMaxWidth().heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (vm.unknownWrite) "原办理标识无法恢复，请在学校平台核对课程、收藏、预约及申请记录，必要时联系学校。"
                    else "请先核对学校记录，必要时联系学校确认。")
                Text("这只解除本机限制，不代表学校已确认结果或停止处理。再次办理可能重复提交；本次解除不会自动重试。")
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Checkbox(state = if (schoolRecordsChecked) ToggleableState.On else ToggleableState.Off,
                        onClick = { schoolRecordsChecked = !schoolRecordsChecked })
                    Text("我已在学校平台核对相关记录，或联系学校核实",
                        modifier = Modifier.weight(1f), style = MiuixTheme.textStyles.body2)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Checkbox(state = if (releaseRiskAccepted) ToggleableState.On else ToggleableState.Off,
                        onClick = { releaseRiskAccepted = !releaseRiskAccepted })
                    Text("我理解学校仍可能处理中，再次办理可能重复",
                        modifier = Modifier.weight(1f), style = MiuixTheme.textStyles.body2)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TextButton("继续核对", { releaseCandidate = null }, modifier = Modifier.weight(1f))
                    TextButton("解除本机限制", {
                        val candidate = releaseCandidate
                        releaseCandidate = null
                        vm.confirmReviewedWrite(candidate, recoverUnknown = candidate?.kind == "unknown")
                    }, enabled = schoolRecordsChecked && releaseRiskAccepted && !vm.busy,
                        modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
internal fun SportsCard(content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)), cornerRadius = 24.dp,
        colors = CardDefaults.defaultColors(color = AppCardColor),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

@Composable
internal fun SportsChoice(title: String, summary: String = "", onClick: () -> Unit, enabled: Boolean = true, icon: ImageVector? = null) {
    Card(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).clickable(enabled = enabled, onClick = onClick), cornerRadius = 24.dp,
        colors = CardDefaults.defaultColors(color = AppCardColor),
    ) {
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(MiuixTheme.colorScheme.primary.copy(alpha = .12f)),
                    contentAlignment = Alignment.Center) {
                    Icon(icon, null, Modifier.size(22.dp), tint = MiuixTheme.colorScheme.primary)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(title, style = MiuixTheme.textStyles.body2, fontWeight = FontWeight.Medium)
                if (summary.isNotBlank()) Text(summary, style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
            if (enabled) Icon(Icons.Outlined.ChevronRight, null, Modifier.size(20.dp), tint = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
    }
}

@Composable
internal fun SportsFields(fields: List<SportsField>, title: String = "") {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (title.isNotBlank()) SportsSectionTitle(title)
        Card(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)), cornerRadius = 24.dp,
            colors = CardDefaults.defaultColors(color = AppCardColor)) {
            Column {
                if (fields.isEmpty()) Text("学校暂未返回可展示的信息", Modifier.padding(16.dp), style = MiuixTheme.textStyles.body2)
                fields.forEachIndexed { index, field ->
                    if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(field.label, style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                        Text(field.value, style = MiuixTheme.textStyles.body2)
                    }
                }
            }
        }
    }
}

@Composable
private fun SportsConfirmationDialog(vm: CampusSportsViewModel) {
    val selected = vm.confirmation ?: return
    val title = when (selected) {
        is SportsConfirmation.Exemption -> if (selected.value.deferred) "提交缓测申请" else "提交免测申请"
        is SportsConfirmation.CancelExemption -> "取消免测 / 缓测申请"
        is SportsConfirmation.Course -> if (selected.action == SportsCourseAction.FAVORITE) {
            if (selected.detail.favorite) "取消收藏" else "收藏课程"
        } else selected.detail.buttonName
        is SportsConfirmation.Booking -> selected.value.noticeTitle
        is SportsConfirmation.Cancel -> "取消体测预约"
    }
    var passCode by remember(selected) { mutableStateOf("") }
    var agreed by remember(selected) { mutableStateOf(false) }
    val noticeScroll = rememberScrollState()
    var reachedBottom by remember(selected) { mutableStateOf(false) }
    LaunchedEffect(selected, noticeScroll.value, noticeScroll.maxValue) {
        if (noticeScroll.value >= noticeScroll.maxValue) reachedBottom = true
    }
    val booking = selected as? SportsConfirmation.Booking
    val requiresNotice = booking?.value?.detail?.requiresNotice == true
    WindowDialog(show = true, title = title, onDismissRequest = vm::dismissConfirmation) {
        Column(Modifier.fillMaxWidth().heightIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(
                Modifier.weight(1f, fill = false).heightIn(max = 310.dp).verticalScroll(noticeScroll),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (selected) {
                    is SportsConfirmation.Exemption -> {
                        Text("申请学年：${selected.form.year}")
                        Text("申请原因：${selected.value.reason}", style = MiuixTheme.textStyles.body2)
                        Text("申请项目：${selected.value.items.sorted().joinToString("、") { FITNESS_ITEM_DEFS[it - 1].second }}", style = MiuixTheme.textStyles.body2)
                        Text("图片材料：${selected.value.photos.size} 张")
                    }
                    is SportsConfirmation.CancelExemption -> Text("确认取消该申请？取消前将再次核对学校审核状态。")
                    is SportsConfirmation.Course -> {
                        Text(selected.detail.course.name)
                        if (selected.action == SportsCourseAction.ENROLLMENT) {
                            Text(selected.detail.buttonDescription.ifBlank { "确认办理该课程？" }, style = MiuixTheme.textStyles.body2)
                            if (selected.detail.requiresPassCode) TextField(
                                value = passCode, onValueChange = { passCode = it }, label = "课程口令",
                                singleLine = true, enabled = !vm.busy, modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    is SportsConfirmation.Booking -> {
                        Text("${selected.value.detail.slot.name} ${selected.value.detail.slot.date} ${selected.value.detail.slot.testTime}")
                        if (requiresNotice) Text(selected.value.notice, style = MiuixTheme.textStyles.body2)
                    }
                    is SportsConfirmation.Cancel -> Text("确认取消 ${selected.detail.title} ${selected.detail.slot.date} ${selected.detail.slot.testTime} 的预约？")
                }
                vm.notice?.let { Text(it, color = MiuixTheme.colorScheme.error, style = MiuixTheme.textStyles.body2) }
            }
            if (requiresNotice) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Checkbox(
                    state = if (agreed) ToggleableState.On else ToggleableState.Off,
                    onClick = { agreed = !agreed }, enabled = reachedBottom && !vm.busy,
                )
                Text("已完整阅读并同意预约须知", style = MiuixTheme.textStyles.body2, modifier = Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton("取消", vm::dismissConfirmation, enabled = !vm.busy, modifier = Modifier.weight(1f))
                TextButton(
                    if (vm.busy) "正在办理…" else "确认", { vm.submit(passCode) },
                    enabled = !vm.busy && !vm.writeUncertain && (!requiresNotice || reachedBottom && agreed),
                    modifier = Modifier.weight(1f), colors = ButtonDefaults.textButtonColorsPrimary(),
                )
            }
        }
    }
}

private fun SportsDestination.saveKey(): String = when (this) {
    is SportsDestination.RunRecord -> "record_${record.id}_${record.year}"
    is SportsDestination.BookingDetail -> "booking_${slot.classId}_${slot.date}_${slot.testTime}_${slot.appointmentId}"
    else -> toString()
}

/** Keep the same page, toolbar backdrop and chip animation while changing a tab or term. */
private fun SportsDestination.panelKey(): String = when (this) {
    is SportsDestination.Run -> "run"
    is SportsDestination.Courses -> "courses"
    is SportsDestination.Slots -> "slots_${plan}_$location"
    is SportsDestination.Notices -> "notices"
    else -> saveKey()
}

private fun SportsDestination.title(): String = when (this) {
    SportsDestination.Home -> "校园体育"
    SportsDestination.Fitness -> "体测成绩"
    SportsDestination.FitnessHome -> "体质测试"
    SportsDestination.Standards -> "体测评分标准"
    is SportsDestination.Notices -> "体测公告"
    is SportsDestination.Notice -> "公告详情"
    SportsDestination.Graduation -> "毕业分数"
    SportsDestination.QrCode -> "体测二维码"
    SportsDestination.ExemptionForm -> "免测 / 缓测申请"
    SportsDestination.Exemptions -> "申请记录"
    is SportsDestination.Exemption -> "申请详情"
    is SportsDestination.FitnessItem -> "分项测试记录"
    is SportsDestination.Courses -> "体育课程"
    is SportsDestination.Course -> "课程详情"
    is SportsDestination.CourseScore -> "课程成绩"
    is SportsDestination.Run -> "乐跑"
    is SportsDestination.RunRecord -> "乐跑记录"
    SportsDestination.RunRules -> "乐跑规则与进度"
    SportsDestination.Booking, is SportsDestination.Slots -> "体测预约与成绩"
    SportsDestination.MyBookings -> "我的体测预约"
    is SportsDestination.BookingDetail -> "体测预约详情"
}
