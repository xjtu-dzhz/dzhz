package com.xjtu.toolbox.library

import com.xjtu.toolbox.ui.glass.PageScaffold


import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import com.xjtu.toolbox.ui.glass.tabContentPadding
import com.xjtu.toolbox.ui.glass.tabContentBottomPadding
import com.xjtu.toolbox.error.FriendlyError
import com.xjtu.toolbox.ui.components.AppPullToRefresh
import com.xjtu.toolbox.ui.components.pressScale
import com.xjtu.toolbox.ui.components.enterOnce
import androidx.compose.foundation.verticalScroll
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.utils.overScrollVertical

import com.xjtu.toolbox.platform.BackHandler
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.ui.graphics.lerp
import com.xjtu.toolbox.ui.components.AppCardColor
import com.xjtu.toolbox.ui.components.appCardShadow
import com.xjtu.toolbox.ui.theme.LocalIsDarkTheme
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Refresh
import com.xjtu.toolbox.ui.components.AppDropdownMenu
import top.yukonga.miuix.kmp.basic.IconButton
import androidx.compose.material.icons.filled.EventSeat
import androidx.compose.material.icons.filled.Star
import androidx.compose.runtime.*
import com.xjtu.toolbox.auth.LocalAuthExpiry
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.platform.smallestScreenWidthDp
import top.yukonga.miuix.kmp.utils.SinkFeedback
import com.xjtu.toolbox.ui.components.AppSegmentedTabs
import com.xjtu.toolbox.ui.components.LoadingState
import com.xjtu.toolbox.ui.glass.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.ui.glass.rememberCouiTopAppBarScrollBehavior
import androidx.lifecycle.viewmodel.compose.viewModel

/** 图书馆座位主页面：校区→ 楼层→ 区域→ 座位（列表 / 平面图），外加预约、换座与「我的预约」上的那几个动作。 */
@Composable
fun LibraryScreen(
    /** 本端的取数 + 落盘 + 写操作（Android = `AppLibrarySource`，Web = [com.xjtu.toolbox.core.net.CampusLibraryApi]）。 */
    source: LibrarySource,
    onBack: () -> Unit,
    /**
     * 拿到一份新的「我的预约」就往外发（`:app` = `LibraryStatus.publish`：后台提醒 + 首页信号 + 收纳待办）。
     * 第二个参数 = 这张是**在座位前扫码**约上的（人已在馆，只是还没签到），宿主用来判断要不要开自动勿扰。
     */
    onBookingChanged: ((MyBookingInfo?, bookedAtDesk: Boolean) -> Unit)? = null,
    /** 「重新认证」这一枪（`:app` = 读 App 的凭据 + `site.ensureLogin(force = true, userInitiated = true)`）。 */
    reAuthenticate: (suspend () -> Unit)? = null,
    /** 手机端平面图方向策略控制（`:app` = 调整 Activity 方向并在离开时恢复；平板/桌面/Web 为 null）。 */
    orientationControl: (@Composable (PlanOrientation) -> Unit)? = null,
    /** 「首次使用提示」还没读过吗。 */
    showFirstUseHint: Boolean = false,
    onFirstUseHintRead: () -> Unit = {},
    /** 顶栏「扫一扫」：宿主打开扫码层，扫到座位码时调传进去的回调。`null` = 这一端扫不了码。 */
    onScan: ((onSeat: (LibraryFocus.Target) -> Unit) -> Unit)? = null,
    loans: List<Pair<String, String>> = emptyList(),
    demo: Boolean = false,
) {
    val appAuthExpiry = LocalAuthExpiry.current
    val scope = rememberCoroutineScope()
    val seatPlanUi = remember { SeatPlanUiState() }
    // 换会话 = 换 source ⇒ 换 ViewModel。
    val vm: LibraryViewModel = viewModel(key = "library-${source.hashCode()}") {
        LibraryViewModel(source, demo)
    }
    com.xjtu.toolbox.ui.components.ReportToPidai("图书馆", hint = "要我帮你找个空座多的区域吗？") {
        com.xjtu.toolbox.ui.components.pidaiSnapshot {
            filter("校区", vm.campus.displayName)
            filter("正在看的区域", vm.selectedAreaCode)
            vm.myBooking?.let { note("我的预约：${it.area.orEmpty()} ${it.seatId.orEmpty()} ${it.statusText.orEmpty()}") }
            section("各区域空座", vm.areaStatsMap.entries.filter { it.value.isOpen }.toList(), max = 40) { (area, s) -> "$area｜空 ${s.label}" }
            if (vm.selectedAreaCode.isNotEmpty() && vm.seats.isNotEmpty()) {
                section("这个区域的空座号", vm.seats.filter { it.available }, max = 40) { it.seatId }
            }
        }
    }
    LaunchedEffect(vm) {
        vm.events.collect { appAuthExpiry.onAuthExpired(AppRoute.Library, onBack) }
    }

    // 预约结果自动消失
    LaunchedEffect(vm.bookingResult) {
        val result = vm.bookingResult ?: return@LaunchedEffect
        kotlinx.coroutines.delay(if (result.success) 4000L else 6000L)
        vm.bookingResult = null
    }

    // 预约状态一变就往外发（提醒、首页信号、收纳）：预约 / 换座 / 中途离开 / 签到最后都会刷新 myBooking，盯结果比盯动作少漏。
    // 第三个参数是「这张是在座位前扫码约上的」——宿主据此决定算不算人已在馆（自动勿扰）。
    LaunchedEffect(vm.myBookingKnown, vm.myBooking?.actionUrls?.keys, vm.myBooking?.seatId, vm.bookedAtDesk) {
        if (vm.myBookingKnown) onBookingChanged?.invoke(vm.myBooking, vm.bookedAtDesk)
    }
    // 底栏上的图书馆页不重建 ViewModel：首页推荐等别处放进信箱的定位在这里接
    LaunchedEffect(Unit) { vm.takeFocus() }
    LaunchedEffect(vm.myBookingKnown, vm.myBooking, vm.campus) { vm.refreshLastSeat() }

    val seatScope = rememberSaveable { mutableStateOf("可用") }
    val s = remember(vm) { LibraryPageState(vm, source, seatPlanUi, seatScope, scope, showFirstUseHint) }
    LaunchedEffect(vm.selectedAreaCode) { seatPlanUi.selected.value = null; s.highlightedSeat = null }

    // ══════ 横屏工作台与方向策略 ══════
    val pageVisible = com.xjtu.toolbox.ui.components.LocalPageVisible.current
    val isPhone = smallestScreenWidthDp() < 600
    val windowInfo = LocalWindowInfo.current
    val isLandscapeWindow = with(LocalDensity.current) {
        val w = windowInfo.containerSize.width.toDp()
        val h = windowInfo.containerSize.height.toDp()
        w > h && w >= 560.dp
    }
    val planLandscape = s.planMode && isLandscapeWindow
    // 手机横屏工作台激活时隐藏底部导航栏（图书馆挂在底栏 Tab 时避免底栏遮住座位图）
    val hideBottomBar = pageVisible.value && planLandscape && isPhone
    SeatPlanOrientationEffects(seatPlanUi, s.planMode, pageVisible.value, isPhone, hideBottomBar, orientationControl)

    // ══════ UI ══════
    val scrollBehavior = rememberCouiTopAppBarScrollBehavior()
    // 玻璃顶栏（经典风格下为 null，一切照旧），用法见 ui/glass/GlassTopBar.kt
    PageScaffold(
        title = "${s.campus.displayName}图书馆",
        showTopBar = !planLandscape,
        onBack = onBack,
        scrollBehavior = scrollBehavior,
        actions = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LibraryToolbarActions(s, onScan)
            }
        },
    ) { page ->
        LibraryPageContent(
            s = s,
            topPadding = page.top,
            scrollBehavior = scrollBehavior,
            planLandscape = planLandscape,
            hideBottomBar = hideBottomBar,
            canRotate = isPhone && orientationControl != null,
            onScan = onScan,
            loans = loans,
            onFirstUseHintRead = onFirstUseHintRead,
            reAuthenticate = reAuthenticate,
        )
    }
}

