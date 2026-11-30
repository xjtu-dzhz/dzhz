package com.xjtu.toolbox.growth

import kotlinx.serialization.json.*
import java.io.IOException

enum class GrowthProfilePart(val code: String, val title: String, val model: String, val module: String, val extend: Int = 0) {
    BASE("XSJBXX", "基本信息", "bjxsjbxxbd", "modules/wdxx.do"),
    FAMILY("JBXXJTXX", "家庭成员", "xsjtcybd", "modules*baseInfo/jbxx.do"),
    EDUCATION("JBXXJYJL", "教育经历", "xsjyjlbd", "modules*baseInfo/jbxx.do", 3),
    POSITION("JBXXXSGB", "学生任职", "xsgbrzbd", "modules*baseInfo/pxxx.do", 4),
    PRACTICE("JBXXSHSJ", "社会实践", "xssjsxbd", "modules*baseInfo/jbxx.do", 5),
    TRAINING("JBXXPXJL", "培训经历", "xspxjlbd", "modules*baseInfo/pxxx.do", 6),
    AWARD("JBXXXWJL", "校外奖励", "xsjlxxbd", "modules*baseInfo/jbxx.do", 7),
    LANGUAGE("JBXXYYNL", "语言能力", "xsyynlbd", "modules*baseInfo/jbxx.do", 8),
    CERTIFICATE("JBXXXWZS", "校外证书", "xsxwzsbd", "modules*baseInfo/pxxx.do", 9),
    PAPER("JBXXLWQK", "论文情况", "xslwqkbd", "modules*baseInfo/pxxx.do", 10),
    PATENT("JBXXZLQK", "专利情况", "xszlqkbd", "modules*baseInfo/pxxx.do", 11),
    PROJECT("JBXXXMQK", "项目情况", "xsxmqkbd", "modules*baseInfo/pxxx.do", 12);
}

/** 编辑器只呈现学校配置的字段，既保留服务端身份也保留字段级只读约束。 */
data class GrowthRecordDocument(
    val title: String, val fields: List<GrowthField>, val rows: List<JsonObject>, val writable: Boolean,
    val multiple: Boolean, val minimum: Int = 0, val requiresReview: Boolean = false,
    val settings: JsonObject = JsonObject(emptyMap()), val explanation: String = "",
)

fun growthValues(row: JsonObject): Map<String, String> = row.mapValues { it.value.growthText() }

/** 角色配置覆盖模型时也覆盖 form.* 属性，避免模型原来的只读设置被误用。 */
internal fun GrowthField.withProperties(vararg properties: Pair<String, Boolean>): GrowthField = GrowthField(JsonObject(spec.toMutableMap().apply {
    properties.forEach { (key, value) -> put(key, JsonPrimitive(value)); put("form.$key", JsonPrimitive(value)) }
}))

fun growthFormErrors(fields: List<GrowthField>, rows: List<Map<String, String>>): List<String> = buildList {
    rows.forEachIndexed { index, row -> fields.filter { !it.hidden }.forEach { field ->
        val value = row[field.name].orEmpty().trim()
        val prefix = if (rows.size > 1) "第 ${index + 1} 条：" else ""
        if (field.required && value.isBlank()) add("${prefix}请填写${field.caption}")
        if (!field.readOnly && value.isNotBlank()) {
            if (field.kind in setOf("text", "textarea") && field.maxLength?.let { value.toByteArray(Charsets.UTF_8).size > it } == true) add("$prefix${field.caption}内容过长")
            if (field.kind in setOf("number", "numberbox") && value.toBigDecimalOrNull() == null) add("$prefix${field.caption}应为数字")
            val check = field.property("checkType")
            if ((check.contains("phone") || check.contains("tel")) && !value.matches(Regex("[+0-9()\\- ]{6,25}"))) add("$prefix${field.caption}格式不正确")
            val after = if (check.startsWith("after@")) check.substringAfter('@') else Regex("after=\\[([^]]+)]").find(check)?.groupValues?.get(1)
            if (after != null && !row[after].isNullOrBlank() && value < row.getValue(after)) add("$prefix${field.caption}不能早于开始时间")
        }
    } }
}

