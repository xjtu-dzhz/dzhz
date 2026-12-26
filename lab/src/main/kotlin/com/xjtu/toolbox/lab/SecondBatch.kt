package com.xjtu.toolbox.lab

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Security
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.ui.components.AppPullToRefresh
import com.xjtu.toolbox.ui.components.AppToastState
import com.xjtu.toolbox.ui.components.ArrowPreference
import com.xjtu.toolbox.ui.components.ButtonPhase
import com.xjtu.toolbox.ui.components.ChartPoint
import com.xjtu.toolbox.ui.components.ContinuousRoundedShape
import com.xjtu.toolbox.ui.components.CouiSettingsCard
import com.xjtu.toolbox.ui.components.DropRefresh
import com.xjtu.toolbox.ui.components.InputCard
import com.xjtu.toolbox.ui.components.LayerColors
import com.xjtu.toolbox.ui.components.LetterIndex
import com.xjtu.toolbox.ui.components.LetterKeys
import com.xjtu.toolbox.ui.components.PillButton
import com.xjtu.toolbox.ui.components.SilkLight
import com.xjtu.toolbox.ui.components.SilkPalettes
import com.xjtu.toolbox.ui.components.SkeletonBlock
import com.xjtu.toolbox.ui.components.SoftAppear
import com.xjtu.toolbox.ui.components.SoftSwap
import com.xjtu.toolbox.ui.components.StretchHeader
import com.xjtu.toolbox.ui.components.SwipeAction
import com.xjtu.toolbox.ui.components.SwipeActionRow
import com.xjtu.toolbox.ui.components.SwipeRow
import com.xjtu.toolbox.ui.components.SwipeSpec
import com.xjtu.toolbox.ui.components.SwitchPreference
import com.xjtu.toolbox.ui.components.TouchChart
import com.xjtu.toolbox.ui.components.rememberStretchHeaderState
import com.xjtu.toolbox.ui.components.rememberSwipeRowsState
import com.xjtu.toolbox.ui.components.stretchesHeader
import com.xjtu.toolbox.ui.effect.PrivacyKind
import com.xjtu.toolbox.ui.effect.PrivacyVeilPrefs
import com.xjtu.toolbox.ui.effect.PrivateContent
import com.xjtu.toolbox.ui.overlay.DialogButtons
import com.xjtu.toolbox.ui.overlay.RoundDialog
import com.xjtu.toolbox.ui.overlay.BannerState
import com.xjtu.toolbox.ui.theme.LocalIsDarkTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.SinkFeedback

internal val LabBanner = BannerState()
internal val LabToast = AppToastState()

/** 第二批控件。每段先旧后新，标题写清楚看哪里。 */
@Composable
internal fun SecondBatch(go: (AppRoute) -> Unit) {
    var asking by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface)) {
        SmallTopAppBar("第二批")
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(16.dp).navigationBarsPadding().padding(bottom = 64.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ThirdBatch(go)
            Label("单独的页：点进去试")
            Pages("下拉刷新", { go(AppRoute.SchoolLinks) }, { go(AppRoute.Feedback) })
            Pages("弹性头图", { go(AppRoute.Accounts) }, { go(AppRoute.Faculty) })
            New("左滑操作（旧、新在同一页）", Modifier.fillMaxWidth()) { go(AppRoute.Inbox) }
            New("新字母索引（以前没有）", Modifier.fillMaxWidth()) { go(AppRoute.Games) }
            Inputs()
            Submits()
            Holds { asking = true }
            Messages()
            Swaps()
            SettingRows()
            Charts()
        }
    }
    RoundDialog(asking, { asking = false }, "清空记录", "删除后无法恢复") {
        DialogButtons("清空", { asking = false }, cancel = "取消", onCancel = { asking = false }, danger = true)
    }
}

@Composable
private fun Pages(name: String, old: () -> Unit, new: () -> Unit) = Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    PillButton("旧$name", old, Modifier.weight(1f))
    New("新$name", Modifier.weight(1f), new)
}

