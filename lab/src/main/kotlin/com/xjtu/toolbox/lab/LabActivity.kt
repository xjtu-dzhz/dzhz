package com.xjtu.toolbox.lab

import android.os.Bundle
import android.view.RoundedCorner
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.zIndex
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.animation.core.animateOffsetAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Tune
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.graphics.Brush
import com.xjtu.toolbox.nav.Recede
import com.xjtu.toolbox.nav.RecedePage
import com.xjtu.toolbox.nav.RecedingContent
import com.xjtu.toolbox.ui.components.AppChipTabRow
import com.xjtu.toolbox.ui.components.AppFilterChip
import com.xjtu.toolbox.ui.components.AppRangeSlider
import com.xjtu.toolbox.ui.components.AppSlider
import com.xjtu.toolbox.ui.components.OnSheet
import com.xjtu.toolbox.ui.glass.coui.LocalCouiToolbarBackdrop
import com.xjtu.toolbox.ui.glass.coui.couiBackdrop
import com.xjtu.toolbox.ui.glass.coui.rememberCouiBackdrop
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.RangeSlider
import top.yukonga.miuix.kmp.basic.Slider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.lab.old.AppChipTabRow as OldChipTabRow
import com.xjtu.toolbox.lab.old.AppFilterChip as OldFilterChip
import com.xjtu.toolbox.lab.old.AppSegmentedTabs as OldSegmentedTabs
import com.xjtu.toolbox.lab.old.CouiIconMenu as OldIconMenu
import com.xjtu.toolbox.lab.old.PillButton as PreviousPillButton
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.Spacer
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.nav.ExpandOrigins
import com.xjtu.toolbox.nav.OriginContentOverlay
import com.xjtu.toolbox.nav.expandFromOrigin
import com.xjtu.toolbox.nav.rememberZoomOrigin
import com.xjtu.toolbox.nav.zoomOrigin
import com.xjtu.toolbox.platform.BackHandler
import com.xjtu.toolbox.platform.LocalWindowCornerRadiusPx
import com.xjtu.toolbox.platform.initAndroidPlatform
import com.xjtu.toolbox.ui.components.AppSegmentedTabs
import com.xjtu.toolbox.ui.components.AppSnackbarHost
import com.xjtu.toolbox.ui.components.AppTabPager
import com.xjtu.toolbox.ui.components.CardPager
import com.xjtu.toolbox.ui.components.ContinuousRoundedShape
import com.xjtu.toolbox.ui.components.GlowField
import com.xjtu.toolbox.ui.components.LayerColors
import com.xjtu.toolbox.ui.components.PillButton
import com.xjtu.toolbox.ui.components.fingertipGlow
import com.xjtu.toolbox.ui.glass.CouiIconMenu
import com.xjtu.toolbox.ui.glass.GlassWindow
import com.xjtu.toolbox.ui.overlay.OverlayBottomSheet
import com.xjtu.toolbox.ui.overlay.DialogButtons
import com.xjtu.toolbox.ui.overlay.RoundDialog
import com.xjtu.toolbox.ui.overlay.RoundSheet
import com.xjtu.toolbox.ui.components.TabPageHost
import com.xjtu.toolbox.ui.components.TabPageStyle
import com.xjtu.toolbox.ui.components.tabSwipeZone
import com.xjtu.toolbox.ui.glass.GlassBottomTabs
import com.xjtu.toolbox.ui.glass.GlassTab
import com.xjtu.toolbox.ui.glass.LocalCouiGlassBarBackdrop
import com.xjtu.toolbox.ui.glass.rememberCouiGlassBarBackdrop
import com.xjtu.toolbox.ui.glass.coui.DockStretch
import com.xjtu.toolbox.ui.glass.coui.LocalDockStretch
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import com.xjtu.toolbox.ui.components.LiquidBackground
import com.xjtu.toolbox.ui.components.LiquidPalettes
import com.xjtu.toolbox.ui.components.SilkLight
import com.xjtu.toolbox.ui.components.SilkPalettes
import com.xjtu.toolbox.ui.overlay.WelcomeVeil
import com.xjtu.toolbox.ui.components.AppToastHost
import com.xjtu.toolbox.ui.overlay.BannerHost
import com.xjtu.toolbox.ui.theme.LocalIsDarkTheme
import com.xjtu.toolbox.ui.theme.XJTUToolBoxTheme
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.nav.core.LocalNavTransitionScope
import top.yukonga.miuix.kmp.nav.core.NavDisplay
import top.yukonga.miuix.kmp.nav.core.navBackStackOf
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

class LabActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 主题读设置存储，要先初始化
        initAndroidPlatform(applicationContext)
        enableEdgeToEdge()
        val corner = (display?.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT)?.radius ?: 0).toFloat()
        setContent {
            XJTUToolBoxTheme {
                CompositionLocalProvider(LocalWindowCornerRadiusPx provides corner) {
                    GlassWindow(glass = true) { LabApp(corner) }
                }
            }
        }
    }
}

