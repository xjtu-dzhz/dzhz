package com.xjtu.toolbox.lab

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.view.FrameMetrics
import android.view.Window
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.nav.rememberZoomOrigin
import com.xjtu.toolbox.nav.zoomOrigin
import com.xjtu.toolbox.ui.components.ContinuousRoundedShape
import com.xjtu.toolbox.ui.components.HoldLens
import com.xjtu.toolbox.ui.components.LayerColors
import com.xjtu.toolbox.ui.components.NewsRow
import com.xjtu.toolbox.ui.components.PillButton
import com.xjtu.toolbox.ui.components.RollText
import com.xjtu.toolbox.ui.components.SoftSwap
import com.xjtu.toolbox.ui.components.StepSwap
import com.xjtu.toolbox.ui.components.rowGroup
import com.xjtu.toolbox.ui.components.speedBlur
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 第四批：数字滚动、模糊转场、放大镜、运动模糊、通知列表，和搜索的取消按钮。 */
@Composable
internal fun BatchFour(go: (AppRoute) -> Unit) = Column(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface)) {
    SmallTopAppBar("第四批")
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(16.dp).navigationBarsPadding().padding(bottom = 64.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Rolls()
        Steps()
        Label("通知列表：旧的一条一张小卡；新的按日期分组，一组一张大卡。点开一条看它怎么变成页面，再返回：旧的字会被竖着拉长，新的只有底板在长")
        Pair("通知列表", { go(AppRoute.TermReport) }, { go(AppRoute.SchoolCalendar) })
        Label("底栏的进出：进去后上面能切三种。新的先往中间收短再沉下去，回来时浮上来、向两边舒展，图标依次跟上")
        New("打开底栏进出", Modifier.fillMaxWidth()) { go(AppRoute.SsActivity) }
        Label("座位图：旧的点一下，座位太小容易点偏；新的按住半秒出放大镜，拖到哪个座位哪个就亮，松手选中")
        Pair("选座位", { go(AppRoute.Jiaocai) }, { go(AppRoute.DegreeProgress) })
        Label("运动模糊：同一个长列表，页面上有开关。也可以让它自己甩一遍，数出开和关各晚了几帧")
        New("打开运动模糊", Modifier.fillMaxWidth()) { go(AppRoute.PaymentCode) }
        Label("搜索的取消按钮：点右上角放大镜。新的和搜索框同一种材质，从它右端分出来，按住会跟手、有光")
        Pair("取消按钮", { go(AppRoute.Schedule) }, { go(AppRoute.Notification) })
    }
}

// ══════ 数字滚动 ══════

@Composable
private fun Rolls() {
    var month by remember { mutableIntStateOf(2023 * 12 + 8) }
    var likes by remember { mutableIntStateOf(98) }
    var percent by remember { mutableIntStateOf(0) }
    var running by remember { mutableStateOf(false) }
    LaunchedEffect(running) {
        while (running) { delay(180); if (percent >= 100) running = false else percent = (percent + 1 + percent % 4).coerceAtMost(100) }
    }
    val lines = listOf("${month / 12}年${month % 12 + 1}月", "$likes 人赞过", if (running) "正在下载 $percent%" else if (percent >= 100) "已完成" else "还没开始")
    Label("数字滚动：旧的整句糊一下；新的只有变了的那几位在滚，换月试试 9 月到 10 月、12 月到 1 月。话变了（开始下载、已完成）才整句换")
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Board("旧文字", Modifier.weight(1f)) { lines.forEach { line -> SoftSwap(line, align = Alignment.CenterStart) { Text(it, fontSize = 20.sp, fontWeight = FontWeight.SemiBold) } } }
        Board("新文字", Modifier.weight(1f)) { lines.forEachIndexed { i, line -> RollText(line, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, rollLast = i != 2) } }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PillButton("上个月", { month-- }, Modifier.weight(1f))
        PillButton("下个月", { month++ }, Modifier.weight(1f))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PillButton("取消赞", { likes-- }, Modifier.weight(1f))
        PillButton("点赞", { likes++ }, Modifier.weight(1f))
        PillButton("下载", { percent = 0; running = true }, Modifier.weight(1f))
    }
}

// ══════ 模糊转场 ══════

private val StepNames = listOf("填写学号", "选择身份", "准备好了")

