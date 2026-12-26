package com.xjtu.toolbox.lab

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.runtime.mutableStateListOf
import com.xjtu.toolbox.ui.components.AppSelectionBarHost
import com.xjtu.toolbox.ui.components.SelectionAction
import androidx.activity.compose.LocalActivity
import android.content.pm.ActivityInfo
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.EventSeat
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Whatshot
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.ui.components.AppCheckbox
import com.xjtu.toolbox.ui.components.BrightLight
import com.xjtu.toolbox.ui.components.ButtonPhase
import com.xjtu.toolbox.ui.components.ContinuousRoundedShape
import com.xjtu.toolbox.ui.components.GlowField
import com.xjtu.toolbox.ui.components.LayerColors
import com.xjtu.toolbox.ui.components.LoadingArc
import com.xjtu.toolbox.ui.components.LocalBrightLight
import com.xjtu.toolbox.ui.components.FloatingTool
import com.xjtu.toolbox.ui.components.FloatingTools
import com.xjtu.toolbox.ui.components.PillButton
import com.xjtu.toolbox.ui.components.SoftSwap
import com.xjtu.toolbox.ui.components.floatingSurface
import com.xjtu.toolbox.ui.components.showReplacing
import com.xjtu.toolbox.ui.overlay.DialogButtons
import com.xjtu.toolbox.ui.overlay.RoundDialog
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal val LabSnack = SnackbarHostState()

/** 撤销条、转圈、勾选框，和图书馆、HDR 两页的入口。 */
@Composable
internal fun ColumnScope.ThirdBatch(go: (AppRoute) -> Unit) {
    val scope = rememberCoroutineScope()
    Label("撤销条：新的从底下来，边上的线走完就收起。按住不走，往下甩掉；连着点会并成一条，撤销时一起恢复")
    OldPrimary("旧删除一条") { scope.launch { LabSnack.showReplacing("已删除", "撤销") } }
    PillButton("新删除一条", { LabBanner.undoable("已删除") { LabBanner.show("已恢复", icon = Icons.Default.CheckCircle) } }, Modifier.fillMaxWidth())

    Label("等待：新的和下拉刷新是同一道弧，转的时候一伸一缩")
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Waiting("旧等待", Modifier.weight(1f)) { for (s in listOf(14, 20, 28)) CircularProgressIndicator(size = s.dp, strokeWidth = 2.dp) }
        Waiting("新等待", Modifier.weight(1f)) { for (s in listOf(14, 20, 28)) LoadingArc(size = s.dp) }
    }

    Label("勾选框：新的颜色从中间长满，再写一个对勾；按住会缩一点")
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        var old by remember { mutableStateOf(true) }
        var new by remember { mutableStateOf(true) }
        Waiting("旧勾选", Modifier.weight(1f)) {
            Checkbox(if (old) ToggleableState.On else ToggleableState.Off, { old = !old })
            Checkbox(ToggleableState.On, {}, enabled = false)
        }
        Waiting("新勾选", Modifier.weight(1f)) {
            AppCheckbox(new, { new = it })
            AppCheckbox(true, {}, enabled = false)
        }
    }

    Label("浮动工具栏：点图片多选。新的从中间弹出来，图标随选中几张增减，按住可以滑着选")
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PillButton("旧工具栏", { go(AppRoute.StudentInfo) }, Modifier.weight(1f))
        New("新工具栏", Modifier.weight(1f)) { go(AppRoute.YellowPage) }
    }

    Label("图书馆选座页：右上角的小工具和底下的预约卡")
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PillButton("旧选座页", { go(AppRoute.JwappScore) }, Modifier.weight(1f))
        New("新选座页", Modifier.weight(1f)) { go(AppRoute.Coupon) }
    }
    Label("长按卡片的光：普通白和比白更亮（HDR）放在一页比")
    New("打开 HDR 光", Modifier.fillMaxWidth()) { go(AppRoute.Transcript) }
}

@Composable
private fun Waiting(name: String, modifier: Modifier, content: @Composable () -> Unit) = Column(
    modifier.clip(ContinuousRoundedShape(22.dp)).background(LayerColors.card).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
) {
    Text(name, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) { content() }
}

