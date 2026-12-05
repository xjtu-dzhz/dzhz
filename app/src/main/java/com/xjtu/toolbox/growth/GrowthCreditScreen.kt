package com.xjtu.toolbox.growth

import android.text.Html
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Assignment
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.xjtu.toolbox.ui.components.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal class GrowthCreditViewModel(val api: GrowthCreditApi, val id: String) : GrowthPageViewModel("学校学分服务暂不可用") {
    var detail by mutableStateOf<GrowthCreditCourse?>(null); private set
    var children by mutableStateOf<List<kotlinx.serialization.json.JsonObject>>(emptyList()); private set
    var busy by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    init { load() }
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
    GrowthAuthWatch(vm, onBack)
    fun back() { if (trail.size > 1) trail = trail.dropLast(1) else onBack() }
    BackHandler { back() }
    val title = creditText(current["KCMC"].growthText()).ifBlank { item.title }
    GrowthListPage(title, ::back, vm.busy && (vm.detail != null || vm.children.isNotEmpty()), vm::load) {
        vm.error?.let { item { GrowthErrorCard(it, vm::load) } }
        if (vm.busy && vm.detail == null && vm.children.isEmpty()) item { SkeletonList(rows = 3, rowHeight = 90.dp) }
        item { GrowthSection("课程完成情况") {
            GrowthFields(listOf("YQXS" to "要求学时", "YHXS" to "已获学时", "XS" to "学时", "YQXF" to "要求学分", "YHXF" to "已获学分", "XF" to "学分", "SFWC_DISPLAY" to "完成情况")
                .mapNotNull { (key, caption) -> current[key].growthText().takeIf(String::isNotBlank)?.let { caption to it } })
        } }
        items(vm.children, key = { it["KCDM"].growthText() }) { child ->
            val id = child["KCDM"].growthText()
            SecondaryEntry(Icons.Outlined.Assignment, MiuixTheme.colorScheme.primary, creditText(child["KCMC"].growthText()),
                listOf("YHXS" to "已获", "YQXS" to "要求").mapNotNull { (k, c) -> child[k].growthText().takeIf(String::isNotBlank)?.let { "$c $it 学时" } }.joinToString(" · ").ifBlank { "查看下级课程及认定明细" },
                status = child["SFWC_DISPLAY"].growthText().ifBlank { null },
                onClick = { if (!vm.busy && id.isNotBlank() && trail.none { it["KCDM"].growthText() == id } && trail.size < 20) trail = trail + child })
        }
        vm.detail?.let { detail ->
            val rule = detail.details["HQGZ"].growthText()
            if (rule.isNotBlank()) item { GrowthCard { GrowthFields(listOf("学时获取规则" to creditText(rule))) } }
            if (detail.records.isEmpty()) item { GrowthEmptyState("暂无已认定明细", "按学校学时获取规则完成课程或活动") }
            items(detail.records.indices.toList(), key = { it }) { i -> GrowthSection("认定记录 · ${i + 1}") {
                GrowthFields(detail.headers.map { creditText(it) to creditText(detail.records[i][it].growthText()) })
            } }
        }
    }
}
