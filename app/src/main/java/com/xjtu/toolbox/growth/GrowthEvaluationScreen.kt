package com.xjtu.toolbox.growth

import com.xjtu.toolbox.ui.components.AppPageScaffold
import android.provider.OpenableColumns
import android.text.Html
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.xjtu.toolbox.ui.components.*
import com.xjtu.toolbox.ui.glass.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.utils.overScrollVertical

internal class GrowthEvaluationViewModel(val api: GrowthEvaluationApi, val item: GrowthBusinessItem) : ViewModel() {
    var evaluation by mutableStateOf<GrowthEvaluation?>(null); private set
    var values by mutableStateOf<Map<String, String>>(emptyMap()); private set
    var busy by mutableStateOf(false); private set
    var dirty by mutableStateOf(false); private set
    var uncertain by mutableStateOf(false); private set
    var completed by mutableStateOf(false); private set
    var notice by mutableStateOf<String?>(null)
    var error by mutableStateOf<String?>(null); private set
    var files by mutableStateOf<List<GrowthAttachment>?>(null); private set
    init { load() }
    private fun failure(e: Exception): String { if (e is CancellationException) throw e; return e.message ?: "学校评价暂不可用" }
    fun load() {
        if (busy) return
        viewModelScope.launch { busy = true; error = null
            try { evaluation = api.load(item); uncertain = false; dirty = false
                values = buildMap { evaluation?.questions.orEmpty().forEach { q ->
                    if (q.kind != "2" || evaluation?.readOnly == true) put(q.id, q.raw[if (q.kind == "1") "XXDM" else if (q.kind == "3") "DA" else if (q.kind == "5") "FJ" else "FZ"].growthText())
                    put("${q.id}:score", q.raw["FZ"].growthText())
                    if (q.kind == "4") q.options.forEach { sub -> put("${q.id}:${sub.id}", sub.raw["FZ"].growthText()); put("${q.id}:${sub.id}:file", sub.raw["FJ"].growthText()) }
                } }
            } catch (e: Exception) { error = failure(e) }
            finally { busy = false }
        }
    }
    fun set(key: String, value: String) { if (!busy && !uncertain && !completed && evaluation?.readOnly == false) { values = values + (key to value); dirty = true } }
    fun validate(): Boolean = try { api.payload(checkNotNull(evaluation), values); true } catch (e: Exception) { notice = failure(e); false }
    fun submit() {
        if (busy || uncertain || completed || !validate()) return
        viewModelScope.launch { busy = true
            try { api.submit(checkNotNull(evaluation), values); completed = true; dirty = false; notice = "学校已确认提交评价" }
            catch (e: Exception) { uncertain = true; notice = "提交结果未确认，请返回学校评价列表核实，避免重复提交。${failure(e)}" }
            finally { busy = false }
        }
    }
    fun showFiles(token: String) {
        if (busy) return
        viewModelScope.launch { busy = true; try { files = api.files.attachments(token) } catch (e: Exception) { notice = failure(e) } finally { busy = false } }
    }
    fun closeFiles() { files = null }
    fun upload(key: String, name: String, read: () -> ByteArray) {
        if (busy || uncertain || completed || evaluation?.readOnly != false) return
        viewModelScope.launch { busy = true
            var uploading = false
            try {
                val bytes = withContext(Dispatchers.IO) { read() }
                val token = api.files.upload(values[key].orEmpty(), name, bytes, listOf("doc", "docx", "xls", "xlsx", "ppt", "pptx", "pdf", "txt", "rar", "zip", "jpg", "jpeg", "png", "gif"), 20480, 1, api.uploadAuth, onWriteStarted = { uploading = true })
                values = values + (key to token); dirty = true; notice = "材料已上传，评价尚未提交"
            } catch (e: Exception) { uncertain = uploading; notice = if (!uploading) "附件读取或校验失败，请重新选择或重试。${failure(e)}" else "材料上传结果未确认，请返回学校记录核实。${failure(e)}" }
            finally { busy = false }
        }
    }
}

private fun evaluationText(text: String) = Html.fromHtml(text, Html.FROM_HTML_MODE_LEGACY).toString().trim()

