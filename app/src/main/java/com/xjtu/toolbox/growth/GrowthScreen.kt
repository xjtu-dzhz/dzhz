package com.xjtu.toolbox.growth

import com.xjtu.toolbox.ui.components.AppPageScaffold
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.Color as AndroidColor
import android.provider.OpenableColumns
import android.text.Html
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.xjtu.toolbox.auth.LocalAuthExpiry
import com.xjtu.toolbox.auth.SiteSession
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.util.readLimitedBytes
import com.xjtu.toolbox.ui.components.*
import com.xjtu.toolbox.ui.glass.*
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import java.io.ByteArrayOutputStream

@Composable
fun GrowthScreen(site: SiteSession, service: GrowthService, accountId: String, onBack: () -> Unit, onOpenWeb: (String) -> Unit) {
    val instanceKey = "growth_${service.siteKey}_${System.identityHashCode(site)}_$accountId"
    key(instanceKey) { GrowthFormContent(site, service, instanceKey, onBack, onOpenWeb) }
}

@Composable
private fun GrowthFormContent(site: SiteSession, service: GrowthService, instanceKey: String, onBack: () -> Unit, onOpenWeb: (String) -> Unit) {
    val vm: GrowthViewModel = viewModel(key = instanceKey) { GrowthViewModel(site, service) }
    GrowthAuthWatch(vm, onBack, if (service == GrowthService.HOLIDAY) AppRoute.HolidayRegistration else AppRoute.OffCampusHousing)
    BackHandler(vm.historyOpen) { vm.backFromHistory() }
    val glass = rememberPageGlass()
    val scroll = rememberCouiTopAppBarScrollBehavior()
    var signatureField by remember { mutableStateOf<GrowthField?>(null) }
    var showHousingHelp by remember { mutableStateOf(false) }
    val pickAttachment = rememberGrowthAttachmentPicker(vm)
    val doc = vm.document
    val normalized = doc?.let { GrowthRules.normalized(service, vm.values, it.settings) }.orEmpty()
    val visible = doc?.fields.orEmpty().filter { GrowthRules.visible(service, it, normalized) }
    val listState = key(vm.historyOpen, vm.historyDetail != null) { rememberReportedLazyListState(scroll) }
    AppPageScaffold(
        topBar = {
            GlassTopAppBar(title = if (vm.historyOpen) "登记历史" else service.title, glass = glass, scrollBehavior = scroll,
                onBack = { if (!vm.backFromHistory()) onBack() }, actions = {
                    if (!vm.historyOpen) IconButton(onClick = vm::reload, enabled = !vm.busy && !vm.loading) {
                        Icon(Icons.Outlined.Refresh, "刷新学校记录")
                    }
                })
        },
        bottomBar = { GrowthActions(vm, visible) },
    ) { padding ->
        val top = padding.glassTop(glass)
        AppPullToRefresh(isRefreshing = vm.loading && doc != null, onRefresh = { if (!vm.historyOpen) vm.reload() },
            scrollBehavior = scroll, topPadding = top,
            modifier = Modifier.fillMaxSize().padding(padding.withoutTop(glass)).glassSource(glass)) {
            LazyColumn(Modifier.fillMaxSize().overScrollVertical(), state = listState,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = top + 12.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                growthFormFeedback(vm)
                if (vm.historyOpen) {
                    growthRegistrationHistory(vm)
                } else {
                    if (doc != null) growthRegistrationForm(
                        vm, doc, visible, normalized,
                        onShowHelp = { showHousingHelp = true },
                        onSign = { signatureField = it },
                        onUpload = pickAttachment,
                        onOpenWeb = onOpenWeb,
                    )
                    item {
                        GrowthCard { ArrowPreference(title = "学校原系统", summary = "查看学校页面或办理更多事项", onClick = { onOpenWeb(service.index) }) }
                    }
                }
            }
        }
        OptionsSheet(vm)
        ConfirmationSheet(vm)
        GrowthHousingHelp(showHousingHelp, onDismiss = { showHousingHelp = false }, onTemplate = { onOpenWeb(vm.api.housingTemplate) })
        signatureField?.let { field -> SignatureDialog(onDismiss = { signatureField = null }, onSigned = { bytes ->
            signatureField = null; vm.upload(field, "signature.png", { bytes }, signature = true)
        }) }
    }
}