@Composable
private fun Inputs() {
    Label("输入框：点进去看上沿的光。密码填少于 6 位再点“检查”，会晃一下；眼睛点一下是睁开、合上")
    var old by remember { mutableStateOf("") }
    TextField(old, { old = it }, Modifier.fillMaxWidth(), label = "旧输入框")
    var name by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf<String?>(null) }
    InputCard(name, { name = it }, title = "新输入框", placeholder = "最多 12 个字", maxCount = 12)
    InputCard(secret, { secret = it; wrong = null }, title = "密码", placeholder = "至少 6 位", password = true, error = wrong)
    PillButton("检查", { wrong = if (secret.length < 6) "密码至少 6 位" else null }, Modifier.fillMaxWidth())
}

@Composable
private fun Submits() {
    val scope = rememberCoroutineScope()
    Label("提交按钮：旧的点完整块换成进度条；新的宽度不变，提交时一道光扫过整颗按钮，完成时光从中间绽开")
    var running by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth().height(52.dp), Alignment.Center) {
        if (running) LinearProgressIndicator(Modifier.fillMaxWidth()) else OldPrimary("旧提交") { running = true; scope.launch { delay(2000); running = false } }
    }
    var slow by remember { mutableStateOf(ButtonPhase.Idle) }
    PillButton("新提交（要等 2 秒）", {
        scope.launch { slow = ButtonPhase.Busy; delay(2000); slow = ButtonPhase.Done; delay(1300); slow = ButtonPhase.Idle }
    }, Modifier.fillMaxWidth(), primary = true, phase = slow, doneText = "已提交")
    var part by remember { mutableFloatStateOf(0f) }
    var loading by remember { mutableStateOf(ButtonPhase.Idle) }
    PillButton("新下载（有进度）", {
        scope.launch {
            loading = ButtonPhase.Busy
            for (i in 0..100) { part = i / 100f; delay(22) }
            loading = ButtonPhase.Done; delay(1300); loading = ButtonPhase.Idle; part = 0f
        }
    }, Modifier.fillMaxWidth(), primary = true, phase = loading, progress = { part }, busyText = "正在下载", doneText = "已下载")
    var quick by remember { mutableStateOf(ButtonPhase.Idle) }
    PillButton("新提交（很快就好，不闪加载）", {
        scope.launch { quick = ButtonPhase.Busy; delay(110); quick = ButtonPhase.Done; delay(1000); quick = ButtonPhase.Idle }
    }, Modifier.fillMaxWidth(), phase = quick, doneText = "已提交")
}

@Composable
private fun Holds(ask: () -> Unit) {
    Label("无法撤销的操作：旧的弹框问一遍；新的按住从左填满才执行，提前松手退回")
    OldPrimary("旧清空记录", ask)
    PillButton("按住清空记录", { LabBanner.show("记录已清空", icon = Icons.Default.CheckCircle) }, Modifier.fillMaxWidth(), danger = true, holdToConfirm = true)
    PillButton("按住取消预约", { LabBanner.show("预约已取消", icon = Icons.Default.CheckCircle) }, Modifier.fillMaxWidth(), holdToConfirm = true)
}

@Composable
private fun Messages() {
    val scope = rememberCoroutineScope()
    var seq by remember { mutableIntStateOf(0) }
    Label("消息条：新的从顶上来。按住会停住不走，往上甩掉；连着点会原地换字")
    OldPrimary("旧提示") { scope.launch { LabToast.show("已保存到下载") } }
    PillButton("新提示", { LabBanner.show(listOf("已保存到下载", "已复制", "座位预约成功")[seq++ % 3], icon = Icons.Default.CheckCircle) }, Modifier.fillMaxWidth())
    PillButton("新提示（两行）", { LabBanner.show("成绩单已生成", "保存在“下载”里，共 3 页", Icons.Default.Download) }, Modifier.fillMaxWidth())
}

