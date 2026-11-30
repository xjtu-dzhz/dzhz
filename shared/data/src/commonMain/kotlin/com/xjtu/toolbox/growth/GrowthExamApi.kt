package com.xjtu.toolbox.growth

import kotlinx.serialization.json.*
import java.io.IOException

data class GrowthExamOption(val id: String, val label: String, val text: String)
data class GrowthExamQuestion(val id: String, val title: String, val kind: Int, val score: String, val options: List<GrowthExamOption>)
data class GrowthExamPaper(val id: String, val title: String, val notice: String, val start: String, val minutes: Int, val questions: List<GrowthExamQuestion>)
data class GrowthExamResult(val passed: Boolean, val score: String, val passScore: String, val remaining: String)

/** 只收集用户本人输入；不读取题库答案，不自动选择选项。 */
class GrowthExamApi(private val transport: GrowthBusinessApi, private val attempts: MutableMap<String, String> = mutableMapOf()) {
    init { require(transport.type == GrowthBusinessType.EXAM) }
    fun pendingAttempt(id: String): String? = attempts[id]
    suspend fun start(id: String): GrowthExamPaper {
        require(id.isNotBlank())
        require(id !in attempts) { "本次开始请求可能已生效，请到学校考试记录核实；原生页面不会重复开始。${attempts[id].orEmpty()}" }
        val args = buildJsonObject { put("WJDM", id) }
        // 此后的取题请求可能启动服务端计时，作为写操作处理，禁止会话重放。
        attempts[id] = "学校尚未返回开始标识"
        transport.wrapped("zxks/validateCanAnswer.do", args, write = true)
        val data = transport.wrapped("zxks/queryPaperAllQuestionList.do", args, write = true) as? JsonObject ?: throw IOException("学校未返回试卷")
        attempts[id] = data.text("kssj").ifBlank { "学校尚未返回开始标识" }
        val pager = data["pager"] as? JsonObject ?: throw IOException("学校未返回考试设置")
        val questions = (data["allQuestions"] as? JsonArray)?.map { parseQuestion(it as? JsonObject ?: throw IOException("试题格式变化")) }
            ?.takeIf { it.isNotEmpty() } ?: throw IOException("学校没有返回试题")
        val key = pager.text("WJDM"); require(key == id) { "学校返回的试卷标识与所选考试不一致" }
        val start = data.text("kssj"); require(start.isNotBlank()) { "学校未返回考试开始标识" }
        return GrowthExamPaper(key, pager.text("WJMC"), pager.text("KSXZ"), start, pager.text("CSSC").toIntOrNull() ?: 0, questions)
    }
    private fun parseQuestion(row: JsonObject): GrowthExamQuestion {
        val id = row.text("TMDM"); require(id.isNotBlank()) { "学校题目缺少编号" }
        val flags = listOf(1, 2, 3).filter { row.flag("TMLX$it") }
        val kind = flags.singleOrNull() ?: row.text("TMLX").toIntOrNull()?.takeIf { it in 1..3 }
            ?: throw IOException("学校增加了尚未适配的考试题型")
        val options = (row["xxArray"] as? JsonArray)?.filterIsInstance<JsonObject>()?.filter { it.text("XXMC").isNotBlank() }?.map {
            val option = it.text("XXDM"); require(option.isNotBlank()) { "学校题目选项缺少编号" }
            GrowthExamOption(option, it.text("XXMC"), it.text("XXNR"))
        }.orEmpty()
        require(kind == 3 || options.isNotEmpty()) { "学校没有返回可选答案" }
        return GrowthExamQuestion(id, row.text("TMNR"), kind, row.text("TMFZ"), options)
    }
    suspend fun submit(paper: GrowthExamPaper, answers: Map<String, String>, automatic: Boolean): GrowthExamResult {
        require(answers.keys.all { key -> paper.questions.any { it.id == key } }) { "作答包含其他试卷的题目" }
        val values = buildJsonArray {
            paper.questions.forEach { question ->
                val answer = answers[question.id].orEmpty()
                if (question.kind == 3) require(answer.length <= 450) { "简答题答案不能超过 450 字" }
                else {
                    val chosen = answer.split(',').filter(String::isNotEmpty)
                    require(chosen.all { id -> question.options.any { it.id == id } } && (question.kind != 1 || chosen.size <= 1)) { "选项与当前试题不一致" }
                }
                add(buildJsonObject { put("TMDM", question.id); put(if (question.kind == 3) "WDTDA" else "DAXX", answer) })
            }
        }
        val data = transport.wrapped("zxks/submitAnswer.do", buildJsonObject {
            put("WJDM", paper.id); put("KSSJ", paper.start); put("SFZDTJ", if (automatic) "1" else "0"); put("answers", values.toString())
        }, write = true) as? JsonObject ?: throw IOException("交卷结果未确认，请查看学校作答记录")
        require(data.text("isPass") in setOf("true", "false", "1", "0") &&
            data.text("score").toBigDecimalOrNull()?.let { it.signum() >= 0 } == true &&
            data.text("passScore").toBigDecimalOrNull()?.let { it.signum() >= 0 } == true &&
            data.text("todayRemain").toIntOrNull()?.let { it >= 0 } == true) { "学校未返回完整评分结果，请核实学校作答记录，不要重复交卷" }
        attempts.remove(paper.id)
        return GrowthExamResult(data.flag("isPass"), data.text("score"), data.text("passScore"), data.text("todayRemain"))
    }
}
