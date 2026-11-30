package com.xjtu.toolbox.growth

import kotlinx.serialization.json.*

/** 岗位申请保留学校的一人多岗校验；空余时间先显式保存，再提交岗位申请。 */
class GrowthJobApi(private val api: GrowthBusinessApi) : GrowthApplicationFormApi {
    init { require(api.type == GrowthBusinessType.JOB) }
    override val files = api.formIO()
    override val actionTitle = "核对并申请岗位"
    override val introduction = "填写岗位申请，并选择本学期空余时间。最终确认时会先保存空余时间，再提交岗位申请。"
    override val confirmation = "将更新本学期空余时间，并向学校提交该岗位申请。"
    private val prefix = "modules/qgzx/studentApplyJob"
    private suspend fun data(path: String, value: JsonElement = JsonObject(emptyMap()), write: Boolean = false) = api.wrapped(path, value, write)
    private fun rows(value: JsonElement?) = (value as? JsonArray)?.map { it as? JsonObject ?: error("岗位记录格式变化") } ?: error("学校未返回岗位记录")
    private suspend fun policy(code: String): JsonObject {
        val check = data("$prefix/checkApplyJobIsLong.do", buildJsonObject { put("GWDM", code) }) as? JsonObject ?: error("学校未返回岗位申请条件")
        val count = api.request("$prefix/checkApplyCountLimit.do", mapOf("data" to "{\"SQSL\":1}"))
        require(count.text("code") == "0") { count.text("msg").ifBlank { "已达到学校岗位申请次数上限" } }
        return check
    }
    override suspend fun load(item: GrowthBusinessItem): GrowthAwardApplication {
        val wid = item.raw.text("WID"); require(wid.isNotBlank()) { "岗位标识缺失" }
        val job = data("$prefix/queryApplyJobDetail.do", buildJsonObject { put("WID", wid) }) as? JsonObject ?: error("学校未返回岗位详情")
        val code = job.text("GWDM").ifBlank { item.raw.text("GWDM") }; require(code.isNotBlank() && job.text("DWDM").isNotBlank()) { "学校岗位信息不完整" }
        val settings = policy(code)
        val metadata = api.request("modules/wdqgzx.do", mapOf("*json" to "1"))
        val saved = rows(data("$prefix/queryStudentFreeTime.do"))
        val definitions = rows(data("modules/qgzx/jobManagement/queryFreeTime.do"))
        val slots = definitions.flatMap { day ->
            val weekday = day.text("ZJ"); require(weekday.isNotBlank()) { "学校空余时间缺少星期配置" }
            val arrays = day.values.filterIsInstance<JsonArray>().filter { array -> array.isNotEmpty() && array.all { it is JsonObject && it.text("WID").isNotBlank() } }
            require(arrays.size == 1) { "学校空余时间表结构变化，请联系开发者适配" }
            arrays.single().map { value ->
                val slot = value as JsonObject; val id = slot.text("WID")
                val title = slot.entries.filter { it.value is JsonPrimitive && it.key !in setOf("WID", "ZJ") }.joinToString(" · ") { it.value.growthText() }
                require(title.isNotBlank()) { "学校没有返回时段名称" }
                buildJsonObject { put("WID", "$weekday:$id"); put("ZJ", weekday); put("KYSJWID", id); put("LABEL", "星期$weekday · $title"); put("_selected", saved.any { it.text("ZJ") == weekday && it.text("KYSJWID") == id }) }
            }
        }
        fun raw(id: String, title: String, mode: String, readOnly: Boolean = false) = buildJsonObject { put("FZDM", id); put("FZMC", title); put("ZXXS", mode); put("READONLY", readOnly) }
        val groups = listOf(
            GrowthAwardGroup(raw("job", "岗位详情", "1", true), growthFields(metadata, "gwxqtable"), listOf(job)),
            GrowthAwardGroup(raw("application", "岗位申请", "1"), growthFields(metadata, "gwsqbd").filter { it.name != "KYSJ" }, listOf(buildJsonObject { put("LXFS", settings.text("LXFS")) })),
            GrowthAwardGroup(JsonObject(raw("freeTime", "本学期空余时间", "3") + ("SFBT" to JsonPrimitive("1"))), listOf(GrowthField(buildJsonObject { put("name", "LABEL"); put("caption", "可用时段") })), slots),
        )
        require(slots.isNotEmpty() || settings.text("SFSCSQ") != "1") { "学校当前没有配置可选空余时间，请联系负责老师" }
        return GrowthAwardApplication(item.title, api.ownStudent(), buildJsonObject { put("GWDM", code); put("DWDM", job.text("DWDM")); put("WID", wid); put("FIRST", settings.text("SFSCSQ")) }, job, groups)
    }
    override fun validate(application: GrowthAwardApplication, values: Map<String, List<Map<String, String>>>, selections: Map<String, Set<String>>, consents: Set<String>) {
        val group = application.groups.single { it.id == "application" }; val entries = values[group.id].orEmpty(); require(entries.size == 1)
        val errors = growthFormErrors(group.fields, entries); require(errors.isEmpty()) { errors.joinToString("；") }
        val free = application.groups.single { it.id == "freeTime" }; val selected = selections[free.id].orEmpty()
        require(selected.all { id -> free.rows.any { it.text("WID") == id } }) { "空余时间选项已变化" }
        if (free.rows.isNotEmpty()) {
            require(selected.isNotEmpty()) { "请至少保留一个空余时段，学校空时段清空流程尚未适配" }
        } else {
            require(application.source.text("FIRST") != "1") { "学校当前没有配置可选空余时间，请联系负责老师" }
        }
    }
    override suspend fun submit(application: GrowthAwardApplication, values: Map<String, List<Map<String, String>>>, selections: Map<String, Set<String>>, consents: Set<String>, onWriteStarted: () -> Unit) {
        validate(application, values, selections, consents)
        val latest = policy(application.source.text("GWDM"))
        require(latest.text("SFSCSQ") == application.source.text("FIRST") && api.ownStudent() == application.student) { "本学期申请状态已变化，请重新打开" }
        val group = application.groups.single { it.id == "application" }; val entered = values.getValue(group.id).single()
        val form = group.fields.associate { it.name to JsonPrimitive(if (it.readOnly || it.hidden) group.rows.single().text(it.name) else entered[it.name].orEmpty()) }.toMutableMap<String, JsonElement>()
        listOf("WID", "XSBH", "SHZT", "SQBH").forEach(form::remove)
        val selected = selections["freeTime"].orEmpty()
        onWriteStarted()
        if (selected.isNotEmpty()) {
            val slots = application.groups.single { it.id == "freeTime" }.rows.filter { it.text("WID") in selected }
            val reply = api.request("$prefix/saveStudentFreeTime.do", mapOf("data" to JsonArray(slots.map { buildJsonObject { put("ZJ", it.text("ZJ")); put("KYSJWID", it.text("KYSJWID")) } }).toString()), write = true)
            require(reply.text("returnCode") == "#E000000000000" || reply.text("code") == "0") { "学校未确认空余时间保存结果" }
        }
        form["JOBARRAY"] = buildJsonArray { add(buildJsonObject { put("GWDM", application.source.text("GWDM")); put("DWDM", application.source.text("DWDM")) }) }
        form["GWCHECK"] = buildJsonObject { put("GWDM", application.source.text("GWDM")) }
        val reply = api.request("$prefix/addApplyJob.do", mapOf("data" to JsonObject(form).toString()), write = true)
        require(reply.text("code") == "0") { "学校未确认岗位申请结果" }
    }
}
