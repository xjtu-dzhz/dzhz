package com.xjtu.toolbox.growth

import com.xjtu.toolbox.ui.components.AppPageScaffold
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.text.Html
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MeetingRoom
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.xjtu.toolbox.auth.*
import com.xjtu.toolbox.ui.components.*
import com.xjtu.toolbox.ui.glass.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import java.time.*

internal class GrowthSpaceViewModel(private val manager: SessionManager) : ViewModel() {
    private var api: GrowthSpaceApi? = null
    var resources by mutableStateOf<List<GrowthSpaceResource>>(emptyList()); private set
    var places by mutableStateOf<List<GrowthSpacePlace>>(emptyList()); private set
    var reservations by mutableStateOf<List<GrowthSpaceReservation>>(emptyList()); private set
    var slots by mutableStateOf<List<GrowthSpaceSlot>>(emptyList()); private set
    var selected by mutableStateOf<GrowthSpaceResource?>(null); private set
    var date by mutableStateOf(LocalDate.now(ZoneId.of("Asia/Shanghai"))); private set
    var loading by mutableStateOf(false); private set
    var busy by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var notice by mutableStateOf<String?>(null)
    var uncertain by mutableStateOf(false); private set
    var draft by mutableStateOf<GrowthSpaceDraft?>(null); private set
    var hasMore by mutableStateOf(false); private set
    private var page = 0
    init { refresh() }
    private fun failure(e: Exception): String {
        if (e is CancellationException) throw e
        return e.message ?: "公共资源服务暂不可用"
    }
    private suspend fun connected(): GrowthSpaceApi {
        synchronized(manager) {
            if (manager.getSiteOrNull("ss_growth_space") == null) manager.register(GrowthSpaceSession())
        }
        val site = manager.ensureSite("ss_growth_space", userInitiated = true)
        return GrowthSpaceApi(site).also { api = it }
    }
    fun refresh() {
        if (loading || busy) return
        viewModelScope.launch {
            loading = true; error = null
            try {
                val client = connected()
                val newPlaces = client.places()
                val newResources = client.resources()
                val records = client.reservations(1)
                val resource = newResources.firstOrNull { it.id == selected?.id }
                val board = resource?.let { client.board(it.id, date) }.orEmpty()
                places = newPlaces; resources = newResources; reservations = records.rows; page = 1
                if (uncertain) { draft = null; notice = "记录已刷新，旧申请草稿已关闭。请先核对学校记录，勿重复申请同一活动和时段。" }
                hasMore = records.rows.size < records.total; selected = resource; slots = board; uncertain = false
            } catch (e: Exception) { error = failure(e) }
            finally { loading = false }
        }
    }
    fun changeDate(day: LocalDate) {
        val resource = selected
        if (resource != null) select(resource, day) else date = day
    }
    fun select(resource: GrowthSpaceResource, day: LocalDate = date) {
        if (loading || busy) return
        viewModelScope.launch {
            loading = true; error = null
            selected = resource; date = day; slots = emptyList()
            try { slots = (api ?: connected()).board(resource.id, day) }
            catch (e: Exception) { error = failure(e) }
            finally { loading = false }
        }
    }
    fun more() {
        if (loading || busy || !hasMore) return
        viewModelScope.launch {
            loading = true
            try {
                val next = (api ?: connected()).reservations(page + 1)
                val all = (reservations + next.rows).distinctBy { it.id }
                hasMore = all.size > reservations.size && all.size < next.total
                reservations = all; page++
            } catch (e: Exception) { error = failure(e) }
            finally { loading = false }
        }
    }
    fun edit(record: GrowthSpaceReservation? = null) {
        if (loading || busy || uncertain) return
        if (record == null) {
            val resource = selected ?: return
            draft = GrowthSpaceDraft(resource.id, "", "", "", "", date.toString(), "", "")
        } else {
            if (record.status == 0) return
            val resource = resources.firstOrNull { it.id == record.resource } ?: return
            selected = resource
            draft = GrowthSpaceDraft(resource.id, record.activity, record.organization, record.scale, record.phone,
                record.start.take(10), record.start.substringAfter(' ').take(5), if (record.end.take(10) == LocalDate.parse(record.start.take(10)).plusDays(1).toString() && record.end.substringAfter(' ').take(5) == "00:00") "24:00" else record.end.substringAfter(' ').take(5), record.id)
        }
    }
    fun update(value: GrowthSpaceDraft) { if (!busy && !uncertain) draft = value }
    fun close() { if (!busy) draft = null }
    fun save(accepted: Boolean, done: () -> Unit) {
        val value = draft ?: return
        val resource = resources.firstOrNull { it.id == value.resource } ?: return
        if (busy || loading || uncertain) return
        try { value.validate(resource, emptyList()) } catch (e: Exception) { notice = failure(e); return }
        viewModelScope.launch {
            busy = true; error = null
            var writing = false
            try {
                (api ?: connected()).save(value, resource, accepted) { writing = true }
                draft = null; notice = "学校已确认${if (value.id == null) "提交" else "修改"}申请"; done()
            } catch (e: Exception) {
                uncertain = writing
                notice = if (writing) "申请结果未确认，请刷新记录核实后再操作。${failure(e)}" else "提交前查询或校验失败，尚未发送申请；草稿已保留，可重试。${failure(e)}"
            }
            finally { busy = false }
            if (!uncertain && draft == null) refresh()
        }
    }
    fun cancel(record: GrowthSpaceReservation) {
        if (busy || loading || uncertain || record.status !in setOf(1, 2)) return
        viewModelScope.launch {
            busy = true
            try { (api ?: connected()).cancel(record.id); notice = "学校已确认撤销申请" }
            catch (e: Exception) { uncertain = true; notice = "撤销结果未确认，请刷新记录核实。${failure(e)}" }
            finally { busy = false }
            if (!uncertain) refresh()
        }
    }
}

