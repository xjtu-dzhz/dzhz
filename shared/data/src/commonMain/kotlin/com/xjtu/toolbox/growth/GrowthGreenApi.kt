package com.xjtu.toolbox.growth

import kotlinx.serialization.json.*

/** 绿色通道的 commoncall 数据源、三秒须知和学校审核流程。 */
class GrowthGreenApi(private val api: GrowthBusinessApi) {
    init { require(api.type == GrowthBusinessType.GREEN) }
    private fun rows(value: JsonElement?) = (value as? JsonArray)?.map { it as? JsonObject ?: error("绿色通道记录格式变化") } ?: error("学校未返回绿色通道记录")
    private suspend fun data(path: String, values: Map<String, String> = emptyMap(), write: Boolean = false) = api.wrapped(path, JsonObject(values.mapValues { JsonPrimitive(it.value) }), write)
    internal suspend fun year(): String = api.common("T_XG_XTCS", "DATAMODEL", buildJsonObject { put("CSDM", "XN") }).singleOrNull()?.text("CSZ")?.takeIf { it.isNotBlank() } ?: error("学校未返回当前学年")
    internal suspend fun nextState(): String {
        val model = "T_GG_ZTJ_LCSL_QUERY"
        val root = api.requestValue("modules/showprocess/$model.do", mapOf("app" to "lstdapp", model to buildJsonObject { put("LCDM", "LSTDSHLC"); put("SLDM", "LSTDSZ"); put("DQZTDM", 0) }.toString()), appName = "stateapp")
        val next = growthRows(root).firstOrNull()?.text("XBZTDM").orEmpty()
        require(next.isNotBlank() && next != "-9") { "学校未配置绿色通道审核流程，请联系负责老师" }
        return next
    }
    internal suspend fun history(): List<JsonObject> = rows(data("cssq/queryAllApplys.do"))
    internal suspend fun withdraw(item: GrowthBusinessItem) {
        val latest = history().singleOrNull { it.text("WID") == item.raw.text("WID") && it.text("HJXN") == item.raw.text("HJXN") } ?: error("该申请已变化，请刷新")
        require(latest.text("SHZT") == nextState()) { "学校已处理申请，当前不可撤回" }
        val root = api.request("studentApply/cancleStuApply.do", mapOf("data" to buildJsonObject { put("HJXN", latest.text("HJXN")) }.toString()), write = true)
        require(root.text("code") == "0") { "学校未确认撤回结果" }
    }
    fun form(item: GrowthBusinessItem): GrowthApplicationFormApi = object : GrowthApplicationFormApi {
        override val files = api.formIO()
        override val readOnly = item.raw.text("SHZT") !in setOf("", "0")
        override val actionTitle = "核对并提交绿色通道申请"
        override val introduction = if (readOnly) "学校保存的绿色通道申请资料。" else "请阅读学校须知，核对缓缴金额和申请物资后提交。附件一至三为学校提供的领取说明。"
        override val confirmation = "将把本页本人基本信息、家庭情况及绿色通道申请一并提交学校审核。"
        private var openedAt = 0L
        override suspend fun load(item: GrowthBusinessItem): GrowthAwardApplication {
            val currentYear = year(); val selectedYear = item.raw.text("HJXN").ifBlank { currentYear }
            val student = api.ownStudent()
            val settings = api.common("T_YX_LSTD_SZ", "DATAMODEL").singleOrNull() ?: error("学校尚未开放绿色通道申请")
            val now = api.common("xtsjcx", "MINE").singleOrNull()?.text("DQSJ").orEmpty()
            require(now.length >= 10) { "学校未返回当前日期" }
            val existing = rows(data("cssq/queryStudentGreenChanelInfo.do", mapOf("HJXN" to selectedYear))).singleOrNull() ?: JsonObject(emptyMap())
            val basic = api.common(if (readOnly) "xsysqxxcx" else "sqxsxxcx", "MINE", buildJsonObject { put("XSBH", student); put("HJXN", selectedYear) }).singleOrNull() ?: error("学校未返回本人绿色通道信息")
            if (!readOnly) {
                require(selectedYear == currentYear && existing.text("SHZT") in setOf("", "0") && basic.text("SHZT") in setOf("", "0")) { "该学年申请已经提交，当前不可编辑" }
                require(settings.text("KSRQ").isNotBlank() && settings.text("JSRQ").isNotBlank() && now.take(10) >= settings.text("KSRQ").take(10) && now.take(10) <= settings.text("JSRQ").take(10)) { "当前不在绿色通道申请时间内" }
            } else require(existing.text("WID").isNotBlank()) { "该申请记录不存在或不可访问" }
            val model = api.request("modules/apply.do", mapOf("*json" to "1"))
            val combined = JsonObject(basic + existing)
            val groups = mutableListOf<GrowthAwardGroup>()
            fun group(id: String, title: String, mode: String, fields: List<GrowthField>, records: List<JsonObject>, raw: Map<String, JsonElement> = emptyMap(), consent: String = "") {
                groups += GrowthAwardGroup(buildJsonObject { put("FZDM", id); put("FZMC", title); put("ZXXS", mode); put("READONLY", readOnly); raw.forEach { (k, v) -> put(k, v) } }, fields, records, consent)
            }
            if (!readOnly) {
                require(settings.text("XZSM").isNotBlank()) { "学校未返回完整申请须知" }
                group("notice", "绿色通道申请须知", "", emptyList(), emptyList(), mapOf("FZLX" to JsonPrimitive("16"), "MIN_SECONDS" to JsonPrimitive(3)), settings.text("XZSM"))
            }
            val identity = setOf("XH", "XM", "XBDM", "DWDM", "ZYDM", "BJDM", "XZNJ", "SYDDM", "MZDM", "SYDM", "SYBJDM", "XSBH", "WID", "SHZT")
            group("basic", "基本信息", "1", growthFields(model, "sqxsxxcx").map { if (it.name in identity) it.withProperties("readonly" to true) else it }, listOf(combined))
            group("economy", "家庭情况", "1", growthFields(model, "sqxsjtqk"), listOf(existing))
            val family = rows(data("studentApply/queryFamilyMemberInfo.do", mapOf("XSBH" to student)))
            group("family", "家庭成员", "2", growthFields(model, "cxxsjtcy"), family)
            val application = JsonObject(combined + buildJsonObject { put("HJXN", selectedYear); put("FJ1", settings.text("DZ_FJ1")); put("FJ2", settings.text("DZ_FJ2")); put("FJ3", settings.text("DZ_FJ3")); put("_newStudent", currentYear == basic.text("XZNJ")) })
            group("application", "申请信息", "1", growthFields(model, "xssqsqxx").map { if (it.name in setOf("HJXN", "FJ1", "FJ2", "FJ3")) it.withProperties("readonly" to true) else it }, listOf(application))
            if (openedAt == 0L) openedAt = System.nanoTime()
            return GrowthAwardApplication("绿色通道 · $selectedYear", student, settings, combined, groups)
        }
        override fun fields(group: GrowthAwardGroup, values: Map<String, String>): List<GrowthField> {
            if (group.id != "application") return group.fields
            val fresh = values["_newStudent"] == "true"; val materials = values["BZ3"] == "1"
            return group.fields.map { field ->
                val hide = when (field.name) {
                    "DKYHMC", "HZM" -> true
                    "DKJE", "DKYHLX" -> values["HJLBDM"] == "2" || field.hidden
                    "BZ1", "BZ4", "DZ_SQJSF" -> !materials
                    "BZ5" -> !materials || fresh
                    "FJ1" -> !materials || values["BZ4"] != "1"
                    "FJ2", "BZ6" -> !materials || fresh || values["BZ5"] != "1"
                    "DZ_SJD", "FJ3" -> !materials || values["DZ_SQJSF"] != "1"
                    else -> field.hidden
                }
                field.withProperties("hidden" to hide, "required" to (!hide && field.required))
            }
        }
        override fun normalize(group: GrowthAwardGroup, values: Map<String, String>): Map<String, String> {
            if (group.id != "application") return values
            val result = values.toMutableMap()
            if (result["BZ3"] != "1") listOf("BZ1", "BZ4", "BZ5", "DZ_SQJSF", "DZ_SJD").forEach { result[it] = "" }
            else if (result["DZ_SQJSF"].isNullOrBlank()) result["DZ_SQJSF"] = "0"
            if (result["DZ_SQJSF"] != "1") result["DZ_SJD"] = ""
            if (result["_newStudent"] == "true") { result["BZ5"] = ""; result["BZ6"] = "" }
            if (result["BZ5"] != "1") result["BZ6"] = ""
            return result
        }
        override fun validate(application: GrowthAwardApplication, values: Map<String, List<Map<String, String>>>, selections: Map<String, Set<String>>, consents: Set<String>) {
            require(!readOnly)
            require(application.groups.filter { it.mode == "consent" }.all { it.consentText.isNotBlank() } && "notice" in consents && System.nanoTime() - openedAt >= 3_000_000_000L) { "请阅读并确认学校完整申请须知" }
            application.groups.filter { it.mode != "consent" }.forEach { group ->
                val list = values[group.id].orEmpty(); require(group.mode == "multiple" || list.size == 1)
                val errors = list.flatMap { growthFormErrors(fields(group, it), listOf(it)) }; require(errors.isEmpty()) { errors.joinToString("；") }
                val ids = list.mapNotNull { it["WID"]?.takeIf(String::isNotBlank) }; require(ids.distinct().size == ids.size && ids.all { id -> group.rows.any { it.text("WID") == id } }) { "家庭成员标识变化，请重新打开" }
            }
            val form = values.getValue("application").single()
            val maximum = application.source.text(if (application.business.text("XSLBDM") == "2") "YJSHJZDJE" else "BKSHJZDJE").toBigDecimalOrNull() ?: error("学校未返回缓缴上限")
            val amount = form["SQHJJE"].orEmpty().toBigDecimalOrNull() ?: error("请填写申请缓缴金额")
            require(amount.signum() >= 0 && amount <= maximum) { "申请缓缴金额须在 0 至 $maximum 元之间" }
        }
        override suspend fun submit(application: GrowthAwardApplication, values: Map<String, List<Map<String, String>>>, selections: Map<String, Set<String>>, consents: Set<String>, onWriteStarted: () -> Unit) {
            validate(application, values, selections, consents)
            val latest = load(item)
            require(latest.student == application.student && latest.source == application.source && latest.business == application.business) { "学校申请设置或记录已变化，请重新核对" }
            fun row(id: String, value: Map<String, String>): MutableMap<String, String> {
                val group = application.groups.single { it.id == id }
                val normalized = normalize(group, value)
                val original = if (id == "family") group.rows.firstOrNull { it.text("WID").isNotBlank() && it.text("WID") == value["WID"] } else group.rows.singleOrNull()
                return fields(group, normalized).associate { field -> field.name to if (field.readOnly) original?.text(field.name).orEmpty() else normalized[field.name].orEmpty() }.toMutableMap().apply {
                    remove("WID"); original?.text("WID")?.takeIf(String::isNotBlank)?.let { put("WID", it) }; remove("XSBH")
                }
            }
            val basic = row("basic", values.getValue("basic").single()).apply { remove("WID"); put("XSBH", application.student) }
            val economy = row("economy", values.getValue("economy").single())
            val result = row("application", values.getValue("application").single())
            result["WID"] = application.business.text("WID").ifBlank { api.common("zdscwid", "MINE").singleOrNull()?.text("WID").orEmpty().also { require(it.isNotBlank()) { "学校未返回申请主键" } } }
            result["HJXN"] = application.groups.single { it.id == "application" }.rows.single().text("HJXN")
            result["HJJE"] = result["SQHJJE"].orEmpty(); result["SHZT"] = nextState()
            result["SQSJ"] = api.common("xtsjcx", "MINE").singleOrNull()?.text("DQSJ").orEmpty().also { require(it.isNotBlank()) }
            result["SFTH"] = "0"; result["THYY"] = ""
            when (result["BZ1"]) { "0" -> result["BZ2"] = "3"; "1" -> result["BZ2"] = "2" }
            listOf("GC", "DQ", "LSZN").forEach { result[it] = basic[it].orEmpty() }
            listOf("JTNSR", "ZRZHQK", "JTCYQK", "JTCYSYQK", "QZQK", "QTQK").forEach { result[it] = economy[it].orEmpty() }
            if (result["HJLBDM"] == "2") listOf("DKJE", "DKYHLX", "DKYHMC", "HZM").forEach { result[it] = "" }
            if (result["DKYHLX"] == "2") result["HZM"] = ""
            result["JBXXFORM"] = JsonObject(basic.mapValues { JsonPrimitive(it.value) }).toString()
            result["JTCY"] = JsonArray(values["family"].orEmpty().map { JsonObject(row("family", it).mapValues { JsonPrimitive(it.value) }) }).toString()
            onWriteStarted()
            val reply = api.request("studentApply/saveStudentApplyInfo.do", mapOf("data" to JsonObject(result.mapValues { JsonPrimitive(it.value) }).toString()), write = true)
            require(reply.text("returnCode") == "#E000000000000") { "学校未确认绿色通道提交结果" }
        }
    }
}
