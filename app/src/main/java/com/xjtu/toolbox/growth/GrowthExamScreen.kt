package com.xjtu.toolbox.growth

import com.xjtu.toolbox.ui.components.AppPageScaffold
import android.os.SystemClock
import android.text.Html
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.xjtu.toolbox.ui.components.*
import com.xjtu.toolbox.ui.glass.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical

internal class GrowthExamViewModel(private val api: GrowthExamApi, private val id: String) : ViewModel() {
    var paper by mutableStateOf<GrowthExamPaper?>(null); private set
    var answers by mutableStateOf<Map<String, String>>(emptyMap()); private set
    var result by mutableStateOf<GrowthExamResult?>(null); private set
    var busy by mutableStateOf(false); private set
    var started by mutableStateOf(api.pendingAttempt(id) != null); private set
    var uncertain by mutableStateOf(false); private set
    var error by mutableStateOf(api.pendingAttempt(id)?.let { "之前的开始请求可能已生效（$it），请到学校考试记录核实，不能重复开始。" }); private set
    var seconds by mutableIntStateOf(0); private set
    private var deadline = 0L
    private var timer: Job? = null
    private var abandoned = false
    /** 截止自动交卷由「可见的作答尝试」负责：页面在栈顶组合中才计时，被盖住时停表等回来再续。 */
    private var uiActive = false
    fun stopTimer() { timer?.cancel(); timer = null }
    fun abandon() { abandoned = true; stopTimer() }
    /** ViewModel 真正销毁才算最终放弃；被盖住离开组合不能走到这里（#751）。 */
    override fun onCleared() { abandon() }
    fun onScreenShown() { uiActive = true; resumeTimer() }
    fun onScreenHidden() { uiActive = false; stopTimer() }
    fun resumeTimer() {
        if (!uiActive || abandoned || deadline <= 0 || paper == null || result != null || uncertain || timer?.isActive == true) return
        timer = viewModelScope.launch {
            while (result == null && !uncertain && !abandoned) {
                val now = SystemClock.elapsedRealtime()
                seconds = ((deadline - now).coerceAtLeast(0).plus(999) / 1000).toInt()
                if (now >= deadline && !busy) { submit(true); break }
                delay(500)
            }
        }
    }
    fun start() {
        if (busy || started || abandoned) return
        viewModelScope.launch {
            busy = true; started = true; error = null
            val begin = SystemClock.elapsedRealtime()
            try {
                val loaded = api.start(id)
                if (abandoned) return@launch
                paper = loaded
                if (loaded.minutes > 0) {
                    deadline = begin + loaded.minutes * 60_000L
                    seconds = loaded.minutes * 60
                    // 卷子在页面被盖住后才到达时不启动计时（uiActive=false 拦下），
                    // 回栈顶 onScreenShown 续上，截止已过则当场补交，不在暗处代交（#816 审查）。
                    resumeTimer()
                }
            } catch (e: Exception) { uncertain = true; error = "本次考试可能已开始，不能再次取卷。请到学校考试记录核实。${failure(e)}" }
            finally { busy = false }
        }
    }
    private fun failure(e: Exception): String { if (e is CancellationException) throw e; return e.message ?: "考试服务暂不可用" }
    fun answer(question: GrowthExamQuestion, value: String) {
        if (busy || result != null || uncertain || abandoned || deadline > 0 && SystemClock.elapsedRealtime() >= deadline) return
        if (question.kind == 3 && value.length > 450) return
        answers = answers + (question.id to value)
    }
    fun submit(automatic: Boolean = false) {
        val current = paper ?: return
        if (busy || result != null || uncertain || abandoned) return
        viewModelScope.launch {
            busy = true; error = null
            try { result = api.submit(current, answers, automatic) }
            catch (e: Exception) { uncertain = true; error = "交卷结果未确认，请返回考试列表查看学校记录。${failure(e)}" }
            finally { busy = false }
        }
    }
}

private fun examText(value: String) = Html.fromHtml(value, Html.FROM_HTML_MODE_LEGACY).toString().trim()

