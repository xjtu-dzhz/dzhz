package com.xjtu.toolbox.growth

import kotlinx.serialization.json.*

data class GrowthFootprintCategory(val config: JsonObject, val title: String, val fields: List<GrowthField>, val canMaintain: Boolean, val audit: Boolean) {
    val code get() = config.text("CJXDM")
    val table get() = config.text("CJXBM")
    val id get() = config.text("NRID")
}
data class GrowthFootprintRecords(val category: GrowthFootprintCategory, val rows: List<JsonObject>, val hasMore: Boolean)
enum class GrowthFootprintAction(val title: String) { SAVE("保存记录"), SUBMIT("提交审核"), DELETE("删除记录"), WITHDRAW("撤回申请") }

/** 采集项、模型与表名均取自当前用户可见的学校目录，写入前重新核对权限。 */
class GrowthFootprintApi(private val api: GrowthBusinessApi) {
    init { require(api.type == GrowthBusinessType.FOOTPRINT) }
    private suspend fun data(path: String, params: Map<String, String> = emptyMap(), write: Boolean = false): JsonElement? {
        val root = api.request(path, mapOf("data" to JsonObject(params.mapValues { JsonPrimitive(it.value) }).toString()), write = write)
        require(root.text("code") == "0" || root.text("returnCode") == "#E000000000000") { root.text("msg").ifBlank { "学校未确认成长记录结果" } }
        return root["data"]
    }
    private fun objects(value: JsonElement?) = (value as? JsonArray)?.map { it as? JsonObject ?: error("成长记录格式变化") } ?: error("学校未返回成长记录")
    private fun safe(value: String): String { require(value.matches(Regex("[A-Za-z0-9_]+"))) { "学校采集项标识格式变化" }; return value }
    private fun base(category: GrowthFootprintCategory) = "sjcjymmxzdsc/${safe(category.code)}_page"
    private suspend fun category(item: GrowthBusinessItem): GrowthFootprintCategory {
        val roots = objects(api.wrapped("xssjcj/getXssjcjCards.do"))
        val visible = roots.flatMap { if ("items" in it) objects(it["items"]) else emptyList() }.firstOrNull { it.text("NRDM") == item.raw.text("NRDM") && it.text("SJLY") == item.raw.text("SJLY") }
            ?: error("学校当前未开放该成长项目")
        val code = safe(visible.text("SJLY")); val id = visible.text("NRDM"); require(id.isNotBlank())
        val config = data("dataCollectionCommonController/getCjxMap.do", mapOf("CJXDM" to code)) as? JsonObject ?: error("学校未返回采集项配置")
        require(config.text("CJXDM") == code && config.text("CJXBM").matches(Regex("[A-Za-z0-9_]+"))) { "学校采集项配置不完整" }
        val permissions = data("xssjcj/getNrMessage.do", mapOf("NRDM" to id)) as? JsonObject ?: error("学校未返回维护权限")
        require(permissions.text("NRDM") == id) { "学校采集项权限标识不一致" }
        val fields = growthFields(api.request("sjcjymmxzdsc/${code}_page.do", mapOf("*json" to "1")), "${code}_form_action")
            .map { field -> if (field.name in setOf("XH", "XM")) field.withProperties("hidden" to true, "readonly" to true) else field }
        require(fields.isNotEmpty()) { "学校没有返回成长项目表单" }
        return GrowthFootprintCategory(JsonObject(config + ("NRID" to JsonPrimitive(id))), visible.text("NRMC"), fields, permissions.flag("canWh"), permissions.text("SFKQSH") == "1")
    }
    suspend fun records(item: GrowthBusinessItem, page: Int): GrowthFootprintRecords {
        require(page > 0)
        val category = category(item)
        val action = "${category.code}_grid_action"
        val root = api.request("${base(category)}/$action.do", mapOf("pageNumber" to "$page", "pageSize" to "20"))
        val table = (root["datas"] as? JsonObject)?.get(action) as? JsonObject ?: error("学校没有返回成长记录表")
        val rows = objects(table["rows"])
        val total = table.text("totalSize").toIntOrNull()
        return GrowthFootprintRecords(category, rows, if (total != null) page * 20 < total else rows.size == 20)
    }
    private suspend fun record(category: GrowthFootprintCategory, id: String): JsonObject {
        require(id.isNotBlank())
        return growthRows(api.request("${base(category)}/${category.code}_form_action.do", mapOf("WID" to id))).singleOrNull()?.also {
            require(it.text("WID") == id) { "学校成长记录标识不一致" }
        } ?: error("该成长记录不存在或不可访问")
    }
    fun editable(category: GrowthFootprintCategory, row: JsonObject) = category.canMaintain && (!category.audit || row.text("SHZT") == "0") && row.text("FLAG") != "0"
    suspend fun canWithdraw(category: GrowthFootprintCategory, row: JsonObject): Boolean {
        val next = data("xssjcj/getNextShzt.do") as? JsonObject ?: error("学校未返回下一审核状态")
        return next.text("NEXTSHZT").isNotBlank() && row.text("SHZT") == next.text("NEXTSHZT")
    }
    suspend fun history(row: JsonObject): List<JsonObject> = objects(data("xssjcj/getShLog.do", mapOf("YWZJ" to row.text("WID"))))
    suspend fun perform(item: GrowthBusinessItem, row: JsonObject, action: GrowthFootprintAction) {
        require(action in setOf(GrowthFootprintAction.DELETE, GrowthFootprintAction.WITHDRAW))
        val currentCategory = category(item); val current = record(currentCategory, row.text("WID"))
        if (action == GrowthFootprintAction.DELETE) require(editable(currentCategory, current)) { "该记录当前不可删除" }
        else require(canWithdraw(currentCategory, current)) { "学校审核状态已变化，当前不可撤回" }
        data("xssjcj/${if (action == GrowthFootprintAction.DELETE) "deleteStuData" else "callBackSq"}.do", mapOf("WID" to current.text("WID"), "CJXBM" to currentCategory.table), write = true)
    }
    fun form(item: GrowthBusinessItem, row: JsonObject?, action: GrowthFootprintAction, viewing: Boolean = false): GrowthApplicationFormApi = object : GrowthApplicationFormApi {
        override val files = api.formIO()
        override val readOnly = viewing
        override val actionTitle = action.title
        override val introduction = if (viewing) "学校保存的成长记录。" else "按学校项目要求填写。保存记录保留当前资料，提交审核会进入学校审核流程。"
        override val confirmation = "将向学校${action.title}，请核对本页填写内容。"
        override val completedMessage = "学校已确认${action.title}"
        override suspend fun load(item: GrowthBusinessItem): GrowthAwardApplication {
            require(action in setOf(GrowthFootprintAction.SAVE, GrowthFootprintAction.SUBMIT))
            val category = category(item)
            val record = row?.let { record(category, it.text("WID")) } ?: JsonObject(emptyMap())
            if (!viewing) require(if (row == null) category.canMaintain else editable(category, record)) { "学校当前不允许维护该成长记录" }
            if (action == GrowthFootprintAction.SUBMIT) require(category.audit) { "该采集项不需要提交审核，请保存记录" }
            val raw = buildJsonObject { put("FZDM", "record"); put("FZMC", category.title); put("ZXXS", "1"); put("READONLY", viewing) }
            return GrowthAwardApplication(category.title, api.ownStudent(), category.config, record, listOf(GrowthAwardGroup(raw, category.fields, listOf(record))))
        }
        override fun validate(application: GrowthAwardApplication, values: Map<String, List<Map<String, String>>>, selections: Map<String, Set<String>>, consents: Set<String>) {
            require(!viewing) { "当前为只读记录" }
            val entries = values["record"].orEmpty(); require(entries.size == 1)
            require(growthFormErrors(application.groups.single().fields, entries).isEmpty()) { growthFormErrors(application.groups.single().fields, entries).joinToString("；") }
            val entry = entries.single(); val start = entry["KSSJ"].orEmpty(); val end = entry["JSSJ"].orEmpty()
            require(start.isBlank() || end.isBlank() || start <= end) { "开始时间不能大于结束时间" }
        }
        override suspend fun submit(application: GrowthAwardApplication, values: Map<String, List<Map<String, String>>>, selections: Map<String, Set<String>>, consents: Set<String>, onWriteStarted: () -> Unit) {
            validate(application, values, selections, consents)
            val latest = load(item)
            require(latest.student == application.student && latest.source == application.source && latest.business == application.business && latest.groups.single().fields == application.groups.single().fields) { "学校身份、记录或表单已变化，请重新打开后核对" }
            val entered = values.getValue("record").single()
            val params = application.groups.single().fields.associate { field -> field.name to if (field.readOnly || field.hidden) application.business.text(field.name) else entered[field.name].orEmpty() }.toMutableMap()
            // 身份、审核状态和已有主键保留学校原值，不能通过可编辑字段替换。
            listOf("WID", "XSBH", "XH", "XM", "SHZT", "FLAG").forEach { key -> params.remove(key); application.business[key]?.let { params[key] = it.growthText() } }
            params["CJXBM"] = application.source.text("CJXBM"); params["XMID"] = application.source.text("NRID")
            onWriteStarted()
            data("xssjcj/${if (action == GrowthFootprintAction.SUBMIT) "submitData" else "saveData"}.do", params, write = true)
        }
    }
}
