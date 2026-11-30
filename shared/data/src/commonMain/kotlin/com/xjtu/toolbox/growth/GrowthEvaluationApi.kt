package com.xjtu.toolbox.growth

import kotlinx.serialization.json.*
import java.io.IOException

data class GrowthEvaluationOption(val raw: JsonObject) {
    val id get() = raw.text("XXDM")
    val title get() = raw.text("XXMC").ifBlank { raw.text("XXNR") }
}
data class GrowthEvaluationQuestion(val raw: JsonObject, val options: List<GrowthEvaluationOption>) {
    val id get() = raw.text("TMDM")
    val title get() = raw.text("TMMC")
    val kind get() = raw.text("TMLX")
}
data class GrowthEvaluation(val context: JsonObject, val questions: List<GrowthEvaluationQuestion>, val readOnly: Boolean)

class GrowthEvaluationApi(private val api: GrowthBusinessApi) {
    init { require(api.type == GrowthBusinessType.COUNSELOR) }
    val files = api.formIO()
    val uploadAuth = buildJsonObject { put("authAppName", "swpubapp"); put("authBeanName", "filePubAuth"); put("tableName", "T_XG_FDYKH_KHMX"); put("fjzd", "FJ"); put("appName", "fdykhapp") }
    private fun array(value: JsonElement?) = (value as? JsonArray)?.map { it as? JsonObject ?: error("学校评价题目格式变化") } ?: throw IOException("学校未返回评价题目")
    suspend fun load(item: GrowthBusinessItem): GrowthEvaluation {
        val row = item.raw; val student = api.ownStudent()
        val context = buildJsonObject {
            listOf("XN", "XQ", "KHDXLB").forEach { require(row.text(it).isNotBlank()) { "学校评价周期缺失" }; put(it, row.text(it)) }
            require(row.text("ZGH").isNotBlank()) { "学校未返回被评价人" }
            put("PJR", student); put("BPJR", row.text("ZGH")); put("PJLX", "1")
        }
        // ISPF 是模板的真实条件；服务可能使用 JSON bool 或 0/1，不能把字符串 "false" 当作已评价。
        val readOnly = row.flag("ISPF")
        if (!readOnly) validateWindow(context)
        val params = buildJsonObject {
            context.forEach { (key, value) -> put(key, value) }
            put("PJLX1", "1"); put("PJR2", student); put("BPJR2", row.text("ZGH")); put("PJLX2", "1"); put("PJR3", student); put("PJR4", student); put("BPJR4", row.text("ZGH")); put("PJLX4", "1")
        }
        val data = api.wrapped("Fdykhpf/getKhckpfmxData.do", params) as? JsonObject ?: error("学校未返回评价内容")
        val questions = array(data["PFNR"]).flatMap { array(it["TMLB"]) }.map { question ->
            require(question.text("TMDM").isNotBlank() && question.text("TMMC").isNotBlank() && question.text("TMLX") in setOf("1", "2", "3", "4", "5")) { "学校评价指标尚未设置或发生变化" }
            // 只接受唯一一组含 XXDM 的选项；不把服务端额外的附件/历史数组当作题目选项。
            val candidates = question.values.filterIsInstance<JsonArray>().map { it.filterIsInstance<JsonObject>() }.filter { it.isNotEmpty() && it.all { option -> option.text("XXDM").isNotBlank() } }
            val options = if (question.text("TMLX") in setOf("1", "4")) {
                require(candidates.size == 1) { "学校评价选项格式变化，未开放提交" }
                candidates.single().map(::GrowthEvaluationOption).also { list -> require(list.all { it.title.isNotBlank() } && list.distinctBy { it.id }.size == list.size) }
            } else emptyList()
            GrowthEvaluationQuestion(question, options)
        }
        require(questions.isNotEmpty() && questions.distinctBy { it.id }.size == questions.size) { "学校未提供有效评价指标" }
        return GrowthEvaluation(context, questions, readOnly)
    }
    private suspend fun validateWindow(context: JsonObject) {
        val setting = array(api.wrapped("Fdykhpf/getKhpfsfrqfw.do", JsonObject(context.filterKeys { it in setOf("XN", "XQ", "KHDXLB", "PJLX") }))).firstOrNull()
            ?: error("学校未设置评价周期")
        require(setting.text("PFKSRQ").isNotBlank() && setting.text("PFJSRQ").isNotBlank() && setting.text("SFKPF") != "0") { "当前不在学校评价时间内：${setting.text("PFKSRQ")} 至 ${setting.text("PFJSRQ")}" }
    }
    fun optionScore(question: GrowthEvaluationQuestion, values: Map<String, String>): String =
        if (question.raw.flag("SYFZQJ")) values["${question.id}:score"].orEmpty()
        else question.options.firstOrNull { it.id == values[question.id] }?.raw?.text("FZ").orEmpty()

