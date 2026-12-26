package com.xjtu.toolbox.lab

import android.app.DatePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.lab.old.OldDatePickerDialog
import com.xjtu.toolbox.lab.old.SearchField as OldSearchField
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.ui.components.AppColorPicker
import com.xjtu.toolbox.ui.components.AppDatePickerDialog
import com.xjtu.toolbox.ui.components.AppRadio
import com.xjtu.toolbox.ui.components.AppSearchBar
import com.xjtu.toolbox.ui.components.ColorField
import com.xjtu.toolbox.ui.components.ContinuousRoundedShape
import com.xjtu.toolbox.ui.components.DismissibleTipBanner
import com.xjtu.toolbox.ui.components.LayerColors
import com.xjtu.toolbox.ui.components.LineEnd
import com.xjtu.toolbox.ui.components.LinearProgressIndicator
import com.xjtu.toolbox.ui.components.PillButton
import com.xjtu.toolbox.ui.components.ProgressLine
import com.xjtu.toolbox.ui.components.SearchField
import com.xjtu.toolbox.ui.components.TipCard
import kotlinx.coroutines.delay
import kotlinx.datetime.LocalDate
import kotlinx.datetime.number
import top.yukonga.miuix.kmp.basic.RadioButton
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 第三批：盒子一直在用、从没换过的几样。每样先旧后新。 */
@Composable
internal fun BatchThree(go: (AppRoute) -> Unit) = Column(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface)) {
    SmallTopAppBar("第三批")
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(16.dp).navigationBarsPadding().imePadding().padding(bottom = 64.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Searches(go)
        Dates()
        Lines()
        Radios()
        Tips()
        Colors()
    }
}

@Composable
private fun Searches(go: (AppRoute) -> Unit) {
    var text by remember { mutableStateOf("") }
    Label("搜索框：新的是一条实底胶囊，没有描边，平时没有影子；点进去才浮起来，图标变深。按住会跟手")
    AppSearchBar(text, { text = it }, "旧搜索框（盒子现在的）")
    OldSearchField(text, { text = it }, label = "上一版（学辅那条）")
    SearchField(text, { text = it }, label = "新搜索框", onSearch = { LabBanner.show("搜索 $it") })
    Label("首页搜索：点右上角放大镜。新的是那颗圆钮自己拉开成搜索框，取消时原路缩回去；快点几下、拉到一半就取消也试试")
    Pair("首页搜索", { go(AppRoute.Schedule) }, { go(AppRoute.Notification) })
}

private enum class Picking { None, System, Previous, New }

@Composable
private fun Dates() {
    var picking by remember { mutableStateOf(Picking.None) }
    var date by remember { mutableStateOf(LocalDate(2026, 12, 17)) }
    val close = { picking = Picking.None }
    val done = { it: LocalDate -> date = it; picking = Picking.None }
    val from = LocalDate(2026, 1, 1)
    val to = LocalDate(2028, 12, 31)
    Label("选日期：新的上面用大字写着选了哪天。换一天，圆会流过去；点年月退远一步，直接挑月份。现在是 ${date.month.number}月${date.day}日")
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PillButton("系统的", { picking = Picking.System }, Modifier.weight(1f))
        PillButton("上一版", { picking = Picking.Previous }, Modifier.weight(1f))
    }
    PillButton("新选日期", { picking = Picking.New }, Modifier.fillMaxWidth(), primary = true)
    val context = LocalContext.current
    LaunchedEffect(picking) {
        if (picking == Picking.System) DatePickerDialog(context, { _, y, m, d -> date = LocalDate(y, m + 1, d) }, date.year, date.month.number - 1, date.day)
            .apply { setOnDismissListener { close() } }.show()
    }
    OldDatePickerDialog(picking == Picking.Previous, "截止日期", date, from, to, close, done)
    AppDatePickerDialog(picking == Picking.New, "截止日期", date, from, to, close, done)
}

private enum class Load { Idle, Waiting, Going, Paused, Done }