// ══════ 图书馆选座页 ══════

private val HeatGood = Color(0xFF1FA86A)

/** 座位是画的，不连图书馆；只看右上角的小工具和底下的卡。 */
@Composable
internal fun SeatPage(old: Boolean) {
    val scope = rememberCoroutineScope()
    var heat by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    val refresh: () -> Unit = { scope.launch { loading = true; delay(2200); loading = false } }
    Column(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface)) {
        SmallTopAppBar(if (old) "旧选座页" else "新选座页")
        Box(Modifier.fillMaxSize()) {
            Seats(heat)
            if (old) Column(Modifier.align(Alignment.TopEnd).padding(6.dp)) {
                OldCorner(Icons.Default.Whatshot, heat) { heat = !heat }
                OldCorner(Icons.Default.Refresh, false, refresh)
            } else FloatingTools(
                listOf(
                    FloatingTool(Icons.Default.Whatshot, "热力图", on = heat, tint = HeatGood) { heat = !heat },
                    FloatingTool(Icons.Default.Refresh, "刷新座位状态", busy = loading, onClick = refresh),
                ),
                Modifier.align(Alignment.TopEnd).padding(12.dp), vertical = true,
            )
            Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding()) { if (old) OldDock() else NewDock() }
        }
    }
}

@Composable
private fun Seats(heat: Boolean) {
    val scheme = MiuixTheme.colorScheme
    Canvas(Modifier.fillMaxSize().background(LayerColors.card)) {
        val step = 34.dp.toPx()
        val seat = Size(24.dp.toPx(), 20.dp.toPx())
        for (row in 0..(size.height / step).toInt()) for (col in 0..(size.width / step).toInt()) {
            if (col % 4 == 3 || row % 5 == 4) continue
            val good = 0.5f + 0.5f * sin(row * 0.7f + col * 0.45f)
            val taken = (row * 7 + col * 5) % 3 == 0
            val color = when {
                heat -> lerp(Color(0xFFE9A23B), HeatGood, good).copy(alpha = 0.75f)
                taken -> scheme.onSurface.copy(alpha = 0.1f)
                else -> scheme.primary.copy(alpha = 0.32f)
            }
            drawRoundRect(color, Offset(col * step + 14.dp.toPx(), row * step + 14.dp.toPx()), seat, CornerRadius(6.dp.toPx()))
        }
    }
}

@Composable
private fun OldCorner(icon: ImageVector, active: Boolean, onClick: () -> Unit) = Box(
    Modifier.padding(4.dp).size(38.dp).shadow(3.dp, CircleShape).clip(CircleShape).background(if (active) HeatGood else LayerColors.card).clickable(onClick = onClick),
    Alignment.Center,
) { Icon(icon, null, Modifier.size(20.dp), tint = if (active) Color.White else MiuixTheme.colorScheme.onSurfaceVariantSummary) }

@Composable
private fun BookingLines(booked: Boolean, signed: Boolean) {
    val muted = MiuixTheme.colorScheme.onSurfaceVariantSummary
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Default.EventSeat, null, Modifier.size(22.dp), tint = MiuixTheme.colorScheme.primary)
        Column(Modifier.weight(1f)) {
            Text(if (booked) "我的预约 A105" else "A105", fontWeight = FontWeight.SemiBold)
            Text(if (!booked) "三层东 · 靠窗 · 有插座" else if (signed) "三层东 · 已签到" else "三层东 · 待签到", color = muted, style = MiuixTheme.textStyles.footnote1)
        }
        if (booked && !signed) Text("剩余 29:41", color = MiuixTheme.colorScheme.primary, style = MiuixTheme.textStyles.footnote1, fontWeight = FontWeight.SemiBold)
    }
}

