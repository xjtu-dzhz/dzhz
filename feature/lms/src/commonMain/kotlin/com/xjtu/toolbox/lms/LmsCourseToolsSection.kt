package com.xjtu.toolbox.lms

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton

@Composable
internal fun LmsCourseToolsSection(source: LmsSource, courseId: Int, onOpenUrl: ((String) -> Unit)?) {
    val tools = source.courseTools ?: return
    if (courseId <= 0) return
    key(tools, courseId) {
        var open by remember { mutableStateOf(false) }
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
            TextButton(
                text = if (open) "收起学习工具" else "AI 助手、知识图谱与错题本",
                onClick = { open = !open },
                modifier = Modifier.fillMaxWidth(),
            )
            if (!open) return@Column
            LearningRecordCard {
                RecordSection("本课 AI 功能", { tools.aiCapabilities(courseId) }) {
                    Text(it.joinToString("、").ifBlank { "本课暂无已开启的 AI 功能" })
                }
                RecordSection("课程助手介绍", { tools.assistant(courseId) }) { Text(it) }
                RecordSection("知识图谱", { tools.nodes(courseId) }) { nodes ->
                    if (nodes.isEmpty()) Text("暂无知识点")
                    for (node in nodes) key(node.id) {
                        RecordSection(node.title, { tools.nodeDetail(node.id) }) { Text(it) }
                    }
                }
                RecordSection("我的错题本", { tools.corrections(courseId) }) { entries ->
                    if (entries.isEmpty()) Text("暂无错题")
                    for (entry in entries) key(entry.id) {
                        RecordSection(entry.title, { tools.subject(entry.id) }) { subject ->
                            Text(subject)
                            entry.notebookId?.let { id ->
                                RecordSection("关联练习", { tools.notebook(id) }) { Text(it) }
                            }
                        }
                    }
                }
                if (onOpenUrl != null) TextButton(
                    text = "到思源学堂使用课程工具",
                    onClick = { onOpenUrl("${source.siteUrl}/user/index") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
