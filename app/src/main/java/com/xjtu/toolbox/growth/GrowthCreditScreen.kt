package com.xjtu.toolbox.growth

import com.xjtu.toolbox.ui.components.AppPageScaffold
import android.text.Html
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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

internal class GrowthCreditViewModel(val api: GrowthCreditApi, val id: String) : ViewModel() {
    var detail by mutableStateOf<GrowthCreditCourse?>(null); private set
    var children by mutableStateOf<List<kotlinx.serialization.json.JsonObject>>(emptyList()); private set
    var busy by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    init { load() }
    private fun failure(e: Exception): String { if (e is CancellationException) throw e; return e.message ?: "学校学分服务暂不可用" }
    fun load() {
        if (busy) return
        viewModelScope.launch { busy = true; error = null
            try { children = api.children(id); detail = if (children.isEmpty()) api.detail(id) else null }
            catch (e: Exception) { error = failure(e) }
            finally { busy = false }
        }
    }
}

private fun creditText(text: String) = Html.fromHtml(text, Html.FROM_HTML_MODE_LEGACY).toString().trim()

@Composable
internal fun GrowthCreditScreen(api: GrowthCreditApi, item: GrowthBusinessItem, instanceKey: String, onBack: () -> Unit) {
    var trail by remember { mutableStateOf(listOf(item.raw)) }
    val current = trail.last(); val id = current["KCDM"].growthText()
    val vm: GrowthCreditViewModel = viewModel(key = "credit_${instanceKey}_$id") { GrowthCreditViewModel(api, id) }
    fun back() { if (trail.size > 1) trail = trail.dropLast(1) else onBack() }
    BackHandler { back() }
    val glass = rememberPageGlass(); val scroll = rememberCouiTopAppBarScrollBehavior()
    val title = creditText(current["KCMC"].growthText()).ifBlank { item.title }
    AppPageScaffold(topBar = { GlassTopAppBar(title, glass, scroll, ::back) }) { padding ->
        val top = padding.glassTop(glass)
        LazyColumn(Modifier.fillMaxSize().padding(padding.withoutTop(glass)).glassSource(glass).overScrollVertical(), state = rememberReportedLazyListState(),
            contentPadding = PaddingValues(16.dp, top + 12.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            vm.error?.let { item { GrowthErrorCard(it, vm::load) } }
            if (vm.busy && vm.detail == null && vm.children.isEmpty()) item { SkeletonList(rows = 3, rowHeight = 90.dp) }
            item { GrowthSection("课程完成情况") {
                GrowthReadRow("课程", title)
                listOf("YQXS" to "要求学时", "YHXS" to "已获学时", "XS" to "学时", "YQXF" to "要求学分", "YHXF" to "已获学分", "XF" to "学分", "SFWC_DISPLAY" to "完成情况").forEach { (key, caption) ->
                    val value = current[key].growthText(); if (value.isNotBlank()) GrowthReadRow(caption, value)
                }
            } }
            items(vm.children, key = { it["KCDM"].growthText() }) { child -> GrowthCard {
                GrowthReadRow(creditText(child["KCMC"].growthText()), "查看下级课程及学校认定明细")
                TextButton(text = "查看完成明细", onClick = { if (trail.none { it["KCDM"].growthText() == child["KCDM"].growthText() } && trail.size < 20) trail = trail + child },
                    enabled = !vm.busy && child["KCDM"].growthText().isNotBlank() && trail.none { it["KCDM"].growthText() == child["KCDM"].growthText() }, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
            } }
            vm.detail?.let { detail ->
                val rule = detail.details["HQGZ"].growthText()
                if (rule.isNotBlank()) item { GrowthCard { GrowthReadRow("学时获取规则", creditText(rule)) } }
                if (detail.records.isEmpty()) item { GrowthEmptyState("暂无已认定明细", "按学校学时获取规则完成课程或活动") }
                items(detail.records.indices.toList(), key = { it }) { i -> GrowthSection("认定记录 · ${i + 1}") {
                    detail.headers.forEach { header -> GrowthReadRow(creditText(header), creditText(detail.records[i][header].growthText())) }
                } }
            }
        }
    }
}
