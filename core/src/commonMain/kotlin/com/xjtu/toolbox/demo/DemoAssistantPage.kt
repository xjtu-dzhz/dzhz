package com.xjtu.toolbox.demo

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton

/** Local tool previews: no model, user context, attachments, or real tool registry. */
@Composable
internal fun DemoAssistantPage(host: DemoScheduleHost, back: () -> Unit) {
    var result by remember(host) { mutableStateOf(emptyList<String>()) }
    val scope = rememberCoroutineScope()
    val student = host.student
    val tools = listOf<Pair<String, suspend () -> List<String>>>(
        "查课表" to { host.currentSchedule().courses.map { "周${it.dayOfWeek} · ${it.courseName} · ${it.location}" } },
        "查考试" to { host.currentSchedule().exams.map { "${it.examDate} ${it.examTime} · ${it.courseName}" } },
        "查成绩" to { student.scores.getGrade(host.currentSchedule().term).flatMap { term -> term.scoreList.map { "${it.courseName} · ${it.score}" } } },
        "查余额" to { listOf("校园卡余额 ¥${student.cardInfo.balance}") },
        "查考勤" to { student.attendance.getWaterRecords().take(6).map { "${it.date} · ${it.courseName} · ${it.status.displayName}" } },
    )
    DemoPage("小岱 · 离线工具体验", back) { padding ->
        LazyColumn(contentPadding = padding, modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Text("你好，${student.name}。这里仅查询演示数据，不调用模型，也不读取原账号聊天或附件。") }
            items(tools, key = { it.first }) { (label, run) ->
                TextButton(text = label, onClick = { scope.launch { result = run().ifEmpty { listOf("暂无样例记录") } } })
            }
            items(result) { Text(it) }
        }
    }
}