@Composable
private fun Swaps() {
    LaunchedEffect(Unit) { PrivacyVeilPrefs.setHides(PrivacyKind.AMOUNTS, true) }
    Label("内容变换：旧的直接换掉；新的旧字糊着让开，新字由糊变清")
    var i by remember { mutableIntStateOf(0) }
    val words = listOf("未连接", "正在连接", "已连接校园网")
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Panel("旧", Modifier.weight(1f)) { Text(words[i % 3], style = MiuixTheme.textStyles.title4) }
        Panel("新", Modifier.weight(1f)) { SoftSwap(words[i % 3], align = Alignment.CenterStart) { Text(it, style = MiuixTheme.textStyles.title4) } }
    }
    PillButton("换一句", { i++ }, Modifier.fillMaxWidth())
    var ready by remember { mutableStateOf(true) }
    LaunchedEffect(ready) { if (!ready) { delay(1500); ready = true } }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Panel("旧加载", Modifier.weight(1f).height(128.dp)) { if (ready) Loaded() else Bones() }
        Panel("新加载", Modifier.weight(1f).height(128.dp)) { SoftSwap(ready, align = Alignment.TopStart, blur = 10.dp) { if (it) Loaded() else Bones() } }
    }
    PillButton("重新加载", { ready = false }, Modifier.fillMaxWidth())
    var more by remember { mutableStateOf(false) }
    PillButton(if (more) "收起一条" else "多出一条", { more = !more }, Modifier.fillMaxWidth())
    SoftAppear(more) { Item("新出现：由糊变清，同时把下面的内容推开") }
    Label("敏感内容：点颗粒揭开。新的数字会同时对上焦。切到别的应用再回来会遮回去")
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Panel("旧", Modifier.weight(1f)) { PrivateContent(PrivacyKind.AMOUNTS, "余额", soften = false) { Balance() } }
        Panel("新", Modifier.weight(1f)) { PrivateContent(PrivacyKind.AMOUNTS, "余额") { Balance() } }
    }
}

@Composable
private fun Balance() = Text("¥ 128.50", style = MiuixTheme.textStyles.title2, fontWeight = FontWeight.SemiBold)

@Composable
private fun Loaded() = Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Text("高等数学", fontWeight = FontWeight.Medium)
    Text("主楼 B-203", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
}

@Composable
private fun Bones() = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    SkeletonBlock(Modifier.fillMaxWidth(0.7f).height(18.dp))
    SkeletonBlock(Modifier.fillMaxWidth(0.5f).height(16.dp))
}