@Composable
private fun LabApp(corner: Float) {
    val stack = remember { navBackStackOf(AppRoute.Main) }
    val card = remember(corner) { expandFromOrigin(AppRoute.Library::class, corner) }
    val oldCard = remember(corner) { expandFromOrigin(AppRoute.Judge::class, corner) }
    val tabs = remember(corner) { expandFromOrigin(AppRoute.Attendance::class, corner) }
    val wide = remember(corner) { expandFromOrigin(AppRoute.CampusCard::class, corner) }
    val plain = remember(corner) { expandFromOrigin(AppRoute.Venue::class, corner) }
    val round = remember(corner) { expandFromOrigin(AppRoute.EmptyRoom::class, corner) }
    val oldTabs = remember(corner) { expandFromOrigin(AppRoute.SchoolCourse::class, corner) }
    val oldWide = remember(corner) { expandFromOrigin(AppRoute.CampusBus::class, corner) }
    val oldRound = remember(corner) { expandFromOrigin(AppRoute.Fitness::class, corner) }
    val swipe = remember(corner) { expandFromOrigin(AppRoute.Inbox::class, corner) }
    val dockInner = remember(corner) { expandFromOrigin(AppRoute.Match::class, corner) }
    val oldNote = remember(corner) { expandFromOrigin(AppRoute.Agent::class, corner) }
    val newNote = remember(corner) { expandFromOrigin(AppRoute.Zyxf::class, corner) }
    fun go(route: AppRoute) {
        ExpandOrigins.onPush(route, aboveRoot = stack.size == 1)
        stack.add(route)
    }
    fun back() {
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
    }
    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface)) {
        // 底栏演示：底栏在返回栈外面，压在页面上、压在转场的叠加层下
        val dockGlass = rememberCouiGlassBarBackdrop()
        dockGlass?.setBase(MiuixTheme.colorScheme.surface)
        val dockHere = AppRoute.SsActivity in stack
        var dockPeek by remember { mutableFloatStateOf(0f) }
        Box(if (dockHere && dockGlass != null) dockGlass.recordInto(Modifier.fillMaxSize()) else Modifier.fillMaxSize()) {
        NavDisplay(backStack = stack, onBack = ::back) {
            entry<AppRoute.SsActivity> { DockHomePage(::go) { dockPeek = it } }
            entry<AppRoute.Match>(transition = dockInner) { DockInnerPage() }
            entry<AppRoute.Main> {
                val scope = LocalNavTransitionScope.current
                RecedePage({ Recede.ofRoot(scope.relativeDepth) }) {
                    RecedingContent(Modifier.fillMaxSize()) { Home(::go) }
                }
            }
            entry<AppRoute.Library>(transition = card) { Detail("新返回", Color(0xFFDDEBFF), NewBackNotes) }
            entry<AppRoute.Judge>(transition = oldCard) {
                // 旧做法：普通返回拦在前面，手势滑动时页面不跟手
                BackHandler(onBack = ::back)
                Detail("旧返回", Color(0xFFE2E2E6), OldBackNotes)
            }
            entry<AppRoute.SchoolCourse>(transition = oldTabs) { BackHandler(onBack = ::back); TabsPage() }
            entry<AppRoute.CampusBus>(transition = oldWide) { BackHandler(onBack = ::back); Detail("旧返回·通栏", Color(0xFFE2E2E6), OldBackNotes) }
            entry<AppRoute.Fitness>(transition = oldRound) { BackHandler(onBack = ::back); Detail("旧返回·圆钮", Color(0xFFE2E2E6), OldBackNotes) }
            entry<AppRoute.CampusCard>(transition = wide) { Detail("新返回·通栏", Color(0xFFFFE9D6), NewBackNotes) }
            entry<AppRoute.EmptyRoom>(transition = round) { Detail("新返回·圆钮", Color(0xFFE6F6E3), NewBackNotes) }
            entry<AppRoute.Venue>(transition = plain) { Detail("普通滑入的页", Color(0xFFF1E8FF), listOf("没有改动，用来对比")) }
            entry<AppRoute.Attendance>(transition = tabs) { TabsPage() }
            entry<AppRoute.Community> { DockPage(::back) }
            entry<AppRoute.Tips> { SecondBatch(::go) }
            entry<AppRoute.Inbox>(transition = swipe) { SwipePage() }
            entry<AppRoute.SchoolLinks> { RefreshPage(old = true) }
            entry<AppRoute.Feedback> { RefreshPage(old = false) }
            entry<AppRoute.Accounts> { HeaderPage(old = true) }
            entry<AppRoute.Faculty> { HeaderPage(old = false) }
            entry<AppRoute.Games> { LettersPage() }
            entry<AppRoute.JwappScore> { SeatPage(old = true) }
            entry<AppRoute.Coupon> { SeatPage(old = false) }
            entry<AppRoute.Transcript> { BrightPage() }
            entry<AppRoute.Certificates> { BatchThree(::go) }
            entry<AppRoute.Schedule> { SearchPage(old = true) }
            entry<AppRoute.Notification> { SearchPage(old = false) }
            entry<AppRoute.Plugins> { BatchFour(::go) }
            entry<AppRoute.Settings> { BatchFive() }
            entry<AppRoute.TermReport> { NotesPage(old = true, ::go) }
            entry<AppRoute.SchoolCalendar> { NotesPage(old = false, ::go) }
            entry<AppRoute.Agent>(transition = oldNote) { NotePage() }
            entry<AppRoute.Zyxf>(transition = newNote) { NotePage() }
            entry<AppRoute.Jiaocai> { SeatLensPage(old = true) }
            entry<AppRoute.DegreeProgress> { SeatLensPage(old = false) }
            entry<AppRoute.PaymentCode> { SpeedPage() }
            entry<AppRoute.StudentInfo> { ToolsPage(old = true) }
            entry<AppRoute.YellowPage> { ToolsPage(old = false) }
        }
        }
        DockOutside(away = stack.lastOrNull() != AppRoute.SsActivity, peek = { dockPeek }, dockGlass)
        OriginContentOverlay(corner, MiuixTheme.colorScheme.surfaceContainer)
        BannerHost(LabBanner)
        AppSnackbarHost(LabSnack, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
        AppToastHost(LabToast)
    }
}