@Composable
internal fun GrowthEvaluationScreen(api: GrowthEvaluationApi, item: GrowthBusinessItem, instanceKey: String, onBack: () -> Unit, onOpenWeb: (String) -> Unit) {
    val vm: GrowthEvaluationViewModel = viewModel(key = "evaluation_$instanceKey") { GrowthEvaluationViewModel(api, item) }
    var confirm by remember { mutableStateOf(false) }; var leave by remember { mutableStateOf(false) }; var upload by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> val key = upload; upload = null
        if (uri != null && key != null) {
            val name = runCatching { context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull() ?: "附件"
            vm.upload(key, name) { context.contentResolver.openInputStream(uri)?.use { readGrowthFile(it, 20 * 1024 * 1024) } ?: error("无法读取附件") }
        }
    }
    fun back() { if (vm.dirty && !vm.completed) leave = true else onBack() }
    BackHandler { if (!vm.busy) back() }
    val data = vm.evaluation; val enabled = data?.readOnly == false && !vm.busy && !vm.uncertain && !vm.completed
    val glass = rememberPageGlass(); val scroll = rememberCouiTopAppBarScrollBehavior()
    AppPageScaffold(topBar = { GlassTopAppBar("辅导员评价", glass, scroll, { if (!vm.busy) back() }) }) { padding ->
        val top = padding.glassTop(glass)
        LazyColumn(Modifier.fillMaxSize().padding(padding.withoutTop(glass)).glassSource(glass).overScrollVertical(), state = rememberReportedLazyListState(),
            contentPadding = PaddingValues(16.dp, top + 12.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { GrowthCard { GrowthReadRow("被评价人", evaluationText(item.title)) } }
            vm.error?.let { item { GrowthErrorCard(it, vm::load) } }
            vm.notice?.let { item { DismissibleTipBanner(true, it, { vm.notice = null }) } }
            if (vm.busy && data == null) item { SkeletonList(rows = 3, rowHeight = 100.dp) }
            if (vm.completed) item { GrowthStatus("学校已确认评价", "可返回列表查看评价状态。") }
            else items(data?.questions.orEmpty(), key = { it.id }) { q -> GrowthSection(evaluationText(q.title)) {
                when (q.kind) {
                    "1" -> {
                        q.options.forEach { option -> Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            RadioButton(selected = vm.values[q.id] == option.id, onClick = { vm.set(q.id, option.id) }, enabled = enabled)
                            Text(evaluationText(option.title), Modifier.weight(1f))
                        } }
                        if (q.raw["SYFZQJ"].growthText() in setOf("1", "true") && !vm.values[q.id].isNullOrBlank()) {
                            val selected = q.options.firstOrNull { it.id == vm.values[q.id] }
                            TextField(value = vm.values["${q.id}:score"].orEmpty(), onValueChange = { vm.set("${q.id}:score", it) }, label = "评分 ${selected?.raw?.get("ZXF").growthText()} 至 ${selected?.raw?.get("ZGF").growthText()}",
                                enabled = enabled, modifier = Modifier.fillMaxWidth().padding(12.dp))
                        }
                    }
                    "2", "3" -> TextField(value = vm.values[q.id].orEmpty(), onValueChange = { vm.set(q.id, it) },
                        label = if (q.kind == "2") "评分（最高 ${q.raw["FZ"].growthText()}）" else "本人评价", enabled = enabled, modifier = Modifier.fillMaxWidth().padding(12.dp))
                    "4" -> q.options.forEach { sub ->
                        GrowthReadRow("分项指标", evaluationText(sub.title))
                        TextField(value = vm.values["${q.id}:${sub.id}"].orEmpty(), onValueChange = { vm.set("${q.id}:${sub.id}", it) }, label = "评分（最高 ${sub.raw["MAXFZ"].growthText()}）", enabled = enabled, modifier = Modifier.fillMaxWidth().padding(12.dp))
                        if (sub.raw["SFSCFJ"].growthText() in setOf("1", "true")) EvaluationFile("${q.id}:${sub.id}:file", vm, enabled) { key -> upload = key; picker.launch(arrayOf("*/*")) }
                    }
                    "5" -> EvaluationFile(q.id, vm, enabled) { key -> upload = key; picker.launch(arrayOf("*/*")) }
                }
            } }
            if (data?.readOnly == false && !vm.completed) item { Button(onClick = { if (vm.validate()) confirm = true }, enabled = enabled,
                modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColorsPrimary()) { Text(if (vm.busy) "正在处理…" else "核对并提交评价") } }
            if (vm.uncertain) item { GrowthStatus("请返回列表核实评价状态", "操作结果未确认，暂不能继续提交。", true) }
        }
        GrowthDialog(show = confirm, title = "确认提交辅导员评价", onDismissRequest = { if (!vm.busy) confirm = false }) {
            Column(Modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("将向学校提交本次评价。请核对所填评分、文字和材料。")
                data?.questions.orEmpty().forEach { q ->
                    if (q.kind == "4") q.options.forEach { sub -> GrowthReadRow(evaluationText(sub.title), vm.values["${q.id}:${sub.id}"].orEmpty()) }
                    else GrowthReadRow(evaluationText(q.title), when (q.kind) { "1" -> evaluationText(q.options.firstOrNull { it.id == vm.values[q.id] }?.title.orEmpty()) + "：" + api.optionScore(q, vm.values); "5" -> "已上传材料"; else -> vm.values[q.id].orEmpty() })
                }
                Button(onClick = { confirm = false; vm.submit() }, enabled = enabled, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColorsPrimary()) { Text("确认提交学校") }
            }
        }
        GrowthDialog(show = leave, title = "尚有未提交的评价", onDismissRequest = { leave = false }) {
            Column(Modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("本页评分和文字尚未提交给学校，离开后将丢失。")
                TextButton(text = "继续填写", onClick = { leave = false }, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
                TextButton(text = "确认离开", onClick = onBack, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
            }
        }
        GrowthDialog(show = vm.files != null, title = "评价材料", onDismissRequest = vm::closeFiles) {
            Column(Modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (vm.files.isNullOrEmpty()) Text("暂无可查看材料")
                GrowthAttachmentList(vm.files.orEmpty(), onOpenWeb)
            }
        }
    }
}

@Composable private fun EvaluationFile(key: String, vm: GrowthEvaluationViewModel, enabled: Boolean, onUpload: (String) -> Unit) {
    val token = vm.values[key].orEmpty()
    GrowthReadRow("附件", if (token.isBlank()) "尚未上传" else "已关联学校附件")
    if (token.isNotBlank()) TextButton(text = "查看材料", onClick = { vm.showFiles(token) }, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
    if (enabled) TextButton(text = "选择并上传材料", onClick = { onUpload(key) }, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
}
