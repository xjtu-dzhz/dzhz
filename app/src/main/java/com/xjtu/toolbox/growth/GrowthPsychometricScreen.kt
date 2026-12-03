package com.xjtu.toolbox.growth

import com.xjtu.toolbox.ui.components.AppPageScaffold
import android.text.Html
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.xjtu.toolbox.ui.components.*
import com.xjtu.toolbox.ui.glass.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.utils.overScrollVertical

internal class GrowthPsychometricViewModel(val api: GrowthPsychometricApi, val batch: String) : ViewModel() {
    var scales by mutableStateOf<List<GrowthPsychometricScale>>(emptyList()); private set
    var paper by mutableStateOf<GrowthPsychometricPaper?>(null); private set
    var answers by mutableStateOf<Map<String, GrowthPsychometricAnswer>>(emptyMap()); private set
    var position by mutableIntStateOf(0); private set
    var chosen by mutableStateOf(GrowthPsychometricAnswer("")); private set
    var busy by mutableStateOf(false); private set
    var uncertain by mutableStateOf(false); private set
    var finished by mutableStateOf(false); private set
    var notice by mutableStateOf<String?>(null)
    var error by mutableStateOf<String?>(null); private set
    private var scale: GrowthPsychometricScale? = null
    init { reload() }
    private fun failure(e: Exception): String { if (e is CancellationException) throw e; return e.message ?: "学校测评服务暂不可用" }
    fun reload() {
        if (busy) return
        viewModelScope.launch { busy = true; error = null
            try { scales = api.scales(batch); paper = null; scale = null; answers = emptyMap(); uncertain = false; finished = false }
            catch (e: Exception) { error = failure(e) }
            finally { busy = false }
        }
    }
    fun open(next: GrowthPsychometricScale) {
        if (busy) return
        viewModelScope.launch { busy = true; error = null
            try {
                val result = api.load(batch, next)
                paper = result; scale = next; answers = result.restored; uncertain = false; finished = false
                move(result.questions.indexOfFirst { it.id !in result.restored }.takeIf { it >= 0 } ?: 0)
            } catch (e: Exception) { error = failure(e) }
            finally { busy = false }
        }
    }
    fun restore() { scale?.let(::open) ?: reload() }
    private fun move(index: Int) { position = index; chosen = answers[paper?.questions?.getOrNull(index)?.id] ?: GrowthPsychometricAnswer("") }
    fun navigate(index: Int) { if (!busy && !uncertain && !finished && index in paper?.questions.orEmpty().indices) move(index) }
    fun choose(id: String) { if (!busy && !uncertain && !finished) chosen = GrowthPsychometricAnswer(id) }
    fun other(value: String) { if (!busy && !uncertain && !finished) chosen = chosen.copy(other = value) }
    fun save() {
        val current = paper ?: return; val question = current.questions[position]; val value = chosen
        if (busy || uncertain || finished) return
        try { api.answer(current, question, value) } catch (e: Exception) { notice = failure(e); return }
        viewModelScope.launch { busy = true
            try { api.save(current, question, value); answers = answers + (question.id to value)
                if (position < current.questions.lastIndex) move(position + 1) else notice = "本题已保存。请核对全部答案后另行提交测评。"
            } catch (e: Exception) { uncertain = true; notice = "本题保存结果未确认，请读取学校草稿核实后继续。${failure(e)}" }
            finally { busy = false }
        }
    }
    fun submit() {
        val current = paper ?: return
        if (busy || uncertain || finished || current.questions.any { it.id !in answers }) return
        viewModelScope.launch { busy = true
            try { api.submit(current, answers); finished = true; notice = "学校已确认本量表完成" }
            catch (e: Exception) { uncertain = true; notice = "测评提交结果未确认，请返回普查列表核实，避免重复提交。${failure(e)}" }
            finally { busy = false }
        }
    }
}

private fun psychometricText(value: String) = Html.fromHtml(value, Html.FROM_HTML_MODE_LEGACY).toString().trim()