private enum class Sheet { None, OldShort, NewShort, OldLong, NewLong, OldInput, NewInput, OldLocked, NewLocked, News, OldAsk, NewAsk, OldName, NewName, OldWelcome, NewWelcome }

@Composable
private fun Home(go: (AppRoute) -> Unit) {
    var sheet by remember { mutableStateOf(Sheet.None) }
    val close = { sheet = Sheet.None }
    val home = remember { arrayOfNulls<LayoutCoordinates>(1) }
    Scaffold(topBar = { SmallTopAppBar("盒子试验场") }) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Label("第五批：分档滑块、带子菜单的菜单一起收回、子菜单箭头、设置行菜单的模糊")
            New("打开第五批", Modifier.fillMaxWidth()) { go(AppRoute.Settings) }

            Label("第四批：数字滚动、模糊转场、通知列表、底栏进出、放大镜、运动模糊、取消按钮")
            New("打开第四批", Modifier.fillMaxWidth()) { go(AppRoute.Plugins) }

            Label("第三批：搜索框、首页搜索、选日期、长条进度、单选、提示条、取色")
            New("打开第三批", Modifier.fillMaxWidth()) { go(AppRoute.Certificates) }

            Label("第二批：撤销条、等待、勾选框、浮动工具栏、图书馆选座页、HDR 光")
            New("打开第二批", Modifier.fillMaxWidth()) { go(AppRoute.Tips) }

            Label("装完大版本第一次打开：新的全屏流光，随时轻触进入，光会收进下面右边那张卡片")
            Pair("第一次打开", { sheet = Sheet.OldWelcome }, { sheet = Sheet.NewWelcome })
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Backdrop("旧背景：液体", Color.White, Modifier.weight(1f)) { LiquidBackground(LiquidPalettes.Midnight) }
                Backdrop(
                    "新背景：流光", if (LocalIsDarkTheme.current) Color.White else Color(0xFF10131C),
                    Modifier.weight(1f).onGloballyPositioned { home[0] = it },
                ) { SilkLight(if (LocalIsDarkTheme.current) SilkPalettes.Dusk else SilkPalettes.Dawn) }
            }

            Label("底栏和换页：进去后上下两条，旧的一条、新的一条")
            New("打开底栏演示", Modifier.fillMaxWidth()) { go(AppRoute.Community) }

            Label("返回：在页面任何地方往右滑；再试甩一下、滑一半放弃。背景一直铺满，只有内容往后退，四周不露边")
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Card(AppRoute.Judge, "旧返回", Color(0xFFE2E2E6), Modifier.weight(1f).height(96.dp), 24, go = go)
                Card(AppRoute.Library, "新返回", Color(0xFFDDEBFF), Modifier.weight(1f).height(96.dp), 24, go = go)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Card(AppRoute.SchoolCourse, "旧返回·带标签", Color(0xFFE2E2E6), Modifier.weight(1f).height(96.dp), 24, go = go)
                Card(AppRoute.Attendance, "新返回·带标签", Color(0xFFFFDFE4), Modifier.weight(1f).height(96.dp), 24, go = go)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Card(AppRoute.Fitness, "旧圆", Color(0xFFE2E2E6), Modifier.weight(1f).height(48.dp), 24, true, go)
                Card(AppRoute.EmptyRoom, "新圆", Color(0xFFE6F6E3), Modifier.weight(1f).height(48.dp), 24, true, go)
            }
            Card(AppRoute.CampusBus, "旧返回·通栏", Color(0xFFE2E2E6), Modifier.fillMaxWidth().height(88.dp), 24, go = go)
            Card(AppRoute.CampusCard, "新返回·通栏", Color(0xFFFFE9D6), Modifier.fillMaxWidth().height(88.dp), 24, go = go)
            Old("普通滑入的页（没有改）") { go(AppRoute.Venue) }

            Label("底部面板")
            Pair("短内容", { sheet = Sheet.OldShort }, { sheet = Sheet.NewShort })
            Pair("长列表", { sheet = Sheet.OldLong }, { sheet = Sheet.NewLong })
            Pair("带输入框", { sheet = Sheet.OldInput }, { sheet = Sheet.NewInput })
            Pair("必选（故意拖不走）", { sheet = Sheet.OldLocked }, { sheet = Sheet.NewLocked })

            Label("对话框：旧的浮在底部，新的在屏幕中间")
            Pair("确认删除", { sheet = Sheet.OldAsk }, { sheet = Sheet.NewAsk })
            Pair("改名", { sheet = Sheet.OldName }, { sheet = Sheet.NewName })

            Label("浅色配色（这一块固定用浅色显示）：旧的灰按钮、灰卡片和底色混在一起")
            LayerCompare(dark = false)
            Label("深色配色（这一块固定用深色显示）")
            LayerCompare(dark = true)

            Label("首页卡片：点一下变暗；按住不放，这张从手指处亮起来，这时可以拖着走，挨着的卡片只有朝着它的边接到光")
            GlowCards()

            Label("滑动卡片（以前没有，没有旧的）：左右滑，或点、拖下面的圆点")
            NewsPager()
            New("放进更新介绍里看", Modifier.fillMaxWidth()) { sheet = Sheet.News }

            Label("大按钮：新的只有上沿一道光。按住看光从指尖往外漫，再左右滑")
            OldPrimary("旧确定")
            PreviousPillButton("上一版确定（整圈亮边）", {}, Modifier.fillMaxWidth(), primary = true)
            PillButton("新确定", {}, Modifier.fillMaxWidth(), primary = true)
            TextButton("旧取消", {}, Modifier.fillMaxWidth(), colors = ButtonDefaults.textButtonColors(color = oldGray))
            PreviousPillButton("上一版取消（整圈亮边）", {}, Modifier.fillMaxWidth())
            PillButton("新取消", {}, Modifier.fillMaxWidth())

            Label("切换条：按住选中的块拖。新的块一直跟着手指，慢半拍")
            val parts = listOf("上午", "下午", "晚上", "全天")
            var part by remember { mutableIntStateOf(0) }
            Text("旧切换条")
            SegmentCard { OldSegmentedTabs(parts, part, { part = it }, embedded = true) }
            Text("新切换条")
            SegmentCard { AppSegmentedTabs(parts, part, { part = it }, embedded = true) }

            Label("筛选胶囊：按住轻轻拖。新的会拉伸、有光，一滚动就松开")
            var sort by remember { mutableIntStateOf(0) }
            val sorts = (0..11).toList()
            fun sortName(i: Int) = listOf("名称", "时间", "大小").getOrElse(i) { "分类 ${it + 1}" }
            Text("旧筛选胶囊")
            OldChipTabRow(sorts, sort, { sort = it }, ::sortName)
            Text("新筛选胶囊")
            AppChipTabRow(sorts, sort, { sort = it }, ::sortName)
            Text("旧筛选胶囊·开主题后")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(3) { i -> OldFilterChip(sort == i, { sort = i }, sortName(i)) }
            }
            Text("新筛选胶囊·开主题后")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(3) { i -> AppFilterChip(sort == i, { sort = i }, sortName(i)) }
            }

            Label("圆角：半径一样，只有曲线不同")
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CornerSwatch("旧圆角", RoundedCornerShape(38.dp), Modifier.weight(1f))
                CornerSwatch("新圆角", ContinuousRoundedShape(38.dp), Modifier.weight(1f))
            }

            Label("滑杆：按住变粗，整条略微跟手；点别处，圆会滑过去")
            Sliders()

            Label("弹出菜单：四个角和中间都试试，重点看收起")
            Text("旧弹出菜单")
            MenuPlayground(old = true)
            Text("新弹出菜单")
            MenuPlayground(old = false)
            Spacer(Modifier.height(72.dp))
        }
        OverlayDialog(sheet == Sheet.OldAsk, title = "旧对话框", summary = "浮在屏幕底部", onDismissRequest = close) { OldButtons("删除", close) }
        OverlayDialog(sheet == Sheet.OldName, title = "旧对话框·改名", onDismissRequest = close) { NameBody { OldButtons("保存", close) } }
        OverlayBottomSheet(sheet == Sheet.OldWelcome, close, "已更新到 7.0") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                WelcomeLines.forEach { Item(it, old = true) }
                OldPrimary("知道了", close)
            }
        }
        OverlayBottomSheet(sheet == Sheet.OldShort, close, "旧面板·短内容") { ShortBody(close, old = true) }
        OverlayBottomSheet(sheet == Sheet.OldInput, close, "旧面板·带输入框") {
            InputBody { TextButton("保存", close, Modifier.fillMaxWidth(), colors = ButtonDefaults.textButtonColorsPrimary()) }
        }
        OverlayBottomSheet(sheet == Sheet.OldLocked, close, "旧面板·必选", allowDismiss = false) { ShortBody(close, old = true, locked = true) }
        OverlayBottomSheet(sheet == Sheet.OldLong, close, "旧面板·长列表") { LongBody(old = true) }
    }
    WelcomeVeil(sheet == Sheet.NewWelcome, "7.0", WelcomeLines, close, into = { home[0]?.takeIf { it.isAttached }?.boundsInWindow() })
    RoundDialog(sheet == Sheet.NewAsk, close, "新对话框", "在屏幕中间略偏下，弹出时由小变大") {
        DialogButtons("删除", close, cancel = "取消", onCancel = close, danger = true)
    }
    RoundDialog(sheet == Sheet.NewName, close, "新对话框·改名") {
        NameBody { DialogButtons("保存", close, cancel = "取消", onCancel = close) }
    }
    RoundSheet(sheet == Sheet.NewShort, close, "新面板·短内容") { ShortBody(close) }
    RoundSheet(sheet == Sheet.NewLong, close, "新面板·长列表") { LongBody() }
    RoundSheet(sheet == Sheet.NewInput, close, "新面板·带输入框") { InputBody { New("保存", Modifier.fillMaxWidth(), close) } }
    RoundSheet(sheet == Sheet.News, close, "新功能") {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            NewsPager()
            New("知道了", Modifier.fillMaxWidth(), close)
        }
    }
    RoundSheet(sheet == Sheet.NewLocked, close, "新面板·必选", allowDismiss = false) { ShortBody(close, locked = true) }
}

