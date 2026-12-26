package com.xjtu.toolbox.agent

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.ui.components.AppCheckRow
import com.xjtu.toolbox.ui.components.AppSearchBar
import com.xjtu.toolbox.ui.components.Switch
import io.github.xjtudzhz.pinyin.matchesSearch
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog

enum class StudyAccess(val action: String) {
    NOTIFICATIONS("允许常驻通知"),
    USAGE("使用情况访问"),
    ACCESSIBILITY("无障碍设置"),
    OVERLAY("允许悬浮窗"),
    READY("开始督学"),
}

data class StudyApp(val id: String, val name: String)

@Composable
fun StudyReminderPanel(
    running: Boolean,
    access: StudyAccess,
    selected: Set<String>,
    loadApps: suspend () -> List<StudyApp>,
    saveSelection: (Set<String>) -> Unit,
    onAction: () -> Unit,
    experimental: Boolean,
    onExperimentalChange: (Boolean) -> Unit,
) {
    var picking by remember { mutableStateOf(false) }
    Text("小岱督学", style = MiuixTheme.textStyles.title3)
    Text(
        "打开所选应用时，小岱会探头提醒，五分钟内最多一次。仅在本机判断，不保存或上传使用记录，不调用 AI。可从常驻通知停止督学。",
        style = MiuixTheme.textStyles.footnote1,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
    )
    StudyDetectionMode(running, experimental, onExperimentalChange)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!running) {
            TextButton(
                text = if (selected.isEmpty()) "选择应用" else "已选 ${selected.size} 个应用",
                modifier = Modifier.weight(1f),
                onClick = { picking = true },
            )
        }
        if (running || selected.isNotEmpty()) {
            TextButton(
                text = if (running) "停止督学" else access.action,
                colors = ButtonDefaults.textButtonColorsPrimary(),
                modifier = Modifier.weight(1f),
                onClick = onAction,
            )
        }
    }
    if (picking) {
        val apps by produceState<List<StudyApp>?>(null) { value = loadApps() }
        var draft by remember { mutableStateOf(selected) }
        var query by remember { mutableStateOf("") }
        WindowDialog(show = true, title = "在哪些应用里提醒我", onDismissRequest = { picking = false }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AppSearchBar(query = query, onQueryChange = { query = it }, label = "搜索应用")
                val matches = remember(apps, query) {
                    apps.orEmpty().filter { query.isBlank() || it.name.matchesSearch(query.trim()) }
                }
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 300.dp)) {
                    if (matches.isEmpty()) item {
                        Text(if (apps == null) "正在读取应用列表…" else "没有找到应用")
                    }
                    items(matches, key = { it.id }) { app ->
                        AppCheckRow(app.name, app.id in draft) {
                            draft = if (app.id in draft) draft - app.id else draft + app.id
                        }
                    }
                }
                TextButton(
                    text = "确认（${draft.size}）",
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        saveSelection(draft)
                        picking = false
                    },
                )
            }
        }
    }
}

@Composable
private fun StudyDetectionMode(
    running: Boolean,
    experimental: Boolean,
    onExperimentalChange: (Boolean) -> Unit,
) {
    var confirming by remember(running, experimental) { mutableStateOf(false) }
    val label = "无障碍检测（实验性）"
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MiuixTheme.textStyles.body2)
            Text("高敏感权限", style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.error)
        }
        Switch(
            checked = experimental,
            enabled = !running,
            modifier = Modifier.semantics { contentDescription = "$label，高敏感权限" },
            onCheckedChange = { enabled ->
                if (!running) {
                    if (enabled) confirming = true else onExperimentalChange(false)
                }
            },
        )
    }
    val details = if (experimental) {
        "需手动开启无障碍服务，无需使用情况访问权限。仅用窗口切换时的应用包名判断是否提醒，不读取页面内容，不代你点击。" +
            "部分系统可能漏报。停止督学后可切回低频检测，并在系统设置的「无障碍」中关闭服务。"
    } else {
        "默认每 10 秒检查一次前台应用，提醒可能延迟约 10 秒。低频检测需要使用情况访问权限，无需无障碍权限。"
    }
    Text(
        if (running && !experimental) "$details 停止督学后才能切换模式。" else details,
        style = MiuixTheme.textStyles.footnote1,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
    )
    if (confirming) {
        WindowDialog(show = true, title = "切换到无障碍检测？", onDismissRequest = { confirming = false }) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Android 无障碍服务属于高敏感权限，可感知其他应用的窗口变化。督学期间，小岱只使用窗口切换时的应用包名，在本机判断是否要提醒你。" +
                        "不读取页面内容，不代你点击，不保存或上传使用记录。\n\n" +
                        "同意仅切换检测模式。你还需在系统设置中手动开启服务。停止督学不会撤销授权，请到系统设置的「无障碍」中手动关闭服务。",
                    modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    style = MiuixTheme.textStyles.body2,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(text = "取消", modifier = Modifier.weight(1f), onClick = { confirming = false })
                    TextButton(
                        text = "同意并切换",
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        onClick = {
                            confirming = false
                            onExperimentalChange(true)
                        },
                    )
                }
            }
        }
    }
}

@Composable
fun StudyBubble(message: String, dismiss: () -> Unit) {
    val style = pidaiNavAppearance()
    Row(
        Modifier.widthIn(max = 280.dp).clip(RoundedCornerShape(24.dp))
            .background(MiuixTheme.colorScheme.surface).clickable(onClick = dismiss)
            .padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(message, modifier = Modifier.weight(1f, fill = false), color = MiuixTheme.colorScheme.onSurface)
        PidaiNavButton(
            onClick = dismiss, cast = style.cast, shape = style.shape,
            ink = style.ink, stance = PidaiBeat.PEEK,
        )
    }
}
