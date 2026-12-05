package com.xjtu.toolbox.sports

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.History
import com.xjtu.toolbox.fitness.*
import com.xjtu.toolbox.ui.components.EmptyState
import com.xjtu.toolbox.ui.components.appTonalTextButtonColors
import com.xjtu.toolbox.util.QrBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal fun LazyListScope.sportsFitnessNotices(rows: List<SportsFitnessRecord>, target: SportsDestination.Notices, vm: CampusSportsViewModel) {
    if (rows.isEmpty()) item { EmptyState("暂无体测公告") }
    else item { SportsSectionTitle("学校公告") }
    itemsIndexed(rows) { _, row -> SportsChoice(row.title, row.summary, { vm.open(SportsDestination.Notice(row.id)) }, icon = Icons.Outlined.Campaign) }
    if (target.page > 1) item { TextButton("上一页", { vm.open(target.copy(page = target.page - 1), replace = true) }) }
    if (rows.size >= 10) item { TextButton("下一页", { vm.open(target.copy(page = target.page + 1), replace = true) }) }
}

internal fun LazyListScope.sportsExemptions(rows: List<SportsFitnessRecord>, vm: CampusSportsViewModel) {
    if (rows.isEmpty()) item { EmptyState("暂无免测 / 缓测申请") }
    else item { SportsSectionTitle("申请记录") }
    itemsIndexed(rows) { _, row -> SportsChoice(row.title, row.summary, { vm.open(SportsDestination.Exemption(row.id)) }, icon = Icons.Outlined.History) }
}

@Composable
internal fun SportsDocument(document: SportsFitnessDocument, onOpenWeb: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SportsFields(document.information.fields, document.information.title)
        if (document.links.isNotEmpty()) SportsSectionTitle("相关附件")
        document.links.forEachIndexed { index, raw ->
            val url = android.net.Uri.parse(raw)
            if (url.scheme == "https" && !url.host.isNullOrBlank()) {
                SportsChoice("附件 / 链接 ${index + 1}", url.lastPathSegment.orEmpty(), { onOpenWeb(raw) }, icon = Icons.Outlined.AttachFile)
            }
        }
    }
}

@Composable
internal fun SportsQrCode(value: String) {
    val bitmap = remember(value) { QrBitmap.generate(value, 640)?.asImageBitmap() }
    SportsCard {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (bitmap != null) Image(bitmap, "体测二维码", Modifier.sizeIn(maxWidth = 280.dp, maxHeight = 280.dp).fillMaxWidth().aspectRatio(1f))
            else Text("二维码生成失败，请刷新后重试。")
            Text("学号：$value", style = MiuixTheme.textStyles.body2)
        }
    }
}

@Composable
internal fun SportsExemptionForm(form: SportsExemptionForm, vm: CampusSportsViewModel) {
    // Separate saved-state keys even when the school changes the form while this page is absent.
    key(form) { SportsExemptionFormFields(form, vm) }
}

@Composable
private fun SportsExemptionFormFields(form: SportsExemptionForm, vm: CampusSportsViewModel) {
    var deferred by rememberSaveable(form) { mutableStateOf(false) }
    var reason by rememberSaveable(form) { mutableStateOf("") }
    var items by rememberSaveable(form) { mutableStateOf(if (form.wholeTest) (1..7).toList() else emptyList()) }
    val materials = remember(vm, form, vm.moduleVisit) { vm.exemptionMaterials(form) }
    var photos by materials::photos
    var reading by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            reading = true
            try {
                check(photos.size + uris.size <= 3) { "最多选择 3 张图片" }
                val selected = withContext(Dispatchers.IO) {
                    uris.map { uri -> context.contentResolver.openInputStream(uri)?.use(::sportsExemptionPhoto) ?: error("无法读取图片") }
                }
                photos = photos + selected
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) { vm.reportLocalFailure(e.message ?: "读取图片失败")
            } finally { reading = false }
        }
    }
    val enabled = !reading && !vm.busy && !vm.writeUncertain
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SportsSectionTitle("申请信息")
        SportsCard {
            Text("申请学年：${form.year}")
            SportsFilters(if (form.allowDeferred) listOf("免测申请", "缓测申请") else listOf("免测申请"),
                if (deferred) 1 else 0, onCard = true) { deferred = it == 1 }
            TextField(reason, { reason = it }, label = "申请原因", modifier = Modifier.fillMaxWidth(), enabled = enabled)
        }
        SportsSectionTitle("申请项目")
        SportsCard {
            if (form.wholeTest) Text("全部项目") else FITNESS_ITEM_DEFS.forEachIndexed { index, (_, label) ->
                val id = index + 1
                if (!form.hideBmi || id !in 1..2) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Checkbox(if (id in items) ToggleableState.On else ToggleableState.Off, onClick = {
                        items = if (id in items) items - id else items + id
                    }, enabled = enabled)
                    Text(label, modifier = Modifier.weight(1f), style = MiuixTheme.textStyles.body2)
                }
            }
        }
        SportsSectionTitle("图片材料")
        SportsCard {
            Text("已选 ${photos.size} / 3 张", style = MiuixTheme.textStyles.body2)
            photos.forEachIndexed { index, _ ->
                TextButton("移除材料 ${index + 1}", { photos = photos.filterIndexed { i, _ -> i != index } }, enabled = enabled)
            }
            TextButton(if (reading) "正在读取图片…" else "选择图片", { picker.launch(arrayOf("image/*")) },
                enabled = enabled && photos.size < 3, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
        }
        TextButton("提交申请", { vm.confirmExemption(form, SportsExemptionSubmission(deferred, reason, items.toSet(), photos)) },
            enabled = enabled && reason.isNotBlank() && items.isNotEmpty(), modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.textButtonColorsPrimary())
    }
}