private val WelcomeLines = listOf("面板、按钮、底栏，手感全部重做", "从卡片打开的页，跟着手指回去", "深色更沉，文字更清楚")

@Composable
private fun Backdrop(name: String, ink: Color, modifier: Modifier, content: @Composable () -> Unit) =
    Box(modifier.height(150.dp).clip(ContinuousRoundedShape(24.dp)), Alignment.BottomStart) {
        content()
        Text(name, Modifier.padding(16.dp), color = ink)
    }

@Composable
private fun Sliders() = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    var period by remember { mutableStateOf(3f..6f) }
    val section = "第 ${period.start.roundToInt()}-${period.endInclusive.roundToInt()} 节"
    Text("旧选节次 · $section")
    RangeSlider(period, { period = it }, Modifier.fillMaxWidth(), valueRange = 1f..11f, steps = 9, showKeyPoints = true)
    Text("新选节次 · $section")
    AppRangeSlider(period, { period = it }, valueRange = 1f..11f, steps = 9)
    var blur by remember { mutableFloatStateOf(0.4f) }
    Text("旧模糊程度")
    Slider(blur, { blur = it }, Modifier.fillMaxWidth())
    Text("新模糊程度")
    AppSlider(blur, { blur = it })
    var play by remember { mutableFloatStateOf(0.3f) }
    Text("旧播放进度")
    Slider(play, { play = it }, Modifier.fillMaxWidth())
    Text("新播放进度（不加弹性）")
    AppSlider(play, { play = it }, precise = true)
}