@Composable
internal fun GrowthExamScreen(api: GrowthExamApi, item: GrowthBusinessItem, instanceKey: String, onBack: () -> Unit, onOpenWeb: (String) -> Unit) {
    val id = item.raw["WJDM"].growthText()
    val vm: GrowthExamViewModel = viewModel(key = "exam_$instanceKey") { GrowthExamViewModel(api, id) }
    // 被盖住离开组合只停 UI 计时：学校按截止时间计时照走，回到栈顶接着算（#751）。
    // 截止自动交卷只在页面可见时进行——卷子晚到、页面被盖住时不会在暗处代交，
    // 回到栈顶若截止已过则当场补交，用户在场看到结果（#816 审查）。
    // 放弃只发生在用户点「确认离开」和 ViewModel 销毁（onCleared）时。
    DisposableEffect(vm) { vm.onScreenShown(); onDispose { vm.onScreenHidden() } }
    var confirm by remember { mutableStateOf(false) }
    var leave by remember { mutableStateOf(false) }
    // 倒计时归零自动交卷成功后，开着的手动交卷/离开弹窗自己收起（#751）。
    LaunchedEffect(vm.result) { if (vm.result != null) { confirm = false; leave = false } }
    fun back() { if (vm.started && vm.result == null) leave = true else onBack() }
    BackHandler { back() }
    val glass = rememberPageGlass(); val scroll = rememberCouiTopAppBarScrollBehavior()
    AppPageScaffold(topBar = { GlassTopAppBar(examText(item.title), glass, scroll, ::back) }) { padding ->
        val top = padding.glassTop(glass)
        LazyColumn(Modifier.fillMaxSize().padding(padding.withoutTop(glass)).glassSource(glass).overScrollVertical(), state = rememberReportedLazyListState(),
            contentPadding = PaddingValues(16.dp, top + 12.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            vm.error?.let { item { GrowthStatus("请核实学校考试状态", it, true) } }
            if (vm.started && vm.paper == null && !vm.busy) item {
                TextButton(text = "到学校核实考试记录", onClick = { onOpenWeb(GrowthBusinessType.EXAM.index) }, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
            }
            if (!vm.started) {
                item { GrowthStatus("开始后可能立即计时", "点击开始将向学校获取试卷并启动本次作答。正式考试次数及截止时间由学校控制；到时将按原站规则自动交卷。") }
                item { GrowthCard { item.values.forEach { (caption, value) -> GrowthReadRow(examText(caption), examText(value)) } } }
                item { Button(onClick = vm::start, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColorsPrimary()) { Text("确认开始本次作答") } }
            }
            if (vm.busy && vm.paper == null) item { SkeletonList(rows = 3, rowHeight = 100.dp) }
            vm.result?.let { result -> item { GrowthStatus(if (result.passed) "已通过" else "已交卷", "得分：${result.score} · 通过分数：${result.passScore}\n今日剩余次数：${result.remaining}") } }
            vm.paper?.takeIf { vm.result == null }?.let { paper ->
                item { GrowthStatus("已答 ${vm.answers.values.count { it.isNotBlank() }} / ${paper.questions.size}",
                    if (paper.minutes > 0) "剩余 ${vm.seconds / 60} 分 ${vm.seconds % 60} 秒" else "答题时长以学校设置为准") }
                if (paper.notice.isNotBlank()) item { GrowthCard { GrowthReadRow("考试须知", examText(paper.notice)) } }
                itemsIndexed(paper.questions, key = { _, q -> q.id }) { index, question ->
                    GrowthSection("第 ${index + 1} 题${question.score.takeIf { it.isNotBlank() }?.let { " · $it 分" }.orEmpty()}") {
                        GrowthReadRow(when (question.kind) { 1 -> "单选题"; 2 -> "多选题"; else -> "简答题" }, examText(question.title))
                        val value = vm.answers[question.id].orEmpty()
                        if (question.kind == 3) TextField(value, { vm.answer(question, it) }, label = "请输入答案（最多 450 字）", enabled = !vm.busy && !vm.uncertain,
                            modifier = Modifier.fillMaxWidth().padding(12.dp))
                        else question.options.forEach { option ->
                            val chosen = option.id in value.split(',')
                            TextButton(text = "${if (chosen) "✓ " else ""}${option.label}. ${examText(option.text)}", onClick = {
                                val next = if (question.kind == 1) option.id else {
                                    val set = value.split(',').filter(String::isNotEmpty).toMutableSet()
                                    if (chosen) set.remove(option.id) else set.add(option.id)
                                    question.options.filter { it.id in set }.joinToString(",") { it.id }
                                }
                                vm.answer(question, next)
                            }, enabled = !vm.busy && !vm.uncertain, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), colors = appTonalTextButtonColors())
                        }
                    }
                }
                item { Button(onClick = { confirm = true }, enabled = !vm.busy && !vm.uncertain, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColorsPrimary()) { Text(if (vm.busy) "正在交卷…" else "核对并交卷") } }
            }
        }
        GrowthDialog(show = confirm, title = "确认交卷", onDismissRequest = { if (!vm.busy) confirm = false }) {
            Column(Modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                val unanswered = vm.paper?.questions.orEmpty().count { vm.answers[it.id].isNullOrBlank() }
                Text(if (unanswered > 0) "还有 $unanswered 题未作答，是否确认交卷？" else "是否确认将本次作答提交给学校？")
                Button(onClick = { confirm = false; vm.submit() }, enabled = !vm.busy && !vm.uncertain, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColorsPrimary()) { Text("确认交卷") }
            }
        }
        GrowthDialog(show = leave, title = "离开本次作答", onDismissRequest = { leave = false }) {
            Column(Modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("离开不会自动保存或交卷，学校计时可能继续。请先交卷，或确认返回学校考试记录核实状态。")
                TextButton(text = "继续作答", onClick = { leave = false }, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
                TextButton(text = "确认离开", onClick = { vm.abandon(); onBack() }, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
            }
        }
    }
}
