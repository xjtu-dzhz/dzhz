package com.xjtu.toolbox.growth

import android.text.Html
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Assignment
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.xjtu.toolbox.ui.components.*
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal class GrowthFootprintViewModel(val api: GrowthFootprintApi, val item: GrowthBusinessItem) : GrowthPageViewModel("成长记录暂不可用") {
    var records by mutableStateOf<GrowthFootprintRecords?>(null); private set
    var busy by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var notice by mutableStateOf<String?>(null)
    var uncertain by mutableStateOf(false); private set
    var selected by mutableStateOf<JsonObject?>(null); private set
    var history by mutableStateOf<List<JsonObject>>(emptyList()); private set
    var withdraw by mutableStateOf(false); private set
    private var page = 0
    init { load() }
    fun load(more: Boolean = false) {
        if (busy || more && records?.hasMore != true) return
        viewModelScope.launch { busy = true; error = null
            try {
                val next = if (more) page + 1 else 1
                val data = api.records(item, next)
                records = if (more) data.copy(rows = records.orEmptyRows() + data.rows) else data
                page = next; if (!more) uncertain = false
            } catch (e: Exception) { error = failure(e) }
            finally { busy = false }
        }
    }
    private fun GrowthFootprintRecords?.orEmptyRows() = this?.rows.orEmpty()
    fun select(row: JsonObject) {
        if (busy) return
        selected = row; history = emptyList(); withdraw = false
        viewModelScope.launch { busy = true
            try {
                try { withdraw = api.canWithdraw(checkNotNull(records).category, row) } catch (e: Exception) { notice = failure(e) }
                try { history = api.history(row) } catch (e: Exception) { notice = failure(e) }
            }
            finally { busy = false }
        }
    }
    fun dismiss() { if (!busy) selected = null }
    fun perform(action: GrowthFootprintAction) {
        val row = selected ?: return
        if (busy || uncertain) return
        viewModelScope.launch { busy = true
            try {
                api.perform(item, row, action)
                if (action == GrowthFootprintAction.DELETE) records = records?.let { data -> data.copy(rows = data.rows.filter { it["WID"] != row["WID"] }) }
                selected = null; notice = "学校已确认${action.title}"
            }
            catch (e: Exception) { uncertain = true; notice = "操作结果尚未确认，请刷新学校记录核实。${failure(e)}" }
            finally { busy = false }
            if (!uncertain) load()
        }
    }
}

private fun footprintText(text: String) = Html.fromHtml(text, Html.FROM_HTML_MODE_LEGACY).toString().trim()