/** 页面各块 UI 共用的本地状态，以及由 ViewModel 派生出来的量。 */
@Stable
private class LibraryPageState(
    val vm: LibraryViewModel,
    val source: LibrarySource,
    val seatPlanUi: SeatPlanUiState,
    seatScopeState: MutableState<String>,
    val scope: kotlinx.coroutines.CoroutineScope,
    showFirstUseHint: Boolean,
) {
    // ── 首次使用提示 ──
    //
    // 本地再记一份「读过了」：传进来的 showFirstUseHint 是组合那一刻的快照（宿主那份存储不是 State，
    // 用户点掉后它不会自己变），所以「切走了再切回来要不要再弹」以本地这份为准。
    var showHint by mutableStateOf(showFirstUseHint)
    var seatScope by seatScopeState
    var confirmDialog by mutableStateOf<Pair<String, () -> Unit>?>(null)
    var menuOpen by mutableStateOf(false)
    /** 下拉指示器只跟随真实的下拉手势，见 [LibraryPageContent]。 */
    var pullRefreshing by mutableStateOf(false)
    /** 推荐里点过的座位在列表里描一圈，换区域就不描了 */
    var highlightedSeat by mutableStateOf<String?>(null)

    val campus get() = vm.campus
    val selectedArea get() = vm.floorAreas[vm.selectedAreaCode] ?: source.areaNameOf(vm.selectedAreaCode)

    // 只滤掉明确关闭（有统计且 total=0）的区域；统计没到或学校没给的照常列出
    val areaCodes by derivedStateOf {
        vm.floorAreas.keys.filter { code -> vm.areaStatsMap[code]?.isOpen != false }
    }

    // 平面图模式的座位状态来自平面图数据，不再另查一份座位列表。
    // hasSeatPlan=false 的端（Web）连这一档都不存在 —— ViewModel 也不会把 viewMode 切过去，
    // 这里再兜一层：拿不到布局/底图的端永远走列表。
    val planMode get() = vm.viewMode == VIEW_PLAN && source.hasSeatPlan
    private val planSeats get() = vm.planLayout?.seats.orEmpty()
    val availableCount get() = if (planMode) planSeats.count { it.available } else vm.seats.count { it.available }
    val totalCount get() = if (planMode) planSeats.size else vm.seats.size
    val freeText get() = if (totalCount > 0) "空闲 $availableCount / $totalCount" else null

    // 收藏的排在最前面
    val visibleSeats by derivedStateOf {
        val favorites = vm.favorites
        when (seatScope) {
            "收藏" -> vm.seats.filter { it.seatId in favorites }
            "全部" -> vm.seats
            else -> vm.seats.filter { it.available }
        }.sortedByDescending { it.seatId in favorites }
    }

    // 整层图上能点区域时，就不再给一排区域标签；整层图拿不到才退回标签
    val floorAreasOnPlan by derivedStateOf {
        vm.floorPlan?.let { (fl, fi) ->
            fl.copy(seats = fl.seats.filter { it.seatId in areaCodes }).takeIf { it.seats.isNotEmpty() }?.let { it to fi }
        }
    }

    val isExpiredBooking get() = vm.myBooking?.statusText in INACTIVE_BOOKING_STATUSES
    val hasActiveBooking get() = vm.myBooking != null && !isExpiredBooking

    // 已有预约时先确认换座；跨校区不能直接换，只能先取消原预约
    // areaOverride：扫码时二维码上的区域码，页面选中的区域可能还没加载到那个区
    // atDesk：这条是扫座位码约的（人就在座位前），只影响自动勿扰那一档，见 LibraryViewModel.bookAtDesk
    fun bookSeat(seatId: String, areaOverride: String? = null, atDesk: Boolean = false) {
        val booking = vm.myBooking
        val existing = booking?.seatId
        val isExpired = booking?.statusText?.let { "超时" in it || "过期" in it || "失效" in it } == true
        if (existing == null || isExpired) {
            if (atDesk) vm.bookAtDesk(seatId, areaOverride) else vm.book(seatId, areaOverride)
            return
        }
        val bookedArea = booking.area
        if (source.isForeignArea(bookedArea)) {
            confirmDialog = "你在「$bookedArea」有预约（$existing），不在${campus.displayName}。\n跨校区不能直接换座，需要先取消原预约。\n是否现在取消？" to {
                val cancelUrl = vm.myBooking?.actionUrls?.get("取消预约")
                if (cancelUrl != null) vm.executeAction("取消预约", cancelUrl)
                else vm.bookingResult = BookResult(false, "没找到取消入口，请到「我的预约」里手动取消")
            }
            return
        }
        val area = bookedArea?.let { " ($it)" } ?: ""
        confirmDialog = "你已预约座位 $existing$area\n是否换座到 $seatId？" to { vm.swap(seatId, areaOverride) }
    }

    /** 预约卡 / 横屏侧栏上的操作按钮：取消、离开这类危险操作先弹二级确认。 */
    fun runBookingAction(label: String, url: String) {
        if ("取消" in label || "离开" in label) {
            confirmDialog = "确定要「$label」吗？" to { vm.executeAction(label, url) }
        } else {
            vm.executeAction(label, url)
        }
    }
}