/** 现在的样子：卡片带大阴影，按钮单独浮在下面，提交时换字，取消要弹框问一遍。 */
@Composable
private fun OldDock() {
    val scope = rememberCoroutineScope()
    var booked by remember { mutableStateOf(false) }
    var signed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(20.dp)
    fun submit(then: () -> Unit) { scope.launch { busy = true; delay(1400); busy = false; then() } }
    Column(Modifier.fillMaxWidth().padding(12.dp, 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.fillMaxWidth().shadow(6.dp, shape).clip(shape).background(LayerColors.card).padding(16.dp, 14.dp)) { BookingLines(booked, signed) }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!booked || !signed) PillButton(
                if (busy) "提交中…" else if (booked) "签到" else "预约 A105", { submit { if (booked) signed = true else booked = true } },
                Modifier.weight(1.6f), primary = true, enabled = !busy,
            )
            if (booked) PillButton(if (signed) "退座" else "取消预约", { asking = true }, Modifier.weight(1f), danger = true, tonal = true, enabled = !busy)
        }
    }
    RoundDialog(asking, { asking = false }, "取消预约", "取消后座位会放给别人") {
        DialogButtons("取消预约", { asking = false; submit { booked = false; signed = false } }, cancel = "返回", onCancel = { asking = false }, danger = true)
    }
}

/** 新的：内容和按钮合在一张浮卡里，提交在按钮里变形，取消按住才算。 */
@Composable
private fun NewDock() {
    val scope = rememberCoroutineScope()
    var booked by remember { mutableStateOf(false) }
    var signed by remember { mutableStateOf(false) }
    var phase by remember { mutableStateOf(ButtonPhase.Idle) }
    fun submit(then: () -> Unit) {
        scope.launch {
            phase = ButtonPhase.Busy; delay(1600)
            phase = ButtonPhase.Done; delay(1100)
            then(); phase = ButtonPhase.Idle
        }
    }
    Column(
        Modifier.fillMaxWidth().padding(12.dp, 10.dp).floatingSurface(ContinuousRoundedShape(28.dp), elevation = 14.dp)
            .animateContentSize(spring(1f, 420f)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        SoftSwap(booked to signed, align = Alignment.CenterStart) { (b, s) -> BookingLines(b, s) }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!signed) PillButton(
                if (booked) "签到" else "预约 A105", { submit { if (booked) signed = true else booked = true } }, Modifier.weight(1.4f),
                primary = true, phase = phase, busyText = if (booked) "正在签到" else "正在预约", doneText = if (booked) "已签到" else "已预约",
            )
            if (booked) PillButton(
                if (signed) "按住退座" else "按住取消", {
                    LabBanner.show(if (signed) "已退座" else "预约已取消", icon = Icons.Default.CheckCircle)
                    booked = false; signed = false
                },
                Modifier.weight(1f), danger = true, tonal = true, enabled = phase == ButtonPhase.Idle, holdToConfirm = true,
            )
        }
    }
}

// ══════ 浮动工具栏 ══════

private val Photos = listOf(0xFFBFD8FF, 0xFFFFDFE4, 0xFFE6F6E3, 0xFFFFE9D6, 0xFFF1E8FF, 0xFFD6F1F4).map { Color(it) }

