package com.xjtu.toolbox.growth

import com.xjtu.toolbox.ui.components.AppPageScaffold
import android.app.DatePickerDialog
import android.provider.OpenableColumns
import android.text.Html
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import java.time.LocalDate

internal class GrowthProfileViewModel(val api: GrowthProfileApi) : ViewModel() {
    var parts by mutableStateOf<List<Pair<GrowthProfilePart, String>>>(emptyList()); private set
    var part by mutableStateOf<GrowthProfilePart?>(null); private set
    var document by mutableStateOf<GrowthRecordDocument?>(null); private set
    var values by mutableStateOf<List<Map<String, String>>>(emptyList()); private set
    var deleted by mutableStateOf<Set<Int>>(emptySet()); private set
    var dirty by mutableStateOf(false); private set
    var busy by mutableStateOf(false); private set
    var uncertain by mutableStateOf(false); private set
    var notice by mutableStateOf<String?>(null)
    var error by mutableStateOf<String?>(null); private set
    var option by mutableStateOf<Pair<Int, GrowthField>?>(null); private set
    var parents by mutableStateOf<List<Pair<String, String>>>(emptyList()); private set
    var options by mutableStateOf<List<GrowthOption>>(emptyList()); private set
    var files by mutableStateOf<List<GrowthAttachment>?>(null); private set
    var loading by mutableStateOf(false); private set
    private val cache = GrowthProfileCache(api::load)
    private var loadVersion = 0
    private var optionsVersion = 0
    private var loadJob: Job? = null
    private var prefetchJob: Job? = null
    init { reload(refresh = false) }
    private fun failure(e: Exception): String { if (e is CancellationException) throw e; return e.message ?: "学校资料服务暂不可用" }
    private fun display(target: GrowthProfilePart, result: GrowthRecordDocument?) {
        part = target; document = result; values = result?.rows.orEmpty().map(::growthValues)
        deleted = emptySet(); dirty = false
    }
    fun reload(next: GrowthProfilePart? = part, refresh: Boolean = true) {
        if (busy) return
        val version = ++loadVersion
        loadJob?.cancel()
        val cached = next?.let(cache::peek)
        if (next != null) display(next, cached)
        error = null
        if (!refresh && cached != null) { loading = false; return }
        loading = true
        loadJob = viewModelScope.launch {
            try {
                if (refresh) api.refreshConfiguration()
                if (parts.isEmpty() || refresh) parts = api.parts()
                val target = next?.takeIf { candidate -> parts.any { it.first == candidate } } ?: parts.firstOrNull()?.first
                if (target != null) {
                    if (target != part) display(target, cache.peek(target))
                    val result = cache.load(target, refresh)
                    display(target, result)
                    if (refresh) uncertain = false
                }
                prefetch()
            } catch (e: Exception) { val message = failure(e); if (loadVersion == version) error = message }
            finally { if (loadVersion == version) loading = false }
        }
    }
    private fun prefetch() {
        if (prefetchJob?.isActive == true) return
        prefetchJob = viewModelScope.launch {
            parts.forEach { (target, _) ->
                if (cache.peek(target) == null) try { cache.load(target) } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    // An unavailable background column must not replace the current column or its error.
                }
            }
        }
    }
    fun set(index: Int, field: GrowthField, value: String, display: String? = null) {
        if (busy || loading || uncertain || document?.writable != true || field.hidden || field.readOnly) return
        values = values.mapIndexed { i, row -> if (i == index) row + (field.name to value) + (display?.let { mapOf("${field.name}_DISPLAY" to it) } ?: emptyMap()) else row }; dirty = true
    }
    fun add() { if (!busy && !loading && !uncertain && document?.let { it.writable && it.multiple } == true) { values = values + emptyMap<String, String>(); dirty = true } }
    fun remove(index: Int) {
        if (busy || loading || uncertain || document?.writable != true) return
        if (index < document!!.rows.size) deleted = deleted + index else values = values.filterIndexed { i, _ -> i != index }
        dirty = true
    }
    fun undo(index: Int) { if (!busy && !loading && !uncertain) { deleted = deleted - index; dirty = true } }
    fun valid(): Boolean {
        val doc = document ?: return false
        val active = values.filterIndexed { i, _ -> i !in deleted }
        val errors = growthFormErrors(doc.fields, active).toMutableList()
        if (active.size < doc.minimum) errors.add("请至少填写 ${doc.minimum} 条${doc.title}")
        if (doc.fields.any { !it.hidden && !it.readOnly && !nativeRecordFieldSupported(it) }) errors.add("学校新增了尚未适配的字段，请先使用原系统办理此栏目")
        notice = errors.takeIf { it.isNotEmpty() }?.joinToString("\n")
        return errors.isEmpty()
    }
    fun save(review: Boolean = false) {
        if (busy || loading || uncertain || (!review && !valid())) return
        val doc = document ?: return
        val target = part ?: return
        viewModelScope.launch {
            busy = true
            var confirmed = false
            val completedSteps = mutableListOf<String>()
            try {
                if (review) api.submitReview() else api.save(target, doc, values, deleted) { completedSteps += it }
                confirmed = true
                dirty = false; notice = if (review) "学校已确认提交资料审核" else "学校已确认保存${doc.title}"
                prefetchJob?.cancel(); prefetchJob = null; cache.clear()
                document = cache.load(target, refresh = true); values = checkNotNull(document).rows.map(::growthValues); deleted = emptySet()
                prefetch()
            } catch (e: Exception) {
                val message = failure(e); uncertain = true
                notice = if (confirmed) "学校已确认${if (review) "提交资料审核" else "保存${doc.title}"}，但重新读取失败。请刷新资料后再修改。$message"
                    else completedSteps.joinToString("；").let { steps -> (if (steps.isBlank()) "操作结果未确认。" else "$steps；后续步骤未完成或结果未确认，已完成的操作不会自动撤销。") + "请刷新学校资料核对，补回需要的记录后再保存。$message" }
            }
            finally { busy = false }
        }
    }
    fun openOptions(index: Int, field: GrowthField, path: List<Pair<String, String>> = emptyList()) {
        if (busy || uncertain) return
        val version = ++optionsVersion
        viewModelScope.launch {
            busy = true
            try { val result = api.files.options(field, path.lastOrNull()?.first.orEmpty()); if (version == optionsVersion) { options = result; option = index to field; parents = path } }
            catch (e: Exception) { notice = failure(e) }
            finally { busy = false }
        }
    }
    fun closeOptions() { optionsVersion++; option = null; options = emptyList(); parents = emptyList() }
    fun choose(value: GrowthOption) {
        val (index, field) = option ?: return
        if (value.parent) { openOptions(index, field, parents + (value.id to value.label)); return }
        if (field.kind in setOf("multi-select", "checkboxlist")) {
            val ids = values[index][field.name].orEmpty().split(',').filter { it.isNotBlank() }.toMutableList()
            val labels = values[index]["${field.name}_DISPLAY"].orEmpty().split(',').filter { it.isNotBlank() }.toMutableList()
            val aligned = labels.size == ids.size
            val old = ids.indexOf(value.id)
            if (old >= 0) { ids.removeAt(old); if (aligned) labels.removeAt(old) } else { ids.add(value.id); if (aligned) labels.add(value.label) }
            set(index, field, ids.joinToString(","), if (aligned) labels.joinToString(",") else "")
        } else { set(index, field, value.id, value.label); closeOptions() }
    }
    fun showFiles(token: String) {
        if (busy) return
        viewModelScope.launch { busy = true; try { files = api.files.attachments(token) } catch (e: Exception) { notice = failure(e) } finally { busy = false } }
    }
    fun closeFiles() { files = null }
    fun upload(index: Int, field: GrowthField, name: String, read: () -> ByteArray) {
        if (busy || uncertain || document?.writable != true || field.readOnly || field.hidden) return
        viewModelScope.launch {
            busy = true
            var uploading = false
            try {
                val params = field.parameters
                val auth = params["uploadParam"] as? JsonObject ?: buildJsonObject { put("authAppName", "jbxxapp"); put("authBeanName", "jbxxFileOpAuthManager") }
                val types = (params["type"] as? JsonArray)?.map { it.growthText().lowercase() } ?: listOf("doc", "docx", "xls", "xlsx", "pdf", "jpg", "jpeg", "png", "zip")
                val max = params["size"].growthText().toIntOrNull()?.coerceIn(1, 20480) ?: 10240
                val limit = params["limit"].growthText().toIntOrNull()?.coerceIn(1, 100) ?: 1
                val bytes = withContext(Dispatchers.IO) { read() }
                val token = api.files.upload(values[index][field.name].orEmpty(), name, bytes, types, max, limit, auth, onWriteStarted = { uploading = true })
                values = values.mapIndexed { i, row -> if (i == index) row + (field.name to token) else row }; dirty = true; notice = "附件已上传，请另行保存资料"
            } catch (e: Exception) { uncertain = uploading; notice = if (!uploading) "附件读取或校验失败，请重新选择或重试。${failure(e)}" else "附件上传结果未确认，请刷新资料核实。${failure(e)}" }
            finally { busy = false }
        }
    }
}