@Composable
private fun Panel(name: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) = Column(
    modifier.clip(ContinuousRoundedShape(22.dp)).background(LayerColors.card).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
) {
    Text(name, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
    content()
}

@Composable
private fun SettingRows() {
    Label("设置行：旧的只缩小一点、不变色；新的这一行变暗，不下沉，轻点也看得见")
    CouiSettingsCard { for (name in listOf("旧·外观", "旧·通知", "旧·隐私")) OldRow(name) }
    CouiSettingsCard { Rows("新·") }
}

/** 最初的设置行：按下只有 MIUIX 的下沉。 */
@Composable
private fun OldRow(name: String) = Box(
    Modifier.fillMaxWidth().clickable(remember { MutableInteractionSource() }, SinkFeedback()) {}.padding(16.dp, 18.dp),
) { Text(name, fontWeight = FontWeight.Medium) }

@Composable
private fun Rows(name: String) {
    var on by remember { mutableStateOf(true) }
    ArrowPreference("${name}外观", {}, summary = "主题、壁纸和图标", startAction = { RowIcon(Icons.Default.Palette) })
    SwitchPreference("${name}通知", on, { on = it }, startAction = { RowIcon(Icons.Default.Notifications) })
    ArrowPreference("${name}隐私", {}, startAction = { RowIcon(Icons.Default.Security) })
}

@Composable
private fun RowIcon(icon: androidx.compose.ui.graphics.vector.ImageVector) =
    Icon(icon, null, Modifier.padding(end = 16.dp).size(24.dp), tint = MiuixTheme.colorScheme.primary)

private val Terms = listOf("大一上" to 3.42f, "大一下" to 3.61f, "大二上" to 3.55f, "大二下" to 3.78f, "大三上" to 3.71f, "大三下" to 3.9f)
    .map { (name, value) -> ChartPoint(name, value) }
private val Months = listOf(612f, 580f, 0f, 743f, 698f, 655f, 720f, 401f, 96f, 688f, 764f, 590f).mapIndexed { i, v -> ChartPoint("${i + 1}月", v) }

@Composable
private fun Charts() {
    Label("图表：旧的只能看；新的按住或横着划，数字在标题那行滚动，竖着滑照常滚动页面")
    val line = MiuixTheme.colorScheme.primary
    Panel("旧绩点走势") {
        Canvas(Modifier.fillMaxWidth().height(34.dp)) {
            val low = Terms.minOf { it.value }
            val high = Terms.maxOf { it.value }
            val at = Terms.mapIndexed { i, p -> Offset(10f + (size.width - 20f) * i / (Terms.size - 1), 10f + (size.height - 20f) * (1f - (p.value - low) / (high - low))) }
            drawPath(Path().apply { moveTo(at[0].x, at[0].y); at.drop(1).forEach { lineTo(it.x, it.y) } }, line.copy(alpha = 0.55f), style = Stroke(2.dp.toPx()))
            at.forEach { drawCircle(line, 2.5.dp.toPx(), it) }
        }
    }
    ChartCard { TouchChart("绩点走势", "最近 3.90", Terms, { "%.2f".format(it) }) }
    ChartCard { TouchChart("月度消费", "月均 ¥605", Months, { "¥%.0f".format(it) }, bars = true) }
}

@Composable
private fun ChartCard(content: @Composable () -> Unit) =
    Box(Modifier.fillMaxWidth().clip(ContinuousRoundedShape(24.dp)).background(LayerColors.card).padding(18.dp)) { content() }

private val SwipeNotes = listOf("往左滑一点：按钮长出来", "一直滑到底再松手：直接执行第一个", "滑开一行再去滑另一行：前一行自己收回", "往右滑：不归这一行，是整页返回", "滚动列表：滑开的行收回")

@Composable
internal fun SwipePage() {
    val rows = remember { mutableStateListOf<String>().apply { addAll(SwipeNotes + List(6) { "待办 ${it + 1}" }) } }
    val state = rememberSwipeRowsState()
    val read = MiuixTheme.colorScheme.primary
    Column(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface)) {
        SmallTopAppBar("左滑操作")
        LazyColumn(contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 64.dp)) {
            item { Label("旧左滑：拖过线松手就执行，看不到有哪些操作") }
            item {
                Column(Modifier.clip(RoundedCornerShape(16.dp)).background(LayerColors.card)) {
                    repeat(2) { i ->
                        SwipeActionRow(SwipeSpec("已读", Icons.Default.DoneAll, read, removesRow = false) { LabBanner.show("已标为已读") }, null) {
                            Box(Modifier.fillMaxWidth().background(LayerColors.card).padding(18.dp)) { Text("旧消息 ${i + 1}") }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(20.dp)); Label("新左滑") }
            itemsIndexed(rows, key = { _, row -> row }) { i, row ->
                val top = if (i == 0) 24.dp else 0.dp
                val bottom = if (i == rows.lastIndex) 24.dp else 0.dp
                Box(Modifier.animateItem().clip(RoundedCornerShape(top, top, bottom, bottom))) {
                    SwipeRow(
                        listOf(
                            SwipeAction("删除", Icons.Default.Delete, danger = true) {
                                rows.remove(row)
                                LabBanner.undoable("已删除") { if (row !in rows) rows.add(i.coerceAtMost(rows.size), row) }
                            },
                            SwipeAction("推迟", Icons.Default.Schedule) { LabBanner.show("已推迟到明天") },
                        ),
                        state,
                    ) { Text(row, Modifier.fillMaxWidth().padding(20.dp)) }
                }
            }
        }
    }
}

@Composable
internal fun RefreshPage(old: Boolean) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var times by remember { mutableIntStateOf(0) }
    val refresh: () -> Unit = { busy = true; scope.launch { delay(1800); times++; busy = false } }
    val notes = if (old) listOf("旧刷新：MIUIX 的圈", "往下拉，和新的比") else
        listOf("慢慢往下拉：圆钮从顶上出来，弧随手指画满", "快快一拽：圆钮被拉长一点，再弹回来", "弧画满就是够了，轻震一下", "不松手往回推：弧退回去，不刷新", "松手：弧转着，内容照常能滚", "好了以后：弧合拢，写成对勾，收回顶上")
    val list: @Composable () -> Unit = {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 64.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { Item("刷新过 $times 次", old) }
            items(notes + List(14) { "第 ${it + 1} 行" }) { Item(it, old) }
        }
    }
    Column(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface)) {
        SmallTopAppBar(if (old) "旧下拉刷新" else "新下拉刷新")
        if (old) AppPullToRefresh(busy, refresh, content = list) else DropRefresh(busy, refresh, content = list)
    }
}

