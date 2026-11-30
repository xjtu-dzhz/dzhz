package com.xjtu.toolbox.growth

import kotlinx.serialization.json.*
import org.jsoup.Jsoup
import java.math.BigDecimal

/** 临时困难补助及专项资助：额度和奖惩资料按学校独立接口逐项保存。 */
class GrowthHardshipApi(private val api: GrowthBusinessApi) : GrowthApplicationFormApi {
    init { require(api.type == GrowthBusinessType.HARDSHIP) }
    override val files = api.formIO()
    override val introduction = "请核对补助条件、本人资料与两项学校承诺。专项资助的申请金额由额度明细合计；最终确认会先保存奖惩及额度，再提交申请。"
    private fun rows(value: JsonElement?) = (value as? JsonArray)?.map { it as? JsonObject ?: error("补助资料格式变化") } ?: error("学校未返回补助资料")
    private fun json(values: Map<String, String>) = JsonObject(values.mapValues { JsonPrimitive(it.value) })
    private suspend fun data(path: String, params: Map<String, String> = emptyMap(), write: Boolean = false): JsonElement? = api.wrapped(path, json(params), write)
    private suspend fun qualified(source: JsonObject) {
        val root = api.request("modules/apply/checkStuApplyInfo.do", mapOf("data" to source.toString()))
        val result = root["data"] as? JsonObject ?: error("学校未返回困难补助资格")
        require(root.text("returnCode") == "#E000000000000" && result.text("FLAG").isNotBlank() && result.text("FLAG") != "0") { result.text("MSG").ifBlank { "学校确认当前不符合该补助申请条件" } }
    }
    override suspend fun load(item: GrowthBusinessItem): GrowthAwardApplication {
        val source = JsonObject(item.raw.filterKeys { it in setOf("KNBZDM", "KNBZDJDM", "PDXN", "PDXQ", "JE") })
        require(source.text("KNBZDM").isNotBlank() && source.text("PDXN").isNotBlank()) { "补助项目标识缺失" }
        qualified(source)
        val student = api.ownStudent(); val model = api.request("modules/apply.do", mapOf("*json" to "1"))
        val basic = growthRows(api.request("modules/apply/cxxsjbxx.do", mapOf("XSBH" to student))).singleOrNull() ?: error("学校未返回本人基本信息")
        val details = growthRows(api.request("modules/apply/sqcxknbzxx.do", mapOf("KNBZDM" to source.text("KNBZDM"), "KNBZDJDM" to source.text("KNBZDJDM")))).singleOrNull() ?: error("学校未返回补助申请信息")
        val groups = mutableListOf<GrowthAwardGroup>()
        fun group(id: String, title: String, fields: List<GrowthField>, records: List<JsonObject>, mode: String = "1", readOnly: Boolean = false) {
            groups += GrowthAwardGroup(buildJsonObject { put("FZDM", id); put("FZMC", title); put("ZXXS", mode); put("READONLY", readOnly) }, fields, records)
        }
        group("basic", "本人基本信息", growthFields(model, "cxxsjbxx"), listOf(basic), readOnly = true)
        group("application", "困难补助信息", growthFields(model, "sqcxknbzxx"), listOf(details))
        group("evaluation", "申请评定信息", growthFields(model, "sqcxknbzpdxx").map { field ->
            if (field.kind == "cache-upload") GrowthField(JsonObject(field.spec + ("form.JSONParam" to JsonPrimitive("{\"limit\":3,\"size\":5120,\"type\":[\"doc\",\"jpg\",\"png\",\"jpeg\",\"bmp\",\"docx\",\"zip\",\"rar\",\"pdf\"]}")))) else field
        }, listOf(JsonObject(emptyMap())))
        val awardsModel = api.request("modules/grjc.do", mapOf("*json" to "1"))
        val awards = rows(data("grjc/getGrjcList.do"))
        awards.forEachIndexed { index, category ->
            val records = rows(category["FZXX"])
            val reward = category.flag("SFJL")
            val action = if (reward) "jcxxbd" else "wjcfxxbd"
            group("award_$index", if (reward) "个人奖励" else "个人违纪处分", growthFields(awardsModel, action), records, "2")
            groups[groups.lastIndex] = groups.last().copy(raw = JsonObject(groups.last().raw + mapOf("REWARD" to JsonPrimitive(reward))))
        }
        if (details.text("DZ_SFZXBTZ") == "1") {
            val params = mapOf("KNBZDM" to source.text("KNBZDM"), "PDXN" to source.text("PDXN"))
            val amounts = rows(data("sqed/getSqedList.do", params))
            val amountModel = api.request("modules/sqed.do", mapOf("*json" to "1"))
            group("amounts", "专项资助申请额度", growthFields(amountModel, "sqedbd").map { if (it.name == "XH") it.withProperties("readonly" to true) else it }, amounts, "2")
        }
        val template = Jsoup.parse(api.publicTemplate("modules/apply/grant/grantPage.html"))
        val container = template.selectFirst("#apply-promise") ?: error("学校未返回完整申请承诺")
        listOf("promise1", "promise2").forEach { name ->
            val input = container.selectFirst("input[name=$name]") ?: error("学校申请承诺项已变化")
            val label = input.closest("label") ?: input.parent() ?: error("学校申请承诺项没有正文")
            val text = label.text(); require(text.isNotBlank() && !text.contains("{{")) { "学校申请承诺正文不完整" }
            groups += GrowthAwardGroup(buildJsonObject { put("FZDM", name); put("FZMC", "学校申请承诺"); put("FZLX", "16") }, emptyList(), emptyList(), text)
        }
        return GrowthAwardApplication(item.title, student, source, details, groups)
    }
    override fun fields(group: GrowthAwardGroup, values: Map<String, String>): List<GrowthField> {
        if (group.id.startsWith("award_")) {
            val imported = values["WID"].orEmpty().isNotBlank() && values["LY"] != "1"
            return group.fields.map { if (imported || it.name == "LBDM" && (!group.raw.flag("REWARD") || values["WID"].orEmpty().isNotBlank())) it.withProperties("readonly" to true) else it }
        }
        if (group.id == "amounts") return group.fields.map { if (it.name == "XH" && values["WID"].isNullOrBlank()) it.withProperties("hidden" to true) else it }
        if (group.id != "application") return group.fields
        val special = values["DZ_SFZXBTZ"] == "1"
        return group.fields.map { field -> when (field.name) {
            "SQJE", "TFKNYYDM" -> field.withProperties("hidden" to special, "required" to (!special && field.required))
            "DZ_ZZSM" -> field.withProperties("hidden" to !special)
            else -> field
        } }
    }
    override fun normalize(group: GrowthAwardGroup, values: Map<String, String>): Map<String, String> = when {
        group.id == "application" && values["DZ_SFZXBTZ"] == "1" && values["DZ_ZZSM"].isNullOrBlank() -> values + ("DZ_ZZSM" to values["JJ"].orEmpty())
        group.id.startsWith("award_") && !group.raw.flag("REWARD") -> values + ("LBDM" to "4")
        else -> values
    }
    override fun newRecord(group: GrowthAwardGroup, records: List<Map<String, String>>): Map<String, String> = when {
        // 学校 saveSqed 强制分配 MAX(XH)+1；未保存记录没有服务器序号。
        group.id == "amounts" -> emptyMap()
        group.id.startsWith("award_") -> if (group.raw.flag("REWARD")) mapOf("LY" to "1") else mapOf("LY" to "1", "LBDM" to "4")
        else -> emptyMap()
    }
    override fun canRemove(group: GrowthAwardGroup, index: Int, records: List<Map<String, String>>): Boolean = when {
        group.id == "amounts" -> records.getOrNull(index)?.get("WID").isNullOrBlank() ||
            index == records.indices.filter { !records[it]["WID"].isNullOrBlank() }.maxByOrNull { records[it]["XH"]?.toIntOrNull() ?: 0 }
        group.id.startsWith("award_") -> records.getOrNull(index)?.let { it["WID"].isNullOrBlank() || it["LY"] == "1" } == true
        else -> super.canRemove(group, index, records)
    }
    override fun validate(application: GrowthAwardApplication, values: Map<String, List<Map<String, String>>>, selections: Map<String, Set<String>>, consents: Set<String>) {
        require(setOf("promise1", "promise2").all { it in consents }) { "请阅读并同意学校两项申请承诺" }
        application.groups.filter { it.mode != "consent" && !it.readOnly }.forEach { group ->
            val entries = values[group.id].orEmpty(); require(group.mode == "multiple" || entries.size == 1)
            val errors = entries.flatMap { growthFormErrors(fields(group, it), listOf(it)) }; require(errors.isEmpty()) { errors.joinToString("；") }
            val ids = entries.mapNotNull { it["WID"]?.takeIf(String::isNotBlank) }
            require(ids.distinct().size == ids.size && ids.all { id -> group.rows.any { it.text("WID") == id } }) { "补助资料标识变化" }
            if (group.id.startsWith("award_")) group.rows.filter { it.text("LY") != "1" }.forEach { row -> require(entries.any { it["WID"] == row.text("WID") }) { "学校导入的奖惩信息不能删除" } }
        }
        val amounts = values["amounts"].orEmpty()
        amounts.forEach { amount ->
            require(amount["MC"].orEmpty().trim().length in 1..20 && amount["FJZL"].orEmpty().isNotBlank()) { "额度名称须为 1 至 20 字，并上传支持资料" }
            val money = amount["SQJE"].orEmpty(); require(money.matches(Regex("\\d+(\\.\\d{1,2})?")) && money.toBigDecimal().signum() > 0) { "额度金额须大于 0，最多两位小数" }
        }
        val limit = application.business.text("JESX").toBigDecimalOrNull()
        val total = if (application.business.text("DZ_SFZXBTZ") == "1") amounts.fold(BigDecimal.ZERO) { sum, row -> sum + row["SQJE"].orEmpty().toBigDecimal() }
            else values["application"]?.singleOrNull()?.get("SQJE")?.toBigDecimalOrNull()
        if (limit != null && limit.signum() > 0 && total != null) require(total <= limit) { "申请金额不能超过学校设置的 $limit 元上限" }
    }
    override suspend fun submit(application: GrowthAwardApplication, values: Map<String, List<Map<String, String>>>, selections: Map<String, Set<String>>, consents: Set<String>, onWriteStarted: () -> Unit) {
        validate(application, values, selections, consents); qualified(application.source)
        require(api.ownStudent() == application.student)
        fun clean(group: GrowthAwardGroup, value: Map<String, String>): Map<String, String> {
            val original = group.rows.firstOrNull { it.text("WID").isNotBlank() && it.text("WID") == value["WID"] }
            return fields(group, value).associate { it.name to if (it.readOnly || it.hidden) original?.text(it.name).orEmpty() else value[it.name].orEmpty() }.toMutableMap().apply {
                remove("XSBH"); remove("WID"); original?.text("WID")?.takeIf(String::isNotBlank)?.let { put("WID", it) }
                if (group.id == "amounts" && original == null) remove("XH")
            }
        }
        val writes = mutableListOf<Pair<String, Map<String, String>>>()
        application.groups.filter { it.id.startsWith("award_") || it.id == "amounts" }.forEach { group ->
            val amount = group.id == "amounts"; val prefix = if (amount) "sqed" else "grjc"
            val latest = if (amount) rows(data("sqed/getSqedList.do", growthValues(application.source).filterKeys { it in setOf("KNBZDM", "PDXN") })) else rows(data("grjc/getGrjcList.do")).flatMap { rows(it["FZXX"]) }.filter { row -> group.rows.any { it.text("WID") == row.text("WID") } }
            require(latest == group.rows) { "学校${group.title}已经变化，请重新打开核对" }
            val entries = values[group.id].orEmpty(); val retained = entries.mapNotNull { it["WID"] }.toSet()
            val deleted = group.rows.filter { it.text("WID") !in retained }.sortedByDescending { it.text("XH").toIntOrNull() ?: 0 }
            if (amount && deleted.isNotEmpty()) {
                val minimumDeleted = deleted.minOf { it.text("XH").toIntOrNull() ?: 0 }
                require(group.rows.none { it.text("WID") in retained && (it.text("XH").toIntOrNull() ?: 0) > minimumDeleted }) { "仅能从最后一条开始移除额度" }
            }
            deleted.forEach { writes += "$prefix/${if (amount) "deleteSqed" else "deleteGrjc"}.do" to mapOf("WID" to it.text("WID")) }
            entries.forEach { entered ->
                val original = group.rows.firstOrNull { it.text("WID") == entered["WID"] }
                if (!amount && original != null && original.text("LY") != "1") return@forEach
                var record = clean(group, entered)
                if (amount) record = record + growthValues(application.source).filterKeys { it in setOf("KNBZDM", "PDXN") }
                writes += "$prefix/${if (amount) "saveSqed" else "saveGrjc"}.do" to record
            }
        }
        val result = growthValues(application.source).toMutableMap()
        val applyGroup = application.groups.single { it.id == "application" }
        val apply = values.getValue("application").single()
        result.putAll(applyGroup.fields.associate { field -> field.name to if (field.readOnly || field.hidden) application.business.text(field.name) else apply[field.name].orEmpty() }); result.remove("FJ")
        listOf("evaluation", "basic").forEach { id ->
            val group = application.groups.single { it.id == id }; val entry = if (id == "basic") growthValues(group.rows.single()) else values.getValue(id).single()
            group.fields.filter { it.name != "WID" || id != "basic" }.forEach { field -> result.putIfAbsent(field.name, entry[field.name].orEmpty()) }
        }
        if (application.business.text("DZ_SFZXBTZ") == "1") result["SQJE"] = values["amounts"].orEmpty().fold(BigDecimal.ZERO) { sum, row -> sum + row["SQJE"].orEmpty().toBigDecimal() }.toPlainString()
        // 所有分组和最终载荷都核对成功后，才执行学校不支持原子提交的独立写入。
        onWriteStarted()
        writes.forEach { (path, record) -> data(path, record, write = true) }
        val reply = api.request("modules/apply/saveStuApplyInfo.do", mapOf("data" to json(result).toString()), write = true)
        val state = reply["data"] as? JsonObject ?: error("学校未返回最终补助申请结果")
        require(reply.text("returnCode") == "#E000000000000" && state.text("FLAG").isNotBlank() && state.text("FLAG") != "0") { state.text("MSG").ifBlank { "学校未确认补助申请成功" } }
    }
}