/** 按钮要有圆底才看得出菜单收回来那一下：底下垫一块录成采样源的背景，按钮从它取玻璃。 */
@Composable
private fun MenuPlayground(old: Boolean) = Box(Modifier.fillMaxWidth().height(360.dp)) {
    val backdrop = rememberCouiBackdrop()
    Box(
        Modifier.fillMaxSize().couiBackdrop(backdrop).clip(RoundedCornerShape(28.dp))
            .background(Brush.linearGradient(listOf(Color(0xFFBFD8FF), Color(0xFFFFE1C7), Color(0xFFD9F2DC)))),
    )
    CompositionLocalProvider(LocalCouiToolbarBackdrop provides backdrop) {
        Box(Modifier.align(Alignment.TopStart).padding(12.dp)) { LabMenu(old, 3) }
        Box(Modifier.align(Alignment.TopEnd).padding(12.dp)) { LabMenu(old, 8) }
        Box(Modifier.align(Alignment.Center)) { LabMenu(old, 4) }
        Box(Modifier.align(Alignment.BottomStart).padding(12.dp)) { LabMenu(old, 5) }
        Box(Modifier.align(Alignment.BottomEnd).padding(12.dp)) { LabMenu(old, 3) }
    }
}

@Composable
private fun LabMenu(old: Boolean, count: Int) {
    var open by remember { mutableStateOf(false) }
    if (old) {
        OldIconMenu(open, { open = it }, icon = { Text("⋯") }) { repeat(count) { option(if (it == 0) "收起：固定一角缩回" else "旧菜单项 ${it + 1}", selected = it == 0) {} } }
    } else {
        CouiIconMenu(open, { open = it }, icon = { Text("⋯") }) { repeat(count) { option(if (it == 0) "收起：聚成水滴再归位" else "新菜单项 ${it + 1}", selected = it == 0) {} } }
    }
}

@Composable
private fun SegmentCard(content: @Composable () -> Unit) =
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(MiuixTheme.colorScheme.surfaceContainer)) { content() }

private val News = listOf(
    Triple(Icons.Default.Layers, "圆角底部面板", "四周留边，两角贴合屏幕"),
    Triple(Icons.Default.TouchApp, "返回跟手", "从卡片打开的页也能跟着手指缩回去"),
    Triple(Icons.Default.Tune, "滑杆更有弹性", "选节次时按住变粗，松手回弹"),
    Triple(Icons.Default.AutoAwesome, "按钮有光影", "手指在上面滑，光跟着走"),
)

