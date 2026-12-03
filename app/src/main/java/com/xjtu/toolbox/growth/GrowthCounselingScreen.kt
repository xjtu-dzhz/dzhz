package com.xjtu.toolbox.growth

import com.xjtu.toolbox.ui.components.AppPageScaffold
import android.text.Html
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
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
import kotlinx.serialization.json.JsonObject
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.utils.overScrollVertical

internal class GrowthCounselingViewModel(val api: GrowthCounselingApi) : ViewModel() {
    var search by mutableStateOf<GrowthCounselingSearch?>(null); private set
    var date by mutableStateOf(""); private set
    var teachers by mutableStateOf<List<JsonObject>>(emptyList()); private set
    var selected by mutableStateOf<JsonObject?>(null); private set
    var slots by mutableStateOf<List<GrowthCounselingSlot>>(emptyList()); private set
    var slotError by mutableStateOf<String?>(null); private set
    var busy by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    private fun failure(e: Exception): String { if (e is CancellationException) throw e; return e.message ?: "学校心理咨询服务暂不可用" }
    fun begin(kind: String, week: String) {
        if (busy) return
        viewModelScope.launch { busy = true; error = null; search = null; selected = null; teachers = emptyList(); slots = emptyList()
            try {
                val data = api.begin(kind, week); search = data; date = data.dates.firstOrNull().orEmpty()
                if (date.isNotBlank()) teachers = api.teachers(data, date)
            } catch (e: Exception) { error = failure(e) }
            finally { busy = false }
        }
    }
    fun chooseDate(value: String) {
        val data = search ?: return
        if (busy || value !in data.dates) return
        viewModelScope.launch { busy = true; error = null; date = value; selected = null; slots = emptyList(); teachers = emptyList()
            try { teachers = api.teachers(data, value) } catch (e: Exception) { error = failure(e) } finally { busy = false }
        }
    }
    fun teacher(value: JsonObject) {
        val data = search ?: return
        if (busy) return
        viewModelScope.launch { busy = true; slotError = null; slots = emptyList(); selected = value
            try { slots = api.slots(data, value, date) } catch (e: Exception) { slotError = failure(e) } finally { busy = false }
        }
    }
    fun clearTeacher() { if (!busy) { selected = null; slots = emptyList(); slotError = null } }
}

private fun counselingText(value: String) = Html.fromHtml(value, Html.FROM_HTML_MODE_LEGACY).toString().trim()