@Composable
internal fun GrowthPsychometricScreen(api: GrowthPsychometricApi, item: GrowthBusinessItem, instanceKey: String, onBack: () -> Unit) {
    val vm: GrowthPsychometricViewModel = viewModel(key = "psychometric_$instanceKey") { GrowthPsychometricViewModel(api, item.raw["PCDM"].growthText()) }
    var confirm by remember { mutableStateOf(false) }; var leave by remember { mutableStateOf(false) }
    fun back() { if (vm.paper != null && !vm.finished) leave = true else onBack() }
    BackHandler { if (!vm.busy) back() }
    val glass = rememberPageGlass(); val scroll = rememberCouiTopAppBarScrollBehavior(); val paper = vm.paper
    AppPageScaffold(topBar = { GlassTopAppBar(paper?.title ?: "心理普查", glass, scroll, { if (!vm.busy) back() }) }) { padding ->
        val top = padding.glassTop(glass)
        LazyColumn(Modifier.fillMaxSize().padding(padding.withoutTop(glass)).glassSource(glass).overScrollVertical(), state = rememberReportedLazyListState(),
            contentPadding = PaddingValues(16.dp, top + 12.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            vm.error?.let { item { GrowthErrorCard(it, { vm.restore() }) } }
            vm.notice?.let { item { DismissibleTipBanner(true, it, { vm.notice = null }) } }
            if (vm.busy && paper == null) item { SkeletonList(rows = 3, rowHeight = 90.dp) }
            if (paper == null) {
                item { GrowthStatus("学校心理普查", psychometricText(item.raw["PCSM"].growthText()).ifBlank { "请按本人实际情况填写。答案由学校系统保存，测评结果由学校处理。" }) }
                items(vm.scales, key = { it.id }) { scale -> GrowthCard {
                    GrowthReadRow(scale.title, if (scale.finished) "学校已确认完成" else "尚未完成，可读取草稿继续填写")
                    if (!scale.finished) TextButton(text = "开始或继续填写", onClick = { vm.open(scale) }, enabled = !vm.busy, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
                } }
                if (vm.scales.isEmpty() && !vm.busy && vm.error == null) item { GrowthEmptyState("当前没有可填写量表", "可返回列表刷新开放普查") }
            } else if (vm.finished) {
                item { GrowthStatus("学校已确认完成", "可返回普查列表继续其他量表。") }
                item { Button(onClick = vm::reload, enabled = !vm.busy, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColorsPrimary()) { Text("返回普查量表列表") } }
            } else {
                if (paper.explanation.isNotBlank()) item { GrowthCard { GrowthReadRow("填写说明", psychometricText(paper.explanation)) } }
                item { GrowthStatus("第 ${vm.position + 1} / ${paper.questions.size} 题", "学校已保存 ${vm.answers.size} 题。选择答案后，点击保存才会发送给学校。") }
                val question = paper.questions[vm.position]
                item { GrowthSection("本人作答") {
                    GrowthReadRow("题目", psychometricText(question.title))
                    question.options.forEach { option ->
                        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            RadioButton(selected = vm.chosen.option == option.id, onClick = { vm.choose(option.id) }, enabled = !vm.busy && !vm.uncertain)
                            Text(psychometricText(option.title), Modifier.weight(1f))
                        }
                    }
                    if (paper.scale == "UPI_XJTU" && question.id == "65" && vm.chosen.option == "1") TextField(value = vm.chosen.other, onValueChange = vm::other,
                        label = "补充说明（100 字以内）", enabled = !vm.busy && !vm.uncertain, modifier = Modifier.fillMaxWidth().padding(12.dp))
                } }
                item { Button(onClick = vm::save, enabled = !vm.busy && !vm.uncertain && vm.chosen.option.isNotBlank(), modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColorsPrimary()) {
                    Text(if (vm.busy) "正在保存…" else if (vm.position == paper.questions.lastIndex) "保存本题" else "保存并下一题")
                } }
                item { Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TextButton(text = "上一题", onClick = { vm.navigate(vm.position - 1) }, enabled = !vm.busy && !vm.uncertain && vm.position > 0, modifier = Modifier.weight(1f), colors = appTonalTextButtonColors())
                    TextButton(text = "下一题", onClick = { vm.navigate(vm.position + 1) }, enabled = !vm.busy && !vm.uncertain && vm.position < paper.questions.lastIndex, modifier = Modifier.weight(1f), colors = appTonalTextButtonColors())
                } }
                if (paper.questions.all { it.id in vm.answers }) item { Button(onClick = { confirm = true }, enabled = !vm.busy && !vm.uncertain,
                    modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColorsPrimary()) { Text("核对并提交全部答案") } }
                if (vm.uncertain) item { GrowthStatus("请先核实保存结果", "重新读取学校草稿后，可继续尚未保存的题目。最终提交状态请返回普查列表核实。", true)
                    TextButton(text = "读取学校草稿", onClick = vm::restore, enabled = !vm.busy, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
                    TextButton(text = "返回普查列表核实", onClick = vm::reload, enabled = !vm.busy, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors()) }
            }
        }
        GrowthDialog(show = confirm, title = "确认提交心理普查", onDismissRequest = { if (!vm.busy) confirm = false }) {
            Column(Modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("请核对本人填写的答案。确认后将发送全部答案，由学校系统完成本次测评。")
                paper?.questions.orEmpty().forEach { q -> val answer = vm.answers[q.id]
                    GrowthReadRow(psychometricText(q.title), psychometricText(q.options.firstOrNull { it.id == answer?.option }?.title.orEmpty()) + answer?.other.orEmpty().takeIf { it.isNotBlank() }?.let { "\n$it" }.orEmpty())
                }
                Button(onClick = { confirm = false; vm.submit() }, enabled = !vm.busy && !vm.uncertain, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColorsPrimary()) { Text("确认提交学校") }
            }
        }
        GrowthDialog(show = leave, title = "离开心理普查", onDismissRequest = { leave = false }) {
            Column(Modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("已点击保存的答案可从学校草稿恢复。当前题尚未保存的选择将被放弃。")
                TextButton(text = "继续填写", onClick = { leave = false }, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
                TextButton(text = "确认离开", onClick = onBack, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
            }
        }
    }
}