private fun spaceText(text: String) = Html.fromHtml(text, Html.FROM_HTML_MODE_LEGACY).toString().trim()
private fun spaceStatus(status: Int) = listOf("已撤销", "待审核", "已通过", "已拒绝").getOrNull(status) ?: "学校状态 $status"

@Composable
fun GrowthSpaceScreen(manager: SessionManager, accountKey: String, onBack: () -> Unit) {
    val vm: GrowthSpaceViewModel = viewModel(key = "growth_space_$accountKey") { GrowthSpaceViewModel(manager) }
    val context = LocalContext.current
    var tab by rememberSaveable { mutableStateOf("场地") }
    var place by rememberSaveable { mutableStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var resourceDetails by remember { mutableStateOf(false) }
    var record by remember { mutableStateOf<GrowthSpaceReservation?>(null) }
    var cancel by remember { mutableStateOf<GrowthSpaceReservation?>(null) }
    var confirm by remember { mutableStateOf(false) }
    var accepted by remember(vm.draft?.resource, vm.draft?.id) { mutableStateOf(false) }
    val glass = rememberPageGlass()
    val scroll = rememberCouiTopAppBarScrollBehavior()
    fun pickDate(value: LocalDate, apply: (LocalDate) -> Unit) {
        DatePickerDialog(context, { _, y, m, d -> apply(LocalDate.of(y, m + 1, d)) }, value.year, value.monthValue - 1, value.dayOfMonth).show()
    }
    AppPageScaffold(topBar = { GlassTopAppBar("公共空间申请", glass = glass, scrollBehavior = scroll, onBack = onBack) }) { padding ->
        val top = padding.glassTop(glass)
        AppPullToRefresh(vm.loading && vm.resources.isNotEmpty(), vm::refresh, scrollBehavior = scroll, topPadding = top,
            modifier = Modifier.fillMaxSize().padding(padding.withoutTop(glass)).glassSource(glass)) {
            LazyColumn(Modifier.fillMaxSize().overScrollVertical(), state = rememberReportedLazyListState(),
                contentPadding = PaddingValues(16.dp, top + 12.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item { AppChipTabRow(listOf("场地", "物资", "我的申请"), tab, { tab = it }, label = { it }) }
                vm.error?.let { item { GrowthErrorCard(it, vm::refresh) } }
                vm.notice?.let { item { DismissibleTipBanner(true, it, { vm.notice = null }) } }
                if (vm.uncertain) item { GrowthStatus("请先核实申请记录", "上次操作的返回结果未确认，刷新成功后可继续办理。", warning = true) }
                if (vm.loading && vm.resources.isEmpty()) item { SkeletonList(rows = 4, rowHeight = 80.dp) }
                if (tab == "我的申请") {
                    if (!vm.loading && vm.reservations.isEmpty() && vm.error == null) item { GrowthEmptyState("暂无申请记录", "提交的资源申请将在这里显示") }
                    items(vm.reservations, key = { it.id }) { row ->
                        SecondaryEntry(Icons.Outlined.MeetingRoom, MiuixTheme.colorScheme.primary,
                            row.activity, "${vm.resources.firstOrNull { it.id == row.resource }?.title.orEmpty()}\n${row.start} — ${row.end}",
                            status = spaceStatus(row.status), onClick = { record = row })
                    }
                    if (vm.hasMore) item { TextButton(if (vm.loading) "正在加载…" else "加载更多申请", vm::more,
                        enabled = !vm.loading && !vm.busy, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors()) }
                } else {
                    item { AppSearchBar(query, { query = it }, label = "搜索资源", modifier = Modifier.fillMaxWidth()) }
                    item { AppChipTabRow(listOf(0) + vm.places.map { it.id }, place, { place = it },
                        label = { id -> vm.places.firstOrNull { it.id == id }?.title ?: "全部地点" }) }
                    item { GrowthCard { ArrowPreference("预约日期", summary = vm.date.toString(), onClick = {
                        pickDate(vm.date, vm::changeDate)
                    }) } }
                    val visible = vm.resources.filter { it.device == (tab == "物资") && (place == 0 || it.place == place) && it.title.contains(query, true) }
                    if (!vm.loading && visible.isEmpty() && vm.error == null) item { GrowthEmptyState("暂无符合条件的资源", "试试其他地点或关键词") }
                    items(visible, key = { it.id }) { resource ->
                        SecondaryEntry(Icons.Outlined.MeetingRoom, MiuixTheme.colorScheme.primary, resource.title,
                            "${vm.places.firstOrNull { it.id == resource.place }?.title.orEmpty()} · ${resource.startHour}:00–${resource.endHour}:00",
                            onClick = { if (!vm.loading && !vm.busy) { vm.select(resource); resourceDetails = true } })
                    }

                }
            }
        }
        GrowthDialog(resourceDetails && vm.selected != null, title = "资源详情与时段", onDismissRequest = { resourceDetails = false }) {
            vm.selected?.let { resource ->
                Column(Modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column(Modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(resource.title, style = MiuixTheme.textStyles.title3)
                        GrowthReadRow("预约日期", vm.date.toString())
                        GrowthReadRow("开放时间", "${resource.startHour}:00 — ${resource.endHour}:00")
                        if (resource.notice.isNotBlank()) GrowthReadRow("使用要求", spaceText(resource.notice))
                        Text("已占用时段", style = MiuixTheme.textStyles.body1)
                        when {
                            vm.loading -> Text("正在读取学校排班…")
                            vm.error != null -> GrowthErrorCard(vm.error.orEmpty(), { vm.select(resource) })
                            vm.slots.isEmpty() -> Text("当日暂无占用记录，可填写申请。", style = MiuixTheme.textStyles.body2)
                            else -> vm.slots.forEach { GrowthReadRow(vm.date.toString(), "${it.start.toLocalTime()} — ${it.end.toLocalTime()}") }
                        }
                    }
                    Button(onClick = { resourceDetails = false; vm.edit() }, enabled = !vm.loading && !vm.busy && !vm.uncertain && vm.error == null,
                        modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColorsPrimary()) { Text("填写资源申请") }
                }
            }
        }
        GrowthDialog(record != null, title = "申请详情", onDismissRequest = { record = null }) {
            record?.let { row ->
                Column(Modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    GrowthReadRow("活动名称", row.activity); GrowthReadRow("申请组织", row.organization)
                    GrowthReadRow("活动人数", row.scale); GrowthReadRow("联系电话", row.phone)
                    GrowthReadRow("时间", "${row.start} — ${row.end}"); GrowthReadRow("状态", spaceStatus(row.status))
                    if (row.reason.isNotBlank()) GrowthReadRow("审核原因", row.reason)
                    if (row.status != 0) TextButton("修改申请", { record = null; vm.edit(row) }, enabled = !vm.busy && !vm.loading && !vm.uncertain,
                        modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
                    if (row.status in setOf(1, 2)) TextButton("撤销申请", { record = null; cancel = row }, enabled = !vm.busy && !vm.loading && !vm.uncertain,
                        modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
                }
            }
        }
        GrowthDialog(vm.draft != null && !confirm, title = if (vm.draft?.id == null) "资源申请" else "修改申请", onDismissRequest = vm::close) {
            vm.draft?.let { draft ->
                val resource = vm.resources.firstOrNull { it.id == draft.resource }
                Column(Modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(resource?.title.orEmpty(), style = MiuixTheme.textStyles.title3)
                    Text(spaceText(resource?.notice.orEmpty()).ifBlank { "学校未提供额外使用说明" }, style = MiuixTheme.textStyles.body2)
                    TextField(draft.activity, { vm.update(draft.copy(activity = it)) }, label = "活动名称 *", enabled = !vm.busy, modifier = Modifier.fillMaxWidth())
                    TextField(draft.organization, { vm.update(draft.copy(organization = it)) }, label = "申请组织 *", enabled = !vm.busy, modifier = Modifier.fillMaxWidth())
                    TextField(draft.scale, { vm.update(draft.copy(scale = it)) }, label = "活动人数 *", enabled = !vm.busy, modifier = Modifier.fillMaxWidth())
                    TextField(draft.phone, { vm.update(draft.copy(phone = it)) }, label = "手机号码 *", enabled = !vm.busy, modifier = Modifier.fillMaxWidth())
                    ArrowPreference("日期", summary = draft.date, onClick = { pickDate(LocalDate.parse(draft.date)) { vm.update(draft.copy(date = it.toString())) } })
                    listOf(true, false).forEach { start ->
                        val value = if (start) draft.start else draft.end
                        ArrowPreference(if (start) "开始时间" else "结束时间", summary = value.ifBlank { "请选择" }, onClick = {
                            val time = runCatching { LocalTime.parse(value) }.getOrElse { LocalTime.NOON }
                            TimePickerDialog(context, { _, h, m -> val text = LocalTime.of(h, m).toString()
                                vm.update(if (start) draft.copy(start = text) else draft.copy(end = text)) }, time.hour, time.minute, true).show()
                        })
                    }
                    if (resource?.endHour == 24) TextButton(text = "结束时间设为当日 24:00", onClick = { vm.update(draft.copy(end = "24:00")) }, enabled = !vm.busy, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
                    TextButton(if (accepted) "已阅读并同意资源使用要求 ✓" else "阅读完毕，同意资源使用要求", { accepted = !accepted },
                        modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
                    Button({ confirm = true }, enabled = accepted && !vm.busy && !vm.uncertain, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColorsPrimary()) { Text("核对并提交") }
                }
            }
        }
        GrowthDialog(confirm, title = "确认资源申请", onDismissRequest = { if (!vm.busy) confirm = false }) {
            vm.draft?.let { draft ->
                Column(Modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("将向学校提交以下${if (draft.id == null) "申请" else "修改"}，请确认信息和资源使用要求。")
                    GrowthReadRow("活动 / 组织", "${draft.activity}\n${draft.organization}")
                    GrowthReadRow("日期与时段", "${draft.date} ${draft.start}–${draft.end}")
                    GrowthReadRow("人数 / 联系电话", "${draft.scale} 人\n${draft.phone}")
                    vm.notice?.let { Text(it, color = MiuixTheme.colorScheme.error) }
                    if (vm.uncertain) TextButton("刷新并核实学校记录", { confirm = false; vm.refresh() }, enabled = !vm.busy, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
                    Button({ vm.save(accepted) { confirm = false } }, enabled = !vm.busy && !vm.uncertain, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColorsPrimary()) { Text(if (vm.busy) "正在提交…" else "确认提交学校") }
                    TextButton("返回修改", { confirm = false }, enabled = !vm.busy, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
                }
            }
        }
        GrowthDialog(cancel != null, title = "确认撤销申请", onDismissRequest = { cancel = null }) {
            cancel?.let { row -> Column(Modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("将撤销“${row.activity}”的资源申请，确认后学校将释放对应时段。")
                Button({ cancel = null; vm.cancel(row) }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColorsPrimary()) { Text("确认撤销") }
            } }
        }
    }
}