internal fun nativeRecordFieldSupported(field: GrowthField) = field.kind in setOf("text", "textarea", "number", "numberbox", "select", "select2", "radiolist", "tree", "multi-select", "checkboxlist", "cache-upload", "date-local", "date-full", "date-ym")
private fun profileText(text: String) = Html.fromHtml(text, Html.FROM_HTML_MODE_LEGACY).toString().trim()

@Composable
internal fun GrowthProfileScreen(api: GrowthProfileApi, instanceKey: String, onBack: () -> Unit, onOpenWeb: (String) -> Unit) {
    val vm: GrowthProfileViewModel = viewModel(key = "profile_$instanceKey") { GrowthProfileViewModel(api) }
    var pendingPart by remember { mutableStateOf<GrowthProfilePart?>(null) }
    var leave by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<String?>(null) }
    var delete by remember { mutableStateOf<Int?>(null) }
    var upload by remember { mutableStateOf<Pair<Int, GrowthField>?>(null) }
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val field = upload; upload = null
        if (uri != null && field != null) {
            val name = runCatching { context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull() ?: "附件"
            vm.upload(field.first, field.second, name) { context.contentResolver.openInputStream(uri)?.use { input ->
                readGrowthFile(input, 20 * 1024 * 1024)
            } ?: error("无法读取所选附件") }
        }
    }
    fun back() { if (vm.dirty) leave = true else onBack() }
    fun refresh() { if (vm.dirty) confirm = "refresh" else vm.reload() }
    BackHandler { if (!vm.busy) back() }
    val glass = rememberPageGlass(); val scroll = rememberCouiTopAppBarScrollBehavior(); val doc = vm.document
    AppPageScaffold(topBar = { GlassTopAppBar("个人资料", glass, scroll, { if (!vm.busy) back() }, actions = {
        IconButton(onClick = ::refresh, enabled = !vm.busy && !vm.loading) { Icon(Icons.Outlined.Refresh, "刷新学校资料") }
    }) }) { padding ->
        val top = padding.glassTop(glass)
        LazyColumn(Modifier.fillMaxSize().padding(padding.withoutTop(glass)).glassSource(glass).overScrollVertical(), state = rememberReportedLazyListState(),
            contentPadding = PaddingValues(16.dp, top + 12.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (vm.parts.isNotEmpty()) item { AppChipTabRow(vm.parts, vm.parts.firstOrNull { it.first == vm.part } ?: vm.parts.first(), { next ->
                if (next.first != vm.part && !vm.busy) { if (vm.dirty) { pendingPart = next.first; leave = true } else vm.reload(next.first, refresh = false) }
            }, { it.second }) }
            vm.error?.let { item { GrowthErrorCard(it, ::refresh) } }
            vm.notice?.let { item { DismissibleTipBanner(true, it, { vm.notice = null }) } }
            if (vm.loading && doc == null) item { SkeletonList(rows = 4, rowHeight = 100.dp) }
            if (vm.loading && doc != null) item { Text("正在刷新学校资料…", style = MiuixTheme.textStyles.footnote1) }
            if (doc != null) {
                item { GrowthStatus(doc.title, doc.explanation, !doc.writable) }
                if (vm.uncertain) item { GrowthStatus("请先核实学校资料", "保存结果不确定，刷新成功后才可继续修改。", true) }
                items(vm.values.indices.toList(), key = { it }) { index ->
                    if (index in vm.deleted) GrowthCard { GrowthReadRow("已标记删除", "保存时将删除第 ${index + 1} 条记录")
                        TextButton(text = "撤销删除", onClick = { vm.undo(index) }, enabled = !vm.busy && !vm.uncertain, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors()) }
                    else Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        if (doc.multiple) Text("${doc.title} · ${index + 1}", style = MiuixTheme.textStyles.title3)
                        growthProfileGroups(doc.fields).forEach { (group, fields) -> GrowthSection(group) {
                            fields.forEachIndexed { fieldIndex, field ->
                                if (fieldIndex > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                                NativeRecordField(field, vm.values[index], doc.writable && !vm.busy && !vm.loading && !vm.uncertain,
                                    onChange = { vm.set(index, field, it) }, onOptions = { vm.openOptions(index, field) },
                                    onUpload = { upload = index to field; picker.launch(arrayOf("*/*")) }, onFiles = vm::showFiles)
                            }
                        } }
                        if (doc.multiple && doc.writable) TextButton(text = "删除此条", onClick = { delete = index }, enabled = !vm.busy && !vm.loading && !vm.uncertain,
                            modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
                    }
                }
                if (vm.values.isEmpty() && !vm.busy) item { GrowthEmptyState("暂无${doc.title}", if (doc.writable) "可添加并保存到学校" else "学校未开放修改") }
                if (doc.writable && !vm.uncertain) {
                    if (doc.multiple) item { TextButton(text = "添加一条${doc.title}", onClick = vm::add, enabled = !vm.busy && !vm.loading, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors()) }
                    item { Button(onClick = { if (vm.valid()) confirm = "save" }, enabled = !vm.busy && !vm.loading && vm.dirty, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColorsPrimary()) { Text(if (vm.busy) "正在保存…" else "核对并保存资料") } }
                    if (doc.requiresReview) item { TextButton(text = "提交本次资料修改审核", onClick = { confirm = "review" }, enabled = !vm.busy && !vm.loading && !vm.dirty,
                        modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors()) }
                }
                item { TextButton(text = "刷新学校资料", onClick = { if (vm.dirty) { confirm = "refresh" } else vm.reload() }, enabled = !vm.busy,
                    modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors()) }
            }
        }
        GrowthDialog(show = confirm != null, title = when (confirm) { "review" -> "提交资料审核"; "refresh" -> "放弃修改并刷新"; else -> "确认保存学校资料" }, onDismissRequest = { if (!vm.busy) confirm = null }) {
            Column(Modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(when (confirm) { "review" -> "将把所有已保存栏目提交给学校审核。"; "refresh" -> "本页未保存的修改将被学校当前资料替换。"; else -> "将保存以下资料；已标记删除的记录也会同步处理。学校逐项保存，已确认的删除和保存不会因后续失败自动撤销；失败后须刷新核对，必要时重新添加记录。${doc?.explanation.orEmpty()}" })
                if (confirm == "save") vm.values.forEachIndexed { i, row -> if (i !in vm.deleted) {
                    if (doc?.multiple == true) Text("第 ${i + 1} 条", style = MiuixTheme.textStyles.title3)
                    doc?.fields.orEmpty().filter { !it.hidden && !it.readOnly }.forEach { GrowthReadRow(profileText(it.caption), row["${it.name}_DISPLAY"].orEmpty().ifBlank { row[it.name].orEmpty() }) }
                } }
                Button(onClick = { val action = confirm; confirm = null; if (action == "refresh") vm.reload() else vm.save(action == "review") }, enabled = !vm.busy && (!vm.uncertain || confirm == "refresh"),
                    modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColorsPrimary()) { Text("确认") }
            }
        }
        GrowthDialog(show = delete != null, title = "标记删除资料", onDismissRequest = { delete = null }) {
            Column(Modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("保存前可以撤销此标记。核对并保存后才会向学校提交删除。")
                TextButton(text = "标记删除", onClick = { delete?.let(vm::remove); delete = null }, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
            }
        }
        GrowthDialog(show = leave, title = "尚有未保存的资料", onDismissRequest = { leave = false; pendingPart = null }) {
            Column(Modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("离开此栏目将放弃未保存的修改。")
                TextButton(text = "继续编辑", onClick = { leave = false; pendingPart = null }, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
                TextButton(text = "放弃修改并离开", onClick = { leave = false; val next = pendingPart; pendingPart = null; if (next != null) vm.reload(next, refresh = false) else onBack() }, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
            }
        }
        GrowthDialog(show = vm.option != null, title = vm.option?.second?.caption.orEmpty(), onDismissRequest = vm::closeOptions) {
            Column(Modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (vm.parents.isNotEmpty()) TextButton(text = "返回上一级", onClick = { vm.option?.let { vm.openOptions(it.first, it.second, vm.parents.dropLast(1)) } }, enabled = !vm.busy, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
                if (vm.options.isEmpty()) Text("暂无可选项")
                vm.options.forEach { value -> GrowthChoiceRow(value.label, { vm.choose(value) }, enabled = !vm.busy && !vm.uncertain, summary = if (value.parent) "选择下一级" else "") }
            }
        }
        GrowthDialog(show = vm.files != null, title = "学校附件", onDismissRequest = vm::closeFiles) {
            Column(Modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                GrowthAttachmentList(vm.files.orEmpty(), onOpenWeb)
            }
        }
    }
}

@Composable
internal fun NativeRecordField(field: GrowthField, values: Map<String, String>, editable: Boolean, onChange: (String) -> Unit, onOptions: () -> Unit, onUpload: () -> Unit, onFiles: (String) -> Unit) {
    val value = values[field.name].orEmpty(); val display = values["${field.name}_DISPLAY"].orEmpty().ifBlank { value }
    val enabled = editable && !field.readOnly; val title = profileText(field.caption) + if (enabled && field.required) " *" else ""
    val context = LocalContext.current
    when {
        field.kind == "cache-upload" -> Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val single = (field.parameters["limit"].growthText().toIntOrNull() ?: 1) == 1
            GrowthReadRow(title, if (value.isBlank()) "尚未上传附件" else "已有关联附件")
            if (value.isNotBlank()) TextButton(text = "查看学校附件", onClick = { onFiles(value) }, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
            if (enabled) TextButton(text = if (single && value.isNotBlank()) "重新上传并替换附件" else "选择并上传附件", onClick = onUpload, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
        }
        !enabled -> GrowthReadRow(title, profileText(display))
        field.kind in setOf("select", "select2", "tree", "radiolist", "multi-select", "checkboxlist") -> ArrowPreference(title = title, summary = display.ifBlank { "请选择" }, onClick = onOptions)
        field.kind.startsWith("date") -> ArrowPreference(title = title, summary = value.ifBlank { "请选择日期" }, onClick = {
            val date = runCatching { LocalDate.parse(if (field.kind == "date-ym") "$value-01" else value.take(10)) }.getOrElse { LocalDate.now() }
            DatePickerDialog(context, { _, y, m, d -> val result = LocalDate.of(y, m + 1, d).toString(); onChange(if (field.kind == "date-ym") result.take(7) else result) }, date.year, date.monthValue - 1, date.dayOfMonth).show()
        })
        field.kind in setOf("text", "textarea", "number", "numberbox") -> TextField(value = value, onValueChange = onChange, label = title, singleLine = field.kind != "textarea", modifier = Modifier.fillMaxWidth().padding(12.dp))
        else -> GrowthReadRow(title, "学校新增字段暂未适配，请使用原系统办理此栏目")
    }
}