@Composable
private fun Steps() {
    var step by remember { mutableIntStateOf(0) }
    var forward by remember { mutableStateOf(true) }
    fun to(next: Int) { if (next in StepNames.indices) { forward = next > step; step = next } }
    Label("模糊转场：有先后的步骤用。旧的左右平移；新的这一步糊着退到后面，下一步从近处落下来。在新的那块上右滑，能跟手退回上一步")
    Board("旧步骤") {
        AnimatedContent(step, transitionSpec = {
            val side = if (targetState > initialState) 1 else -1
            slideInHorizontally { it * side } + fadeIn() togetherWith slideOutHorizontally { -it * side } + fadeOut()
        }) { StepBody(it) }
    }
    Board("新步骤") {
        StepSwap(step, Modifier.fillMaxWidth(), forward, previous = (step - 1).takeIf { it >= 0 }, onBack = { to(step - 1) }) { StepBody(it) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PillButton("上一步", { to(step - 1) }, Modifier.weight(1f), enabled = step > 0)
        PillButton("下一步", { to(step + 1) }, Modifier.weight(1f), primary = true, enabled = step < StepNames.lastIndex)
    }
}

@Composable
private fun StepBody(step: Int) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
    Text(StepNames[step], fontSize = 22.sp, fontWeight = FontWeight.Bold)
    when (step) {
        0 -> Text("学号在校园卡正面，共 10 位。", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        1 -> listOf("本科生", "研究生", "教职工").forEach {
            Box(Modifier.fillMaxWidth().clip(ContinuousRoundedShape(18.dp)).background(LayerColors.button).padding(16.dp, 13.dp)) { Text(it) }
        }
        else -> Text("可以开始使用了。以后能在设置里修改身份。", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    }
}

// ══════ 通知列表 ══════

private class Note(val id: Int, val title: String, val from: String, val time: String)

private val Days = listOf(
    "今天" to listOf(
        Note(1, "关于 2026—2027 学年第二学期本科生选课的通知", "教务处", "10:24"),
        Note(2, "图书馆元旦期间开放时间调整", "图书馆", "09:10"),
        Note(3, "校园网核心设备升级，今晚 23:00 起短时中断", "网络信息中心", "08:02"),
    ),
    "昨天" to listOf(Note(4, "寒假留校住宿登记开始", "学生处", "16:40"), Note(5, "研究生学位论文预答辩安排及材料提交要求说明", "研究生院", "11:15")),
    "12月20日" to List(8) { Note(6 + it, listOf("期末考试考场安排已公布", "体育馆维修期间场地预约调整", "关于做好冬季安全工作的提醒", "大学英语四级考试准考证打印")[it % 4], listOf("教务处", "体育中心", "保卫处", "教务处")[it % 4], "14:0$it") },
)

/** 点开的那一条，页面里用同一个标题。 */
private var openedNote = Days[0].second[0]

@Composable
internal fun NotesPage(old: Boolean, go: (AppRoute) -> Unit) {
    val read = remember { mutableStateListOf(3, 5, 7, 8, 9, 10) }
    fun open(note: Note, route: AppRoute) { openedNote = note; if (note.id !in read) read += note.id; go(route) }
    Column(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface)) {
        SmallTopAppBar(if (old) "旧通知列表" else "新通知列表")
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 48.dp), verticalArrangement = Arrangement.spacedBy(if (old) 10.dp else 0.dp)) {
            if (old) items(Days.flatMap { day -> day.second.map { day.first to it } }, key = { it.second.id }) { (day, note) -> OldNote(note, day) { open(note, AppRoute.Agent) } }
            else Days.forEach { (day, notes) ->
                rowGroup(day, notes, { it.id }) { note, shape ->
                    val origin = rememberZoomOrigin(shape, fill = LayerColors.card)
                    NewsRow(note.title, "${note.from} · ${note.time}", { origin.open(AppRoute.Zyxf) { open(note, AppRoute.Zyxf) } }, Modifier.zoomOrigin(origin), unread = note.id !in read)
                }
            }
        }
    }
}