@Composable
private fun NewsPager() = CardPager(News.size, 200.dp) { page ->
    val (icon, title, text) = News[page]
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icon, null, Modifier.size(40.dp), tint = MiuixTheme.colorScheme.primary)
        Text(title, style = MiuixTheme.textStyles.title4)
        Text(text, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, style = MiuixTheme.textStyles.body2)
    }
}

/** MIUIX 原来的灰。 */
internal val oldGray: Color @Composable get() = if (LocalIsDarkTheme.current) Color(0xFF434343) else Color(0xFFF0F0F0)
private val OldCard = Color(0xFF242424)

/** 旧、新两套底色：页面上的卡片和按钮、面板里的卡片和按钮。 */
@Composable
private fun LayerCompare(dark: Boolean) = XJTUToolBoxTheme(darkModeOverride = if (dark) "dark" else "light", applySystemBars = false) {
    Column(
        Modifier.fillMaxWidth().clip(ContinuousRoundedShape(28.dp)).background(MiuixTheme.colorScheme.surface).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Swatch("旧卡片", "MIUIX 灰", oldGray, Modifier.weight(1f))
            Swatch("旧卡片", "盒子以前", if (dark) OldCard else Color.White, Modifier.weight(1f))
            Swatch("新卡片", "", LayerColors.card, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton("旧取消", {}, Modifier.weight(1f), colors = ButtonDefaults.textButtonColors(color = oldGray))
            PillButton("新取消", {}, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SheetSwatch("旧面板", if (dark) OldCard else Color(0xFFF0F1F2), Modifier.weight(1f)) {
                Swatch("旧面板卡片", "", oldGray, Modifier.fillMaxWidth())
                TextButton("旧取消", {}, Modifier.fillMaxWidth(), colors = ButtonDefaults.textButtonColors(color = oldGray))
            }
            SheetSwatch("新面板", LayerColors.sheet, Modifier.weight(1f)) {
                OnSheet {
                    Swatch("新面板卡片", "", LayerColors.card, Modifier.fillMaxWidth())
                    PillButton("新取消", {}, Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun Swatch(name: String, note: String, color: Color, modifier: Modifier) = Column(
    modifier.height(72.dp).clip(ContinuousRoundedShape(22.dp)).background(color).padding(12.dp), Arrangement.Center,
) {
    Text(name)
    if (note.isNotEmpty()) Text(note, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote2)
}

@Composable
private fun SheetSwatch(name: String, color: Color, modifier: Modifier, content: @Composable () -> Unit) = Column(
    modifier.clip(ContinuousRoundedShape(28.dp)).background(color).padding(12.dp), Arrangement.spacedBy(10.dp),
) {
    Text(name)
    content()
}

/** 仿首页的一片卡片：旧的各自下沉压暗；新的共用一束光，按一张，旁边的也被照亮。 */
@Composable
private fun GlowCards() = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    GlowRow("旧按压", "点一下", "只缩小一点，颜色不变", new = false)
    GlowField {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            GlowRow("新按压", "点一下", "按住不放，再拖着走", new = true)
            GlowRow("新按压", "拖着靠近别的卡片", "远的不受影响", new = true, wideFirst = true)
            GlowRow("新按压", "松手", "光收回来，卡片归位", new = true)
        }
    }
}

@Composable
internal fun GlowRow(name: String, first: String, second: String, new: Boolean, wideFirst: Boolean = false) =
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        GlowCard(first, name, Modifier.weight(if (wideFirst) 2f else 1f), new)
        GlowCard(second, name, Modifier.weight(if (wideFirst) 1f else 2f), new)
    }

@Composable
private fun GlowCard(title: String, name: String, modifier: Modifier, new: Boolean) {
    val shape = ContinuousRoundedShape(24.dp)
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    var lifted by remember { mutableStateOf(false) }
    var pull by remember { mutableStateOf(Offset.Zero) }
    // 按下沉一点，长按浮起来
    val scale by animateFloatAsState(if (lifted) 1.04f else if (pressed) 0.97f else 1f, spring(0.8f, 500f))
    val moved by animateOffsetAsState(pull, spring(0.8f, if (lifted) 2200f else 300f))
    val end = { lifted = false; pull = Offset.Zero }
    Column(
        modifier.zIndex(if (lifted) 1f else 0f).height(120.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale; translationX = moved.x; translationY = moved.y }
            .then(if (new) Modifier.fingertipGlow(shape) else Modifier).clip(shape).background(LayerColors.card)
            .then(if (!new) Modifier else Modifier.pointerInput(Unit) {
                detectDragGesturesAfterLongPress({ lifted = true }, { end() }, { end() }) { change, by -> change.consume(); pull += by }
            })
            .clickable(source, indication = null) {}.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(title)
        Text(name, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
    }
}

@Composable
private fun CornerSwatch(name: String, shape: Shape, modifier: Modifier) =
    Box(modifier.height(120.dp).clip(shape).background(Color(0xFFBFD8FF)), Alignment.Center) { Text(name, color = Color(0xFF222222)) }

@Composable
internal fun Label(text: String) =
    Text(text, Modifier.padding(top = 8.dp), color = MiuixTheme.colorScheme.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)

@Composable
internal fun Pair(name: String, old: () -> Unit, new: () -> Unit) = Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    Old("旧$name", Modifier.weight(1f), old)
    New("新$name", Modifier.weight(1f), new)
}

@Composable
private fun Old(text: String, modifier: Modifier = Modifier.fillMaxWidth(), onClick: () -> Unit) = TextButton(text, onClick, modifier, colors = ButtonDefaults.textButtonColors())

@Composable
internal fun New(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) =
    PillButton(text, onClick, modifier, primary = true)

@Composable
private fun Card(
    route: AppRoute, text: String, color: Color, modifier: Modifier, corner: Int, round: Boolean = false, go: (AppRoute) -> Unit,
) {
    val shape = RoundedCornerShape(corner.dp)
    val origin = rememberZoomOrigin(shape, round = round)
    Box(
        modifier.zoomOrigin(origin).clip(shape).background(color).clickable { origin.open(route) { go(route) } },
        contentAlignment = Alignment.Center,
    ) { Text(text, color = Color(0xFF222222)) }
}

@Composable
private fun ShortBody(close: () -> Unit, old: Boolean = false, locked: Boolean = false) = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    val notes = when {
        old && locked -> listOf("往下拖：只走手指的一成，不会收起", "点“完成”关闭")
        old -> listOf("往下拖：紧贴手指，没有阻尼", "往上拉：面板被拉长", "四角：半径小，两侧贴着屏幕")
        locked -> listOf("往下拖：越拉越难，松手弹回，不会收起", "快慢都一样沉，松手不乱窜", "点“完成”关闭")
        else -> listOf("往下拖：快慢都贴着手指；拖够了或甩一下就收起", "往上拉：整块抬起，越拉越难，不拉长", "按住横杠：变长变粗，松手弹回", "四角：和屏幕的圆角贴合")
    }
    notes.forEach { Item(it, old) }
    if (old) OldPrimary("完成", close) else New("完成", Modifier.fillMaxWidth(), close)
}

@Composable
private fun LongBody(old: Boolean = false) = LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val notes = if (old) listOf("和新的比：打开停在多高", "和新的比：列表滚到头继续往下拖") else listOf(
        "打开先停在大半屏，再往上拉才到顶", "拉到顶时，四周的留边收掉", "列表滚到头继续往下拖：拖的是面板，带阻尼", "按住标题往下拖：直接收起",
    )
    items(notes) { Item(it, old) }
    items(30) { Item("第 ${it + 1} 行", old) }
}

@Composable
internal fun Item(text: String, old: Boolean = false) = Box(
    Modifier.fillMaxWidth().clip(if (old) RoundedCornerShape(18.dp) else ContinuousRoundedShape(22.dp))
        .background(if (old) oldGray else LayerColors.card).padding(16.dp),
) { Text(text) }

@Composable
private fun OldButtons(confirm: String, close: () -> Unit) = Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    TextButton("取消", close, Modifier.weight(1f))
    TextButton(confirm, close, Modifier.weight(1f), colors = ButtonDefaults.textButtonColorsPrimary())
}

@Composable
private fun InputBody(button: @Composable () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    var text by remember { mutableStateOf("") }
    var more by remember { mutableStateOf(false) }
    TextField(text, { text = it }, Modifier.fillMaxWidth(), label = "点这里，看面板跟着键盘升降")
    PillButton(if (more) "收起时间" else "展开时间", { more = !more }, Modifier.fillMaxWidth())
    AnimatedVisibility(more) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { Item("展开、收起时底边不动，只有上沿升降"); Item("键盘升降时不抖、不回弹") }
    }
    button()
}