/** 切离平面图或切走底栏 Tab 时清除手动方向覆盖，并按需锁定方向、隐藏底栏、接管返回键。 */
@Composable
private fun SeatPlanOrientationEffects(
    ui: SeatPlanUiState,
    planMode: Boolean,
    pageVisible: Boolean,
    isPhone: Boolean,
    hideBottomBar: Boolean,
    orientationControl: (@Composable (PlanOrientation) -> Unit)?,
) {
    // 切离平面图或切走底栏 Tab 时清除手动方向覆盖，恢复默认方向策略
    LaunchedEffect(planMode, pageVisible) {
        if (!planMode || !pageVisible) {
            ui.orientationOverride.value = null
        }
    }
    if (isPhone && orientationControl != null) {
        val desiredOrientation = when {
            !pageVisible || !planMode -> PlanOrientation.Default
            else -> ui.orientationOverride.value ?: PlanOrientation.Auto
        }
        orientationControl(desiredOrientation)
    }

    val shellChromeHidden = com.xjtu.toolbox.ui.LocalShellChromeHidden.current
    DisposableEffect(shellChromeHidden, hideBottomBar) {
        if (shellChromeHidden != null && hideBottomBar) {
            shellChromeHidden.value = true
        }
        onDispose {
            if (shellChromeHidden != null && hideBottomBar) {
                shellChromeHidden.value = false
            }
        }
    }
    // 手机端手动点的横屏：按系统返回键先切回竖屏，而不是直接退出图书馆页。
    // 不看 `planLandscape`：窗口太窄、工作台没起来时（强制横屏还在）返回键也要能解除它。
    BackHandler(
        enabled = pageVisible && isPhone &&
            ui.orientationOverride.value == PlanOrientation.ForceLandscape,
    ) {
        ui.orientationOverride.value = PlanOrientation.ForcePortrait
    }
}

/** 顶栏与横屏侧边栏共用的快捷工具区（扫一扫 + 校区/视图菜单）。 */
@Composable
private fun LibraryToolbarActions(
    s: LibraryPageState,
    onScan: ((onSeat: (LibraryFocus.Target) -> Unit) -> Unit)?,
) {
    val vm = s.vm
    val source = s.source
    if (vm.campusSwitching) CircularProgressIndicator(size = 16.dp, strokeWidth = 2.dp)
    if (onScan != null && source.canBook) {
        com.xjtu.toolbox.ui.glass.CouiToolbarActionButton(onClick = { onScan(vm::focusOn) }) {
            Icon(com.xjtu.toolbox.ui.components.ScanIcon, contentDescription = "扫座位码")
        }
    }
    Box {
        com.xjtu.toolbox.ui.glass.CouiIconMenu(
            expanded = s.menuOpen,
            onExpandedChange = { s.menuOpen = it },
            icon = { Icon(Icons.Default.MoreHoriz, contentDescription = "校区与视图") },
        ) {
            if (source.canBook) {
                submenu(title = "校区", summary = "${s.campus.displayName}校区") {
                    LibraryCampus.entries.forEach { c ->
                        option("${c.displayName}校区", selected = s.campus == c, enabled = !vm.campusSwitching) {
                            vm.switchCampus(c)
                        }
                    }
                }
            }
            submenu(title = "视图", summary = vm.viewMode) {
                listOf(VIEW_PLAN, VIEW_LIST)
                    .filter { it != VIEW_PLAN || source.hasSeatPlan }
                    .forEach { mode ->
                        option(mode, selected = vm.viewMode == mode) { vm.changeViewMode(mode) }
                    }
            }
        }
    }
}

/** 横屏工作台没有下拉刷新容器：侧栏头部单独放一颗刷新，走与下拉刷新同一条链。 */
@Composable
private fun LibrarySidebarActions(
    s: LibraryPageState,
    onScan: ((onSeat: (LibraryFocus.Target) -> Unit) -> Unit)?,
) {
    val vm = s.vm
    com.xjtu.toolbox.ui.glass.CouiToolbarActionButton(
        onClick = {
            vm.reload()
            vm.refreshMyBooking()
            vm.bookingResult = null
        },
    ) {
        Icon(Icons.Default.Refresh, contentDescription = "刷新")
    }
    LibraryToolbarActions(s, onScan)
}

/** 脚手架里的全部内容：扫码预约框、确认框、横屏工作台或竖屏主体，以及底部结果条。 */
@Composable
private fun LibraryPageContent(
    s: LibraryPageState,
    topPadding: androidx.compose.ui.unit.Dp,
    scrollBehavior: CouiTopBarScrollBehavior,
    planLandscape: Boolean,
    hideBottomBar: Boolean,
    canRotate: Boolean,
    onScan: ((onSeat: (LibraryFocus.Target) -> Unit) -> Unit)?,
    loans: List<Pair<String, String>>,
    onFirstUseHintRead: () -> Unit,
    reAuthenticate: (suspend () -> Unit)?,
) {
    val vm = s.vm
    val pageVisible = com.xjtu.toolbox.ui.components.LocalPageVisible.current
    // Overlay* 必须放在 Scaffold content 内：miuix 弹窗靠 Scaffold 提供的
    // MiuixPopupHost(LocalPopupStates) 渲染；放在 Scaffold 外（且 App 根无 popup host）会永不显示，
    // 正是"换座/取消点了没反应、请求从未发出"的真因。
    // 本页 Scaffold 里的弹窗和底部结果条，在底栏上作子页时会被悬浮底栏盖住（#476）：
    // 一律垫出底栏那一截；独立页或横屏隐藏底栏时这截是 0
    val aboveTabBar = if (hideBottomBar) Modifier else Modifier.tabContentBottomPadding()
    ScanSeatDialog(s, pageVisible.value, aboveTabBar)
    ConfirmActionDialog(s, pageVisible.value, aboveTabBar)

    // 下拉指示器只跟随真实的下拉手势：进入页面 / 切换区域等程序触发的加载
    // 由内容区的 LoadingState 呈现，避免页面自己"演"一次下拉刷新动画。
    LaunchedEffect(vm.isLoading, vm.planLoading, vm.isLoadingBooking) {
        if (!vm.isLoading && !vm.planLoading && !vm.isLoadingBooking) s.pullRefreshing = false
    }
    // 内容铺到顶栏下面，顶部留白放进列表；下拉指示器也从顶栏下面出来
    Box(Modifier.fillMaxSize()) {
        if (planLandscape) {
            LibraryLandscapeWorkspace(s, canRotate, onScan)
        } else {
            LibraryPortraitBody(s, topPadding, scrollBehavior, canRotate, loans, onFirstUseHintRead, reAuthenticate)
        }
        // 预约 / 操作结果只在这里出一次：浮在底部，列表滚到哪都看得见，点一下收起
        ResultBanner(
            result = vm.bookingResult,
            onDismiss = { vm.bookingResult = null },
            modifier = Modifier.align(Alignment.BottomCenter).then(aboveTabBar),
        )
    }
}

