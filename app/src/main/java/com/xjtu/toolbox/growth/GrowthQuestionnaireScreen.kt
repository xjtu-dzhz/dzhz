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
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import java.io.ByteArrayOutputStream

internal class GrowthSurveyViewModel(val api: GrowthSurveySource, item: GrowthBusinessItem) : ViewModel() {
    var survey by mutableStateOf<GrowthSurvey?>(null); private set
    var values by mutableStateOf<Map<String, String>>(emptyMap()); private set
    var busy by mutableStateOf(true); private set
    var dirty by mutableStateOf(false); private set
    var uncertain by mutableStateOf(false); private set
    var completed by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var notice by mutableStateOf<String?>(null)
    var options by mutableStateOf<List<GrowthOption>>(emptyList()); private set
    var optionQuestion by mutableStateOf<GrowthSurveyQuestion?>(null); private set
    var optionParents by mutableStateOf<List<Pair<String, String>>>(emptyList()); private set
    var shownFiles by mutableStateOf<List<GrowthAttachment>?>(null); private set
    private var optionsVersion = 0
    init { viewModelScope.launch {
        try { survey = api.load(item); values = checkNotNull(survey).restored }
        catch (e: Exception) { error = failure(e) }
        finally { busy = false }
    } }
    private fun failure(e: Exception): String { if (e is CancellationException) throw e; return e.message ?: "问卷服务暂不可用" }
    fun set(key: String, value: String) { if (!busy && !uncertain && !completed && survey?.readOnly != true) { values = values + (key to value); dirty = true } }
    fun closeFiles() { shownFiles = null }
    fun openFiles(token: String) {
        if (busy || token.isBlank()) return
        viewModelScope.launch {
            busy = true
            try { shownFiles = api.files.attachments(token) }
            catch (e: Exception) { notice = failure(e) }
            finally { busy = false }
        }
    }
    fun openOptions(q: GrowthSurveyQuestion, parents: List<Pair<String, String>> = emptyList()) {
        if (busy || uncertain || completed || survey?.readOnly == true) return
        val field = q.field ?: return
        val version = ++optionsVersion
        viewModelScope.launch {
            busy = true
            try { val result = api.files.options(field, parents.lastOrNull()?.first.orEmpty()); if (version == optionsVersion) { options = result; optionQuestion = q; optionParents = parents } }
            catch (e: Exception) { notice = failure(e) }
            finally { busy = false }
        }
    }
    fun closeOptions() { optionsVersion++; optionQuestion = null; options = emptyList(); optionParents = emptyList() }
    fun choose(option: GrowthOption) {
        val q = optionQuestion ?: return
        if (option.parent) openOptions(q, optionParents + (option.id to option.label))
        else { set(q.id, option.id); set("${q.id}:display", option.label); closeOptions() }
    }
    fun upload(q: GrowthSurveyQuestion, name: String, read: () -> ByteArray) {
        if (busy || uncertain || completed || survey?.readOnly == true) return
        viewModelScope.launch {
            busy = true
            var uploading = false
            try {
                val image = q.raw["SCWJLX"].growthText() == "1"
                val bytes = withContext(Dispatchers.IO) { read() }
                val token = api.files.upload(values[q.id].orEmpty(), name, bytes,
                    if (image) listOf("jpg", "jpeg", "gif", "bmp", "png") else listOf("doc", "docx", "xlsx", "xls", "zip", "pdf"),
                    if (image) 4096 else 5120, q.raw["SCWJSL"].growthText().toIntOrNull()?.takeIf { it > 0 } ?: if (image) 10 else 3, onWriteStarted = { uploading = true })
                values = values + (q.id to token); dirty = true; notice = "附件已上传，问卷尚未提交"
            } catch (e: Exception) { uncertain = uploading; notice = if (!uploading) "附件读取或校验失败，请重新选择或重试。${failure(e)}" else "附件上传结果未确认，请返回学校记录核实后再操作。${failure(e)}" }
            finally { busy = false }
        }
    }
    fun check(draft: Boolean): Boolean = try { api.payload(checkNotNull(survey), values, draft); true }
        catch (e: Exception) { notice = failure(e); false }
    fun save(draft: Boolean) {
        val data = survey ?: return
        if (busy || uncertain || completed || !check(draft)) return
        viewModelScope.launch {
            busy = true
            try { api.save(data, values, draft); dirty = false; completed = true; notice = if (draft) "学校已确认保存草稿，可返回列表继续填写" else "学校已确认问卷提交" }
            catch (e: Exception) { uncertain = true; notice = "保存结果未确认，请返回问卷列表核实，避免重复提交。${failure(e)}" }
            finally { busy = false }
        }
    }
}

private fun surveyText(value: String) = Html.fromHtml(value, Html.FROM_HTML_MODE_LEGACY).toString().trim()