@Composable
private fun NameBody(buttons: @Composable () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
    var text by remember { mutableStateOf("") }
    TextField(text, { text = it }, Modifier.fillMaxWidth(), label = "点这里，看对话框给键盘让位")
    buttons()
}

@Composable
internal fun OldPrimary(text: String, onClick: () -> Unit = {}) =
    TextButton(text, onClick, Modifier.fillMaxWidth(), colors = ButtonDefaults.textButtonColorsPrimary())

@Composable
private fun Detail(title: String, color: Color, notes: List<String>) = Column(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface)) {
    SmallTopAppBar(title)
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items(notes + List(16) { "第 ${it + 1} 行" }) {
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(color).padding(24.dp), Alignment.Center) {
                Text(it, color = Color(0xFF222222))
            }
        }
    }
}

private val OldBackNotes = listOf("旧返回：手指滑动时页面不动", "松手后才缩回卡片")
private val NewBackNotes = listOf("在页面任何地方往右滑：整页跟着手指缩小", "松手：接着缩回原来的卡片", "甩一下：直接返回", "滑一半往回收：放弃返回，页面复原")

@Composable
private fun TabsPage() {
    var tab by remember { mutableIntStateOf(0) }
    val names = listOf("本周", "本月", "全部")
    Column(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface)) {
        SmallTopAppBar("返回·带标签")
        AppSegmentedTabs(names, tab, { tab = it })
        AppTabPager(names.size, tab, { tab = it }, Modifier.fillMaxSize()) { page ->
            Box(Modifier.fillMaxSize(), Alignment.Center) { Text("${names[page]}：从屏幕左边缘滑返回，中间滑切标签", Modifier.padding(32.dp)) }
        }
    }
}