/**
 * 扫桌面二维码进来的预约确认。校区定下来就弹，状态查到前「预约」也能点：
 * 真被占了服务端会拒，失败原因照常显示在页面上。
 * 只读端（canBook=false）不给这个框：它只有一个「预约」按钮，那按钮必失败。
 */
@Composable
private fun ScanSeatDialog(s: LibraryPageState, pageVisible: Boolean, modifier: Modifier) {
    val vm = s.vm
    val ss = vm.scanSeat
    BackHandler(enabled = pageVisible && ss != null) { vm.scanSeat = null }
    OverlayDialog(
        show = ss != null && s.source.canBook,
        title = "预约座位",
        summary = ss?.let { "${it.qr.areaName} · ${it.qr.seat} 号" },
        modifier = modifier,
        renderInRootScaffold = false,
        onDismissRequest = { vm.scanSeat = null },
    ) {
        val status = ss?.status
        val blocked = status is LibrarySeatStatus.NotFound ||
            (status is LibrarySeatStatus.Known && !status.isFree)
        Column(Modifier.fillMaxWidth()) {
            Text(
                text = when {
                    ss == null -> ""
                    ss.checking -> "正在查看座位状态…"
                    status is LibrarySeatStatus.Known && status.isFree -> status.statusText
                    status is LibrarySeatStatus.Known -> "${status.statusText}，可以关掉后在平面图里另选"
                    status is LibrarySeatStatus.NotFound -> "图书馆系统里查不到这个座位，二维码可能已失效"
                    else -> "暂时查不到座位状态，可以直接预约"
                },
                style = MiuixTheme.textStyles.body2,
                color = when {
                    blocked -> MiuixTheme.colorScheme.error
                    status is LibrarySeatStatus.Known -> MiuixTheme.colorScheme.primary
                    else -> MiuixTheme.colorScheme.onSurfaceVariantSummary
                },
                modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
            )
            Row(Modifier.fillMaxWidth()) {
                TextButton(
                    text = "取消",
                    onClick = { vm.scanSeat = null },
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(20.dp))
                TextButton(
                    text = "预约",
                    enabled = !blocked && !vm.isBooking,
                    onClick = {
                        val qr = ss?.qr
                        vm.scanSeat = null
                        // 扫码进来的这一条走 bookAtDesk：记下「人就在座位前」，自动勿扰据此开
                        if (qr != null) s.bookSeat(qr.seat, areaOverride = qr.areaCode, atDesk = true)
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.textButtonColorsPrimary()
                )
            }
        }
    }
}

@Composable
private fun ConfirmActionDialog(s: LibraryPageState, pageVisible: Boolean, modifier: Modifier) {
    val cd = s.confirmDialog
    BackHandler(enabled = pageVisible && cd != null) { s.confirmDialog = null }
    OverlayDialog(
        show = cd != null,
        title = "确认操作",
        summary = cd?.first,
        modifier = modifier,
        renderInRootScaffold = false,
        onDismissRequest = { s.confirmDialog = null }
    ) {
        Row(Modifier.fillMaxWidth()) {
            TextButton(
                text = "取消",
                onClick = { s.confirmDialog = null },
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(20.dp))
            TextButton(
                text = "确认",
                onClick = {
                    val act = cd?.second
                    s.confirmDialog = null
                    act?.invoke()
                },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.textButtonColorsPrimary()
            )
        }
    }
}

/** 横屏工作台：座位图铺满主区域，筛选与已选座位放右侧边栏。 */
@Composable
private fun LibraryLandscapeWorkspace(
    s: LibraryPageState,
    canRotate: Boolean,
    onScan: ((onSeat: (LibraryFocus.Target) -> Unit) -> Unit)?,
) {
    val vm = s.vm
    val seatPlanUi = s.seatPlanUi
    val floorPairs = remember(s.campus) { s.campus.floorCodes.map { it to s.campus.floorLabel(it) } }
    // 推荐/扫码选座在横屏工作台下：直接选中并平滑聚焦到该座位
    val pick = vm.pendingPick
    LaunchedEffect(pick, vm.selectedAreaCode, vm.planLayout) {
        val seatId = pick?.seatId ?: return@LaunchedEffect
        if (vm.selectedAreaCode != pick.areaCode) return@LaunchedEffect
        val target = vm.planLayout?.seats?.firstOrNull { it.seatId == seatId } ?: return@LaunchedEffect
        seatPlanUi.selected.value = seatId
        seatPlanUi.sidebarCollapsed.value = false
        seatPlanUi.transform.focusOn(Offset(target.left + target.width / 2f, target.top + target.height / 2f))
        vm.pendingPick = null
    }
    SeatPlanLandscapeWorkspace(
        state = seatPlanUi,
        floors = floorPairs,
        selectedFloorCode = vm.selectedFloorCode,
        onSelectFloor = { vm.loadFloor(it) },
        floor = if (s.floorAreasOnPlan != null) vm.floorPlan else null,
        pickableAreas = s.areaCodes.toSet(),
        areaNames = vm.floorAreas,
        selectedAreaCode = vm.selectedAreaCode,
        areaName = s.selectedArea,
        freeText = s.freeText,
        onPickArea = vm::selectArea,
        layout = vm.planLayout,
        images = vm.planImages,
        loading = vm.planLoading || vm.isLoading,
        error = vm.planError ?: vm.errorMessage,
        onRetry = {
            // 楼层返回空区域时 selectedAreaCode 是空串，loadPlan 会直接返回、点了没反应；
            // 那种情况要和普通页面一样重新拉楼层
            if (vm.selectedAreaCode.isEmpty()) vm.reload()
            else vm.loadPlan(vm.selectedAreaCode, force = true)
        },
        onShowList = { vm.changeViewMode(VIEW_LIST) },
        favorites = vm.favorites,
        onToggleFavorite = vm::toggleFavorite,
        canBook = s.source.canBook,
        hasExistingBooking = s.hasActiveBooking,
        isBooking = vm.isBooking,
        onBook = { s.bookSeat(it) },
        myBooking = vm.myBooking,
        isExpiredBooking = s.isExpiredBooking,
        onBookingAction = s::runBookingAction,
        onExitLandscape = if (canRotate) {
            { seatPlanUi.orientationOverride.value = PlanOrientation.ForcePortrait }
        } else null,
        sidebarHeaderActions = { LibrarySidebarActions(s, onScan) },
        modifier = Modifier.fillMaxSize(),
    )
}

/**
 * 竖屏 / 宽屏的主体：下拉刷新 + 头部卡片叠 + 座位网格 / 平面图。
 *
 * 宽屏两栏：左边一直是头部那叠卡片（自己滚），右边是座位网格 / 平面图。
 *
 * 手机上头部卡片**始终**是网格的第一项，加载、出错、空状态也放在网格里。
 * 以前加载时头部钉在顶上、有数据了再挪进网格：挪一次就换一个组合位置，
 * 三张卡的入场动画重播一遍，整页先跳一下再淡入一次——看着就是「加载动画很怪」。
 */
@Composable
private fun LibraryPortraitBody(
    s: LibraryPageState,
    topPadding: androidx.compose.ui.unit.Dp,
    scrollBehavior: CouiTopBarScrollBehavior,
    canRotate: Boolean,
    loans: List<Pair<String, String>>,
    onFirstUseHintRead: () -> Unit,
    reAuthenticate: (suspend () -> Unit)?,
) {
    val vm = s.vm
    AppPullToRefresh(
        isRefreshing = s.pullRefreshing,
        onRefresh = {
            s.pullRefreshing = true
            vm.reload()
            vm.refreshMyBooking()
            vm.bookingResult = null
        },
        scrollBehavior = scrollBehavior,
        topPadding = topPadding,
        modifier = Modifier.fillMaxSize(),
    ) {
        val wideLibrary = com.xjtu.toolbox.ui.isWideLayout()
        val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
        com.xjtu.toolbox.ui.glass.ReportScrollPosition(gridState, scrollBehavior)
        LibraryPickEffect(s, gridState, wideLibrary)
        Row(Modifier.fillMaxSize()) {
            if (wideLibrary) {
                Column(
                    Modifier
                        .width(420.dp)
                        .fillMaxHeight()
                        .overScrollVertical()
                        .verticalScroll(rememberScrollState()).tabContentBottomPadding()
                ) {
                    Spacer(Modifier.height(topPadding))
                    LibraryHeader(s, loans, onFirstUseHintRead)
                    Spacer(Modifier.height(16.dp))
                }
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
                val viewportHeight = maxHeight
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Adaptive(minSize = 56.dp),
                    contentPadding = tabContentPadding(PaddingValues(
                        start = 12.dp, end = 12.dp,
                        top = if (wideLibrary) topPadding + 6.dp else 0.dp,
                        bottom = 16.dp,
                    )),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxSize().overScrollVertical()
                ) {
                    if (!wideLibrary) item(span = { GridItemSpan(maxLineSpan) }, key = "header", contentType = "header") {
                        // 网格左右有 12dp 内边距，头部卡片自带 16dp 外边距；把网格的边距抵掉，
                        // 卡片才和宽屏左栏里的位置一致。
                        Column(
                            Modifier.layout { measurable, constraints ->
                                val extra = 12.dp.roundToPx()
                                val placeable = measurable.measure(
                                    constraints.copy(
                                        minWidth = constraints.minWidth + extra * 2,
                                        maxWidth = constraints.maxWidth + extra * 2,
                                    )
                                )
                                layout(constraints.maxWidth, placeable.height) {
                                    placeable.place(-extra, 0)
                                }
                            }
                        ) {
                            Spacer(Modifier.height(topPadding))
                            LibraryHeader(s, loans, onFirstUseHintRead)
                        }
                    }
                    libraryGridBody(s, viewportHeight, topPadding, wideLibrary, canRotate, reAuthenticate)
                }
            }
        }
    }
}