/** 盒子现在的样子；点开时把录下的画面拉到窗口那么大（以前的做法）。 */
@Composable
private fun OldNote(note: Note, day: String, open: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    val picture = rememberGraphicsLayer()
    val origin = rememberZoomOrigin(shape, face = { m ->
        Canvas(m) { if (picture.size.width > 0) scale(size.width / picture.size.width, size.height / picture.size.height, Offset.Zero) { drawLayer(picture) } }
    })
    Column(
        Modifier.zoomOrigin(origin).drawWithContent { picture.record { this@drawWithContent.drawContent() }; drawLayer(picture) }
            .fillMaxWidth().clip(shape).background(LayerColors.card).clickable { origin.open(AppRoute.Agent) { open() } }.padding(16.dp),
        Arrangement.spacedBy(8.dp),
    ) {
        Text(note.title, maxLines = 2)
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            for (t in listOf(note.from, day)) Text(t, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
        }
    }
}

@Composable
internal fun NotePage() = Column(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface)) {
    val note = remember { openedNote }
    SmallTopAppBar("通知")
    Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp), Arrangement.spacedBy(14.dp)) {
        Text(note.title, fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold)
        Text("${note.from} · ${note.time}", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        repeat(6) { Text("这里是通知正文。返回时往右滑，看这一页怎么收回到刚才那一条。", lineHeight = 26.sp) }
    }
}

// ══════ 座位图放大镜 ══════

private const val SeatCols = 24

@Composable
internal fun SeatLensPage(old: Boolean) {
    var pick by remember { mutableIntStateOf(-1) }
    var aim by remember { mutableIntStateOf(-1) }
    val touch = LocalHapticFeedback.current
    val density = LocalDensity.current
    val colors = MiuixTheme.colorScheme
    val measurer = rememberTextMeasurer()
    val card = LayerColors.card
    var wide by remember { mutableIntStateOf(1) }
    fun name(i: Int) = "${'A' + i / SeatCols / 6}${(i / SeatCols % 6 * SeatCols + i % SeatCols + 1).toString().padStart(3, '0')}"
    fun taken(i: Int) = (i * 7 + i / 5) % 3 == 0
    // 隔开的走道不是座位；落在旁边就算最近的那个空座
    fun at(p: Offset): Int {
        val step = wide / (SeatCols + 1f)
        var best = -1
        var near = step * 2.2f
        val rows = (with(density) { 460.dp.toPx() } / step).toInt()
        for (i in 0 until rows * SeatCols) {
            if (taken(i) || i % SeatCols % 7 == 6 || i / SeatCols % 5 == 4) continue
            val far = (Offset((i % SeatCols + 1) * step, (i / SeatCols + 0.8f) * step) - p).getDistance()
            if (far < near) { near = far; best = i }
        }
        return best
    }
    val map: @Composable () -> Unit = {
        Canvas(Modifier.fillMaxWidth().height(460.dp).then(if (old) Modifier.pointerInput(Unit) { detectTapGestures { pick = at(it) } } else Modifier)) {
            wide = size.width.toInt()
            val step = size.width / (SeatCols + 1f)
            val seat = Size(step * 0.78f, step * 0.7f)
            for (i in 0 until (size.height / step).toInt() * SeatCols) {
                if (i % SeatCols % 7 == 6 || i / SeatCols % 5 == 4) continue
                val c = Offset((i % SeatCols + 1) * step, (i / SeatCols + 0.8f) * step)
                val on = i == if (aim >= 0) aim else pick
                val big = if (on) 1.18f else 1f
                drawRoundRect(
                    if (on) colors.primary else if (taken(i)) colors.onSurface.copy(alpha = 0.1f) else colors.primary.copy(alpha = 0.3f),
                    c - Offset(seat.width * big / 2f, seat.height * big / 2f), seat * big, CornerRadius(step * 0.2f),
                )
                if (!taken(i)) {
                    val label = measurer.measure(name(i).drop(1), TextStyle(fontSize = 4.5.sp, fontWeight = FontWeight.Medium))
                    drawText(label, if (on) colors.onPrimary else colors.onSurface.copy(alpha = 0.75f), c - Offset(label.size.width / 2f, label.size.height / 2f))
                }
            }
        }
    }
    Column(Modifier.fillMaxSize().background(colors.surface)) {
        SmallTopAppBar(if (old) "旧选座位" else "新选座位")
        Column(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp)) {
            Label(if (old) "点一个蓝色的空座" else "按住不放，拖着找，松手选中。拖到最上面时，放大镜会让到旁边")
            val shape = ContinuousRoundedShape(24.dp)
            if (old) Box(Modifier.clip(shape).background(card)) { map() }
            else HoldLens(
                onMove = { val now = at(it); if (now != aim) { aim = now; if (now >= 0) touch.performHapticFeedback(HapticFeedbackType.SegmentTick) } },
                onPick = { if (aim >= 0) pick = aim; aim = -1 }, onCancel = { aim = -1 }, zoom = 2.4f,
            ) { Box(Modifier.clip(shape).background(card)) { map() } }
            Row(Modifier.fillMaxWidth().clip(shape).background(card).padding(20.dp, 16.dp), verticalAlignment = Alignment.CenterVertically) {
                val shown = if (aim >= 0) aim else pick
                RollText(if (shown < 0) "还没选座位" else name(shown), Modifier.weight(1f), fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                SoftSwap(aim >= 0) { if (it) Text("松手选中", color = colors.primary) else Spacer(Modifier) }
            }
        }
    }
}