class GrowthProfileApi(private val api: GrowthBusinessApi) {
    init { require(api.type == GrowthBusinessType.PROFILE) }
    val files = api.formIO()
    private var menuCache: List<JsonObject>? = null
    fun refreshConfiguration() { menuCache = null }
    private fun rows(value: JsonElement?): List<JsonObject> = (value as? JsonArray)?.map { it as? JsonObject ?: error("资料记录格式变化") }
        ?: throw IOException("学校没有返回资料列表")
    private fun obj(value: JsonElement?) = value as? JsonObject ?: throw IOException("学校没有返回资料详情")
    private suspend fun menu(): List<JsonObject> {
        menuCache?.let { return it }
        val root = api.shared("baseInfoSet/getSetFzInfo.do", mapOf("APP" to api.type.appName, "querySetting" to "[[{\"name\":\"NRLXDM\",\"caption\":\"\",\"builder\":\"equal\",\"linkOpt\":\"AND\",\"value\":\"LXDM5\"},{\"name\":\"NRLXDM\",\"caption\":\"\",\"builder\":\"equal\",\"linkOpt\":\"OR\",\"value\":\"LXDM3\"}]]"))
        require(root.text("code") == "0" || root.text("returnCode") == "#E000000000000") { "学校没有确认资料目录" }
        return rows(root["data"]).flatMap { group ->
            val id = group.text("id"); require(id.isNotBlank()) { "资料目录标识缺失" }
            val contents = api.shared("baseInfoSet/getSetNrInfo.do", mapOf("APP" to api.type.appName, "ID" to id))
            require(contents.text("code") == "0" || contents.text("returnCode") == "#E000000000000") { "学校没有确认资料栏目" }
            rows(contents["data"])
        }.also { menuCache = it }
    }
    suspend fun parts(): List<Pair<GrowthProfilePart, String>> = menu().mapNotNull { row ->
        GrowthProfilePart.entries.firstOrNull { it.code == row.text("NRDZ") }?.let { it to row.text("NRMC").ifBlank { it.title } }
    }.distinctBy { it.first }
    internal suspend fun policy(student: String): Pair<Boolean, Boolean> {
        val batch = obj(api.wrapped("modules/infoStudent/getStuBatchInfo.do", buildJsonObject { put("XSBH", student) }))
        if (batch.text("PCDM").isBlank() || batch.text("XSBH") != student) return false to true
        val date = batch.text("XTDQRQ")
        val inWindow = batch.text("SFXS") == "0" || (date.isNotBlank() && batch.text("WHKSRQ").isNotBlank() && batch.text("WHJSRQ").isNotBlank() && date >= batch.text("WHKSRQ") && date <= batch.text("WHJSRQ"))
        if (!inWindow) return (batch.text("SFYXRCWH") == "1") to true
        val process = rows(api.wrapped("modules/infoStudent/getLcslInfo.do", buildJsonObject { put("SLDM", batch.text("SHLC")) }))
        if (process.size <= 1) return true to true
        return (batch["SHZT"] == null || batch.text("SHZT") in setOf("0", "99") || batch.text("SFTH") == "1") to false
    }
    suspend fun load(part: GrowthProfilePart): GrowthRecordDocument {
        val student = api.ownStudent()
        val settings = menu().firstOrNull { it.text("NRDZ") == part.code } ?: error("学校未开放该资料栏目")
        val (allowed, daily) = policy(student)
        val writable = allowed && settings.text("CZLX") == "1" && settings.text("XSKWH") == "1"
        val model = growthFields(api.request(part.module, mapOf("*json" to "1")), part.model)
        val config = obj(api.wrapped("modules/infoStudent/getStuFieldSet.do", buildJsonObject { put("XSBH", student) }))
        val rules = (config[if (part == GrowthProfilePart.BASE) "JBXX" else "JTCY"] as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()
        val fields = model.map { field ->
            if (part != GrowthProfilePart.BASE && part != GrowthProfilePart.FAMILY) field
            else if (field.name == "XSZP") field.withProperties("hidden" to true, "readonly" to true)
            else if (rules.isEmpty()) field
            else {
                val rule = rules.firstOrNull { it.text("ZDDM") == field.name }
                when {
                    rule == null || rule.text("SFYC") == "1" -> field.withProperties("hidden" to true, "readonly" to true, "required" to false)
                    rule.text("SFWXTSJ") == "1" -> field.withProperties("hidden" to false, "readonly" to true, "required" to false)
                    daily -> field.withProperties("hidden" to false, "readonly" to (rule.text("SFKG") != "1"), "required" to (rule.text("SFKG") == "1" && rule.text("SFBT") == "1"))
                    listOf("SFYC", "SFZD", "SFBT").all { rule.text(it).isNotBlank() } -> field.withProperties("hidden" to false, "readonly" to (rule.text("SFZD") == "1"), "required" to (rule.text("SFZD") != "1" && rule.text("SFBT") == "1"))
                    else -> field
                }
            }
        }
        val data = when (part) {
            GrowthProfilePart.BASE -> listOf(obj(api.wrapped("modules/infoStudent/getStuBaseInfo.do", buildJsonObject { put("XSBH", student) })))
            GrowthProfilePart.FAMILY -> rows(api.wrapped("modules/infoStudent/getStuFamilyInfo.do", buildJsonObject { put("XSBH", student) })).filter { it.text("BGBZ") != "3" }
            else -> rows(api.wrapped("modules/infoStudent/getStuExtendInfo.do", buildJsonObject { put("TYPE", part.extend); put("XSBH", student) }))
        }
        return GrowthRecordDocument(settings.text("NRMC").ifBlank { part.title }, fields, data, writable, part != GrowthProfilePart.BASE,
            if (settings.text("SFXYBT") == "1") settings.text("BTTS").toIntOrNull()?.coerceAtLeast(0) ?: 0 else 0,
            requiresReview = !daily, settings = settings,
            explanation = if (!writable) "学校当前未开放此栏目修改，或资料正在审核。" else if (daily) "保存后直接更新学校资料。" else "先保存各栏目，再提交本次修改审核。")
    }
    suspend fun save(part: GrowthProfilePart, original: GrowthRecordDocument, values: List<Map<String, String>>, deleted: Set<Int>, onConfirmedStep: (String) -> Unit = {}) {
        refreshConfiguration()
        val current = load(part)
        require(current.writable && current.rows == original.rows && current.fields == original.fields) { "学校资料或权限已变化，请重新打开后修改" }
        require(values.size >= original.rows.size && deleted.all { it in original.rows.indices })
        val active = values.filterIndexed { index, _ -> index !in deleted }
        require(active.size >= current.minimum) { "请至少填写 ${current.minimum} 条${current.title}" }
        require(current.multiple || active.size == 1)
        val errors = growthFormErrors(current.fields, active)
        require(errors.isEmpty()) { errors.joinToString("\n") }
        if (part == GrowthProfilePart.EDUCATION) require(active.all { it["KSNY"].isNullOrBlank() || it["JSNY"].isNullOrBlank() || it.getValue("KSNY") <= it.getValue("JSNY") }) { "教育经历开始年月不能晚于结束年月" }
        val student = api.ownStudent()
        fun record(index: Int, value: Map<String, String>) = buildJsonObject {
            val old = original.rows.getOrNull(index)
            current.fields.forEach { field ->
                val text = if (field.readOnly || field.hidden) old?.get(field.name).growthText() else value[field.name].orEmpty()
                put(field.name, text)
            }
            put("XSBH", student)
            if (part == GrowthProfilePart.FAMILY) {
                put("JTCYWID", old?.get("JTCYWID").growthText().ifBlank { old?.get("WID").growthText() })
                put("BGBZ", if (index in deleted) "3" else if (old == null) "1" else "2")
            } else if (part.extend > 0) {
                put("WID", old?.get("WID").growthText()); put("TYPE", part.extend); put("NRDM", current.settings.text("NRDM"))
            }
        }
        val payload = values.mapIndexed(::record)
        if (part.extend > 0) for (index in deleted) {
            val result = api.request("modules/infoStudent/deleteStuExtendInfo.do", mapOf("data" to payload[index].toString()), write = true)
            require(result.text("returnCode") == "#E000000000000") { "学校未确认删除资料" }
            onConfirmedStep("已删除第 ${index + 1} 条${current.title}")
        }
        val path = when (part) { GrowthProfilePart.BASE -> "saveStuBaseInfo"; GrowthProfilePart.FAMILY -> "saveStuFamilyInfo"; else -> "saveStuExtendInfo" }
        val body: JsonElement = if (!current.multiple) payload.single() else JsonArray(payload.filterIndexed { index, _ -> part == GrowthProfilePart.FAMILY || index !in deleted }.sortedByDescending { it.text("BGBZ") })
        val root = api.request("modules/infoStudent/$path.do", mapOf("data" to body.toString()), write = true)
        require(root.text("returnCode") == "#E000000000000") { "学校未确认保存资料" }
        val message = (root["data"] as? JsonObject)?.text("msg").orEmpty()
        require(message.isBlank()) { message }
        onConfirmedStep("已保存${current.title}")
    }
    suspend fun submitReview() {
        val (allowed, daily) = policy(api.ownStudent())
        require(allowed && !daily) { "当前资料无需审核或不可提交" }
        val root = api.request("modules/infoStudent/submitModifyRecord.do", mapOf("requestParamStr" to "{}"), write = true)
        require(root.text("returnCode") == "#E000000000000" && (root["data"] as? JsonObject)?.text("code") == "1") {
            (root["data"] as? JsonObject)?.text("msg").orEmpty().ifBlank { "学校未确认资料审核提交" }
        }
    }
}