private fun LazyListScope.growthFormFeedback(vm: GrowthViewModel) {
    if (vm.loading && vm.document == null) item { SkeletonList(rows = 4, rowHeight = 96.dp) }
    val error = if (vm.historyOpen) vm.historyError else vm.error
    error?.let { message -> item {
        GrowthErrorCard(message, onRetry = { if (vm.historyOpen) vm.retryHistory() else vm.reload() })
    } }
    vm.notice?.let { message -> item {
        DismissibleTipBanner(visible = true, text = message, onDismiss = { vm.notice = null }, title = "操作提示")
    } }
    if (vm.busy) item { LoadingState("正在处理，请稍候…", Modifier.fillMaxWidth()) }
}

@Composable
private fun GrowthHousingHelp(show: Boolean, onDismiss: () -> Unit, onTemplate: () -> Unit) {
    GrowthDialog(show = show, title = "申请须知", onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Column(Modifier, verticalArrangement = Arrangement.spacedBy(24.dp)) {
                GrowthHelpStep("1", "准备申请材料", "家长签字的知情同意书与保险凭证。可先下载下方模板。")
                GrowthHelpStep("2", "核对住宿与联系信息", "住宿地址详细到门牌号，确认本人电话与紧急联系人信息准确。")
                GrowthHelpStep("3", "上传并核对提交", "选择附件或确认签名后会立即上传。上传完成后，仍需单独确认提交申请。")
            }
            Button(onClick = onTemplate, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColorsPrimary()) { Text("下载家长知情同意书模板") }
        }
    }
}

@Composable
private fun rememberGrowthAttachmentPicker(vm: GrowthViewModel): (GrowthField) -> Unit {
    var uploadField by rememberSaveable { mutableStateOf<String?>(null) }
    var uploadUri by rememberSaveable { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uploadUri = uri?.toString()
        if (uri == null) uploadField = null
    }
    LaunchedEffect(uploadUri, vm.document, vm.loading, vm.busy) {
        val pending = uploadUri
        if (pending != null && vm.document != null && !vm.loading && !vm.busy) {
            val field = vm.document?.fields?.firstOrNull { it.name == uploadField }
            val uri = android.net.Uri.parse(pending)
            uploadUri = null; uploadField = null
            if (field == null || !vm.editing) { vm.notice = "附件字段已变化或当前不可编辑，请重新选择文件"; return@LaunchedEffect }
            vm.upload(field, name = runCatching { context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            } }.getOrNull() ?: "附件", readBytes = {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    readLimitedBytes(input, 10 * 1024 * 1024)
                } ?: error("无法读取所选文件")
            })
        }
    }
    return { field ->
        uploadField = field.name
        picker.launch(arrayOf("*/*"))
    }
}

private fun LazyListScope.growthRegistrationHistory(vm: GrowthViewModel) {
    val service = vm.service
    val detail = vm.historyDetail
    if (detail != null) {
        detail.fields.filter { GrowthRules.visible(service, it, detail.values) }.groupBy { it.section() }.forEach { (group, fields) ->
            item(key = "detail_$group") {
                GrowthSection(group) { GrowthFields(fields.map { it.caption to growthDisplay(it, detail.values) }) }
            }
        }
        item { TextButton(text = "返回记录列表", onClick = { vm.backFromHistory() }, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors()) }
    } else {
        if (vm.history.isEmpty() && !vm.busy && vm.historyError == null) item {
            GrowthEmptyState(title = "暂无登记历史", subtitle = "完成假期登记后，可在这里查看记录", icon = Icons.Outlined.History)
        }
        items(vm.history, key = { it["WID"].growthText() }) { row ->
            SecondaryEntry(icon = Icons.Outlined.CalendarMonth, color = MiuixTheme.colorScheme.primary,
                title = row["JJRDM_DISPLAY"].growthText().ifBlank { "假期登记" },
                summary = row["DJRQ"].growthText().ifBlank { "查看登记详情" },
                status = row["SHZT_DISPLAY"].growthText().takeIf { it.isNotBlank() },
                onClick = { if (!vm.busy) vm.detail(row["WID"].growthText()) })
        }
        if (!vm.historyEnd && vm.history.isNotEmpty()) item {
            TextButton(text = "加载更多", onClick = vm::loadHistory, enabled = !vm.busy, modifier = Modifier.fillMaxWidth(), colors = appTonalTextButtonColors())
        }
    }
}