// ══════ 运动模糊 ══════

private class Frames(val drawn: Int, val late: Int, val slow: Float)

@Composable
internal fun SpeedPage() {
    var on by remember { mutableStateOf(true) }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf("还没测") }
    val counter = rememberFrameCounter()
    val fast = with(LocalDensity.current) { 7000.dp.toPx() }
    fun measure() = scope.launch {
        busy = true
        val was = on
        val found = listOf(false, true).map { blur ->
            on = blur
            list.scrollToItem(0)
            delay(500)
            counter.start()
            repeat(3) { list.fling(fast); list.fling(-fast) }
            counter.stop()
        }
        on = was
        busy = false
        result = found.zip(listOf("关", "开")).joinToString("\n") { (f, name) -> "$name：画了 ${f.drawn} 帧，晚了 ${f.late} 帧，平均 ${"%.1f".format(f.slow)} 毫秒" }
    }
    Column(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface)) {
        SmallTopAppBar("运动模糊")
        Column(Modifier.padding(16.dp, 0.dp), Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PillButton(if (on) "模糊：开" else "模糊：关", { on = !on }, Modifier.weight(1f), primary = on, enabled = !busy)
                PillButton(if (busy) "正在测" else "自己甩一遍", { measure() }, Modifier.weight(1f), enabled = !busy)
            }
            Text(result, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
        }
        LazyColumn(
            Modifier.fillMaxSize().speedBlur(list, enabled = on), list, contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 48.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(400) { i ->
                Row(Modifier.fillMaxWidth().clip(ContinuousRoundedShape(20.dp)).background(LayerColors.card).padding(18.dp, 14.dp), Arrangement.SpaceBetween) {
                    Text(listOf("梧桐苑餐厅", "康桥苑超市", "校车", "图书馆打印", "浴室", "电费充值")[i % 6], fontWeight = FontWeight.Medium)
                    Text("-${3 + i * 7 % 23}.${i % 10}0", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
            }
        }
    }
}

/** 甩一下：从这个速度（像素/秒）慢下来，和手指甩出去的差不多。 */
private suspend fun LazyListState.fling(speed: Float) = scroll {
    var last = 0f
    AnimationState(0f, speed).animateDecay(exponentialDecay(1.4f)) { scrollBy(value - last); last = value }
}

/** 用系统的逐帧耗时来数，包括显卡那一段：比界面线程自己数的准。 */
private class FrameCounter {
    var window: Window? = null
    private val times = ArrayList<Long>()
    private var late = 0
    private val listener = Window.OnFrameMetricsAvailableListener { _, m, _ ->
        val whole = m.getMetric(FrameMetrics.TOTAL_DURATION)
        times += whole
        if (whole > m.getMetric(FrameMetrics.DEADLINE)) late++
    }

    fun start() { times.clear(); late = 0; window?.addOnFrameMetricsAvailableListener(listener, Handler(Looper.getMainLooper())) }

    fun stop(): Frames {
        window?.removeOnFrameMetricsAvailableListener(listener)
        return Frames(times.size, late, if (times.isEmpty()) 0f else times.average().toFloat() / 1e6f)
    }
}

@Composable
private fun rememberFrameCounter(): FrameCounter {
    val activity = LocalContext.current as? Activity
    return remember { FrameCounter() }.also { it.window = activity?.window }
}

@Composable
private fun Board(name: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) = Column(
    modifier.fillMaxWidth().clip(ContinuousRoundedShape(22.dp)).background(LayerColors.card).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
) {
    Text(name, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
    content()
}
