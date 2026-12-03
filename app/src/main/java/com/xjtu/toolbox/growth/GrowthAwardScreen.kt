package com.xjtu.toolbox.growth

import com.xjtu.toolbox.ui.components.AppPageScaffold
import android.graphics.Bitmap
import android.provider.OpenableColumns
import android.text.Html
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.xjtu.toolbox.ui.components.*
import com.xjtu.toolbox.ui.glass.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.utils.overScrollVertical

internal class GrowthAwardViewModel(val api: GrowthApplicationFormApi, val item: GrowthBusinessItem) : ViewModel() {
    var application by mutableStateOf<GrowthAwardApplication?>(null); private set
    var values by mutableStateOf<Map<String, List<Map<String, String>>>>(emptyMap()); private set
    var selections by mutableStateOf<Map<String, Set<String>>>(emptyMap()); private set
    var consents by mutableStateOf<Set<String>>(emptySet()); private set
    var busy by mutableStateOf(false); private set
    var dirty by mutableStateOf(false); private set
    var uncertain by mutableStateOf(false); private set
    var complete by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var notice by mutableStateOf<String?>(null)
    var optionsFor by mutableStateOf<Triple<String, Int, GrowthField>?>(null); private set
    var options by mutableStateOf<List<GrowthOption>>(emptyList()); private set
    var parents by mutableStateOf<List<Pair<String, String>>>(emptyList()); private set
    var files by mutableStateOf<List<GrowthAttachment>?>(null); private set
    var signature by mutableStateOf<Pair<GrowthAwardGroup, GrowthSignatureRequest>?>(null); private set
    private var optionsVersion = 0
    init { load() }
    private fun failure(e: Exception): String { if (e is CancellationException) throw e; return e.message ?: "学校申请服务暂不可用" }
    fun load() {
        if (busy) return
        viewModelScope.launch { busy = true; error = null
            try {
                val data = api.load(item); application = data
                values = api.normalizeAll(data, data.groups.associate { group -> group.id to group.rows.map { api.normalize(group, growthValues(it)) } })
                selections = data.groups.associate { group -> group.id to group.rows.filter { it["_selected"].growthText() in setOf("1", "true") }.map { it["WID"].growthText() }.toSet() }
                consents = emptySet(); dirty = false; uncertain = false
            } catch (e: Exception) { error = failure(e) }
            finally { busy = false }
        }
    }
    fun set(group: GrowthAwardGroup, index: Int, field: GrowthField, value: String, display: String? = null) {
        if (busy || uncertain || complete || group.readOnly || field.readOnly || field.hidden) return
        val list = values[group.id].orEmpty()
        values = values + (group.id to list.mapIndexed { i, row -> if (i == index) api.normalize(group, row + (field.name to value) + (display?.let { mapOf("${field.name}_DISPLAY" to it) } ?: emptyMap())) else row }); dirty = true
        application?.let { values = api.normalizeAll(it, values) }
    }
    fun add(group: GrowthAwardGroup) {
        if (busy || uncertain || complete || group.readOnly || group.fixedRows || group.mode !in setOf("multiple", "language")) return
        values = values + (group.id to (values[group.id].orEmpty() + api.newRecord(group, values[group.id].orEmpty()))); dirty = true
        application?.let { values = api.normalizeAll(it, values) }
    }
    fun remove(group: GrowthAwardGroup, index: Int) {
        if (busy || uncertain || complete || group.readOnly || group.fixedRows || group.mode !in setOf("multiple", "language")) return
        if (group.mode == "language" && values[group.id]?.getOrNull(index)?.get("LX") in setOf("1", "2")) return
        if (!api.canRemove(group, index, values[group.id].orEmpty())) return
        values = values + (group.id to values[group.id].orEmpty().filterIndexed { i, _ -> i != index }); dirty = true
        application?.let { values = api.normalizeAll(it, values) }
    }
    fun select(group: GrowthAwardGroup, id: String) {
        if (busy || uncertain || complete || group.readOnly) return
        val old = selections[group.id].orEmpty(); val next = if (id in old) old - id else old + id
        if (next.size > group.maximum) { notice = "${group.title}最多选择 ${group.maximum} 条"; return }
        selections = selections + (group.id to next); dirty = true
    }
    fun consent(group: GrowthAwardGroup) { if (!busy && !uncertain && !complete && group.consentText.isNotBlank()) { consents = if (group.id in consents) consents - group.id else consents + group.id; dirty = true } }
    fun validate(): Boolean {
        return try {
            val data = checkNotNull(application)
            require(data.groups.filter { it.mode == "consent" }.all { it.consentText.isNotBlank() }) { "学校未返回完整承诺正文" }
            data.groups.filter { !it.readOnly && it.mode !in setOf("consent", "selection", "signature") }.forEach { group -> values[group.id].orEmpty().forEach { row -> require(api.fields(group, row).none { !it.hidden && !it.readOnly && !nativeRecordFieldSupported(it) }) { "${group.title}存在尚未适配的学校字段" } } }
            api.validate(data, values, selections, consents); true
        } catch (e: Exception) { notice = failure(e); false }
    }
    fun submit() {
        if (busy || uncertain || complete || api.readOnly || !validate()) return
        viewModelScope.launch { busy = true
            var writing = false
            try {
                val data = checkNotNull(application)
                api.submit(data, values, selections, consents) { writing = true }
                complete = true; dirty = false; notice = api.completedMessage
            } catch (e: Exception) {
                if (writing) {
                    uncertain = true
                    notice = "部分资料可能已保存，最终申请结果尚未确认。请返回学校记录核实，避免重复提交。${failure(e)}"
                } else {
                    notice = failure(e)
                }
            } finally { busy = false }
        }
    }
    fun openOptions(group: String, index: Int, field: GrowthField, path: List<Pair<String, String>> = emptyList()) {
        if (busy || uncertain || complete) return
        val version = ++optionsVersion
        viewModelScope.launch { busy = true
            try { val result = api.files.options(field, path.lastOrNull()?.first.orEmpty()); if (version == optionsVersion) { options = result; optionsFor = Triple(group, index, field); parents = path } }
            catch (e: Exception) { notice = failure(e) }
            finally { busy = false }
        }
    }
    fun closeOptions() { optionsVersion++; optionsFor = null; options = emptyList(); parents = emptyList() }
    fun choose(value: GrowthOption) {
        val (id, index, field) = optionsFor ?: return; val group = application?.groups?.firstOrNull { it.id == id } ?: return
        if (value.parent) { openOptions(id, index, field, parents + (value.id to value.label)); return }
        if (field.kind in setOf("multi-select", "checkboxlist")) {
            val row = values[id].orEmpty()[index]; val ids = row[field.name].orEmpty().split(',').filter { it.isNotBlank() }.toMutableList()
            val labels = row["${field.name}_DISPLAY"].orEmpty().split(',').filter { it.isNotBlank() }.toMutableList(); val found = ids.indexOf(value.id)
            val aligned = labels.size == ids.size
            if (found >= 0) { ids.removeAt(found); if (aligned) labels.removeAt(found) } else { ids.add(value.id); if (aligned) labels.add(value.label) }
            set(group, index, field, ids.joinToString(","), if (aligned) labels.joinToString(",") else "")
        } else { set(group, index, field, value.id, value.label); closeOptions() }
    }
    fun showFiles(token: String) {
        if (busy) return
        viewModelScope.launch { busy = true; try { files = api.files.attachments(token) } catch (e: Exception) { notice = failure(e) } finally { busy = false } }
    }
    fun closeFiles() { files = null }
    fun upload(group: GrowthAwardGroup, index: Int, field: GrowthField, name: String, read: () -> ByteArray) {
        if (busy || uncertain || complete || group.readOnly || field.readOnly || field.hidden) return
        viewModelScope.launch { busy = true
            var uploading = false
            try {
                val p = field.parameters
                val auth = p["uploadParam"] as? JsonObject ?: JsonObject(emptyMap())
                val types = (p["type"] as? JsonArray)?.map { it.growthText().lowercase() } ?: listOf("doc", "docx", "pdf", "xls", "xlsx", "jpg", "jpeg", "png", "zip")
                val bytes = withContext(Dispatchers.IO) { read() }
                val token = api.files.upload(values[group.id]?.getOrNull(index)?.get(field.name).orEmpty(), name, bytes, types,
                    p["size"].growthText().toIntOrNull()?.coerceIn(1, 20480) ?: 10240, p["limit"].growthText().toIntOrNull()?.coerceIn(1, 100) ?: 1, auth, onWriteStarted = { uploading = true })
                values = values + (group.id to values[group.id].orEmpty().mapIndexed { i, row -> if (i == index) row + (field.name to token) else row }); dirty = true; notice = "材料已上传，申请尚未提交"
            } catch (e: Exception) { uncertain = uploading; notice = if (!uploading) "附件读取或校验失败，请重新选择或重试。${failure(e)}" else "附件上传结果未确认，请返回学校资料核实。${failure(e)}" }
            finally { busy = false }
        }
    }
    fun createSignature(group: GrowthAwardGroup) {
        if (busy || uncertain || complete) return
        viewModelScope.launch { busy = true; try { signature = group to api.signature() } catch (e: Exception) { notice = failure(e) } finally { busy = false } }
    }
    fun checkSignature() {
        val (group, request) = signature ?: return
        if (busy || uncertain || complete) return
        viewModelScope.launch { busy = true
            try {
                val token = api.signatureResult(request, group)
                if (token == null) notice = "学校尚未确认签名完成，请先在签名页保存"
                else { values = values + (group.id to listOf(mapOf(group.fields.single().name to token))); signature = null; dirty = true; notice = "学校已确认签名，申请尚未提交" }
            } catch (e: Exception) { uncertain = true; notice = "签名同步结果未确认，请返回学校资料核实。${failure(e)}" }
            finally { busy = false }
        }
    }
    fun closeSignature() { if (!busy) signature = null }
}