@Composable
internal fun GrowthFootprintScreen(api: GrowthFootprintApi, item: GrowthBusinessItem, instanceKey: String, onBack: () -> Unit, onOpenWeb: (String) -> Unit) {
    val vm: GrowthFootprintViewModel = viewModel(key = "footprint_$instanceKey") { GrowthFootprintViewModel(api, item) }
    var form by remember { mutableStateOf<GrowthApplicationFormApi?>(null) }
    var formInstance by remember { mutableIntStateOf(0) }
    var confirm by remember { mutableStateOf<GrowthFootprintAction?>(null) }
    fun edit(row: JsonObject?, action: GrowthFootprintAction, viewing: Boolean = false) { form = api.form(item, row, action, viewing); formInstance++; vm.dismiss() }
    if (form != null) { GrowthAwardScreen(checkNotNull(form), item, "footprint_${instanceKey}_$formInstance", { form = null; vm.load() }, onOpenWeb); return }
    GrowthAuthWatch(vm, onBack)
    val category = vm.records?.category
    val listState = rememberLazyListState()
    val selected = vm.selected
    fun shown(row: JsonObject) = category?.fields.orEmpty().filter { !it.hidden }.map { footprintText(it.caption) to footprintText(growthDisplay(it, growthValues(row))) }
    if (selected != null && category != null) {
        BackHandler { vm.dismiss() }
        GrowthListPage("记录详情", vm::dismiss, content = {
            vm.notice?.let { item { DismissibleTipBanner(true, it, { vm.notice = null }) } }
            item { GrowthSection("记录内容") { GrowthFields(shown(selected)) } }
            if (vm.history.isNotEmpty()) item { GrowthSection("审核流程") { GrowthTimeline(vm.history.flatMap { step ->
                val title = footprintText(step["DQZTDM_DISPLAY"].growthText()).ifBlank { "审核环节" }
                val opinions = (step["SHYJ"] as? kotlinx.serialization.json.JsonArray)?.filterIsInstance<JsonObject>().orEmpty()
                if (opinions.isEmpty()) listOf(GrowthStep(title)) else opinions.map { opinion ->
                    GrowthStep(title, opinion["SHSJ"].growthText(),
                        listOf(opinion["SHR"].growthText(), footprintText(opinion["SHYJ"].growthText())).filter(String::isNotBlank).joinToString(" · "))
                }
            }) } }
            if (vm.busy) item { LoadingState("正在读取办理信息…", Modifier.fillMaxWidth()) }
            item { GrowthActionGroup {
                TextButton(text = "查看完整学校表单及附件", onClick = { edit(selected, GrowthFootprintAction.SAVE, true) }, enabled = !vm.busy, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
                if (api.editable(category, selected)) {
                    TextButton(text = "编辑并保存", onClick = { edit(selected, GrowthFootprintAction.SAVE) }, enabled = !vm.busy && !vm.uncertain, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
                    if (category.audit) TextButton(text = "编辑并提交审核", onClick = { edit(selected, GrowthFootprintAction.SUBMIT) }, enabled = !vm.busy && !vm.uncertain, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
                    TextButton(text = "删除此记录", onClick = { confirm = GrowthFootprintAction.DELETE }, enabled = !vm.busy && !vm.uncertain, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
                }
                if (vm.withdraw) TextButton(text = "撤回申请", onClick = { confirm = GrowthFootprintAction.WITHDRAW }, enabled = !vm.busy && !vm.uncertain, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
            } }
        }, overlay = { FootprintConfirm(vm, confirm) { confirm = null } })
        return
    }
    BackHandler { if (!vm.busy) onBack() }
    GrowthListPage(footprintText(item.title), { if (!vm.busy) onBack() }, vm.busy && vm.records != null, { vm.load() }, state = listState, content = {
            vm.notice?.let { item { DismissibleTipBanner(true, it, { vm.notice = null }) } }
            vm.error?.let { item { GrowthErrorCard(it, { vm.load() }) } }
            if (vm.busy && vm.records == null) item { SkeletonList(rows = 3, rowHeight = 90.dp) }
            if (category != null) {
                item { GrowthStatus(if (category.audit) "本项目需要学校审核" else "本项目直接保存", if (category.canMaintain) "可以新增记录；已有记录能否编辑由学校审核状态决定。" else "学校当前未开放维护，可查看已有记录。") }
                if (category.canMaintain) item { GrowthActionGroup {
                    TextButton(text = "新增并保存记录", onClick = { edit(null, GrowthFootprintAction.SAVE) }, enabled = !vm.busy && !vm.uncertain, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
                    if (category.audit) TextButton(text = "新增并提交审核", onClick = { edit(null, GrowthFootprintAction.SUBMIT) }, enabled = !vm.busy && !vm.uncertain, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
                } }
                if (vm.records?.rows.isNullOrEmpty()) item { GrowthEmptyState("暂无成长记录", "可在学校允许维护时添加记录") }
                itemsIndexed(vm.records?.rows.orEmpty(), key = { i, row -> row["WID"].growthText().ifBlank { "$i" } }) { _, row ->
                    val fields = shown(row).filter { it.second.isNotBlank() }
                    SecondaryEntry(Icons.Outlined.Assignment, MiuixTheme.colorScheme.primary, fields.firstOrNull()?.second ?: "成长记录",
                        fields.drop(1).take(2).joinToString(" · ") { it.second }, onClick = { vm.select(row) })
                }
                if (vm.records?.hasMore == true) item { TextButton(text = "加载更多", onClick = { vm.load(true) }, enabled = !vm.busy, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors()) }
            }
    })
}

@Composable private fun FootprintConfirm(vm: GrowthFootprintViewModel, action: GrowthFootprintAction?, dismiss: () -> Unit) {
    GrowthDialog(show = action != null, title = action?.title.orEmpty(), onDismissRequest = { if (!vm.busy) dismiss() }) {
        Column(Modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(if (action == GrowthFootprintAction.DELETE) "将从学校删除这条成长记录。删除后无法从本页恢复。" else "将向学校撤回当前申请，请确认。")
            Button(onClick = { action?.let(vm::perform); dismiss() }, enabled = !vm.busy && !vm.uncertain, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColorsPrimary()) { Text("确认${action?.title.orEmpty()}") }
        }
    }
}