@Composable
internal fun GrowthCounselingScreen(api: GrowthCounselingApi, instanceKey: String, onBack: () -> Unit, onOpenWeb: (String) -> Unit) {
    val vm: GrowthCounselingViewModel = viewModel(key = "counseling_$instanceKey") { GrowthCounselingViewModel(api) }
    var kind by remember { mutableStateOf("2") }; var week by remember { mutableStateOf("2") }
    var dates by remember { mutableStateOf(false) }
    var form by remember { mutableStateOf<GrowthApplicationFormApi?>(null) }; var instance by remember { mutableIntStateOf(0) }
    AnimatedContent(form, modifier = Modifier.fillMaxSize(), transitionSpec = {
        val direction = if (targetState == null) -1 else 1
        (fadeIn(tween(220)) + slideInHorizontally(tween(220)) { it / 12 * direction }) togetherWith
            (fadeOut(tween(150)) + slideOutHorizontally(tween(220)) { -it / 12 * direction })
    }, label = "counselingRegistration") { currentForm ->
        if (currentForm != null) {
            BackHandler { form = null }
            GrowthAwardScreen(currentForm, GrowthBusinessItem("心理咨询预约", emptyList(), JsonObject(emptyMap())), "counseling_${instanceKey}_$instance", { form = null }, onOpenWeb)
        } else {

        fun back() { if (vm.selected != null) vm.clearTeacher() else onBack() }
        BackHandler { if (!vm.busy) back() }
        val glass = rememberPageGlass(); val scroll = rememberCouiTopAppBarScrollBehavior()
        AppPageScaffold(topBar = { GlassTopAppBar("心理咨询预约", glass, scroll, { if (!vm.busy) back() }) }) { padding ->
            val top = padding.glassTop(glass)
            LazyColumn(Modifier.fillMaxSize().padding(padding.withoutTop(glass)).glassSource(glass).overScrollVertical(), state = rememberReportedLazyListState(),
                contentPadding = PaddingValues(16.dp, top + 12.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item { GrowthActionGroup {
                    AppChipTabRow(listOf("2", "1"), kind, { if (!vm.busy) kind = it }, { if (it == "2") "轻咨询" else "正式咨询" }, containerColor = AppCardColor, bleed = 16.dp)
                    AppChipTabRow(listOf("1", "2"), week, { if (!vm.busy) week = it }, { if (it == "1") "本周" else "下周及以后" }, containerColor = AppCardColor, bleed = 16.dp)
                    TextButton(text = "查询学校可预约时段", onClick = { vm.begin(kind, week) }, enabled = !vm.busy, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth(), colors = appTonalTextButtonColors())
                } }
                vm.error?.let { item { GrowthStatus("暂时无法继续", it, true) } }
                if (vm.busy) item { SkeletonList(rows = 3, rowHeight = 90.dp) }
                vm.search?.let { search ->
                    item { GrowthSection("选择日期与咨询师") {
                        GrowthReadRow("当前查询", "${if (search.kind == "2") "轻咨询" else "正式咨询"} · ${if (search.week == "1") "本周" else "下周及以后"}")
                        GrowthReadRow("预约日期", vm.date.ifBlank { "当前没有开放日期" })
                        TextButton(text = "选择预约日期", onClick = { dates = true }, enabled = !vm.busy && search.dates.isNotEmpty(), modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth(), colors = appTonalTextButtonColors())
                    } }
                    if (!vm.busy && vm.teachers.isEmpty()) item { GrowthEmptyState("当日暂无可选咨询师", "可切换日期或咨询类型查询") }
                    itemsIndexed(vm.teachers, key = { index, teacher -> teacher["ZGH"].growthText().ifBlank { "$index" } }) { _, teacher -> GrowthSection(counselingText(teacher["XM"].growthText().ifBlank { teacher["ZXSXM"].growthText() }).ifBlank { "学校咨询师" }) {
                        listOf("XBDM_DISPLAY" to "性别", "XQDM_DISPLAY" to "校区", "SCFX" to "擅长方向", "GRJJ" to "个人介绍", "ZXSJJ" to "咨询师介绍").forEach { (key, caption) -> val value = teacher[key].growthText(); if (value.isNotBlank()) GrowthReadRow(caption, counselingText(value)) }
                        TextButton(text = "查看可约时段", onClick = { vm.teacher(teacher) }, enabled = !vm.busy, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth(), colors = appTonalTextButtonColors())
                    } }
                }
            }
            GrowthDialog(show = dates, title = "学校开放预约日期", onDismissRequest = { dates = false }) {
                Column(Modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) { vm.search?.dates.orEmpty().forEach { date -> TextButton(text = date, onClick = { dates = false; vm.chooseDate(date) }, enabled = !vm.busy, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth(), colors = appTonalTextButtonColors()) } }
            }
            GrowthDialog(show = vm.selected != null, title = "选择预约时段", onDismissRequest = vm::clearTeacher) {
                Column(Modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (vm.busy) Text("正在查询学校排班…")
                    else if (vm.slotError != null) GrowthErrorCard(checkNotNull(vm.slotError), { vm.selected?.let(vm::teacher) })
                    else if (vm.slots.isEmpty()) Text("该咨询师当日暂无可预约时段，请尝试其他日期或咨询师。")
                    vm.slots.forEach { slot ->
                        GrowthReadRow(counselingText(slot.campus["XQMC"].growthText()), "${vm.date} · ${counselingText(slot.time["SDMC"].growthText())} · ${counselingText(slot.time["DDMC"].growthText())}")
                        TextButton(text = "选择并填写本人登记资料", onClick = { val search = vm.search; val teacher = vm.selected; if (search != null && teacher != null) { form = api.form(search, teacher, vm.date, slot); instance++ } }, enabled = !vm.busy, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth(), colors = appTonalTextButtonColors())
                    }
                }
            }
        }
        }
    }
}