@Composable
internal fun HeaderPage(old: Boolean) {
    val list = rememberLazyListState()
    val state = rememberStretchHeaderState(list)
    val dark = LocalIsDarkTheme.current
    val ink = if (dark) Color.White else Color(0xFF10131C)
    val palette = if (dark) SilkPalettes.Dusk else SilkPalettes.Dawn
    val notes = if (old) listOf("旧头图：下拉时不动，上滑时一起走") else
        listOf("到顶继续往下拉：头图从上沿放大，补满空出来的地方", "往上滑：头图走得慢半拍", "头图快滚完：顶栏标题才浮出来", "首页的头图已经会放大，这里多了后两样")
    val bar = with(LocalDensity.current) { 100.dp.toPx() }
    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface)) {
        LazyColumn(Modifier.fillMaxSize().then(if (old) Modifier else Modifier.stretchesHeader(state)), list) {
            item {
                if (old) Box(Modifier.fillMaxWidth().height(260.dp)) { SilkLight(palette); HeaderText(ink) }
                else StretchHeader(state, 260.dp, overlay = { HeaderText(ink) }) { SilkLight(palette) }
            }
            items(notes + List(16) { "第 ${it + 1} 行" }) {
                Box(Modifier.fillMaxWidth().background(MiuixTheme.colorScheme.surface).padding(16.dp, 6.dp)) { Item(it, old) }
            }
        }
        if (!old) Box(Modifier.fillMaxWidth().graphicsLayer { alpha = state.titleProgress(bar) }.background(MiuixTheme.colorScheme.surface).statusBarsPadding().height(52.dp), Alignment.Center) {
            Text("校园卡", fontWeight = FontWeight.Medium, style = MiuixTheme.textStyles.title4)
        }
    }
}

@Composable
private fun HeaderText(ink: Color) = Box(Modifier.fillMaxSize().padding(24.dp), Alignment.BottomStart) {
    Column {
        Text("校园卡", color = ink, style = MiuixTheme.textStyles.title1, fontWeight = FontWeight.SemiBold)
        Text("余额 128.50", color = ink.copy(alpha = 0.7f))
    }
}

private val Names = mapOf(
    "B" to listOf("白老师", "毕老师"), "C" to listOf("陈老师", "程老师", "崔老师"), "D" to listOf("邓老师", "董老师"), "G" to listOf("高老师", "郭老师"),
    "H" to listOf("韩老师", "何老师", "黄老师"), "L" to listOf("李老师", "林老师", "刘老师", "罗老师"), "M" to listOf("马老师"),
    "S" to listOf("宋老师", "孙老师"), "T" to listOf("唐老师"), "W" to listOf("王老师", "魏老师", "吴老师"), "X" to listOf("谢老师", "徐老师"),
    "Y" to listOf("杨老师", "于老师"), "Z" to listOf("张老师", "赵老师", "郑老师", "周老师"),
)

@Composable
internal fun LettersPage() {
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val rows = remember { LetterKeys.filter { it in Names }.flatMap { key -> listOf(key to "") + Names.getValue(key).map { key to it } } }
    val current by remember { derivedStateOf { rows.getOrNull(list.firstVisibleItemIndex)?.first } }
    Column(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface)) {
        SmallTopAppBar("新字母索引")
        Box(Modifier.padding(horizontal = 16.dp)) { Label("按住右边上下滑。淡的字母下面没人，会跳到最近的；手指附近的字母像水波一样让开") }
        Box(Modifier.fillMaxSize().navigationBarsPadding()) {
            LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(16.dp, 8.dp, 36.dp, 320.dp)) {
                items(rows) { (key, name) ->
                    if (name.isEmpty()) Text(key, Modifier.padding(8.dp, 14.dp, 0.dp, 6.dp), color = MiuixTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                    else Box(Modifier.padding(vertical = 3.dp)) { Item(name) }
                }
            }
            LetterIndex(Names.keys, current, { key -> scope.launch { list.scrollToItem(rows.indexOfFirst { it.first == key }) } }, Modifier.align(Alignment.CenterEnd).padding(vertical = 24.dp))
        }
    }
}
