package com.xjtu.toolbox.growth

import kotlinx.serialization.json.*
import java.io.IOException
import java.time.Duration
import java.time.LocalDateTime

data class GrowthPsychometricScale(val id: String, val title: String, val finished: Boolean)
data class GrowthPsychometricOption(val id: String, val title: String, val score: String)
data class GrowthPsychometricQuestion(val id: String, val title: String, val options: List<GrowthPsychometricOption>)
data class GrowthPsychometricAnswer(val option: String, val other: String = "")
data class GrowthPsychometricPaper(
    val batch: String, val scale: String, val title: String, val explanation: String, val student: String,
    val settings: JsonObject, val questions: List<GrowthPsychometricQuestion>, val started: String,
    val restored: Map<String, GrowthPsychometricAnswer>,
)

/** 普查和个人反复自测是不同接口，此处仅接入门户对当前学生开放的普查。 */
class GrowthPsychometricApi(private val api: GrowthBusinessApi) {
    init { require(api.type == GrowthBusinessType.PSYCHOMETRIC) }
    private fun rows(value: JsonElement?) = (value as? JsonArray)?.map { it as? JsonObject ?: error("学校测评记录格式变化") }
        ?: throw IOException("学校没有返回测评列表")
    private fun obj(value: JsonElement?) = value as? JsonObject ?: throw IOException("学校没有返回测评设置")
    private suspend fun mine(action: String, data: JsonObject = JsonObject(emptyMap())): List<JsonObject> {
        require(action in setOf("csjbxxcx", "xtsjcx"))
        val root = api.request("commoncall/callQuery/$action-MINE-QUERY.do", mapOf("requestParams" to data.toString(), "actionType" to "MINE", "actionName" to action, "dataModelAction" to "QUERY"))
        require(root.text("resultCode") == "00000") { "学校没有确认测评查询" }
        return rows(root["data"])
    }
    suspend fun scales(batch: String): List<GrowthPsychometricScale> {
        require(batch.isNotBlank()) { "普查批次缺失" }
        return rows(api.wrapped("modules/stuSurveyTest/getTestByPCDM.do", buildJsonObject { put("PCDM", batch) })).mapIndexed { i, row ->
            val id = row.text("LBDM"); require(id.isNotBlank()) { "学校未返回量表标识" }
            GrowthPsychometricScale(id, "大学生心理量表${i + 1}", row.text("SFWC") == "1")
        }
    }
    suspend fun load(batch: String, scale: GrowthPsychometricScale): GrowthPsychometricPaper {
        val available = scales(batch).firstOrNull { it.id == scale.id } ?: error("该量表不在当前开放普查中")
        require(!available.finished) { "学校已确认该量表完成，请返回普查列表" }
        val student = api.ownStudent()
        val settings = obj(api.wrapped("modules/stuSurveyTest/getSettingInfo.do", buildJsonObject { put("PCDM", batch) }))
        require(settings.text("CPXN").isNotBlank() && settings.text("CPXQ").isNotBlank()) { "普查学年学期缺失" }
        require(settings.text("PCDM").ifBlank { batch } == batch) { "学校返回的普查批次不一致" }
        val basic = mine("csjbxxcx", buildJsonObject { put("LBDM", scale.id) }).firstOrNull() ?: error("学校未返回量表说明")
        val questions = rows(api.requestValue("queryTm.do", mapOf("LBDM" to scale.id))).map { row ->
            val id = row.text("TMDM"); val title = row.text("TMNR").ifBlank { row.text("TMMC") }
            require(id.isNotBlank() && title.isNotBlank()) { "学校测评题目缺少内容" }
            val options = rows(row["datas"]).map { option ->
                val optionId = option.text("XXDM"); val label = option.text("XXNR").ifBlank { option.text("XXMC") }; val score = option.text("FZ")
                require(optionId.isNotBlank() && label.isNotBlank() && score.toBigDecimalOrNull() != null) { "学校测评选项格式变化" }
                GrowthPsychometricOption(optionId, label, score)
            }
            require(options.isNotEmpty() && options.distinctBy { it.id }.size == options.size) { "测评选项缺失或重复" }
            GrowthPsychometricQuestion(id, title, options)
        }
        require(questions.isNotEmpty() && questions.distinctBy { it.id }.size == questions.size) { "学校未提供有效测评题目" }
        val saved = rows(api.wrapped("modules/stuSurveyTest/getLbTmTempList.do", buildJsonObject { put("LBDM", scale.id); put("PCDM", batch); put("XSBH", student) }))
        val restored = saved.mapNotNull { row ->
            require(row.text("XSBH").ifBlank { student } == student && row.text("PCDM").ifBlank { batch } == batch && row.text("LBDM").ifBlank { scale.id } == scale.id) { "学校测评草稿身份不一致" }
            val q = questions.firstOrNull { it.id == row.text("TMDM") }
            if (q == null || q.options.none { it.id == row.text("XXDM") }) null else q.id to GrowthPsychometricAnswer(row.text("XXDM"), row.text("BZ1"))
        }.toMap()
        val now = mine("xtsjcx").firstOrNull()?.text("DQSJ").orEmpty()
        require(now.isNotBlank()) { "学校未返回测评开始时间" }
        val started = saved.firstOrNull()?.text("CSSJ").orEmpty().ifBlank { now }
        return GrowthPsychometricPaper(batch, scale.id, scale.title, basic.text("LBJS").ifBlank { basic.text("CSXZ") }.ifBlank { basic.text("BZ") }, student, settings, questions, started, restored)
    }
    fun answer(paper: GrowthPsychometricPaper, question: GrowthPsychometricQuestion, value: GrowthPsychometricAnswer): JsonObject {
        require(question in paper.questions)
        val option = question.options.firstOrNull { it.id == value.option } ?: error("请先选择答案")
        if (paper.scale == "UPI_XJTU" && question.id == "65" && option.id == "1") require(value.other.isNotBlank() && value.other.length <= 100) { "请填写 100 字以内的补充内容" }
        return buildJsonObject {
            put("XSBH", paper.student); put("PCDM", paper.batch); put("CPXN", paper.settings.text("CPXN")); put("CPXQ", paper.settings.text("CPXQ"))
            put("LBDM", paper.scale); put("TMDM", question.id); put("XXDM", option.id); put("FZ", option.score)
            put("BZ1", if (paper.scale == "UPI_XJTU" && question.id == "65" && option.id == "1") value.other else "")
        }
    }
    suspend fun save(paper: GrowthPsychometricPaper, question: GrowthPsychometricQuestion, value: GrowthPsychometricAnswer) {
        require(api.ownStudent() == paper.student) { "登录身份已变化，请重新打开测评" }
        val data = JsonObject(answer(paper, question, value) + ("CSSJ" to JsonPrimitive(paper.started)))
        api.wrapped("modules/stuSurveyTest/saveXlTemp.do", data, write = true)
    }
    suspend fun submit(paper: GrowthPsychometricPaper, answers: Map<String, GrowthPsychometricAnswer>) {
        require(api.ownStudent() == paper.student) { "登录身份已变化，请重新打开测评" }
        val ordered = paper.questions.map { question -> answer(paper, question, answers[question.id] ?: error("请完成全部题目")) }
        val now = mine("xtsjcx").firstOrNull()?.text("DQSJ").orEmpty()
        val duration = runCatching { Duration.between(LocalDateTime.parse(paper.started.replace(' ', 'T')), LocalDateTime.parse(now.replace(' ', 'T'))).seconds.coerceAtLeast(0) }
            .getOrElse { throw IOException("学校测评时间格式变化，未提交") }
        api.wrapped("modules/calculate/calculateSurvey.do", buildJsonObject {
            put("HS", duration); put("PCDM", paper.batch); put("CPXN", paper.settings.text("CPXN")); put("CPXQ", paper.settings.text("CPXQ")); put("PCLX", paper.settings.text("PCLX")); put("ANSWER", JsonArray(ordered))
        }, write = true)
        // 只在学校确认完成后清理草稿。清理失败不重交已完成的测评。
        require(scales(paper.batch).firstOrNull { it.id == paper.scale }?.finished == true) { "学校尚未确认完成状态，请返回普查列表核实" }
        try { api.wrapped("modules/stuSurveyTest/deleteTemp.do", buildJsonObject { put("PCDM", paper.batch); put("LBDM", paper.scale) }, write = true) }
        catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
    }
}