private fun awardText(text: String) = Html.fromHtml(text, Html.FROM_HTML_MODE_LEGACY).toString().trim()

@Composable
internal fun GrowthAwardScreen(api: GrowthApplicationFormApi, item: GrowthBusinessItem, instanceKey: String, onBack: () -> Unit, onOpenWeb: (String) -> Unit) {
    val vm: GrowthAwardViewModel = viewModel(key = "award_$instanceKey") { GrowthAwardViewModel(api, item) }
    var confirm by remember { mutableStateOf(false) }; var leave by remember { mutableStateOf(false) }
    var deletion by remember { mutableStateOf<Pair<GrowthAwardGroup, Int>?>(null) }
    var upload by remember { mutableStateOf<Triple<GrowthAwardGroup, Int, GrowthField>?>(null) }
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> val target = upload; upload = null
        if (uri != null && target != null) {
            val name = runCatching { context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull() ?: "附件"
            vm.upload(target.first, target.second, target.third, name) { context.contentResolver.openInputStream(uri)?.use { readGrowthFile(it, 20 * 1024 * 1024) } ?: error("无法读取附件") }
        }
    }
    fun back() { if (vm.dirty && !vm.complete) leave = true else onBack() }
    BackHandler { if (!vm.busy) back() }
    val data = vm.application; val enabled = !vm.busy && !vm.uncertain && !vm.complete && !api.readOnly
    val glass = rememberPageGlass(); val scroll = rememberCouiTopAppBarScrollBehavior()
    AppPageScaffold(topBar = { GlassTopAppBar(awardText(item.title), glass, scroll, { if (!vm.busy) back() }) }) { padding ->
        val top = padding.glassTop(glass)
        LazyColumn(Modifier.fillMaxSize().padding(padding.withoutTop(glass)).glassSource(glass).overScrollVertical(), state = rememberReportedLazyListState(),
            contentPadding = PaddingValues(16.dp, top + 12.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            vm.error?.let { item { GrowthErrorCard(it, vm::load) } }
            vm.notice?.let { item { DismissibleTipBanner(true, it, { vm.notice = null }) } }
            if (vm.busy && data == null) item { SkeletonList(rows = 4, rowHeight = 100.dp) }
            if (vm.complete) item { GrowthStatus(api.completedMessage, "可返回学校记录查看进度。") }
            else if (data != null) {
                item { GrowthStatus(if (api.readOnly) "学校记录" else "填写本人资料", api.introduction) }
                item { GrowthSection("项目资料") { item.values.forEach { GrowthReadRow(awardText(it.first), awardText(it.second)) } } }
                items(data.groups, key = { it.id }) { group -> GrowthSection(awardText(group.title)) {
                    when (group.mode) {
                        "consent" -> {
                            var remaining by remember(group.id) { mutableIntStateOf(group.raw["MIN_SECONDS"].growthText().toIntOrNull()?.coerceIn(0, 600) ?: 0) }
                            LaunchedEffect(group.id) { while (remaining > 0) { kotlinx.coroutines.delay(1000); remaining-- } }
                            GrowthReadRow("学校承诺书", group.consentText.ifBlank { "学校未返回完整承诺正文，暂不能提交此项目" })
                            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Checkbox(state = if (group.id in vm.consents) ToggleableState.On else ToggleableState.Off, onClick = { vm.consent(group) }, enabled = enabled && group.consentText.isNotBlank() && remaining == 0)
                                Text(if (remaining > 0) "请阅读以上内容（$remaining 秒）" else "本人已阅读并同意以上完整内容", Modifier.weight(1f))
                            }
                        }
                        "selection" -> {
                            if (group.rows.isEmpty()) GrowthReadRow("记录", "暂无学校记录")
                            group.rows.forEach { row ->
                                val id = row["WID"].growthText()
                                if (!group.readOnly && id.isNotBlank()) Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Checkbox(state = if (id in vm.selections[group.id].orEmpty()) ToggleableState.On else ToggleableState.Off, onClick = { vm.select(group, id) }, enabled = enabled)
                                    Column(Modifier.weight(1f)) { group.fields.filter { !it.hidden }.forEach { GrowthReadRow(awardText(it.caption), awardText(row["${it.name}_DISPLAY"].growthText().ifBlank { row[it.name].growthText() })) } }
                                } else group.fields.filter { !it.hidden }.forEach { GrowthReadRow(awardText(it.caption), awardText(row["${it.name}_DISPLAY"].growthText().ifBlank { row[it.name].growthText() })) }
                            }
                        }
                        "signature" -> {
                            val field = group.fields.singleOrNull(); val token = field?.let { vm.values[group.id]?.firstOrNull()?.get(it.name) }.orEmpty()
                            GrowthReadRow("本人签名", if (token.isBlank()) "尚未完成学校签名" else "已关联学校签名")
                            if (token.isNotBlank()) TextButton(text = "查看学校签名", onClick = { vm.showFiles(token) }, enabled = !vm.busy, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
                            TextButton(text = "进入学校签名流程", onClick = { vm.createSignature(group) }, enabled = enabled && field != null, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
                        }
                        else -> {
                            vm.values[group.id].orEmpty().forEachIndexed { index, row ->
                                if (group.mode in setOf("multiple", "language")) GrowthReadRow("记录", "第 ${index + 1} 条")
                                api.fields(group, row).filter { !it.hidden }.forEach { field -> NativeRecordField(field, row, enabled && !group.readOnly && !(group.mode == "language" && field.name == "YY" && row["LX"] in setOf("1", "2")),
                                    onChange = { vm.set(group, index, field, it) }, onOptions = { vm.openOptions(group.id, index, field) },
                                    onUpload = { upload = Triple(group, index, field); picker.launch(arrayOf("*/*")) }, onFiles = vm::showFiles) }
                                if (!group.fixedRows && group.mode in setOf("multiple", "language") && !(group.mode == "language" && row["LX"] in setOf("1", "2")) && api.canRemove(group, index, vm.values[group.id].orEmpty()))
                                    TextButton(text = "移除此条资料", onClick = { deletion = group to index }, enabled = enabled && !group.readOnly, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
                            }
                            if (!group.fixedRows && group.mode in setOf("multiple", "language")) TextButton(text = "添加一条${awardText(group.title)}", onClick = { vm.add(group) }, enabled = enabled && !group.readOnly && vm.values[group.id].orEmpty().size < group.maximum,
                                modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
                        }
                    }
                } }
                if (!api.readOnly) item { Button(onClick = { if (vm.validate()) confirm = true }, enabled = enabled, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColorsPrimary()) { Text(if (vm.busy) "正在处理…" else api.actionTitle) } }
            }
            if (vm.uncertain) item { GrowthStatus("请返回学校记录核实", "上次操作结果未确认，已停止继续写入。", true) }
        }
        GrowthDialog(show = confirm, title = api.actionTitle, onDismissRequest = { if (!vm.busy) confirm = false }) {
            Column(Modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(api.confirmation)
                data?.groups.orEmpty().forEach { group ->
                    GrowthReadRow("资料栏目", awardText(group.title))
                    if (group.mode == "consent") GrowthReadRow("承诺", "本人已同意学校完整承诺书")
                    else if (group.mode == "selection") GrowthReadRow("关联记录", "已选择 ${vm.selections[group.id].orEmpty().size} 条")
                    else vm.values[group.id].orEmpty().forEach { row -> api.fields(group, row).filter { !it.hidden }.forEach { field -> GrowthReadRow(awardText(field.caption), if (field.kind in setOf("signature", "cache-upload")) { if (row[field.name].isNullOrBlank()) "无附件" else "已关联学校附件" } else awardText(row["${field.name}_DISPLAY"].orEmpty().ifBlank { row[field.name].orEmpty() })) } }
                }
                Button(onClick = { confirm = false; vm.submit() }, enabled = enabled, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColorsPrimary()) { Text("确认保存资料并提交学校") }
            }
        }
        GrowthDialog(show = deletion != null, title = "移除此条资料", onDismissRequest = { deletion = null }) {
            Column(Modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("最终确认保存资料时，此条资料的删除也会提交学校。")
                TextButton(text = "确认移除", onClick = { deletion?.let { vm.remove(it.first, it.second) }; deletion = null }, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
            }
        }
        GrowthDialog(show = leave, title = "尚有未保存的资料", onDismissRequest = { leave = false }) {
            Column(Modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("本页填写的资料尚未最终保存和提交。已上传的附件、签名仍保存在学校文件服务中。")
                TextButton(text = "继续填写", onClick = { leave = false }, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
                TextButton(text = "确认离开", onClick = onBack, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
            }
        }
        GrowthDialog(show = vm.optionsFor != null, title = vm.optionsFor?.third?.caption.orEmpty(), onDismissRequest = vm::closeOptions) {
            Column(Modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (vm.parents.isNotEmpty()) TextButton(text = "返回上一级", onClick = { vm.optionsFor?.let { vm.openOptions(it.first, it.second, it.third, vm.parents.dropLast(1)) } }, enabled = !vm.busy, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
                if (vm.options.isEmpty()) Text("暂无可选项")
                vm.options.forEach { option -> GrowthChoiceRow(option.label, { vm.choose(option) }, enabled = enabled, summary = if (option.parent) "选择下一级" else "") }
            }
        }
        GrowthDialog(show = vm.files != null, title = "学校附件", onDismissRequest = vm::closeFiles) {
            Column(Modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) { GrowthAttachmentList(vm.files.orEmpty(), onOpenWeb) }
        }
        GrowthDialog(show = vm.signature != null, title = "学校本人签名", onDismissRequest = vm::closeSignature) {
            Column(Modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                vm.signature?.let { (_, request) ->
                    val qr = remember(request) { runCatching { val matrix = QRCodeWriter().encode(request.url, BarcodeFormat.QR_CODE, 420, 420)
                        Bitmap.createBitmap(420, 420, Bitmap.Config.ARGB_8888).apply { val pixels = IntArray(420 * 420) { i -> if (matrix[i % 420, i / 420]) android.graphics.Color.BLACK else android.graphics.Color.WHITE }; setPixels(pixels, 0, 420, 0, 0, 420, 420) }.asImageBitmap()
                    }.getOrNull() }
                    Text("可用另一台设备扫描学校二维码，或在本机打开学校签名页。完成本人签名并保存后，返回这里读取结果。")
                    if (qr != null) Image(qr, contentDescription = "学校签名二维码", modifier = Modifier.size(210.dp))
                    TextButton(text = "本机打开学校签名页", onClick = { onOpenWeb(request.url) }, enabled = !vm.busy, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
                    Button(onClick = vm::checkSignature, enabled = enabled, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColorsPrimary()) { Text("已完成签名，读取学校结果") }
                }
            }
        }
    }
}
