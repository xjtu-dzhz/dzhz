package com.xjtu.toolbox.growth

import kotlinx.serialization.json.*
import java.math.BigDecimal

enum class GrowthLoanKind(val title: String) { CAMPUS("校园地贷款申请"), INTENTION("贷款意向申请"), ORIGIN("生源地贷款登记") }

class GrowthLoanApi(private val api: GrowthBusinessApi) : GrowthApplicationFormApi {
    init { require(api.type == GrowthBusinessType.LOAN) }
    override val files = api.formIO()
    private fun obj(value: JsonElement?) = value as? JsonObject ?: error("学校贷款资料格式变化")
    private suspend fun data(path: String, values: JsonObject = JsonObject(emptyMap()), write: Boolean = false): JsonObject = obj(api.wrapped(path, values, write)).also {
        require(it.text("msg").isBlank()) { it.text("msg") }
    }
    private suspend fun check(kind: GrowthLoanKind): JsonObject = when (kind) {
        GrowthLoanKind.CAMPUS -> data("modules/loanStudent/getStuApplyInfo.do").also { require(it.flag("SHOWXYDDK")) { "学校当前未开放校园地贷款申请" } }
        GrowthLoanKind.INTENTION -> data("modules/DkyxApplyController/checkDkyx.do")
        GrowthLoanKind.ORIGIN -> data("modules/loanStudent/checkSyddk.do")
    }
    private suspend fun table(action: String, params: Map<String, String> = emptyMap()): List<JsonObject> {
        val root = api.request("modules/stu_loan/$action.do", params + mapOf("pageSize" to "1000", "pageNumber" to "1"))
        val table = (root["datas"] as? JsonObject)?.get(action) as? JsonObject ?: error("学校未返回贷款表单 $action")
        require(table.text("totalSize").toIntOrNull()?.let { it <= 1000 } != false) { "贷款记录数量超过原生编辑器上限，未开放批量修改" }
        return (table["rows"] as? JsonArray)?.map { it as? JsonObject ?: error("学校贷款记录格式变化") } ?: error("学校贷款记录缺失")
    }
    private fun group(id: String, title: String, fields: List<GrowthField>, rows: List<JsonObject>, multiple: Boolean = false, fixed: Boolean = false) = GrowthAwardGroup(buildJsonObject {
        put("FZDM", id); put("FZMC", title); put("ZXXS", if (multiple) "2" else "1"); put("FIXED_ROWS", fixed)
    }, fields, rows)
    private fun notice(text: String) = GrowthAwardGroup(buildJsonObject { put("FZDM", "LOAN_NOTICE"); put("FZMC", "学校申请说明"); put("FZLX", "16") }, emptyList(), emptyList(), text)
    override suspend fun load(item: GrowthBusinessItem): GrowthAwardApplication {
        val kind = GrowthLoanKind.entries.firstOrNull { it.name == item.raw.text("_loanKind") } ?: error("贷款业务类型缺失")
        val policy = check(kind); val student = api.ownStudent()
        val metadata = api.request("modules/stu_loan.do", mapOf("*json" to "1"))
        fun model(name: String) = growthFields(metadata, name).map { field ->
            if (field.kind in setOf("uploadfile", "uploadsingleimage", "uploadmuiltimage")) GrowthField(JsonObject(field.spec + ("form.xtype" to JsonPrimitive("cache-upload")))) else field
        }
        val groups = mutableListOf<GrowthAwardGroup>()
        val context: JsonObject
        if (kind == GrowthLoanKind.ORIGIN) {
            val base = data("modules/loanStudent/queryXsjbxx.do")
            val personal = obj(base["JBXX"]); val teacher = base["FDYXX"] as? JsonObject; val green = base["LSTD"] as? JsonObject
            val empty = table("syddkbd", mapOf("DKBM" to "dkbmRondom1111")).singleOrNull() ?: JsonObject(emptyMap())
            val row = JsonObject(empty + personal.filterKeys { it in setOf("XM", "XH", "SFZJH", "LXDH", "XZ", "SYDM", "SYDM_DISPLAY", "SYBJDM", "SYBJDM_DISPLAY", "BJDM", "BJDM_DISPLAY", "JTDZ") } + buildJsonObject {
                put("DKXN", policy.text("JBXN")); put("DKXN_DISPLAY", policy.text("JBXN_DISPLAY")); put("YHLX", "1"); put("YHLX_DISPLAY", "国家开发银行"); put("DKYH", "国家开发银行")
                put("FDYXM", teacher?.text("FDYXM").orEmpty()); put("FDYZGH", teacher?.text("FDYZGH").orEmpty()); put("HZYZM", green?.text("HZM").orEmpty())
            })
            groups += group("LOAN_ORIGIN", kind.title, model("syddkbd"), listOf(row))
            if (policy.text("DZ_SQSM").isNotBlank()) groups += notice(policy.text("DZ_SQSM"))
            context = policy
        } else {
            context = if (kind == GrowthLoanKind.CAMPUS) data("modules/loanStudent/getLoanSet.do") else JsonObject(data("modules/DkyxApplyController/getDkyxApplyInfo.do") + ("_studentInfo" to data("modules/loanStudent/queryStudentInfo.do")))
            val personal = obj(context["JBXX"]); val loan = obj(context["DKXX"]); val settings = obj(context["SET"])
            if (settings.text("DZ_SQSM").isNotBlank()) groups += notice(settings.text("DZ_SQSM"))
            val studentFields = model("xsjbxx").map { field -> if (kind == GrowthLoanKind.INTENTION || field.name in setOf("XH", "XM", "SFZJH", "DKBM", "DKXN", "DWDM", "ZYDM", "BJDM", "SYDM", "SYBJDM", "FDYZGH", "FDYXM")) field.withProperties("readonly" to true) else field }
            val row = JsonObject(personal + loan.filterKeys { it in setOf("DKXN", "DKXN_DISPLAY", "DKBM") } + ((context["FDYXX"] as? JsonObject)?.filterKeys { it in setOf("FDYXM", "FDYZGH") } ?: emptyMap()))
            groups += group("LOAN_STUDENT", "本人资料", studentFields, listOf(row))
            if (kind == GrowthLoanKind.INTENTION) {
                groups += group("LOAN_INTENTION", "贷款意向信息", model("dkyxsqbd"), listOf(loan))
                val moneyModel = if (settings.text("SQJE") == "1") "dkjemxgd" else "dkjemx"
                val money = table(moneyModel, mapOf("DKBM" to loan.text("DKBM"))).filter { it.text("WID") != "ZE" }
                val fields = model(moneyModel).map { if (settings.text("SQJE") == "1" || it.name in setOf("DKXN", "DKJE")) it.withProperties("readonly" to true) else it }
                groups += group("LOAN_MONEY", "贷款金额明细", fields, money, multiple = true, fixed = true)
                groups += group("LOAN_FAMILY", "家庭成员", model("jtcyxx"), table("jtcyxx"), multiple = true)
            }
            val links = table("xsdklxrcxbg", mapOf("XSBH" to student)).map { row ->
                val id = row.text("WID"); require(id.isNotBlank()) { "学校联系人标识缺失" }
                table("xsdklxrxzbddz", mapOf("WID" to id)).singleOrNull() ?: error("学校未返回完整联系人信息")
            }
            groups += group("LOAN_CONTACTS", "贷款联系人", model("xsdklxrxzbddz"), links, multiple = true)
        }
        return GrowthAwardApplication(kind.title, student, buildJsonObject { put("_loanKind", kind.name) }, context, groups)
    }
    override fun normalize(group: GrowthAwardGroup, values: Map<String, String>): Map<String, String> = when (group.id) {
        "LOAN_MONEY" -> if (group.fields.any { it.name in setOf("XF", "ZSF", "SHF") && !it.readOnly }) values + ("DKJE" to listOf("XF", "ZSF", "SHF").sumOf { values[it]?.toBigDecimalOrNull() ?: BigDecimal.ZERO }.toPlainString()) else values
        "LOAN_ORIGIN" -> when (values["YHLX"]) { "1" -> values + ("DKYH" to "国家开发银行"); "2" -> values + ("DKYH" to "中国银行"); else -> values }
        else -> values
    }
    override fun fields(group: GrowthAwardGroup, values: Map<String, String>): List<GrowthField> = group.fields.map { field ->
        if (group.id != "LOAN_ORIGIN") field
        else when (field.name) {
            "DKYH" -> field.withProperties("readonly" to (values["YHLX"] in setOf("1", "2")), "required" to true)
            "HZYZM", "DZ_HZNYJFJ" -> field.withProperties("required" to (values["YHLX"] in setOf("1", "2")))
            else -> field
        }
    }
    override fun validate(application: GrowthAwardApplication, values: Map<String, List<Map<String, String>>>, selections: Map<String, Set<String>>, consents: Set<String>) {
        val kind = GrowthLoanKind.valueOf(application.source.text("_loanKind"))
        application.groups.forEach { group ->
            if (group.mode == "consent") require(group.consentText.isNotBlank() && group.id in consents) { "请阅读并确认学校完整申请说明" }
            else {
                val entries = values[group.id].orEmpty()
                require(group.mode == "multiple" || entries.size == 1) { "贷款表单数量异常" }
                entries.forEach { row -> val errors = growthFormErrors(fields(group, row), listOf(row)); require(errors.isEmpty()) { errors.joinToString("\n") } }
            }
        }
        if (kind != GrowthLoanKind.ORIGIN) require(values["LOAN_CONTACTS"].orEmpty().isNotEmpty()) { "至少填写一条贷款联系人信息" }
        if (kind == GrowthLoanKind.INTENTION) {
            require(values["LOAN_FAMILY"].orEmpty().isNotEmpty()) { "至少填写一条家庭成员信息" }
            values["LOAN_FAMILY"].orEmpty().forEach { row -> require(row["PJYSR"].orEmpty().toBigDecimalOrNull()?.let { it >= BigDecimal.ZERO && it <= BigDecimal("1000000") } != false) { "平均月收入应在 0 至 1000000 元之间" } }
            values["LOAN_MONEY"].orEmpty().forEach { row -> require(listOf("XF", "ZSF", "SHF").all { row[it].isNullOrBlank() || row[it]?.toBigDecimalOrNull()?.let { amount -> amount >= BigDecimal.ZERO } == true }) { "贷款各项金额不能为负数" } }
            val settings = obj(application.business["SET"])
            if (settings.text("SQJE") != "1") {
                val student = obj(application.business["_studentInfo"])
                val maximum = settings.text(if (student.text("XSLBDM") == "2") "YJSZDJE" else "BKSZDJE").toBigDecimalOrNull() ?: error("学校未返回年度贷款金额上限")
                values["LOAN_MONEY"].orEmpty().forEach { row -> require(normalize(application.groups.first { it.id == "LOAN_MONEY" }, row)["DKJE"]?.toBigDecimalOrNull()?.let { it <= maximum } == true) { "每学年贷款金额不能超过 $maximum 元" } }
            }
        }
        if (kind == GrowthLoanKind.ORIGIN) {
            val row = values["LOAN_ORIGIN"].orEmpty().single()
            require(row["DKKSRQ"].isNullOrBlank() || row["DKJSRQ"].isNullOrBlank() || row.getValue("DKKSRQ") <= row.getValue("DKJSRQ")) { "贷款结束日期不能早于开始日期" }
        }
    }
    override suspend fun submit(application: GrowthAwardApplication, values: Map<String, List<Map<String, String>>>, selections: Map<String, Set<String>>, consents: Set<String>, onWriteStarted: () -> Unit) {
        validate(application, values, selections, consents)
        require(api.ownStudent() == application.student) { "登录身份已变化，请重新打开贷款申请" }
        val kind = GrowthLoanKind.valueOf(application.source.text("_loanKind")); check(kind)
        fun clean(group: GrowthAwardGroup, value: Map<String, String>): JsonObject {
            val id = value["WID"].orEmpty()
            val old = if (group.mode == "multiple") {
                if (id.isBlank()) null else group.rows.firstOrNull { it.text("WID") == id } ?: error("贷款记录标识不一致")
            } else group.rows.singleOrNull()
            val normalized = normalize(group, value)
            return buildJsonObject {
                fields(group, normalized).forEach { field ->
                    val text = when { field.name == "DKJE" && group.id == "LOAN_MONEY" -> normalized[field.name].orEmpty(); field.name == "DKYH" && group.id == "LOAN_ORIGIN" -> normalized[field.name].orEmpty(); field.readOnly || field.hidden -> old?.get(field.name).growthText(); else -> normalized[field.name].orEmpty() }
                    put(field.name, text)
                }
                if (id.isNotBlank() && old != null) put("WID", id)
            }
        }
        val prepared = application.groups.filter { it.mode != "consent" }.associate { group -> group.id to values[group.id].orEmpty().map { clean(group, it) } }
        val loan = application.business["DKXX"] as? JsonObject
        val draft = loan?.text("WID").orEmpty().ifBlank { "-1" }
        var started = false
        suspend fun acknowledged(path: String, body: JsonObject, returnsCode: Boolean = false) {
            if (!started) { started = true; onWriteStarted() }
            val root = api.request(path, mapOf("data" to body.toString()), write = true)
            require(if (returnsCode) root.text("code") == "0" else root.text("returnCode") == "#E000000000000") { "学校未确认贷款资料保存" }
            val message = (root["data"] as? JsonObject)?.text("msg").orEmpty(); require(message.isBlank()) { message }
        }
        for (group in application.groups.filter { it.id in setOf("LOAN_CONTACTS", "LOAN_FAMILY") }) {
            val entries = prepared[group.id].orEmpty(); val kept = entries.map { it.text("WID") }.filter { it.isNotBlank() }.toSet()
            val family = group.id == "LOAN_FAMILY"
            for (entry in entries) acknowledged("modules/loanStudent/${if (family) "saveStuFamilyInfo" else "saveLoanLinkPeople"}.do", JsonObject(entry + if (family) mapOf("DKSQWID" to JsonPrimitive(draft)) else emptyMap()))
            for (old in group.rows.filter { it.text("WID") !in kept }) acknowledged("modules/loanStudent/${if (family) "deleteStuFamilyInfo" else "deleteLoanLinkPeople"}.do", buildJsonObject { put("WID", old.text("WID")); if (family) put("DKSQWID", draft) })
        }
        if (kind == GrowthLoanKind.INTENTION) {
            val spouse = data("modules/loanStudent/checkStudentFamily.do"); require(!spouse.flag("flag")) { "学校要求已婚学生在家庭成员中填写配偶信息，请核实已保存资料" }
            for (entry in prepared["LOAN_MONEY"].orEmpty()) acknowledged("modules/loanStudent/saveLoanDetail.do", JsonObject(entry + ("DKSQWID" to JsonPrimitive(draft))))
            acknowledged("modules/DkyxApplyController/submitLoanApply.do", JsonObject(prepared.getValue("LOAN_INTENTION").single() + ("DKSQWID" to JsonPrimitive(draft))), returnsCode = true)
        } else if (kind == GrowthLoanKind.CAMPUS) {
            val row = prepared.getValue("LOAN_STUDENT").single()
            acknowledged("modules/loanStudent/submitLoanApply.do", buildJsonObject {
                listOf("DKXN", "DZ_DKQK", "DZ_QFZE", "LXDH", "JTDZ", "DZ_RXSJ", "DKBM").forEach { put(it, row.text(it)) }; put("DKSQWID", draft)
            })
        } else acknowledged("modules/loanStudent/applySyddk.do", prepared.getValue("LOAN_ORIGIN").single(), returnsCode = true)
    }
}