@Composable
internal fun GrowthQuestionnaireScreen(api: GrowthSurveySource, item: GrowthBusinessItem, instanceKey: String, onBack: () -> Unit, onOpenWeb: (String) -> Unit) {
    val vm: GrowthSurveyViewModel = viewModel(key = "survey_$instanceKey") { GrowthSurveyViewModel(api, item) }
    var confirm by remember { mutableStateOf<Boolean?>(null) }
    var leave by remember { mutableStateOf(false) }
    var upload by remember { mutableStateOf<GrowthSurveyQuestion?>(null) }
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val q = upload; upload = null
        if (uri != null && q != null) {
            val name = runCatching { context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            } }.getOrNull() ?: "附件"
            vm.upload(q, name) {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    val buffer = ByteArray(8192); val output = ByteArrayOutputStream(); var total = 0
                    while (true) { val count = input.read(buffer); if (count < 0) break
                        total += count; require(total <= 5 * 1024 * 1024) { "问卷附件须在 5 MB 以内" }; output.write(buffer, 0, count) }
                    output.toByteArray()
                } ?: error("无法读取所选文件")
            }
        }
    }
    fun back() { if (vm.dirty && !vm.completed) leave = true else onBack() }
    BackHandler { if (!vm.busy) back() }
    val glass = rememberPageGlass(); val scroll = rememberCouiTopAppBarScrollBehavior()
    val data = vm.survey
    val questionPath = remember(data, vm.values) { runCatching { data?.path(vm.values).orEmpty() } }
    val questions = questionPath.getOrDefault(emptyList())
    AppPageScaffold(topBar = { GlassTopAppBar(surveyText(data?.title ?: item.title), glass, scroll, { if (!vm.busy) back() }) }) { padding ->
        val top = padding.glassTop(glass)
        LazyColumn(Modifier.fillMaxSize().padding(padding.withoutTop(glass)).glassSource(glass).overScrollVertical(), state = rememberReportedLazyListState(),
            contentPadding = PaddingValues(16.dp, top + 12.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            vm.error?.let { item { GrowthStatus("问卷暂不可填写", it, true) } }
            questionPath.exceptionOrNull()?.let { failure -> item { GrowthStatus("学校问卷跳题配置异常", failure.message.orEmpty(), true) } }
            vm.notice?.let { item { DismissibleTipBanner(true, it, { vm.notice = null }) } }
            if (vm.busy && data == null) item { SkeletonList(rows = 4, rowHeight = 100.dp) }
            if (data != null) {
                if (data.introduction.isNotBlank()) item { GrowthCard { GrowthReadRow("填写说明", surveyText(data.introduction)) } }
                if (vm.completed) item { GrowthStatus("学校已确认保存", surveyText(data.finish).ifBlank { "可返回列表查看问卷状态" }) }
                else {
                    items(questions, key = { it.id }) { q ->
                        GrowthSection("第 ${data.questions.indexOf(q) + 1} 题${if (q.required) " · 必填" else ""}") {
                            GrowthReadRow("题目", surveyText(q.title))
                            SurveyQuestion(q, vm, enabled = !vm.busy && !vm.uncertain && !data.readOnly, onUpload = { upload = q; picker.launch(arrayOf(if (q.raw["SCWJLX"].growthText() == "1") "image/*" else "*/*")) })
                        }
                    }
                    if (!data.readOnly) item { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = { if (vm.check(false)) confirm = false }, enabled = !vm.busy && !vm.uncertain && questionPath.isSuccess,
                            modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColorsPrimary()) { Text(if (vm.busy) "正在保存…" else "核对并提交问卷") }
                        if (api.canDraft) TextButton(text = "保存为学校草稿", onClick = { if (vm.check(true)) confirm = true }, enabled = !vm.busy && !vm.uncertain && questionPath.isSuccess,
                            modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
                    } }
                }
            }
        }
        GrowthDialog(show = confirm != null, title = if (confirm == true) "确认保存草稿" else "确认提交问卷", onDismissRequest = { if (!vm.busy) confirm = null }) {
            Column(Modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("将把当前填写的问卷${if (confirm == true) "草稿" else "答案"}发送给学校。请确认填写真实、完整。")
                Button(onClick = { val draft = confirm ?: return@Button; confirm = null; vm.save(draft) }, enabled = !vm.busy && !vm.uncertain,
                    modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColorsPrimary()) { Text("确认保存学校") }
            }
        }
        GrowthDialog(show = leave, title = "尚有未保存的答案", onDismissRequest = { leave = false }) {
            Column(Modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(if (api.canDraft) "尚未保存的答案仅在本页。离开后可恢复的只有已保存到学校的草稿。" else "当前未提交的答案仅在本页，离开后将丢失。")
                TextButton(text = "继续填写", onClick = { leave = false }, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
                TextButton(text = "确认离开", onClick = onBack, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
            }
        }
        GrowthDialog(show = vm.optionQuestion != null, title = "选择学校选项", onDismissRequest = vm::closeOptions) {
            Column(Modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (vm.optionParents.isNotEmpty()) TextButton(text = "返回上一级", onClick = { vm.optionQuestion?.let { vm.openOptions(it, vm.optionParents.dropLast(1)) } },
                    enabled = !vm.busy, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
                if (vm.options.isEmpty()) Text("暂无可选项")
                vm.options.forEach { option -> ArrowPreference(option.label, summary = if (option.parent) "选择下级" else "", onClick = { vm.choose(option) }) }
            }
        }
        GrowthDialog(show = vm.shownFiles != null, title = "学校附件", onDismissRequest = vm::closeFiles) {
            Column(Modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                GrowthAttachmentList(vm.shownFiles.orEmpty(), onOpenWeb)
            }
        }
    }
}

@Composable
private fun SurveyQuestion(q: GrowthSurveyQuestion, vm: GrowthSurveyViewModel, enabled: Boolean, onUpload: () -> Unit) {
    fun value(key: String = q.id) = vm.values[key].orEmpty()
    @Composable fun input(key: String, label: String) { TextField(value(key), { vm.set(key, it) }, enabled = enabled, label = label,
        modifier = Modifier.fillMaxWidth().padding(12.dp)) }
    @Composable fun choices(key: String = q.id, multiple: Boolean = q.kind == 2) {
        q.options.forEach { option ->
            val id = option["XXDM"].growthText(); val selected = id in value(key).split(',')
            TextButton(text = "${if (selected) "✓ " else ""}${option["XXMC"].growthText()} ${surveyText(option["XXNR"].growthText())}", onClick = {
                val next = if (!multiple) id else {
                    val chosen = value(key).split(',').filter(String::isNotEmpty).toMutableSet()
                    if (selected) chosen.remove(id) else chosen.add(id)
                    q.options.filter { it["XXDM"].growthText() in chosen }.joinToString(",") { it["XXDM"].growthText() }
                }
                vm.set(key, next)
            }, enabled = enabled, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), colors = appTonalTextButtonColors())
            if (selected && option["XXLX"].growthText() == "2") input("${q.id}:other:$id", "其他答案（最多 200 字）")
            if (option["XXTP"].growthText().isNotBlank()) TextButton(text = "查看此选项图片", onClick = { vm.openFiles(option["XXTP"].growthText()) },
                enabled = !vm.busy, modifier = Modifier.fillMaxWidth().padding(12.dp), colors = appTonalTextButtonColors())
        }
    }
    when (q.kind) {
        1, 2 -> choices()
        3 -> input(q.id, "请输入答案（最多 200 字）")
        4 -> q.blanks.forEachIndexed { index, key -> input("${q.id}:$key", "第 ${index + 1} 个空（最多 200 字）") }
        5 -> q.children.forEachIndexed { index, child ->
            val id = child["JZTMDM"].growthText()
            GrowthReadRow("子题 ${index + 1}", surveyText(child["JZTMMC"].growthText().ifBlank { child["TMMC"].growthText() }))
            if (q.raw["JZTMLX"].growthText() == "3") input("${q.id}:$id", "请输入评分") else choices("${q.id}:$id", q.raw["JZTMLX"].growthText() == "2")
        }
        6 -> {
            GrowthReadRow("附件", if (value().isBlank()) "尚未上传" else if (vm.survey?.readOnly == true) "学校记录中的附件" else "已上传，尚未提交问卷")
            if (value().isNotBlank()) TextButton(text = "查看已上传文件", onClick = { vm.openFiles(value()) }, enabled = !vm.busy,
                modifier = Modifier.fillMaxWidth().padding(12.dp), colors = appTonalTextButtonColors())
            TextButton(text = "选择并上传文件", onClick = onUpload, enabled = enabled, modifier = Modifier.fillMaxWidth().padding(12.dp), colors = appTonalTextButtonColors())
        }
        7 -> input(q.id, when (q.raw["SJLX"].growthText()) { "1" -> "年月（yyyy-MM）"; "2" -> "日期（yyyy-MM-dd）"; "3" -> "日期时间（yyyy-MM-dd HH:mm）"; else -> "时间（HH:mm）" })
        8 -> { input("${q.id}:DDMC", "地点名称"); input("${q.id}:JDZB", "经度"); input("${q.id}:WDZB", "纬度") }
        9 -> q.options.indices.forEach { index ->
            GrowthReadRow("位置 ${index + 1}", value("${q.id}:rank:$index").ifBlank { "请选择" })
            q.options.forEach { option -> val name = option["XXMC"].growthText()
                TextButton(text = "$name ${surveyText(option["XXNR"].growthText())}", onClick = { vm.set("${q.id}:rank:$index", name) }, enabled = enabled,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), colors = appTonalTextButtonColors()) }
        }
        99 -> {
            val field = q.field
            if (q.raw["ZQTXTMLX"].growthText() == "1" && field != null) ArrowPreference("选择答案", summary = value("${q.id}:display").ifBlank { "请选择" }, onClick = { vm.openOptions(q) })
            else input(q.id, field?.caption ?: "请输入答案")
        }
    }
}
