package com.xjtu.toolbox.growth

import kotlinx.serialization.json.*
import java.math.BigDecimal
import java.math.RoundingMode

class GrowthPovertyApi(private val api: GrowthBusinessApi) : GrowthApplicationFormApi {
    init { require(api.type == GrowthBusinessType.POVERTY) }
    override val files = api.formIO()
    override val introduction = "按学校要求手动输入承诺，填写家庭成员及经济情况，完成学校签名后提交。经济调查问卷若为必填，须先从上一页完成。"
    override val confirmation = "将把本人家庭经济情况、家庭成员、申请材料和签名提交学校进行困难认定。"
    private val pledge = "本人承诺以下所填写资料真实，如有虚假，愿承担相应责任。"
    private fun json(values: Map<String, String>) = JsonObject(values.mapValues { JsonPrimitive(it.value) })
    private fun rows(value: JsonElement?) = (value as? JsonArray)?.map { it as? JsonObject ?: error("困难认定资料格式变化") } ?: error("学校未返回困难认定资料")
    private suspend fun data(action: String, values: Map<String, String> = emptyMap(), write: Boolean = false) = api.wrapped("modules/poorApply/$action.do", json(values), write)
    private suspend fun shared(action: String, values: Map<String, String> = emptyMap()): JsonObject {
        val root = api.shared("HandwrittenSignature/$action.do", values)
        require(root.text("code") == "0" || root.text("returnCode") == "#E000000000000") { "学校未确认签名结果" }
        return root["data"] as? JsonObject ?: error("学校未返回签名资料")
    }
    internal suspend fun status(): JsonObject = data("checkApply") as? JsonObject ?: error("学校未返回困难认定申请条件")
    override suspend fun load(item: GrowthBusinessItem): GrowthAwardApplication {
        val check = status()
        require(check.text("checkResult") != "notStudent" && check.flag("SFSZ")) { "学校尚未开放本人困难认定申请" }
        require(check.text("checkResult") != "notTime" && check.text("checkTimeResult") != "notTime") { "当前不在困难认定申请时间内" }
        val basis = data("getPoorBasis") as? JsonObject ?: error("学校未返回困难等级生成依据")
        val settings = check["poorSet"] as? JsonObject ?: error("学校未返回认定设置")
        if (basis.text("YJDM") == "2" && settings.text("DZ_WJSFBT") != "0") {
            val answered = data("validateStuExistsQuestion") as? JsonObject ?: error("学校未返回问卷完成状态")
            require(answered.text("FLAG") == "1") { "请先返回完成学校经济调查问卷，再填写申请" }
        }
        val student = check["studentInfo"] as? JsonObject ?: error("学校未返回本人信息")
        val existing = check["applyInfo"] as? JsonObject ?: JsonObject(emptyMap())
        require(existing.text("SHZT") in setOf("", "0") && check["successApply"] !is JsonObject) { "已有认定申请或有效认定结果，请在学校记录核对" }
        val model = api.request("modules/difficulties.do", mapOf("*json" to "1"))
        val groups = mutableListOf<GrowthAwardGroup>()
        fun group(id: String, title: String, fields: List<GrowthField>, records: List<JsonObject>, mode: String = "1") {
            groups += GrowthAwardGroup(buildJsonObject { put("FZDM", id); put("FZMC", title); put("ZXXS", mode) }, fields, records)
        }
        group("pledge", "本人承诺 · 请手动输入", listOf(GrowthField(buildJsonObject { put("name", "TEXT"); put("caption", pledge); put("xtype", "textarea"); put("required", true) })), listOf(JsonObject(emptyMap())))
        val identity = setOf("XM", "XH", "XBDM", "MZDM", "SYDDM", "DWDM", "XZNJ", "ZYDM", "SYDM", "SYBJDM", "XSBH", "WID")
        group("basic", "本人基本信息", growthFields(model, "xssq_xsxx1").map { if (it.name in identity) it.withProperties("readonly" to true) else it }, listOf(JsonObject(student + ("SJH" to JsonPrimitive(existing.text("SJH").ifBlank { student.text("SJH") })))))
        group("family", "家庭成员", growthFields(model, "xssq_jtcybd"), rows(data("getFamilyMember")), "2")
        group("economy", "家庭经济情况", growthFields(model, "xssq_jtqk").map { if (it.name in setOf("JTRKS", "JTNSR")) it.withProperties("readonly" to true) else it }, listOf(JsonObject(student + existing)))
        group("application", "困难认定申请", growthFields(model, "xssq_xsxx2"), listOf(JsonObject(existing + ("PDXN" to JsonPrimitive(settings.text("XN"))))))
        val signature = shared("isOpen", mapOf("LCDM" to "KNSSXQMSHLC"))
        if (signature.text("flag") == "1") {
            val last = shared("getLastSignature")
            val field = GrowthField(buildJsonObject { put("name", "SXQM"); put("caption", "本人及监护人签字"); put("xtype", "signature"); put("required", true) })
            group("signature", "本人及监护人签字", listOf(field), listOf(buildJsonObject { put("SXQM", existing.text("XSHJHRQZ").ifBlank { last.text("orgin") }) }), "4")
        }
        return GrowthAwardApplication("家庭经济困难学生认定", api.ownStudent(), check, existing, groups)
    }
    override fun fields(group: GrowthAwardGroup, values: Map<String, String>): List<GrowthField> {
        if (group.id != "economy") return group.fields
        return group.fields.map { field -> when (field.name) {
            "CJLX" -> field.withProperties("readonly" to ("6" !in values["JTKNLXDM"].orEmpty().split(',')))
            "ZRZHQK" -> field.withProperties("hidden" to (values["JTSFZSZRZH"] != "1"), "required" to (values["JTSFZSZRZH"] == "1"))
            "JTYWMS" -> field.withProperties("hidden" to (values["JTSFZSTFYW"] != "1"), "required" to (values["JTSFZSTFYW"] == "1"))
            else -> field
        } }
    }
    override fun normalize(group: GrowthAwardGroup, values: Map<String, String>): Map<String, String> = if (group.id != "economy") values else values.toMutableMap().apply {
        if ("6" !in get("JTKNLXDM").orEmpty().split(',')) put("CJLX", "")
        if (get("JTSFZSZRZH") != "1") put("ZRZHQK", "")
        if (get("JTSFZSTFYW") != "1") put("JTYWMS", "")
    }
    override fun normalizeAll(application: GrowthAwardApplication, values: Map<String, List<Map<String, String>>>): Map<String, List<Map<String, String>>> {
        val family = values["family"].orEmpty(); val people = family.size + 1
        val monthly = family.map { it["PJYSR"].orEmpty().ifBlank { "0" }.toBigDecimalOrNull() }
        val income = if (monthly.all { it != null }) monthly.filterNotNull().fold(BigDecimal.ZERO, BigDecimal::add).multiply(BigDecimal(12)).divide(BigDecimal(people), 2, RoundingMode.HALF_UP).toPlainString() else ""
        return values + ("economy" to values["economy"].orEmpty().map { it + mapOf("JTRKS" to "$people", "JTNSR" to income) })
    }
    override fun validate(application: GrowthAwardApplication, values: Map<String, List<Map<String, String>>>, selections: Map<String, Set<String>>, consents: Set<String>) {
        require(values["pledge"]?.singleOrNull()?.get("TEXT")?.trim() == pledge) { "请手动输入完整、准确的学校承诺内容" }
        application.groups.filter { it.id != "pledge" }.forEach { group ->
            val entries = values[group.id].orEmpty(); require(group.mode == "multiple" || entries.size == 1)
            val errors = entries.flatMap { growthFormErrors(fields(group, it), listOf(it)) }; require(errors.isEmpty()) { errors.joinToString("；") }
            val ids = entries.mapNotNull { it["WID"]?.takeIf(String::isNotBlank) }; require(ids.distinct().size == ids.size && ids.all { id -> group.rows.any { it.text("WID") == id } }) { "本人资料主键变化" }
        }
        require(values["family"].orEmpty().all { it["PJYSR"].orEmpty().ifBlank { "0" }.toBigDecimalOrNull()?.signum()?.let { sign -> sign >= 0 } == true }) { "家庭成员月收入须为非负数字" }
        val economy = values.getValue("economy").single(); val kinds = economy["JTKNLXDM"].orEmpty().split(',').filter(String::isNotBlank)
        require("05" !in kinds || kinds.size == 1) { "无困难情况不能与其他困难类型同时选择" }
        require(economy["JTRKS"] == "${values["family"].orEmpty().size + 1}" && economy["JTNSR"].orEmpty().toBigDecimalOrNull()?.signum()?.let { it >= 0 } == true) { "请核对家庭人口和收入" }
        val student = application.source["studentInfo"] as JsonObject
        if (kinds.joinToString(",") != "05" && student.text("SFZDBZSL") == "0") require(values["application"]?.singleOrNull()?.get("FJ").orEmpty().isNotBlank()) { "该困难类型需要上传学校要求的证明材料" }
    }
    override suspend fun signature(): GrowthSignatureRequest {
        val data = shared("getQrcodeData"); val url = growthUrl(data.text("qrcodeUrl")); val id = data.text("wid")
        require(id.isNotBlank()); return GrowthSignatureRequest(id, url)
    }
    override suspend fun signatureResult(request: GrowthSignatureRequest, group: GrowthAwardGroup): String? {
        val data = shared("checkComplete", mapOf("wid" to request.id))
        return if (data.text("flag") == "1") data.text("token").also { require(it.isNotBlank()) } else null
    }
    override suspend fun submit(application: GrowthAwardApplication, values: Map<String, List<Map<String, String>>>, selections: Map<String, Set<String>>, consents: Set<String>, onWriteStarted: () -> Unit) {
        validate(application, values, selections, consents)
        val latest = status(); require(latest == application.source && api.ownStudent() == application.student) { "学校申请条件或本人资料已经变化，请重新打开核对" }
        fun clean(id: String, entered: Map<String, String>): MutableMap<String, String> {
            val group = application.groups.single { it.id == id }
            val original = if (id == "family") group.rows.firstOrNull { it.text("WID").isNotBlank() && it.text("WID") == entered["WID"] } else group.rows.singleOrNull()
            return fields(group, entered).associate { field -> field.name to if (field.readOnly && field.name !in setOf("JTRKS", "JTNSR")) original?.text(field.name).orEmpty() else entered[field.name].orEmpty() }.toMutableMap().apply {
                remove("WID"); remove("XSBH"); original?.text("WID")?.takeIf(String::isNotBlank)?.let { put("WID", it) }
            }
        }
        val basic = clean("basic", values.getValue("basic").single()); val economy = clean("economy", values.getValue("economy").single())
        if ("6" !in economy["JTKNLXDM"].orEmpty().split(',')) economy["CJLX"] = ""
        val form = clean("application", values.getValue("application").single()); val merged = (form + economy).toMutableMap()
        val student = application.source["studentInfo"] as JsonObject
        listOf("DWDM", "ZYDM", "BJDM", "SYDM", "SYBJDM").forEach { merged[it] = student.text(it) }
        merged["SJH"] = basic["SJH"].orEmpty(); merged["FJ"] = form["FJ"].orEmpty(); merged["CNNR"] = "1"
        if (application.groups.any { it.id == "signature" }) merged["XSHJHRQZ"] = values["signature"]?.singleOrNull()?.get("SXQM").orEmpty()
        merged.remove("WID"); application.business.text("WID").takeIf(String::isNotBlank)?.let { merged["WID"] = it }
        val params = buildJsonObject {
            put("data_kns", json(merged).toString())
            put("data_jtlx", json(mapOf("JTDZ" to economy["JTDZ"].orEmpty(), "JTDH" to economy["JTDH"].orEmpty(), "JTYB" to economy["JTYB"].orEmpty(), "JG" to basic["JG"].orEmpty())).toString())
            put("data_jtcy", JsonArray(values["family"].orEmpty().map { json(clean("family", it)) }).toString())
        }
        onWriteStarted()
        val reply = api.request("modules/poorApply/savePoorApply.do", mapOf("data" to params.toString()), write = true)
        require(reply.text("returnCode") == "#E000000000000") { "学校未确认困难认定申请结果" }
    }
    fun questionnaire(): GrowthSurveySource = object : GrowthSurveySource {
        override val files = api.formIO()
        override val canDraft = false
        private var started = 0L
        private var startedTick = 0L
        override suspend fun load(item: GrowthBusinessItem): GrowthSurvey {
            val check = status(); require(check.text("checkResult") != "notStudent")
            val base = rows(data("getAllQuestionnaireDetail")).singleOrNull() ?: error("学校当前未开放经济调查问卷")
            val id = base.text("WJDM"); require(id.isNotBlank())
            val questions = rows(base["TMXX"]).map { raw ->
                val kind = (1..3).singleOrNull { raw.flag("TMLX$it") } ?: raw.text("TMLX").toIntOrNull()?.takeIf { it in 1..3 } ?: error("学校新增了尚未适配的经济调查题型")
                val options = if (kind == 3) emptyList() else rows(raw["TMDA"])
                val title = raw.text("TMMC").ifBlank { raw.text("TMNR") }; require(title.isNotBlank() && raw.text("TMDM").isNotBlank())
                GrowthSurveyQuestion(JsonObject(raw + mapOf("TMLX" to JsonPrimitive(kind), "TMMC" to JsonPrimitive(title), "NECESSARY" to JsonPrimitive(true), "XXXX" to JsonArray(options), "_poverty" to JsonPrimitive(true))))
            }
            require(questions.isNotEmpty() && questions.map { it.id }.distinct().size == questions.size)
            started = System.currentTimeMillis()
            startedTick = System.nanoTime()
            return GrowthSurvey(id, base.text("WJMC").ifBlank { "家庭经济调查问卷" }, base.text("TXSM"), "", "", "", "", questions, emptyMap())
        }
        override fun payload(survey: GrowthSurvey, values: Map<String, String>, draft: Boolean): JsonArray {
            require(!draft)
            return buildJsonArray { survey.path(values).forEach { q ->
                val selected = values[q.id].orEmpty().split(',').filter(String::isNotBlank)
                val entries = buildJsonArray {
                    if (q.kind == 3) {
                        val text = values[q.id].orEmpty(); require(text.isNotBlank() && text.length <= 200) { "请填写${q.title}，最多 200 字" }
                        add(buildJsonObject { put("WJDM", survey.id); put("TMDM", q.id); put("QTDA", JsonPrimitive(text).toString()) })
                    } else {
                        require(selected.isNotEmpty() && (q.kind == 2 || selected.size == 1)) { "请回答${q.title}" }
                        selected.forEach { id ->
                            val option = q.options.singleOrNull { it.text("XXDM") == id } ?: error("经济调查选项已变化")
                            val text = values["${q.id}:other:$id"].orEmpty()
                            if (option.text("XXLX") == "2") require(text.isNotBlank() && text.length <= 200) { "请填写其他答案，最多 200 字" }
                            add(buildJsonObject { put("WJDM", survey.id); put("TMDM", q.id); put("XXDM", id); option["FZ"]?.let { put("FZ", it) }; if (option.text("XXLX") == "2") put("QTDA", JsonPrimitive(text).toString()) })
                        }
                    }
                }
                add(buildJsonObject { put("WJDM", survey.id); put("TMDM", q.id); put("type", q.kind); if (q.kind == 1) put("XXDM", selected.single()); put("XZARRAY", entries) })
            } }
        }
        override suspend fun save(survey: GrowthSurvey, values: Map<String, String>, draft: Boolean) {
            val answers = payload(survey, values, draft)
            require(started > 0)
            val elapsed = ((System.nanoTime() - startedTick) / 1_000_000).coerceAtLeast(0)
            val request = buildJsonObject { put("WJDM", survey.id); put("DTKSSJ", started); put("DTJSSJ", started + elapsed); put("HS", elapsed / 1000); put("MXXX", answers.toString()) }
            val reply = api.request("modules/poorApply/answerQuestionnaire.do", mapOf("data" to request.toString()), write = true)
            require(reply.text("returnCode") == "#E000000000000") { "学校未确认经济调查问卷提交结果" }
        }
    }
}
