package com.xjtu.toolbox.growth

import android.app.DatePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.ui.components.*
import com.xjtu.toolbox.util.readLimitedBytes
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.time.LocalDate
import java.io.InputStream

/** 不依赖较新 Android 的 InputStream.readNBytes，并在读入内存前限制附件大小。 */
internal fun readGrowthFile(input: InputStream, maximum: Int): ByteArray = readLimitedBytes(input, maximum)

internal fun GrowthField.section(): String = when {
    name in setOf("BRCN", "BRQM") || kind == "cache-upload" -> "申请材料与承诺"
    group.isNotBlank() -> group
    name in GrowthRules.housingLocked -> "学籍信息"
    caption.contains("联系人") || caption.contains("电话") || caption.contains("手机") -> "联系信息"
    else -> "登记信息"
}

/** 字段的展示值：学校给了 `_DISPLAY` 就用它，否则原值。 */
internal fun growthDisplay(field: GrowthField, values: Map<String, String>): String =
    values["${field.name}_DISPLAY"].orEmpty().ifBlank { values[field.name].orEmpty() }

/** 本页当前不可编辑的字段（不随提交中的 busy 变，免得排版来回跳）。 */
internal fun growthFormReadOnly(vm: GrowthViewModel, field: GrowthField) = !vm.editing || field.readOnly ||
    (vm.service == GrowthService.HOUSING && field.name in GrowthRules.housingLocked)

/** 签名、承诺、附件有自己的排法，不进只读网格。 */
internal fun growthFormSpecial(field: GrowthField) = field.name in setOf("BRCN", "BRQM") || field.kind == "cache-upload"

/** 按原顺序把相邻、[readOnly] 相同的字段分段。 */
internal fun <T> growthEditRuns(fields: List<T>, readOnly: (T) -> Boolean): List<Pair<Boolean, List<T>>> =
    fields.fold(mutableListOf<Pair<Boolean, MutableList<T>>>()) { runs, field ->
        val flag = readOnly(field)
        if (runs.lastOrNull()?.first == flag) runs.last().second += field else runs += flag to mutableListOf(field)
        runs
    }

@Composable
internal fun GrowthFormField(
    field: GrowthField,
    vm: GrowthViewModel,
    values: Map<String, String>,
    onSign: () -> Unit,
    onUpload: () -> Unit,
    onOpenWeb: (String) -> Unit,
) {
    val readOnly = growthFormReadOnly(vm, field) || vm.busy || vm.loading || vm.uncertain
    val required = GrowthRules.required(vm.service, field, values)
    val label = field.caption + if (required && !readOnly) " *" else ""
    val value = values[field.name].orEmpty()
    when {
        field.name == "BRCN" -> GrowthReadRow(field.caption, "提交前请阅读并确认完整承诺书。本人须确保材料真实，遵守法律及校规，注意校外人身财产安全。")
        field.name == "BRQM" || field.kind == "cache-upload" -> {
            val signature = field.name == "BRQM"
            Column(Modifier.padding(vertical = 4.dp)) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    GrowthIcon(if (signature) Icons.Outlined.Draw else Icons.Outlined.AttachFile)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(label, style = MiuixTheme.textStyles.body2, fontWeight = FontWeight.Medium)
                        Text(if (value.isBlank()) { if (signature) "尚未签名" else "尚未上传材料" } else "已上传",
                            style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                }
                vm.files[field.name].orEmpty().forEach { file ->
                    ArrowPreference(title = if (signature) "查看本人签名" else file.name, onClick = { onOpenWeb(file.url) })
                }
                if (!readOnly) {
                    TextButton(text = if (signature) "手写签名" else "选择并上传附件", onClick = if (signature) onSign else onUpload,
                        colors = appTonalTextButtonColors(), modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp).fillMaxWidth())
                    Text(if (signature) "确认后将上传签名，申请需另行提交" else "支持 10 MB 以内文件，选择后立即上传",
                        Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp), style = MiuixTheme.textStyles.footnote2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
            }
        }
        else -> NativeRecordField(field, values, editable = !readOnly, onChange = { vm.update(field, it) }, onOptions = { vm.openOptions(field) },
            onUpload = onUpload, onFiles = {}, required = required)
    }
}

/** 必填、未填且本应用填不了的字段：只能去原系统补。选填的不挡提交，原值照旧带回。 */
internal fun growthBlockingFields(fields: List<GrowthField>, values: Map<String, String>, required: (GrowthField) -> Boolean = { it.required }) =
    fields.filter { !it.hidden && !it.readOnly && it.name !in setOf("BRQM", "BRCN") && !nativeRecordFieldSupported(it) && required(it) && values[it.name].isNullOrBlank() }

@Composable
internal fun GrowthActions(vm: GrowthViewModel, visible: List<GrowthField>) {
    val doc = vm.document ?: return
    if (vm.historyOpen || visible.isEmpty()) return
    if (!vm.uncertain && !vm.editing && !(doc.isUpdate && doc.writable)) return
    val values = GrowthRules.normalized(vm.service, vm.values, doc.settings)
    val required: (GrowthField) -> Boolean = { GrowthRules.required(vm.service, it, values) }
    val unsupported = growthBlockingFields(visible, values, required).isNotEmpty()
    val missing = visible.count { !growthFormReadOnly(vm, it) && required(it) && values[it.name].isNullOrBlank() }
    Column(Modifier.fillMaxWidth().background(AppCardColor).imePadding().navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val enabled = !vm.busy && !vm.loading
        when {
            vm.uncertain -> Button(onClick = vm::reload, enabled = enabled, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColorsPrimary()) { Text("刷新并核实结果") }
            !vm.editing -> Button(onClick = vm::edit, enabled = enabled, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColorsPrimary()) { Text("变更登记信息") }
            else -> {
                Text(when {
                    unsupported -> "有必填项需在学校原系统填写，填好后刷新再提交"
                    missing > 0 -> "还差 $missing 项必填（带 *）"
                    else -> "必填项已填完，提交前可再次核对"
                }, style = MiuixTheme.textStyles.footnote2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (vm.service == GrowthService.HOUSING) Button(onClick = { vm.prepare(true) }, enabled = enabled && !unsupported,
                        modifier = Modifier.weight(1f), colors = appTonalButtonColors()) { Text("保存草稿") }
                    Button(onClick = { vm.prepare(false) }, enabled = enabled && !unsupported, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColorsPrimary()) {
                        Text(if (vm.busy) "正在处理…" else if (vm.service == GrowthService.HOUSING) "核对并申请" else "核对并提交")
                    }
                }
            }
        }
    }
}