    fun payload(evaluation: GrowthEvaluation, values: Map<String, String>): JsonArray {
        require(!evaluation.readOnly) { "已提交的评价仅可查看" }
        fun score(text: String, max: String, min: String = "0"): String {
            val number = text.toBigDecimalOrNull() ?: error("请填写有效分数")
            require(text.matches(Regex("(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?")) && number >= (min.toBigDecimalOrNull() ?: error("学校未返回最低分")) && number <= (max.toBigDecimalOrNull() ?: error("学校未返回最高分"))) { "请在学校允许的评分范围内填写" }
            return text
        }
        return JsonArray(evaluation.questions.flatMap { q ->
            fun row(option: String = "", points: String = "", text: String = "", file: String = "", indicator: String = "") = buildJsonObject {
                evaluation.context.filterKeys { it != "KHDXLB" }.forEach { (key, value) -> put(key, value) }
                put("KHDX", evaluation.context.text("KHDXLB")); put("BPJR2", evaluation.context.text("BPJR")); put("ZBKDM", q.raw.text("ZBKDM")); put("TMDM", q.id); put("TMLX", q.kind)
                put("XXDM", option); put("FZ", points); put("DA", text); put("FJ", file); put("ZBTMDM", indicator)
            }
            when (q.kind) {
                "1" -> {
                    val selected = q.options.firstOrNull { it.id == values[q.id] } ?: error("请完成${q.title}")
                    val points = if (q.raw.flag("SYFZQJ")) score(optionScore(q, values), selected.raw.text("ZGF"), selected.raw.text("ZXF")) else optionScore(q, values).also { require(it.toBigDecimalOrNull() != null) { "学校评价选项缺少分值" } }
                    listOf(row(option = selected.id, points = points))
                }
                "2" -> listOf(row(points = score(values[q.id].orEmpty(), q.raw.text("FZ"))))
                "3" -> listOf(row(text = values[q.id].orEmpty().also { require(it.isNotBlank()) { "请完成${q.title}" } }))
                "4" -> q.options.map { sub -> row(indicator = sub.id, points = score(values["${q.id}:${sub.id}"].orEmpty(), sub.raw.text("MAXFZ")), file = if (sub.raw.flag("SFSCFJ")) values["${q.id}:${sub.id}:file"].orEmpty() else "") }
                "5" -> listOf(row(file = values[q.id].orEmpty().also { require(it.isNotBlank()) { "请上传${q.title}的材料" } }))
                else -> error("不支持的评价题型")
            }
        })
    }
    suspend fun submit(evaluation: GrowthEvaluation, values: Map<String, String>) {
        require(api.ownStudent() == evaluation.context.text("PJR")) { "登录身份已变化，请重新打开评价" }
        val body = payload(evaluation, values); validateWindow(evaluation.context)
        api.wrapped("Fdykhpf/submitKhpfmxData.do", body, write = true)
    }
}