/** 推荐里点的座位：区域加载出来后平面图里选中并聚焦、列表里滚到并描边，预约仍要用户自己点。 */
@Composable
private fun LibraryPickEffect(
    s: LibraryPageState,
    gridState: androidx.compose.foundation.lazy.grid.LazyGridState,
    wideLibrary: Boolean,
) {
    val vm = s.vm
    val seats = vm.seats
    val pick = vm.pendingPick
    LaunchedEffect(pick, vm.selectedAreaCode, vm.planLayout, seats, s.planMode) {
        val seatId = pick?.seatId ?: return@LaunchedEffect
        if (vm.selectedAreaCode != pick.areaCode) return@LaunchedEffect
        val header = if (wideLibrary) 0 else 1
        if (s.planMode) {
            val target = vm.planLayout?.seats?.firstOrNull { it.seatId == seatId } ?: return@LaunchedEffect
            s.seatPlanUi.selected.value = seatId
            gridState.animateScrollToItem(header)
            s.seatPlanUi.transform.focusOn(Offset(target.left + target.width / 2f, target.top + target.height / 2f))
        } else {
            if (seats.none { it.seatId == seatId }) return@LaunchedEffect
            val favorites = vm.favorites
            val list = if (s.visibleSeats.any { it.seatId == seatId }) s.visibleSeats
            else { s.seatScope = "全部"; seats.sortedByDescending { it.seatId in favorites } }
            s.highlightedSeat = seatId
            gridState.animateScrollToItem(header + list.indexOfFirst { it.seatId == seatId })
        }
        vm.pendingPick = null
    }
}

