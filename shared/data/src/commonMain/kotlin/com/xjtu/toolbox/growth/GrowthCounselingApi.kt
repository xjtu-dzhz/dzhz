package com.xjtu.toolbox.growth

import kotlinx.serialization.json.*
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class GrowthCounselingSearch(val settings: JsonObject, val id: String, val kind: String, val week: String, val dates: List<String>, val defaultCampus: String)
data class GrowthCounselingSlot(val campus: JsonObject, val time: JsonObject)

/** 预约、知情同意、登记表与首次/复诊问卷使用学校各自业务接口。 */
class GrowthCounselingApi(private val api: GrowthBusinessApi) {
    init { require(api.type == GrowthBusinessType.COUNSELING) }
    private fun json(values: Map<String, String>) = JsonObject(values.mapValues { JsonPrimitive(it.value) })
    private fun rows(value: JsonElement?) = (value as? JsonArray)?.map { it as? JsonObject ?: error("咨询资料格式变化") } ?: error("学校未返回咨询资料")
    private fun options(question: JsonObject): List<JsonObject> {
        if (question.text("TMLX") !in setOf("1", "2")) return emptyList()
        val choices = question.values.filterIsInstance<JsonArray>().filter { it.isNotEmpty() && it.all { option -> option is JsonObject && option.text("XXDM").isNotBlank() } }
        require(choices.size == 1) { "学校咨询问卷选项结构变化" }
        return rows(choices.single())
    }
    private suspend fun data(path: String, params: Map<String, String> = emptyMap(), write: Boolean = false) = api.wrapped(path, json(params), write)
    private suspend fun eligible() {
        // 原站同步入口以 code=0 确认资格；部分部署不带 data。明确返回 flag 时仍严格遵守。
        val root = api.request("wdyyController/checkCanApply.do", mapOf("data" to "{}"))
        require(root.text("code") == "0") { "学校未确认咨询预约资格" }
        val allowed = root["data"]
        require(allowed == null || allowed is JsonNull || allowed is JsonObject) { "学校咨询预约资格格式变化" }
        if (allowed is JsonObject && allowed["flag"] != null) {
            require(allowed.text("flag") in setOf("0", "1", "true", "false")) { "学校咨询预约资格格式变化" }
            require(allowed.flag("flag")) { "学校当前不允许新增预约，请核对已有预约或联系心理中心" }
        }
        require(rows(data("wdyyController/getTeacherArrange.do")).isEmpty()) { "已有老师安排的咨询，请先完成咨询安排中的登记" }
    }
    suspend fun begin(kind: String, week: String): GrowthCounselingSearch {
        require(kind in setOf("1", "2") && week in setOf("1", "2")); eligible()
        val settings = data("wdyyController/getSettingMap.do") as? JsonObject ?: error("学校未返回咨询预约设置")
        val id = (data("wdyyController/getNewGuid.do") as? JsonObject)?.text("GUID").orEmpty(); require(id.isNotBlank()) { "学校未返回预约编号" }
        // 原站允许没有预选校区的空资料；身份仍在正式登记及提交时从本人会话核对。
        val student = data("yyzxsController/getStuData.do", mapOf("YYBH" to id, "ZXLB" to kind, "currWeek" to week))
        require(student == null || student is JsonNull || student is JsonObject) { "学校咨询预选资料格式变化" }
        val person = student as? JsonObject ?: JsonObject(emptyMap())
        val today = LocalDate.parse(settings.text("CURR_DATE").take(10)); val delay = settings.text("YYYS").toLongOrNull() ?: 1
        val length = settings.text("KYYSC").toLongOrNull() ?: 14
        require(delay in 0..365 && length in 0..365) { "学校预约日期配置异常" }
        val first = if (week == "1") today.plusDays(delay) else LocalDate.parse(settings.text("NEXT_FIRST").take(10))
        val last = if (week == "1") LocalDate.parse(settings.text("CURR_LAST").take(10)) else today.plusDays(length)
        val dates = if (first > last) emptyList() else (0..java.time.temporal.ChronoUnit.DAYS.between(first, last)).map { first.plusDays(it).toString() }
        return GrowthCounselingSearch(settings, id, kind, week, dates, person.text("XQDM"))
    }
    suspend fun teachers(search: GrowthCounselingSearch, date: String): List<JsonObject> {
        require(date in search.dates)
        return rows(data("yyzxsController/getPsychologist.do", mapOf("ZXLB" to search.kind, "RQ" to date)))
    }
    private fun args(search: GrowthCounselingSearch, teacher: String, date: String): Map<String, String> = buildMap {
        put("ZGH", teacher); put("RQ", date); put("ZXLB", search.kind); if (search.week == "1") put("YYBH", search.id)
    }
    suspend fun slots(search: GrowthCounselingSearch, teacher: JsonObject, date: String): List<GrowthCounselingSlot> {
        val id = teacher.text("ZGH"); require(id.isNotBlank() && date in search.dates)
        val campuses = rows(data("yyzxsController/getSchedulingXqDic.do", args(search, id, date)))
        return campuses.flatMap { campus ->
            require(campus.text("XQDM").isNotBlank()) { "学校排班校区标识缺失" }
            rows(data("yyzxsController/getSchedulingSdDic.do", args(search, id, date) + ("XQDM" to campus.text("XQDM")))).map { time ->
                require(time.text("SDDM").isNotBlank() && time.text("SDMC").isNotBlank()) { "学校排班时段不完整" }; GrowthCounselingSlot(campus, time)
            }
        }
    }
    private suspend fun first(teacher: String): Boolean {
        val result = data("yyzxsController/checkFirstYyDqxn.do", mapOf("ZGH" to teacher)) as? JsonObject ?: error("学校未返回首次预约状态")
        require(result.text("flag") in setOf("0", "1", "true", "false")) { "学校首次预约状态格式变化" }
        return result.flag("flag")
    }
    fun form(search: GrowthCounselingSearch, teacher: JsonObject, date: String, slot: GrowthCounselingSlot): GrowthApplicationFormApi = object : GrowthApplicationFormApi {
        override val files = api.formIO()
        override val actionTitle = "核对并提交心理咨询预约"
        override val introduction = "请本人阅读知情同意书，填写登记表及学校要求的全部问卷。最终确认会先保存这些资料，再提交预约。"
        override val confirmation = "将把本人咨询登记信息和问卷答案提交学校心理咨询系统，再预约所选咨询师和时段。"
        private var openedAt = 0L
        private val started = mutableMapOf<String, String>()
        private fun time() = LocalDateTime.now(ZoneId.of("Asia/Shanghai")).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
        override suspend fun load(item: GrowthBusinessItem): GrowthAwardApplication {
            eligible(); require(date in search.dates)
            val available = slots(search, teacher, date)
            require(available.any { it.campus.text("XQDM") == slot.campus.text("XQDM") && it.time.text("SDDM") == slot.time.text("SDDM") && it.time.text("DDMC") == slot.time.text("DDMC") }) { "学校排班已变化，请重新选择时段" }
            val isFirst = search.kind == "1" && first(teacher.text("ZGH"))
            val model = api.request("modules/wdyy.do", mapOf("*json" to "1"))
            val action = if (search.kind == "2") "csftdjbd" else if (isFirst) "sczxdjbd" else "zszxdjbd"
            val record = growthRows(api.request("modules/wdyy/$action.do", mapOf("YYBH" to search.id))).singleOrNull() ?: error("学校未返回咨询登记表")
            val previous = data("wdyyController/getPreDjbInfo.do") as? JsonObject ?: JsonObject(emptyMap())
            val registration = JsonObject(record + previous)
            val appointment = growthRows(api.request("modules/wdyy/yyzxs_yyd.do", mapOf("ZGH" to teacher.text("ZGH")))).singleOrNull() ?: error("学校未返回预约单")
            val booking = JsonObject(appointment + buildJsonObject {
                put("YYRQ", date); put("XQDM", slot.campus.text("XQDM")); put("XQDM_DISPLAY", slot.campus.text("XQMC")); put("SDDM", slot.time.text("SDDM")); put("SDDM_DISPLAY", slot.time.text("SDMC")); put("YYDD", slot.time.text("DDMC")); put("ZGH", teacher.text("ZGH"))
            })
            val groups = mutableListOf<GrowthAwardGroup>()
            fun group(id: String, title: String, fields: List<GrowthField>, records: List<JsonObject>, raw: Map<String, JsonElement> = emptyMap(), consent: String = "") {
                groups += GrowthAwardGroup(buildJsonObject { put("FZDM", id); put("FZMC", title); put("ZXXS", "1"); raw.forEach { (key, value) -> put(key, value) } }, fields, records, consent)
            }
            val light = search.kind == "2"
            if (search.settings.text(if (light) "DZ_SFXSCSFTTJY" else "DZ_SFXSZSZXTJY") == "1") {
                val text = search.settings.text(if (light) "DZ_CSFTZQTYS" else "DZ_ZSZXZQTYS"); require(text.isNotBlank()) { "学校未返回咨询知情同意书正文" }
                val seconds = search.settings.text(if (light) "DZ_CSFTTYSYDSC" else "DZ_ZSZXTYSYDSC").toIntOrNull() ?: error("学校未返回须知阅读时长")
                require(seconds in 0..600)
                group("notice", "学校知情同意书", emptyList(), emptyList(), mapOf("FZLX" to JsonPrimitive("16"), "MIN_SECONDS" to JsonPrimitive(seconds)), text)
            }
            group("booking", "预约单", growthFields(model, "yyzxs_yyd").map { if (it.name in setOf("YYRQ", "XQDM", "SDDM", "YYDD", "ZGH")) it.withProperties("readonly" to true) else it }, listOf(booking))
            group("registration", "咨询登记表", growthFields(model, action).map { field ->
                if (field.name in setOf("BKYX", "BKZY", "HYZKDM", "SFYZN") && registration.text("PYCCDM") in setOf("1", "2")) field.withProperties("hidden" to false) else field
            }, listOf(registration))
            if (!light) rows(data("wjController/getWjList.do", mapOf("TYPE" to if (isFirst) "1" else "2"))).forEach { questionnaire ->
                val id = questionnaire.text("WJDM"); require(id.isNotBlank()) { "学校咨询问卷编号缺失" }
                started.putIfAbsent(id, time())
                val questions = rows(questionnaire["tmList"])
                require(questions.isNotEmpty() && questions.size == questionnaire.text("tmTotal").toIntOrNull()) { "学校咨询问卷内容不完整" }
                questions.forEach { q ->
                    val code = q.text("TMDM"); val kind = q.text("TMLX"); require(code.isNotBlank() && kind in setOf("1", "2", "3", "4")) { "学校新增了咨询问卷题型" }
                    val title = q.text("TMMC").ifBlank { q.text("TMNR") }; require(title.isNotBlank())
                    val options = options(q)
                    val fields = mutableListOf(GrowthField(buildJsonObject {
                        put("name", "ANSWER"); put("caption", title); put("required", true); put("xtype", if (kind == "1") "select" else if (kind == "2") "multi-select" else "textarea")
                        put("nativeOptions", JsonArray(options.map { option -> buildJsonObject { put("id", option.text("XXDM")); put("name", option.text("XXMC").ifBlank { option.text("XXNR") }) } }))
                    }))
                    if (options.any { it.text("XXLX") == "2" }) fields += GrowthField(buildJsonObject { put("name", "OTHER"); put("caption", "其他答案"); put("xtype", "textarea") })
                    group("question_${id}_$code", "${questionnaire.text("WJMC")} · $title", fields, listOf(JsonObject(emptyMap())), mapOf("QUESTION" to q, "QUESTIONNAIRE" to JsonPrimitive(id)))
                }
            }
            openedAt = System.nanoTime()
            return GrowthAwardApplication("心理咨询预约", api.ownStudent(), buildJsonObject { put("FIRST", isFirst); put("KIND", search.kind); put("MODEL", action) }, booking, groups)
        }
        override fun fields(group: GrowthAwardGroup, values: Map<String, String>): List<GrowthField> {
            val q = group.raw["QUESTION"] as? JsonObject ?: return group.fields
            val chosen = values["ANSWER"].orEmpty().split(',')
            val other = options(q).any { it.text("XXDM") in chosen && it.text("XXLX") == "2" }
            return group.fields.map { if (it.name == "OTHER") it.withProperties("hidden" to !other, "required" to other) else it }
        }
        override fun validate(application: GrowthAwardApplication, values: Map<String, List<Map<String, String>>>, selections: Map<String, Set<String>>, consents: Set<String>) {
            application.groups.forEach { group ->
                if (group.mode == "consent") {
                    val seconds = group.raw.text("MIN_SECONDS").toLongOrNull() ?: 0
                    require(group.consentText.isNotBlank() && group.id in consents && System.nanoTime() - openedAt >= seconds * 1_000_000_000L) { "请本人阅读并同意学校完整咨询知情同意书" }
                } else {
                    val entries = values[group.id].orEmpty(); require(entries.size == 1)
                    val errors = growthFormErrors(fields(group, entries.single()), entries); require(errors.isEmpty()) { errors.joinToString("；") }
                    val q = group.raw["QUESTION"] as? JsonObject
                    if (q != null) {
                        val answer = entries.single(); val kind = q.text("TMLX")
                        if (kind in setOf("1", "2")) {
                            val ids = answer["ANSWER"].orEmpty().split(','); require(kind == "2" || ids.size == 1)
                            require(ids.all { id -> options(q).any { it.text("XXDM") == id } }) { "学校咨询问卷选项已变化" }
                        }
                        require(answer.values.all { it.length <= 500 }) { "咨询问卷文字答案最多 500 字" }
                    }
                }
            }
        }
        override suspend fun submit(application: GrowthAwardApplication, values: Map<String, List<Map<String, String>>>, selections: Map<String, Set<String>>, consents: Set<String>, onWriteStarted: () -> Unit) {
            validate(application, values, selections, consents); eligible()
            require(api.ownStudent() == application.student && (search.kind != "1" || first(teacher.text("ZGH")) == application.source.flag("FIRST"))) { "首次预约状态已变化，请重新打开" }
            require(slots(search, teacher, date).any { it.campus.text("XQDM") == slot.campus.text("XQDM") && it.time.text("SDDM") == slot.time.text("SDDM") && it.time.text("DDMC") == slot.time.text("DDMC") }) { "该排班时段或地点已变化，请重新选择并核对" }
            data("wdyyController/checkBatchLock.do", mapOf("YYRQ" to date, "DZ_ZXLX" to if (search.kind == "2") "1" else "2"))
            fun clean(id: String): MutableMap<String, String> {
                val group = application.groups.single { it.id == id }; val entered = values.getValue(id).single(); val original = group.rows.single()
                return fields(group, entered).associate { it.name to if (it.readOnly || it.hidden) original.text(it.name) else entered[it.name].orEmpty() }.toMutableMap()
            }
            val light = search.kind == "2"; val subtype = if (light) "1" else if (application.source.flag("FIRST")) "2" else "3"
            val registration = clean("registration") + mapOf("YYBH" to search.id, "ZXLX" to if (light) "1" else "2", "ZXLB" to subtype, "updateQdzt" to "0")
            onWriteStarted()
            data("wdyyController/saveRegister.do", registration, true)
            application.groups.filter { it.id.startsWith("question_") }.groupBy { it.raw.text("QUESTIONNAIRE") }.forEach { (id, groups) ->
                groups.forEach { group ->
                    val question = group.raw["QUESTION"] as JsonObject; val answer = values.getValue(group.id).single(); val kind = question.text("TMLX")
                    val payload = mutableMapOf("YYBH" to search.id, "WJDM" to id, "TMDM" to question.text("TMDM"), "TMLX" to kind)
                    if (kind in setOf("1", "2")) { payload["XXDM"] = answer["ANSWER"].orEmpty(); payload["QTDA"] = if (fields(group, answer).any { it.name == "OTHER" && !it.hidden }) answer["OTHER"].orEmpty() else "" }
                    else payload["QTDA"] = answer["ANSWER"].orEmpty()
                    data("wjController/saveDtmx.do", payload, true)
                }
                data("wjController/saveDt.do", mapOf("YYBH" to search.id, "WJDM" to id, "DTKSSJ" to checkNotNull(started[id]), "DTJSSJ" to time()), true)
            }
            val booking = clean("booking") + mapOf("YYBH" to search.id, "DZ_ZXLX" to if (light) "1" else "2", "DZ_ZXLB" to subtype)
            data("yyzxsController/saveZxyy.do", booking, true)
        }
    }
}