@Composable
private fun Lines() {
    var state by remember { mutableStateOf(Load.Idle) }
    var at by remember { mutableIntStateOf(0) }
    LaunchedEffect(state) {
        if (state == Load.Waiting) { delay(2600); state = Load.Going }
        while (state == Load.Going) {
            delay(260)
            at = (at + listOf(1, 3, 6, 2)[at % 4]).coerceAtMost(100)
            if (at == 100) state = Load.Done
        }
    }
    val progress = when (state) { Load.Idle, Load.Waiting -> null; else -> at / 100f }
    Label("长条进度：开头不知道多大，来回走；知道以后接着长。下载时隔一会儿滑过一道光，暂停变灰。走满后两头往中间收，折成一个对勾：上面那条随后连高度一起收起，下面那条停在对勾上")
    Block("旧进度条") { LinearProgressIndicator(progress = if (state == Load.Idle) 0f else progress) }
    Block("新进度条") {
        ProgressLine(if (state == Load.Idle) 0f else progress, flowing = state == Load.Going, paused = state == Load.Paused, whenDone = LineEnd.Leave)
        Text(
            when (state) { Load.Idle -> "还没开始"; Load.Waiting -> "正在准备"; Load.Going -> "正在下载 $at%"; Load.Paused -> "已暂停 $at%"; Load.Done -> "已完成" },
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1,
        )
    }
    Block("新进度条·停在对勾") { ProgressLine(if (state == Load.Idle) 0f else progress, flowing = state == Load.Going, paused = state == Load.Paused, whenDone = LineEnd.Tick) }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PillButton(if (state == Load.Idle || state == Load.Done) "开始下载" else "重新开始", { at = 0; state = Load.Waiting }, Modifier.weight(1f), primary = true)
        PillButton(
            if (state == Load.Paused) "继续" else "暂停", { state = if (state == Load.Paused) Load.Going else Load.Paused },
            Modifier.weight(1f), enabled = state == Load.Going || state == Load.Paused,
        )
    }
}

@Composable
private fun Radios() {
    val names = listOf("中文成绩单", "英文成绩单", "学籍证明")
    Label("单选：新的选中时变成实心圆、中间长出白点")
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        var old by remember { mutableIntStateOf(0) }
        var new by remember { mutableIntStateOf(0) }
        Block("旧单选", Modifier.weight(1f)) { names.forEachIndexed { i, name -> Choice(name, { old = i }) { RadioButton(i == old, null) } } }
        Block("新单选", Modifier.weight(1f)) { names.forEachIndexed { i, name -> Choice(name, { new = i }) { AppRadio(i == new, null) } } }
    }
}

@Composable
private fun Choice(name: String, pick: () -> Unit, mark: @Composable () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(remember { MutableInteractionSource() }, null, onClick = pick).padding(vertical = 6.dp),
    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
) { mark(); Text(name) }

@Composable
private fun Tips() {
    var old by remember { mutableStateOf(true) }
    var new by remember { mutableStateOf(true) }
    Label("提示条：新的就是一张普通卡片，不染色、不描边；点右上角收起")
    DismissibleTipBanner(old, "双指可以放大座位图，点一个空座就能预约。", { old = false }, title = "旧提示条")
    TipCard(new, "双指可以放大座位图，点一个空座就能预约。", { new = false }, title = "新提示条")
    if (!old || !new) PillButton("再显示一次", { old = true; new = true }, Modifier.fillMaxWidth())
}

@Composable
private fun Colors() {
    var color by remember { mutableStateOf(Color(0xFF3482FF)) }
    Label("取色：新的左上圆点就是选中的颜色，滑块带白边和一点投影，下面多一排常用色。两边连着，动一个另一个也跟")
    Block("旧取色") { AppColorPicker(color, { color = it }) }
    Block("新取色") { ColorField(color, { color = it }) }
    PillButton("用这个颜色", { LabBanner.show("已换成选中的颜色", icon = Icons.Default.CheckCircle) }, Modifier.fillMaxWidth())
}

@Composable
private fun Block(name: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) = Column(
    modifier.clip(ContinuousRoundedShape(22.dp)).background(LayerColors.card).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
) {
    Text(name, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, style = MiuixTheme.textStyles.footnote1)
    content()
}