private fun LazyGridScope.fullSpan(key: String, content: @Composable () -> Unit) =
    item(span = { GridItemSpan(maxLineSpan) }, key = key, contentType = key) { content() }

/** 座位网格的正文：加载 / 出错 / 平面图 / 暂无座位 / 座位格。 */
private fun LazyGridScope.libraryGridBody(
    s: LibraryPageState,
    viewportHeight: androidx.compose.ui.unit.Dp,
    topPadding: androidx.compose.ui.unit.Dp,
    wideLibrary: Boolean,
    canRotate: Boolean,
    reAuthenticate: (suspend () -> Unit)?,
) {
    val vm = s.vm
    when {
        !s.planMode && vm.isLoading && vm.seats.isEmpty() -> fullSpan("loading") {
            LoadingState(message = "正在查询座位…", modifier = Modifier.heightIn(min = 280.dp))
        }

        vm.errorMessage != null -> fullSpan("error") { LibraryErrorBlock(s, reAuthenticate) }

        s.planMode -> fullSpan("plan") {
            // 手机上卡片高约一屏：把头部卡片往上滚走，图正好铺满；平板在右栏占满。
            val planHeight = (viewportHeight - (if (wideLibrary) topPadding + 22.dp else 16.dp))
                .coerceAtLeast(320.dp)
            // 网格左右 12dp，再缩 4dp，和头部卡片的 16dp 边距对齐
            Column(
                Modifier.padding(start = 4.dp, end = 4.dp, top = 4.dp).fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp)).background(AppCardColor),
            ) {
                if (!wideLibrary) LibraryFloorSelector(s)
                SeatPlanPanel(
                    // 整层图照全部矩形取景，只有开放的区域能点，楼梯、出口按钮不响应
                    floor = if (s.floorAreasOnPlan != null) vm.floorPlan else null,
                    pickableAreas = s.areaCodes.toSet(),
                    areaNames = vm.floorAreas,
                    selectedArea = vm.selectedAreaCode,
                    areaName = s.selectedArea,
                    freeText = s.freeText,
                    onPickArea = vm::selectArea,
                    layout = vm.planLayout,
                    images = vm.planImages,
                    loading = vm.planLoading,
                    error = vm.planError,
                    onRetry = { vm.loadPlan(vm.selectedAreaCode, force = true) },
                    onShowList = { vm.changeViewMode(VIEW_LIST) },
                    maxHeight = planHeight,
                    favorites = vm.favorites,
                    onToggleFavorite = vm::toggleFavorite,
                    isBooking = vm.isBooking,
                    onBook = { s.bookSeat(it) },
                    canBook = s.source.canBook,
                    hasExistingBooking = s.hasActiveBooking,
                    onRequestLandscape = if (canRotate) {
                        {
                            // 再点一次退出横屏：窄横屏时工作台起不来，这里是唯一的返回入口
                            s.seatPlanUi.orientationOverride.value =
                                if (s.seatPlanUi.orientationOverride.value == PlanOrientation.ForceLandscape) {
                                    PlanOrientation.ForcePortrait
                                } else {
                                    PlanOrientation.ForceLandscape
                                }
                        }
                    } else null,
                    state = s.seatPlanUi,
                )
            }
        }

        vm.seats.isEmpty() -> fullSpan("empty") {
            Box(Modifier.fillMaxWidth().padding(vertical = 64.dp), contentAlignment = Alignment.Center) {
                Text("该区域暂无座位数据", style = MiuixTheme.textStyles.body1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
        }

        else -> {
            items(s.visibleSeats, key = { it.seatId }) { seat ->
                SeatChip(
                    seat = seat,
                    isBooking = vm.isBooking,
                    isFavorite = seat.seatId in vm.favorites,
                    highlighted = seat.seatId == s.highlightedSeat,
                    bookable = s.source.canBook,
                    onClick = { if (seat.available) s.bookSeat(seat.seatId) },
                    onLongClick = { vm.toggleFavorite(seat.seatId) }
                )
            }
        }
    }
}

/** 座位加载出错：错误文案 + 重试，认证类错误再给「重新认证」。 */
@Composable
private fun LibraryErrorBlock(s: LibraryPageState, reAuthenticate: (suspend () -> Unit)?) {
    val vm = s.vm
    Column(
        modifier = Modifier.fillMaxWidth().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(vm.errorMessage!!, color = MiuixTheme.colorScheme.error,
            textAlign = TextAlign.Center, style = MiuixTheme.textStyles.body2)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // 区域都没拉到时（这一层为空、楼层接口出错）重拉楼层；拉座位没用，那时还没有区域可拉
            Button(onClick = {
                vm.reload()
            }, colors = ButtonDefaults.buttonColorsPrimary()) { Text("重试", color = MiuixTheme.colorScheme.onPrimary) }
            // 认证相关错误 → 提供重新认证。本端没有可重登的会话时（Web）这条不画：
            // 它只会让人点了看见同一个错误。
            val reAuth = reAuthenticate
            if (reAuth != null &&
                ("认证" in (vm.errorMessage ?: "") || "登录" in (vm.errorMessage ?: "") || "VPN" in (vm.errorMessage ?: ""))
            ) {
                var isReAuth by remember { mutableStateOf(false) }
                Button(
                    onClick = {
                        isReAuth = true
                        s.scope.launch {
                            try {
                                reAuth.invoke()
                                vm.reload()
                            } catch (e: CancellationException) { throw e }
                            catch (e: Exception) { vm.errorMessage = FriendlyError.of(e, "重新认证") }
                            isReAuth = false
                        }
                    },
                    enabled = !isReAuth,
                    colors = com.xjtu.toolbox.ui.components.appTonalButtonColors(),
                ) {
                    if (isReAuth) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    else Text("重新认证")
                }
            }
        }
    }
}

/**
 * 楼层、区域和它们控制的内容同属一件事：平面图模式下直接放在图的卡片里，列表模式放头部。
 */
