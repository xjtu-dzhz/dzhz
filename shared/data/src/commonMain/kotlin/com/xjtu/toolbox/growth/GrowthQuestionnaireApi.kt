package com.xjtu.toolbox.growth

import kotlinx.serialization.json.*
import java.io.IOException
import java.time.*
import java.time.format.DateTimeFormatter

data class GrowthSurveyQuestion(val raw: JsonObject, val field: GrowthField? = null) {
    val id get() = raw.text("TMDM")
    val title get() = raw.text("TMMC")
    val kind get() = raw.text("TMLX").toIntOrNull() ?: -1
    val required get() = raw.flag("NECESSARY")
    val options get() = (raw["XXXX"] as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()
    val children get() = (raw["ZTMXX"] as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()
    val blanks get() = Regex("\\$\\{\\{([^}]+)}}").findAll(title).map { it.groupValues[1] }.toList()
}
data class GrowthSurvey(val id: String, val title: String, val introduction: String, val finish: String, val start: String,
    val record: String, val recalled: String, val questions: List<GrowthSurveyQuestion>, val restored: Map<String, String>, val readOnly: Boolean = false) {
    /** 单选跳题后只提交实际经过的题目；上游改变分支时保留输入于内存，发送时重新取路径。 */
    fun path(values: Map<String, String>): List<GrowthSurveyQuestion> {
        val result = mutableListOf<GrowthSurveyQuestion>()
        val visited = mutableSetOf<String>()
        val skipped = mutableSetOf<Int>()
        var index = 0
        while (index in questions.indices) {
            val q = questions[index]
            if (index + 1 in skipped) { index++; continue }
            require(visited.add(q.id)) { "学校问卷包含循环跳题，请联系问卷维护老师" }
            result += q
            val chosen = if (q.kind == 1) q.options.firstOrNull { it.text("XXDM") == values[q.id] } else null
            if (q.raw.flag("_poverty")) {
                val rule = chosen?.entries?.singleOrNull { it.key.replace("_", "").equals("DZTGTM", true) }?.value.growthText()
                if (rule.isNotBlank()) rule.split(',').forEach { number -> skipped += number.trim().toIntOrNull()?.also { require(it in 1..questions.size) { "学校问卷跳题序号无效" } } ?: error("学校问卷跳题规则变化") }
                index++; continue
            }
            val target = chosen?.takeIf { it.flag("SFSYTT") }?.text("TTDM").orEmpty()
            index = if (target.isNotBlank()) questions.indexOfFirst { it.id == target }.also { require(it >= 0) { "学校跳题目标不存在" } } else index + 1
        }
        return result
    }
}

/** 学工问卷的题型与提交字段来自原站 examine.js；答案由用户输入。 */
interface GrowthSurveySource {
    val files: GrowthFormIO
    val canDraft: Boolean get() = true
    suspend fun load(item: GrowthBusinessItem): GrowthSurvey
    fun payload(survey: GrowthSurvey, values: Map<String, String>, draft: Boolean): JsonArray
    suspend fun save(survey: GrowthSurvey, values: Map<String, String>, draft: Boolean)
}

class GrowthQuestionnaireApi(private val transport: GrowthBusinessApi) : GrowthSurveySource {
    init { require(transport.type == GrowthBusinessType.SURVEY) }
    override val files get() = transport.formIO()
    private fun array(value: JsonElement?): List<JsonObject> = (value as? JsonArray)?.map { it as? JsonObject ?: throw IOException("问卷条目格式发生变化") }
        ?: throw IOException("问卷列表格式发生变化")
    override suspend fun load(item: GrowthBusinessItem): GrowthSurvey {
        val id = item.raw.text("WJDM"); require(id.isNotBlank()) { "问卷没有编号" }
        val args = buildJsonObject { put("WJDM", id) }
        val check = transport.wrapped("wjlbController/checkValidate.do", args) as? JsonObject ?: throw IOException("问卷资格校验格式变化")
        val resume = item.raw.flag("SFCG")
        val recall = item.raw.text("SFCH")
        val readOnly = check.flag("sfdt") && !resume && recall != "1"
        val old = if (resume || recall == "1" || readOnly) transport.wrapped("wjlbController/getStudentAnswerDetail.do", buildJsonObject {
            put("WJDM", id); if (resume) put("SFCG", "1")
        }) as? JsonObject else null
        val data = (if (readOnly) old else transport.wrapped("wjlbController/getAllQuestionnaireDetail.do", buildJsonObject { put("WJDM", id); put("WJZT", "1") }) as? JsonObject)
            ?: throw IOException("学校未返回问卷内容")
        val base = data["BASEINFO"] as? JsonObject ?: throw IOException("学校未返回问卷设置")
        require(base.text("WJDM") == id && base.text("WID").isNotBlank()) { "学校返回的问卷标识不一致" }
        val rows = array(data["QUSETIONNAIRE"])
        val enhanced = if (rows.any { it.text("TMLX") == "99" }) {
            val model = if (resume || recall == "1") "zxtjzqtbd" else "zqtxtxbd"
            growthFields(transport.request("modules/wjlb.do", mapOf("*json" to "1")), model).associateBy { it.name }
        } else emptyMap()
        val questions = rows.map { row ->
            val q = GrowthSurveyQuestion(row, enhanced[row.text("ZQTXDM")])
            require(q.id.isNotBlank() && q.kind in (1..9).toList() + 99) { "学校新增了尚未适配的问卷题型" }
            if (q.kind == 99) require(q.field != null) { "学校没有返回增强题表单定义" }
            q
        }
        require(questions.isNotEmpty() && questions.distinctBy { it.id }.size == questions.size) { "学校问卷题目为空或编号重复" }
        val restored = restore(questions, old?.get("ANSWER")?.let(::array).orEmpty())
        return GrowthSurvey(id, base.text("WJMC"), base.text("ZDY").ifBlank { item.raw.text("TXSM") }, base.text("JSY"), base.text("KSSJ"),
            item.raw.text("WID"), recall, questions, restored, readOnly)
    }
    private fun restore(questions: List<GrowthSurveyQuestion>, rows: List<JsonObject>): Map<String, String> = buildMap {
        questions.forEach { q ->
            val matches = rows.filter { it.text("TMDM") == q.id }
            val row = matches.firstOrNull() ?: return@forEach
            when (q.kind) {
                1, 2 -> {
                    put(q.id, row.text("XXDM"))
                    val others = row.text("QTDA").split(',')
                    row.text("XXDM").split(',').forEachIndexed { index, option -> put("${q.id}:other:$option", others.getOrNull(index).orEmpty().takeUnless { it == "''" }.orEmpty()) }
                }
                3 -> put(q.id, row.text("QTDA"))
                4 -> matches.forEach { put("${q.id}:${it.text("XXDM")}", it.text("QTDA")) }
                5 -> matches.forEach { put("${q.id}:${it.text("JZTMDM")}", if (q.raw.text("JZTMLX") == "3") it.text("QTDA") else it.text("XXDM")) }
                6 -> put(q.id, row.text("SCWJFJ"))
                7 -> put(q.id, row.text("RQSJ"))
                8 -> { put("${q.id}:DDMC", row.text("DDMC")); put("${q.id}:JDZB", row.text("JDZB")); put("${q.id}:WDZB", row.text("WDZB")) }
                9 -> row.text("XXDM").split('-').forEachIndexed { index, value -> put("${q.id}:rank:$index", value) }
                99 -> { put(q.id, if (q.raw.text("ZQTXTMLX") == "1") row.text("XXDM") else row.text("QTDA")); put("${q.id}:display", row.text("QTDA")) }
            }
        }
    }
    override fun payload(survey: GrowthSurvey, values: Map<String, String>, draft: Boolean): JsonArray = buildJsonArray {
        var previous = 0
        survey.path(values).forEach { q ->
            fun value(key: String = q.id) = values[key].orEmpty()
            fun required(text: String) { if (!draft && q.required) require(text.isNotBlank()) { "请填写“${q.title}”" } }
            fun size(text: String) { require(text.length <= 200) { "问卷文字答案最多 200 字" } }
            val row = buildJsonObject {
                put("TMDM", q.id); put("TMLX", "${q.kind}"); put("WJDM", survey.id); put("TH", previous)
                when (q.kind) {
                    1, 2 -> {
                        val ids = value().split(',').filter(String::isNotEmpty)
                        required(value()); require(q.kind != 1 || ids.size <= 1) { "单选题只能选择一项" }
                        val chosen = ids.map { id -> q.options.firstOrNull { it.text("XXDM") == id } ?: throw IllegalArgumentException("问卷选项已变化") }
                        val extras = chosen.map { option ->
                            if (option.text("XXLX") == "2") value("${q.id}:other:${option.text("XXDM")}").also { required(it); size(it) }.ifBlank { "''" } else "''"
                        }
                        put("XXDM", ids.joinToString(",")); put("QTDA", extras.joinToString(","))
                        if (q.raw.flag("SFSYFZ")) put("FZ", chosen.sumOf { it.text("FZ").toDoubleOrNull() ?: 0.0 }) else put("FZ", "")
                    }
                    3 -> { required(value()); size(value()); put("QTDA", value()); put("XXDM", ""); put("FZ", "") }
                    4 -> put("XXXX", buildJsonArray { q.blanks.forEach { blank ->
                        val text = value("${q.id}:$blank"); required(text); size(text)
                        if (text.isNotBlank()) add(buildJsonObject { put("XXDM", blank); put("QTDA", text) })
                    } }.toString())
                    5 -> put("XXXX", buildJsonArray { q.children.forEach { sub ->
                        val subId = sub.text("JZTMDM"); require(subId.isNotBlank()) { "矩阵子题没有编号" }
                        val text = value("${q.id}:$subId"); required(text)
                        if (text.isNotBlank()) add(buildJsonObject {
                            put("JZTMDM", subId)
                            if (q.raw.text("JZTMLX") == "3") { require(text.toDoubleOrNull() != null) { "矩阵评分须为数字" }; put("QTDA", text) }
                            else {
                                val ids = text.split(','); require(ids.all { id -> q.options.any { it.text("XXDM") == id } }) { "矩阵选项无效" }
                                require(q.raw.text("JZTMLX") != "1" || ids.size <= 1)
                                put("XXDM", text)
                                if (q.raw.flag("SFSYFZ")) put("FZ", q.options.filter { it.text("XXDM") in ids }.sumOf { it.text("FZ").toDoubleOrNull() ?: 0.0 }) else put("FZ", "")
                            }
                        })
                    } }.toString())
                    6 -> { required(value()); require(value().isBlank() || value().matches(Regex("[A-Za-z0-9_-]+"))); put("SCWJFJ", value()); put("SCWJSL", q.raw.text("SCWJSL")) }
                    7 -> {
                        val text = value(); required(text)
                        if (text.isNotBlank()) runCatching { when (q.raw.text("SJLX")) {
                            "1" -> YearMonth.parse(text); "2" -> LocalDate.parse(text); "3" -> LocalDateTime.parse(text, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")); "4" -> LocalTime.parse(text)
                            else -> throw IllegalArgumentException("未知日期格式")
                        } }.getOrElse { throw IllegalArgumentException("请按提示填写有效日期或时间") }
                        put("RQSJ", text); put("LX", q.raw.text("SJLX"))
                    }
                    8 -> {
                        val name = value("${q.id}:DDMC"); required(name)
                        val lng = value("${q.id}:JDZB"); val lat = value("${q.id}:WDZB")
                        if (name.isNotBlank()) require(lng.toDoubleOrNull()?.let { it in -180.0..180.0 } == true && lat.toDoubleOrNull()?.let { it in -90.0..90.0 } == true) { "请填写有效地点坐标" }
                        put("DDMC", name); put("JDZB", lng); put("WDZB", lat)
                    }
                    9 -> {
                        val order = q.options.indices.map { value("${q.id}:rank:$it") }
                        val filled = order.count(String::isNotBlank)
                        require(filled == 0 || filled == order.size) { "排序题须全部选择或全部留空" }
                        if (filled > 0) require(order.distinct().size == order.size && order.all { name -> q.options.any { it.text("XXMC") == name } }) { "排序题不能重复选择" }
                        required(order.joinToString("")); put("XXDM", order.joinToString("-")); put("QTDA", order.joinToString("-")); put("FZ", "")
                    }
                    99 -> {
                        required(value()); q.field?.maxLength?.let { require(value().length <= it) { "增强题答案超过长度限制" } }
                        put("XXDM", if (q.raw.text("ZQTXTMLX") == "1") value() else "")
                        put("QTDA", if (q.raw.text("ZQTXTMLX") == "1") value("${q.id}:display") else value())
                    }
                }
            }
            add(row)
            previous = survey.questions.indexOf(q) + 1
        }
    }
    override suspend fun save(survey: GrowthSurvey, values: Map<String, String>, draft: Boolean) {
        require(!survey.readOnly) { "此问卷已提交，不可直接修改" }
        val rows = payload(survey, values, draft)
        transport.wrapped("wjlbController/checkValidate.do", buildJsonObject { put("WJDM", survey.id) })
        transport.wrapped("wjlbController/answerQuestionnaire.do", buildJsonObject {
            put("WJDM", survey.id); put("KSSJ", survey.start); put("SFCH", survey.recalled); put("WID", survey.record); put("MXXX", rows.toString())
            if (draft) put("SFCG", true)
        }, write = true)
    }
}