private fun LazyListScope.growthRegistrationForm(
    vm: GrowthViewModel,
    doc: GrowthDocument,
    visible: List<GrowthField>,
    normalized: Map<String, String>,
    onShowHelp: () -> Unit,
    onSign: (GrowthField) -> Unit,
    onUpload: (GrowthField) -> Unit,
    onOpenWeb: (String) -> Unit,
) {
    val service = vm.service
    item {
        val title = when {
            vm.uncertain -> "请先核实操作结果"
            service == GrowthService.HOUSING -> doc.values["SHZT_DISPLAY"].orEmpty().ifBlank { if (vm.editing) "填写住宿申请" else "申请状态" }
            doc.isUpdate -> "已完成登记"
            visible.isEmpty() -> "当前无需登记"
            else -> "填写假期去向"
        }
        GrowthStatus(title, if (vm.uncertain) "上次操作结果尚未确认，请刷新学校记录后再操作。" else doc.message,
            warning = vm.uncertain, icon = if (doc.isUpdate) Icons.Outlined.CheckCircle else Icons.Outlined.Info)
    }
    item {
        GrowthCard {
            if (service == GrowthService.HOLIDAY) ArrowPreference(title = "登记历史", summary = "查看以往假期去向与登记详情",
                enabled = !vm.busy, onClick = vm::openHistory)
            else ArrowPreference(title = "申请须知与材料模板", summary = "家长知情同意书、保险凭证及填写要求", onClick = onShowHelp)
        }
    }
    visible.groupBy { it.section() }.forEach { (group, fields) ->
        item(key = "form_$group") {
            GrowthSection(group) {
                // 只读字段并成紧凑网格，可编辑的仍逐项一行
                growthEditRuns(fields) { growthFormReadOnly(vm, it) && !growthFormSpecial(it) }.forEachIndexed { index, (readOnly, run) ->
                    if (index > 0) CouiSectionDivider(startInset = 16.dp)
                    if (readOnly) GrowthFields(run.map { it.caption to growthDisplay(it, normalized) })
                    else run.forEachIndexed { i, field ->
                        if (i > 0) CouiSectionDivider(startInset = 16.dp)
                        GrowthFormField(field, vm, normalized, onSign = { onSign(field) },
                            onUpload = { onUpload(field) }, onOpenWeb = onOpenWeb)
                    }
                }
            }
        }
    }
}

@Composable private fun OptionsSheet(vm: GrowthViewModel) {
    val field = vm.optionField ?: return
    var query by remember(field.name, vm.optionPath.toList()) { mutableStateOf("") }
    val filtered = vm.options.filter { it.label.contains(query, ignoreCase = true) }
    val multi = field.kind in growthMultiOptionKinds
    val current = vm.values[field.name].orEmpty()
    val selected = if (multi) growthOptionIds(current).toSet() else setOf(current)
    GrowthOptionSheet(title = field.caption, onDismissRequest = vm::closeOptions) {
            AppSearchBar(query = query, onQueryChange = { query = it }, label = "搜索选项", modifier = Modifier.fillMaxWidth())
            if (vm.optionPath.isNotEmpty()) {
                Text(vm.optionPath.joinToString(" / ") { it.label }, style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                TextButton(text = "返回上一级", onClick = vm::optionsBack, colors = appTonalTextButtonColors())
            }
            when {
                vm.optionsLoading -> LoadingState("正在加载选项…")
                vm.optionsError != null -> GrowthErrorCard(vm.optionsError.orEmpty(), onRetry = vm::loadOptions)
                filtered.isEmpty() -> GrowthEmptyState(title = if (query.isNotBlank()) "没有匹配的选项" else "暂无可选项", subtitle = if (query.isNotBlank()) "试试其他关键词" else "请返回上一级或在原系统核实")
                else -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    filtered.forEach { option ->
                        CouiPreferenceItem(title = option.label, showChevron = option.parent, onClick = { vm.choose(option) },
                            trailing = {
                                if (!option.parent && option.id in selected) Icon(Icons.Outlined.Check, "已选择", tint = MiuixTheme.colorScheme.primary)
                            })
                    }
                }
            }
        if (multi) TextButton(text = "完成", onClick = vm::closeOptions, colors = appTonalTextButtonColors())
    }
}

