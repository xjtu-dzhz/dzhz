package com.xjtu.toolbox.agent

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.ui.components.AppCheckRow
import com.xjtu.toolbox.ui.components.AppSearchBar
import io.github.xjtudzhz.pinyin.matchesSearch
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog

enum class StudyAccess(val action: String) {
    NOTIFICATIONS("允许常驻通知"),
    USAGE("允许使用情况访问"),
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
) {
    var picking by remember { mutableStateOf(false) }
    Text("小岱督学", style = MiuixTheme.textStyles.title3)
    Text(
        "打开选中的应用时，小岱会探头提醒，五分钟内最多一次。仅在督学期间定时查看前台应用，不保存或上传使用记录，不调用 AI。可从常驻通知停止。",
        style = MiuixTheme.textStyles.footnote1,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
    )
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