@Composable
private fun LibraryFloorSelector(s: LibraryPageState) {
    val vm = s.vm
    val campus = s.campus
    val floors = remember(campus) { campus.floorCodes.map { campus.floorLabel(it) } }
    Column {
        if (floors.isNotEmpty()) {
            AppSegmentedTabs(
                tabs = floors,
                selectedTabIndex = campus.floorCodes.indexOf(vm.selectedFloorCode).coerceAtLeast(0),
                onTabSelected = { index ->
                    campus.floorCodes.getOrNull(index)?.let { vm.loadFloor(it) }
                },
                embedded = true,
            )
        }
        // 平面图模式下区域行长在座位图卡里（能在整层图上点选），这里只管列表模式
        if (!s.planMode && s.areaCodes.size >= 2) {
            var areaMenuOpen by remember { mutableStateOf(false) }
            Box {
                AreaSwitchRow(
                    areaName = s.selectedArea,
                    freeText = null,
                    switchable = true,
                    open = areaMenuOpen,
                    onClick = { areaMenuOpen = true },
                )
                com.xjtu.toolbox.ui.components.AppDropdownMenu(
                    expanded = areaMenuOpen,
                    onDismissRequest = { areaMenuOpen = false },
                    morph = com.xjtu.toolbox.ui.components.MenuMorph.FromRow,
                ) {
                    s.areaCodes.forEach { code ->
                        com.xjtu.toolbox.ui.components.AppDropdownOption(
                            text = vm.floorAreas[code] ?: code,
                            selected = vm.selectedAreaCode == code,
                            onClick = { areaMenuOpen = false; vm.selectArea(code) },
                        )
                    }
                }
            }
        }
        // 列表模式的筛选；空闲数就写在「可用」上，平面图模式写在图下的信息条里
        if (!s.planMode && vm.seats.isNotEmpty()) {
            val scopes = listOf(
                "可用" to s.availableCount,
                "收藏" to vm.seats.count { it.seatId in vm.favorites },
                "全部" to s.totalCount
            )
            com.xjtu.toolbox.ui.components.AppSegmentedTabs(
                tabs = scopes.map { (label, count) -> "$label $count" },
                selectedTabIndex = scopes.indexOfFirst { it.first == s.seatScope }.coerceAtLeast(0),
                onTabSelected = { s.seatScope = scopes[it].first },
                modifier = Modifier.padding(top = 8.dp, bottom = 10.dp),
            )
        }
    }
}

/**
 * 上面这一整叠卡片：预约状态 / 校区楼层区域 / 座位统计。
 *
 * 座位列表模式下它们是座位网格的第一项，和座位一起滚：以前固定在顶部，
 * 占掉大半屏，往上划只有下面一小块座位在动，半个屏幕纹丝不动，很别扭。
 * 加载中、出错、没有座位时也留在网格里：数据到了再挪位置的话，入场动画会重播一遍。
 */
@Composable
private fun ColumnScope.LibraryHeader(s: LibraryPageState, loans: List<Pair<String, String>>, onFirstUseHintRead: () -> Unit) {
    val vm = s.vm
    if (loans.isNotEmpty()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("当前借阅", style = MiuixTheme.textStyles.title3)
            loans.forEach { (title, due) -> Text("$title · $due 到期", style = MiuixTheme.textStyles.body2) }
        }
    }
    // 首次使用改为卡片头部非阻塞提示条，不再弹窗拦截首屏
    val hintTips = buildList {
        if (s.source.canBook) add("预约成功后请在 30 分钟内入馆签到，否则当日将被禁止线上预约。")
        if (s.source.hasSeatPlan) add("状态说明：使用中 = 已签到；已预约 = 待签到；暂离 = 保留中。")
    }
    com.xjtu.toolbox.ui.components.DismissibleTipBanner(
        visible = s.showHint && hintTips.isNotEmpty(),
        title = "图书馆使用提示",
        text = hintTips.joinToString("\n"),
        onDismiss = {
            s.showHint = false
            onFirstUseHintRead()
        },
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp),
    )
    BookingStatusCard(s)

    // ── 楼层 / 区域选择（校区和视图在右上角菜单里）；手机平面图模式下它长在图的卡片里 ──
    if (!s.planMode || com.xjtu.toolbox.ui.isWideLayout()) Card(
        modifier = Modifier.enterOnce(1).fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        colors = CardDefaults.defaultColors(color = com.xjtu.toolbox.ui.components.AppCardColor)
    ) { LibraryFloorSelector(s) }

    Spacer(Modifier.height(4.dp))

    // 已有数据时的静默刷新（切换区域/楼层）：用顶部细进度线提示，不清空内容
    val silentLoading = if (s.planMode) (vm.isLoading || vm.planLoading) && vm.planLayout != null else vm.isLoading && vm.seats.isNotEmpty()
    AnimatedVisibility(visible = silentLoading && !s.pullRefreshing) {
        LinearProgressIndicator(
            progress = null,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            height = 2.dp
        )
    }
}