@Composable private fun ConfirmationSheet(vm: GrowthViewModel) {
    val ready = vm.confirmation ?: return
    var remaining by remember(ready) { mutableIntStateOf(ready.seconds) }
    var agreed by remember(ready) { mutableStateOf(false) }
    LaunchedEffect(ready) { while (remaining > 0) { delay(1000); remaining-- } }
    GrowthDialog(show = true, title = if (ready.draft) "保存草稿" else "核对并提交", onDismissRequest = vm::dismissConfirmation) {
        Column(Modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (ready.draft) "本次只保存草稿，可稍后继续完善。" else "请核对以下信息，确认后将提交至学校系统。",
                    style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                val doc = vm.document
                val values = doc?.let { GrowthRules.normalized(vm.service, vm.values, it.settings) }.orEmpty()
                GrowthFields(doc?.fields.orEmpty().filter { it.name !in setOf("BRCN", "BRQM") && GrowthRules.visible(vm.service, it, values) }.mapNotNull { field ->
                    growthDisplay(field, values).takeIf(String::isNotBlank)?.let { field.caption to if (field.kind == "cache-upload") "已上传附件" else it }
                })
                ready.texts.forEach {
                    Text("本人承诺", style = MiuixTheme.textStyles.body1, fontWeight = FontWeight.SemiBold)
                    Text(Html.fromHtml(it, Html.FROM_HTML_MODE_LEGACY).toString(), style = MiuixTheme.textStyles.body2)
                }
            }
            if (ready.texts.isNotEmpty()) SwitchPreference(title = "已阅读并同意以上承诺", checked = agreed, onCheckedChange = { agreed = it },
                enabled = remaining == 0, summary = if (remaining > 0) "请阅读承诺书，还需 ${remaining} 秒" else "请本人确认")
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = vm::dismissConfirmation, modifier = Modifier.weight(1f), colors = appTonalButtonColors()) { Text("返回修改") }
                Button(onClick = vm::submit, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColorsPrimary(),
                    enabled = !vm.busy && remaining == 0 && (agreed || ready.texts.isEmpty())) {
                    Text(if (remaining > 0) "请阅读 ${remaining}s" else if (ready.draft) "确认保存" else "确认提交")
                }
            }
        }
    }
}
@Composable private fun SignatureDialog(onDismiss: () -> Unit, onSigned: (ByteArray) -> Unit) {
    val strokes = remember { mutableStateListOf<List<Offset>>() }
    var current by remember { mutableStateOf<List<Offset>>(emptyList()) }
    GrowthDialog(show = true, title = "本人手写签名", onDismissRequest = onDismiss) {
        Column(Modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("请在下方白色区域签名。确认后上传至学校系统，申请需另行提交。",
                style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            Canvas(Modifier.fillMaxWidth().aspectRatio(3f).clip(RoundedCornerShape(16.dp))
                .background(Color.White).border(1.dp, MiuixTheme.colorScheme.onSurface.copy(alpha = 0.16f), RoundedCornerShape(16.dp)).pointerInput(Unit) {
                detectDragGestures(onDragStart = { p -> current = listOf(Offset(p.x / size.width, p.y / size.height)) },
                    onDragEnd = { if (current.size > 1) strokes.add(current); current = emptyList() },
                    onDragCancel = { current = emptyList() }) { change, _ ->
                    change.consume(); current = current + Offset((change.position.x / size.width).coerceIn(0f, 1f), (change.position.y / size.height).coerceIn(0f, 1f))
                }
            }) {
                (strokes.toList() + listOf(current)).forEach { stroke -> stroke.zipWithNext().forEach { (a, b) ->
                    drawLine(Color.Black, Offset(a.x * size.width, a.y * size.height), Offset(b.x * size.width, b.y * size.height), strokeWidth = 3.dp.toPx())
                } }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { strokes.clear(); current = emptyList() }, modifier = Modifier.weight(1f), colors = appTonalButtonColors()) { Text("重新签名") }
                Button(enabled = strokes.isNotEmpty(), modifier = Modifier.weight(2f), colors = ButtonDefaults.buttonColorsPrimary(), onClick = {
                    val bitmap = Bitmap.createBitmap(1200, 400, Bitmap.Config.ARGB_8888)
                    val canvas = AndroidCanvas(bitmap); canvas.drawColor(AndroidColor.WHITE)
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.BLACK; strokeWidth = 5f; strokeCap = Paint.Cap.ROUND }
                    strokes.forEach { stroke -> stroke.zipWithNext().forEach { (a, b) -> canvas.drawLine(a.x * 1200, a.y * 400, b.x * 1200, b.y * 400, paint) } }
                    val bytes = ByteArrayOutputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it); it.toByteArray() }
                    bitmap.recycle(); onSigned(bytes)
                }) { Text("确认签名并上传") }
            }
        }
    }
}