/** 两条底栏上下铺着，管同一组页：点旧的那条是旧换页，点新的那条、用手滑是新换页。 */
@Composable
private fun DockPage(back: () -> Unit) {
    var at by remember { mutableIntStateOf(0) }
    var byOld by remember { mutableStateOf(false) }
    val names = listOf("第一页", "第二页", "第三页", "第四页")
    val surface = MiuixTheme.colorScheme.surface
    val glass = rememberCouiGlassBarBackdrop()
    glass?.setBase(surface)
    // 新底栏背后还有旧底栏和它的影子，要连着一起录；只录页面的话，它按方框重画背后，会把影子擦掉一块
    val behindNew = rememberCouiGlassBarBackdrop()
    behindNew?.setBase(surface)
    // 旧换页走完就换回新的，接着用手滑才是新样子
    LaunchedEffect(at, byOld) { if (byOld) { delay(500); byOld = false } }
    Box(Modifier.fillMaxSize().background(surface)) {
        Box(behindNew?.recordInto(Modifier.fillMaxSize()) ?: Modifier.fillMaxSize()) {
            TabPageHost(
                names.size, at, { at = it }, glass?.recordInto(Modifier) ?: Modifier,
                style = if (byOld) TabPageStyle.Slide else TabPageStyle.Depth,
            ) { page ->
                Column(Modifier.fillMaxSize().background(surface)) {
                    Box(Modifier.tabSwipeZone()) {
                        SmallTopAppBar(names[page], navigationIcon = { TextButton("退出", back, colors = ButtonDefaults.textButtonColors()) })
                    }
                    when (page) {
                        1 -> DockInnerTabs()
                        3 -> DockSliders()
                        else -> DockList(if (page == 0) Color(0xFFDDEBFF) else Color(0xFFE6F6E3))
                    }
                }
            }
            CompositionLocalProvider(LocalCouiGlassBarBackdrop provides glass) {
                Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 96.dp)) { Dock("旧", DockStretch.WholeBar, at) { byOld = true; at = it } }
            }
        }
        CompositionLocalProvider(LocalCouiGlassBarBackdrop provides behindNew) {
            Box(Modifier.align(Alignment.BottomCenter)) { Dock("新", DockStretch.Pill, at) { byOld = false; at = it } }
        }
    }
}

@Composable
private fun Dock(name: String, stretch: DockStretch, at: Int, onSelect: (Int) -> Unit) =
    CompositionLocalProvider(LocalDockStretch provides stretch) {
        GlassBottomTabs(
            listOf(name, "版", "do", "ck").mapIndexed { i, text ->
                GlassTab(i) { chosen ->
                    Text(text, color = if (chosen) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceContainer)
                }
            },
            at, onSelect, maxWidth = 240.dp,
        )
    }

/** 两条底栏叠起来的高度，再多空一截：滑到底时最后一项完整露在它们上面。 */
private val DockRoom = 240.dp

@Composable
private fun DockList(color: Color) = LazyColumn(
    contentPadding = PaddingValues(16.dp, 16.dp, 16.dp, DockRoom), verticalArrangement = Arrangement.spacedBy(12.dp),
) {
    val notes = listOf(
        "这页没有别的左右滑：任何地方都能滑着换页", "按住“新”那条左右拖：只有滑块变形，整条略微跟着走",
        "按住滑块不动：变暗、上下压扁，松手弹回", "按住“旧”那条左右拖：整条一起拉伸", "点“旧”：平移换页；点“新”：渐隐换页",
    )
    items(notes + List(10) { "第 ${it + 1} 行" }) {
        Box(Modifier.fillMaxWidth().clip(ContinuousRoundedShape(24.dp)).background(color).padding(24.dp), Alignment.Center) {
            Text(it, color = Color(0xFF222222))
        }
    }
}

@Composable
private fun DockInnerTabs() {
    var tab by remember { mutableIntStateOf(0) }
    val names = listOf("本周", "本月", "全部")
    AppSegmentedTabs(names, tab, { tab = it })
    AppTabPager(names.size, tab, { tab = it }, Modifier.fillMaxSize()) { page ->
        Box(Modifier.fillMaxSize().padding(32.dp).padding(bottom = DockRoom), Alignment.Center) {
            Label("${names[page]}：中间滑切这三个标签；顶栏上滑、靠屏幕两边滑，换底栏的页")
        }
    }
}

@Composable
private fun DockSliders() = Column(
    Modifier.verticalScroll(rememberScrollState()).padding(16.dp).padding(bottom = DockRoom), verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Label("拖滑杆不会换页，其他地方可以")
    Sliders()
}