/** 当前预约（头部两张卡的第一张）：状态、座位信息和签到 / 离开 / 退座等操作按钮。 */
@Composable
private fun BookingStatusCard(s: LibraryPageState) {
    val vm = s.vm
    val bookingUnknown = !vm.myBookingKnown && vm.myBookingFailed
    val dark = LocalIsDarkTheme.current
    val bookingActive = s.hasActiveBooking
    val bookingAccent = when {
        bookingUnknown -> MiuixTheme.colorScheme.error
        bookingActive -> MiuixTheme.colorScheme.primary
        else -> MiuixTheme.colorScheme.onSurfaceVariantSummary
    }
    // 淡彩色贴近灰背景：只有生效中和查询失败才上色，其余就是一张普通白卡
    val bookingTinted = bookingActive || bookingUnknown
    val bookingBase = if (bookingTinted) lerp(AppCardColor, bookingAccent, if (dark) 0.22f else 0.16f) else AppCardColor
    val bookingShape = RoundedCornerShape(24.dp)
    Card(
        Modifier.enterOnce(0).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            .appCardShadow(bookingShape)
            .then(if (bookingTinted) Modifier.border(1.dp, bookingAccent.copy(alpha = if (dark) 0.30f else 0.18f), bookingShape) else Modifier),
        cornerRadius = 24.dp,
        colors = CardDefaults.defaultColors(color = bookingBase),
    ) {
        // 没预约时矮一些：只说明状态，没有要操作的
        val hasBooking = vm.myBooking != null
        Column(Modifier.padding(horizontal = 16.dp, vertical = if (hasBooking) 16.dp else 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(if (hasBooking) 42.dp else 32.dp).background(bookingAccent.copy(alpha = if (dark) 0.22f else 0.12f), RoundedCornerShape(if (hasBooking) 14.dp else 10.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Default.EventSeat, null, Modifier.size(if (hasBooking) 23.dp else 18.dp), tint = bookingAccent)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    if (vm.myBooking != null) {
                        Text(
                            buildString { append("当前预约"); vm.myBooking?.seatId?.let { append("：$it") } },
                            style = MiuixTheme.textStyles.body1,
                            fontWeight = FontWeight.Medium
                        )
                        val subInfo = buildString {
                            vm.myBooking?.area?.let { append(it) }
                            vm.myBooking?.statusText?.let { if (isNotEmpty()) append(" · "); append(it) }
                        }
                        if (subInfo.isNotBlank()) Text(
                            subInfo, style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                    } else {
                        val unknown = !vm.myBookingKnown && vm.myBookingFailed
                        Text(if (unknown) "预约状态没查到" else "还没有预约", style = MiuixTheme.textStyles.body1,
                            fontWeight = FontWeight.Medium)
                        if (unknown) Text(
                            "下拉刷新重试",
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                        ) else vm.lastSeatHint?.let { hint ->
                            LastSeatHint(hint, onPick = { vm.pickSeat(hint.seat.areaCode, it) })
                        }
                    }
                }
            }
            val actions = if (s.isExpiredBooking) null else vm.myBooking?.actionUrls
            // 这些按钮全是写操作（签到 / 中途离开 / 中途返回 / 退座），本端做不到就一条都不画；
            // 只读端的 actionUrls 本来就是空的（上游只给按钮文案、不给地址，见 CampusLibraryApi 的 KDoc）
            if (s.source.canBook && !actions.isNullOrEmpty()) {
                Spacer(Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    actions.filter { (label, _) -> "换座" !in label }.forEach { (label, url) ->
                        Button(
                            onClick = { s.runBookingAction(label, url) },
                            enabled = !vm.isBooking,
                            colors = ButtonDefaults.buttonColors(
                                color = if ("取消" in label) MiuixTheme.colorScheme.errorContainer
                                else MiuixTheme.colorScheme.primary.copy(alpha = 0.12f)
                            ),
                            insideMargin = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier.height(32.dp)
                        ) { Text(label, style = MiuixTheme.textStyles.footnote1) }
                    }
                }
            }
        }
    }
}

/** 上次预约的座位推荐（#461）：可点的座位号点了在下方选中它。 */
@Composable
private fun LastSeatHint(hint: SeatSuggestion, onPick: (String) -> Unit) {
    val text = hint.hintText()
    val linkStyle = androidx.compose.ui.text.TextLinkStyles(
        androidx.compose.ui.text.SpanStyle(color = MiuixTheme.colorScheme.primary, fontWeight = FontWeight.Medium),
    )
    val annotated = androidx.compose.ui.text.buildAnnotatedString {
        append(text.summary)
        if (text.links.isNotEmpty() || text.tail.isNotEmpty()) append("，")
        append(text.lead)
        text.links.forEachIndexed { i, (label, seatId) ->
            if (i > 0) append("、")
            withLink(androidx.compose.ui.text.LinkAnnotation.Clickable(seatId, linkStyle) { onPick(seatId) }) { append(label) }
        }
        append(text.tail)
    }
    Text(
        annotated,
        style = MiuixTheme.textStyles.footnote1,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        modifier = Modifier.padding(top = 2.dp),
    )
}

@Composable
private fun ResultBanner(result: BookResult?, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    // 退场动画期间 result 已经是 null，文字和颜色沿用最后一次的
    var last by remember { mutableStateOf(result) }
    if (result != null) last = result
    AnimatedVisibility(
        visible = result != null,
        enter = slideInVertically { it } + fadeIn(),
        exit = slideOutVertically { it } + fadeOut(),
        modifier = modifier.navigationBarsPadding().padding(16.dp).widthIn(max = 480.dp),
    ) {
        val r = last ?: return@AnimatedVisibility
        Text(
            r.message,
            style = MiuixTheme.textStyles.body2,
            color = if (r.success) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.onErrorContainer,
            modifier = Modifier
                .fillMaxWidth()
                .squircleSurface(
                    color = if (r.success) MiuixTheme.colorScheme.secondaryContainer else MiuixTheme.colorScheme.errorContainer,
                    cornerRadius = 16.dp,
                )
                .clip(RoundedCornerShape(16.dp))
                .clickable(onClick = onDismiss)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        )
    }
}

// ══════ SeatChip ══════

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SeatChip(
    seat: SeatInfo, isBooking: Boolean, isFavorite: Boolean,
    /** 本端点一下能不能预约（见 [LibrarySource.canBook]）。 */
    bookable: Boolean,
    onClick: () -> Unit, onLongClick: () -> Unit,
    /** 从「上次预约」推荐里点过来的那个座位。 */
    highlighted: Boolean = false,
) {
    val bgColor = when {
        isFavorite && seat.available -> MiuixTheme.colorScheme.primaryVariant.copy(alpha = 0.15f)
        seat.available -> MiuixTheme.colorScheme.primary.copy(alpha = 0.08f)
        else -> MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.08f)
    }
    val textColor = when {
        isFavorite && seat.available -> MiuixTheme.colorScheme.primaryVariant
        seat.available -> MiuixTheme.colorScheme.primary
        else -> MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.5f)
    }

    val press = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .pressScale(press, pressed = 0.9f)   // 按下缩一点再弹回，座位格摸起来是软的
            .squircleSurface(color = bgColor, cornerRadius = 10.dp)
            .then(if (highlighted) Modifier.border(1.5.dp, MiuixTheme.colorScheme.primary, RoundedCornerShape(10.dp)) else Modifier)
            .then(
                if (!isBooking)
                    Modifier.combinedClickable(
                        interactionSource = press,
                        indication = SinkFeedback(),
                        onClick = { if (bookable) onClick() },
                        onLongClick = onLongClick
                    )
                else Modifier
            )
            .padding(horizontal = 6.dp, vertical = 8.dp)
            .animateContentSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (isFavorite) {
                Icon(Icons.Default.Star, null, Modifier.size(10.dp),
                    tint = MiuixTheme.colorScheme.primaryVariant)
            }
            Text(
                seat.seatId,
                style = MiuixTheme.textStyles.footnote1,
                fontWeight = if (seat.available) FontWeight.Bold else FontWeight.Normal,
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }
    }
}