/** 多选图片：选中几张，底部那条就有什么。 */
@Composable
internal fun ToolsPage(old: Boolean) {
    val picked = remember { mutableStateListOf<Int>() }
    val all = 18
    val selectAll: () -> Unit = { if (picked.size == all) picked.clear() else { picked.clear(); picked.addAll(0 until all) } }
    val status = "已选 ${picked.size} 项"
    val delete: () -> Unit = {
        val was = picked.toList()
        picked.clear()
        LabBanner.undoable("已删除") { picked.addAll(was) }
    }
    Column(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface)) {
        SmallTopAppBar(if (old) "旧工具栏" else "新工具栏")
        val grid: @Composable () -> Unit = {
            LazyVerticalGrid(
                GridCells.Fixed(3), Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 120.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(all) { i ->
                    val on = i in picked
                    Box(
                        Modifier.aspectRatio(1f).clip(ContinuousRoundedShape(18.dp)).background(Photos[i % Photos.size])
                            .clickable { if (on) picked.remove(i) else picked.add(i) }.padding(8.dp),
                        Alignment.TopEnd,
                    ) { AppCheckbox(on, null) }
                }
            }
        }
        if (old) AppSelectionBarHost(
            picked.isNotEmpty(), status,
            listOf(
                SelectionAction("all", "全选", Icons.Default.SelectAll), SelectionAction("share", "分享", Icons.Default.Share),
                SelectionAction("edit", "改名", Icons.Default.Edit, enabled = picked.size == 1), SelectionAction("delete", "删除", Icons.Default.Delete),
            ),
            { if (it == "all") selectAll() else if (it == "delete") delete() else LabBanner.show("已点按钮") },
            Modifier.fillMaxSize(), grid,
        ) else Box(Modifier.fillMaxSize()) {
            grid()
            // 收起的过程里文字留在最后一次的样子
            var last by remember { mutableStateOf(status) }
            if (picked.isNotEmpty()) last = status
            FloatingTools(
                buildList {
                    add(FloatingTool(Icons.Default.SelectAll, "全选", on = picked.size == all, onClick = selectAll))
                    add(FloatingTool(Icons.Default.Share, "分享", dot = true) { LabBanner.show("已点分享") })
                    if (picked.size == 1) add(FloatingTool(Icons.Default.Edit, "改名") { LabBanner.show("已点改名") })
                    add(FloatingTool(Icons.Default.Delete, "删除", onClick = delete))
                },
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 20.dp), visible = picked.isNotEmpty(), title = last,
            )
        }
    }
}

// ══════ HDR 光 ══════

private const val BRIGHT_TIMES = 1.6f

/** 只有这一页让窗口进 HDR，离开就还回去；平时要的亮度是 1 倍，长按时才要 [BRIGHT_TIMES] 倍。 */
@Composable
internal fun BrightPage() {
    val activity = LocalActivity.current
    val usable = Build.VERSION.SDK_INT >= 35 && activity?.display?.isHdr == true
    val bright = remember(activity) {
        if (!usable) null else BrightLight(BRIGHT_TIMES) { on -> if (Build.VERSION.SDK_INT >= 35) activity?.window?.desiredHdrHeadroom = if (on) BRIGHT_TIMES else 1f }
    }
    DisposableEffect(activity) {
        val window = activity?.window
        val before = window?.colorMode ?: ActivityInfo.COLOR_MODE_DEFAULT
        if (usable && Build.VERSION.SDK_INT >= 35) {
            window?.colorMode = ActivityInfo.COLOR_MODE_HDR
            window?.desiredHdrHeadroom = 1f
        }
        onDispose {
            if (usable && Build.VERSION.SDK_INT >= 35) {
                window?.desiredHdrHeadroom = 0f
                window?.colorMode = before
            }
        }
    }
    // 屏幕此刻真的给了多少倍：太阳底下亮度已经拉满时给不出来
    var given by remember { mutableFloatStateOf(1f) }
    var most by remember { mutableFloatStateOf(1f) }
    if (usable && Build.VERSION.SDK_INT >= 34) LaunchedEffect(activity) {
        while (true) {
            given = activity?.display?.hdrSdrRatio ?: 1f
            most = maxOf(most, given)
            delay(120)
        }
    }
    Column(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface)) {
        SmallTopAppBar("HDR 光")
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(16.dp).navigationBarsPadding().padding(bottom = 48.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Label("按住卡片不放：这张从手指处亮开，边上最亮；拖着靠近别的卡片，只有朝着它的那条边接到光。截图和录屏看不出 HDR")
            Label(
                if (!usable) "这块屏幕或系统不支持，下面两组看起来一样"
                else "屏幕现在给到 ${tenths(given)} 倍，这次最高 ${tenths(most)} 倍；一直是 1 倍，就是系统没给",
            )
            GlowField { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { GlowRow("普通白", "按住不放", "再拖着走", new = true) } }
            CompositionLocalProvider(LocalBrightLight provides bright) {
                GlowField {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        GlowRow("HDR", "按住不放", "再拖着走", new = true)
                        GlowRow("HDR", "挨着的那条边接到光", "松手收回来", new = true, wideFirst = true)
                    }
                }
            }
        }
    }
}

private fun tenths(x: Float) = (kotlin.math.round(x * 10f) / 10f).toString()
