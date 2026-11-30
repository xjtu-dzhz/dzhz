package com.xjtu.toolbox.growth

import kotlinx.serialization.json.*

data class GrowthAwardGroup(val raw: JsonObject, val fields: List<GrowthField>, val rows: List<JsonObject>, val consent: String = "") {
    val consentText get() = org.jsoup.Jsoup.parse(consent).text().replace('\u00a0', ' ').trim()
    val id get() = raw.text("FZDM")
    val title get() = raw.text("FZMC")
    val mode get() = if (raw.text("FZLX") == "16") "consent" else when (raw.text("ZXXS")) { "1" -> "form"; "2" -> "multiple"; "3" -> "selection"; "4" -> "signature"; "5" -> "language"; else -> "unknown" }
    val readOnly get() = raw.flag("READONLY") || id == "YXYJFZ" || id == "WJCFQK"
    val maximum get() = if (raw.text("TSKZ") == "1") raw.text("TS").toIntOrNull() ?: 0 else Int.MAX_VALUE
    val fixedRows get() = raw.flag("FIXED_ROWS")
}
data class GrowthAwardApplication(val title: String, val student: String, val source: JsonObject, val business: JsonObject, val groups: List<GrowthAwardGroup>)
data class GrowthSignatureRequest(val id: String, val url: String)

interface GrowthApplicationFormApi {
    val files: GrowthFormIO
    val readOnly: Boolean get() = false
    val actionTitle: String get() = "核对资料并申请"
    val introduction: String get() = "最终提交会先保存表单中的公共资料和家庭成员等信息，再提交本项目申请。附件和签名的上传不会代替最终提交。"
    val confirmation: String get() = "将先更新以下公共资料，再提交申请。各项保存逐项进行；若中途失败，已经保存的资料仍可能生效。"
    val completedMessage: String get() = "学校已确认收到申请"
    fun canRemove(group: GrowthAwardGroup, index: Int, records: List<Map<String, String>>): Boolean = !group.fixedRows
    fun newRecord(group: GrowthAwardGroup, records: List<Map<String, String>>): Map<String, String> = if (group.mode == "language") mapOf("LX" to "3") else emptyMap()
    fun normalizeAll(application: GrowthAwardApplication, values: Map<String, List<Map<String, String>>>): Map<String, List<Map<String, String>>> = values
    fun fields(group: GrowthAwardGroup, values: Map<String, String>): List<GrowthField> = group.fields
    fun normalize(group: GrowthAwardGroup, values: Map<String, String>): Map<String, String> = values
    suspend fun load(item: GrowthBusinessItem): GrowthAwardApplication
    fun validate(application: GrowthAwardApplication, values: Map<String, List<Map<String, String>>>, selections: Map<String, Set<String>>, consents: Set<String>)
    suspend fun submit(application: GrowthAwardApplication, values: Map<String, List<Map<String, String>>>, selections: Map<String, Set<String>>, consents: Set<String>)
    /** 支持在首个实际写请求前回调 [onWriteStarted]，区分前置校验失败与已开始写入后的不确定状态。 */
    suspend fun submit(application: GrowthAwardApplication, values: Map<String, List<Map<String, String>>>, selections: Map<String, Set<String>>, consents: Set<String>, onWriteStarted: () -> Unit) {
        onWriteStarted()
        submit(application, values, selections, consents)
    }
    suspend fun signature(): GrowthSignatureRequest = error("此业务不支持通用学校签名")
    suspend fun signatureResult(request: GrowthSignatureRequest, group: GrowthAwardGroup): String? = error("此业务不支持通用学校签名")
}

/** 只解释承诺模板的文本占位与布尔区块，不执行学校模板中的代码或生成可操作的 HTML。 */
internal fun growthConsentText(template: String, group: JsonObject): String {
    val data = JsonObject(group + mapOf("PRE" to JsonPrimitive("APPLY"), "GXTSSM" to JsonPrimitive(group.text("GXTSSM") == "1"), "SELECTED" to JsonPrimitive(false)))
    val stack = mutableListOf<Pair<String, Boolean>>()
    val token = Regex("\\{\\{\\{?([#^/!&]?)([^{}]+?)\\}?}}")
    val out = StringBuilder(); var cursor = 0
    for (match in token.findAll(template)) {
        if (stack.all { it.second }) out.append(template.substring(cursor, match.range.first))
        val op = match.groupValues[1]; val key = match.groupValues[2].trim()
        when (op) {
            "#", "^" -> {
                require(key.matches(Regex("[A-Za-z_][A-Za-z0-9_]*")) && stack.size < 20) { "学校承诺模板格式变化" }
                require(key in data) { "学校承诺模板缺少区块条件" }
                val truth = data[key].growthText().let { it.isNotBlank() && it !in setOf("0", "false", "null") }
                stack += key to if (op == "^") !truth else truth
            }
            "/" -> { require(stack.lastOrNull()?.first == key) { "学校承诺模板区块不完整" }; stack.removeAt(stack.lastIndex) }
            "!" -> Unit
            "", "&" -> if (stack.all { it.second }) { require(key.matches(Regex("[A-Za-z_][A-Za-z0-9_]*")) && key in data) { "学校承诺模板包含缺失内容或不支持的表达式" }; out.append(data[key].growthText()) }
        }
        cursor = match.range.last + 1
    }
    require(stack.isEmpty()) { "学校承诺模板区块不完整" }
    out.append(template.substring(cursor)); return out.toString()
}

/** 新版奖助申请共享分组表单。旧版和团体表单须另行适配，不把它们降级成缺字段的提交。 */
class GrowthAwardApi(private val api: GrowthBusinessApi) : GrowthApplicationFormApi {
    init { require(api.type in setOf(GrowthBusinessType.SCHOLARSHIP, GrowthBusinessType.GRANT, GrowthBusinessType.HONOR)) }
    override val files = api.formIO()
    private val module = when (api.type) { GrowthBusinessType.SCHOLARSHIP -> "JXJ"; GrowthBusinessType.GRANT -> "ZXJ"; else -> "RYCH" }
    private val model = when (api.type) { GrowthBusinessType.SCHOLARSHIP -> "T_JXJ_PDXX"; GrowthBusinessType.GRANT -> "T_ZXJ_PDXX"; else -> "T_RYCH_GRPDXX" }
    private val prefix = if (api.type == GrowthBusinessType.SCHOLARSHIP) "modules/scholarShipApply" else "modules/studentApply"
    private val kindId = "${module}DM"
    private fun rows(data: JsonElement?) = (data as? JsonArray)?.map { it as? JsonObject ?: error("学校申请记录格式变化") } ?: error("学校未返回申请记录")
    private suspend fun shared(path: String, params: Map<String, String> = emptyMap(), write: Boolean = false): JsonElement? {
        val root = api.shared(path, params, write)
        require(root.text("code") == "0") { root.text("msg").ifBlank { "学校未确认申请表单结果" } }
        return root["data"]
    }
    private fun source(item: GrowthBusinessItem) = buildJsonObject {
        val names = listOf("PCDM", kindId, "${module}DJDM", "PDXN", "PDXQ", "JE", "DWDM", "SYDM", "DWLX", "ZNBMDM", "SFTT")
        names.forEach { key -> if (item.raw[key] != null) put(key, item.raw.getValue(key)) }
        require(item.raw.text(kindId).isNotBlank()) { "学校项目标识缺失" }
    }
    private suspend fun qualified(source: JsonObject) {
        val root = api.request("$prefix/checkSubmitApply.do", mapOf("data" to source.toString()))
        val data = root["data"] as? JsonObject
        require(root.text("returnCode") == "#E000000000000" && data?.text("flag") == "1") {
            data?.text("message").orEmpty().ifBlank { "学校未确认符合本项目申请资格，请核对开放时间、申请条件和已有记录" }
        }
    }
    private fun actionParams(group: JsonObject, source: JsonObject): Map<String, String> {
        val years = mapOf("T_XG_XSCJ" to "XN", "T_XG_ZHCP_JG" to "CPXN", "T_XG_XS_JLXX" to "JLXN", "T_JXJ_PDXX" to "PDXN", "T_RYCH_GRPDXX" to "PDXN", "T_KNBZ_PDXX" to "PDXN", "T_ZXJ_PDXX" to "PDXN", "T_XG_XS_LW" to "FBXN", "T_XG_XS_ZL" to "HDXN", "T_XG_XSGB" to "XN", "T_XG_XS_ZZQK" to "ZZXN", "T_ZXDK_SQ" to "DKXN", "T_ZXDK_SYD" to "DKXN", "T_XG_XS_DKQK" to "DKXN", "T_XSCF_CF" to "CFXN")
        val terms = mapOf("T_XG_XSCJ" to "XQ", "T_XG_ZHCP_JG" to "CPXQ", "T_XG_XS_JLXX" to "JLXQ", "T_JXJ_PDXX" to "PDXQ", "T_RYCH_GRPDXX" to "PDXQ", "T_KNBZ_PDXX" to "PDXQ", "T_ZXJ_PDXX" to "PDXQ")
        val table = group.text("FZYSB"); val year = source.text("PDXN").toIntOrNull(); val term = source.text("PDXQ"); val range = group.text("SJFW")
        return buildMap {
            put("ACTION", group.text("FZBDDZ")); put("cal_appname", api.type.appName)
            fun add(y: Int?, t: String? = null, evaluation: Boolean = false) {
                if (y != null) { years[table]?.let { put(it, "$y") }; if (evaluation) put("PDXN", "$y") }
                if (t != null) { terms[table]?.let { put(it, t) }; if (evaluation) put("PDXQ", t) }
            }
            if (module in setOf("JXJ", "RYCH")) {
                if (range == "1" || range == "2" && term == "3") add(year)
                else if (range == "2") add(year, term)
                if (table in setOf("T_XG_XSCJ", "T_XG_ZHCP_JG")) add(year, term)
            } else when {
                range == "1" || range == "2" && term == "3" -> add(year?.minus(1), term, true)
                range == "2" && term == "2" -> add(year, "1", true)
                range == "2" && term == "1" -> add(year?.minus(1), "2", true)
                range == "4" -> add(year, evaluation = true)
                table in setOf("T_XG_XSCJ", "T_XG_ZHCP_JG") && range in setOf("", "3") -> add(year, term)
            }
        }
    }
    override suspend fun load(item: GrowthBusinessItem): GrowthAwardApplication {
        val source = source(item)
        require(source.text("SFTT") != "1") { "团体申请的成员与提名表单仍在适配，请先使用学校原系统办理该项目" }
        qualified(source)
        val student = api.ownStudent()
        val definitions = rows(shared("modules/applyForm/getFzxx.do", mapOf("ZLDM" to source.text(kindId), "TYPE" to "1")))
        require(definitions.isNotEmpty()) { "本项目使用旧版奖助表单，仍在原生适配中" }
        val businessModel = when (api.type) { GrowthBusinessType.SCHOLARSHIP -> "cxjxjsqxx"; GrowthBusinessType.GRANT -> "cxzxjsqxx"; else -> when (source.text(kindId)) {
            "c1921f7d976343f98df1f2b809cd9934" -> "cxgrrychxq_bbssz"; "7b07475471654e4a9193ab2ccfc74ee3" -> "cxgrrychxq_tsgxssz"; else -> "cxrychxq"
        } }
        val params = source.filterKeys { it in setOf("PCDM", kindId, "${module}DJDM") }.mapValues { it.value.growthText() }
        val business = growthRows(api.request("modules/apply/$businessModel.do", params)).singleOrNull() ?: error("学校未返回项目申请信息")
        val groups = definitions.filter { it.text("SYDX") in setOf("", "1", "2") }.map { group ->
            require(group.text("FZDM").isNotBlank() && group.text("FZMC").isNotBlank()) { "学校申请分组缺少标识" }
            if (group.text("FZLX") == "16") {
                // 展示服务端完整正文；没有正文时阻止勾选，不能以客户端简述代替学校承诺。
                val text = growthConsentText(api.awardConsentTemplate(), group)
                GrowthAwardGroup(group, emptyList(), emptyList(), text)
            } else {
                val metadata = rows(shared("modules/modelCommom/getEmapModel.do", mapOf("APP" to "xgpubapp", "MODEL" to group.text("FZBDMX"), "ZLDM" to source.text(kindId), "FZDM" to group.text("FZDM"), "MBDM" to group.text("MBDM"), "SFMB" to "0"))).map { spec ->
                    var field = GrowthField(spec)
                    if (field.kind in setOf("cache-upload", "uploadfile", "uploadsingleimage", "uploadmuiltimage")) {
                        val auth = field.parameters["uploadParam"] ?: buildJsonObject { put("authAppName", "swpubapp"); put("authBeanName", "filePubAuth"); put("tableName", spec.text("tableName")); put("fjzd", field.name); put("appName", "xgpubapp") }
                        val p = JsonObject(field.parameters + ("uploadParam" to auth))
                        field = GrowthField(JsonObject(spec + mapOf("form.xtype" to JsonPrimitive(if (group.text("ZXXS") == "4") "signature" else "cache-upload"), "form.JSONParam" to JsonPrimitive(p.toString()))))
                    }
                    if (group.text("FZDM") == "YXYJFZ") field.withProperties("readonly" to true) else field
                }
                require(metadata.isNotEmpty()) { "学校没有返回${group.text("FZMC")}的表单" }
                val action = group.text("FZBDDZ")
                val args = actionParams(group, source)
                val records = when (group.text("ZXXS")) {
                    "1", "4" -> {
                        if (action in setOf("cxxsjxjpdxx", "cxxszxjpdxx", "cxxsrychpdxx", "cxxsknbzpdxx", "cxxszjzxx", "cxxszjzxxkz")) listOf(JsonObject(emptyMap()))
                        else listOf((shared("modules/applyForm/getStuFromMess.do", args) as? JsonObject)?.takeIf { it.flag("hasData") } ?: JsonObject(emptyMap()))
                    }
                    "2", "5" -> rows(shared("modules/applyForm/getBatchStuFromMess.do", args))
                    "3" -> selection(group, source)
                    else -> error("学校新增了尚未适配的申请分组")
                }
                val normalized = if (group.text("ZXXS") == "5") {
                    listOf("1" to "英语", "2" to "日语").filter { pair -> records.none { it.text("LX") == pair.first } }.map { (id, name) -> buildJsonObject { put("LX", id); put("YY", name) } } + records
                } else records
                GrowthAwardGroup(group, if (group.text("ZXXS") == "4") metadata.filter { it.kind == "signature" }.take(1) else metadata, normalized)
            }
        }
        return GrowthAwardApplication(item.title, student, source, business, groups)
    }
    private suspend fun selection(group: JsonObject, source: JsonObject): List<JsonObject> {
        val standard = mapOf("1" to ("xbcxxsjxjlsjl" to "T_JXJ_PDXX"), "2" to ("xbcxxsrychlsjl" to "T_RYCH_GRPDXX"), "3" to ("xbcxygxsdhjxx" to "T_XG_XS_JLXX"), "4" to ("cxxsknbzlsjl" to "T_KNBZ_PDXX"), "5" to ("cxxsxfjmlsjl" to "T_XFJM_PDXX"), "6" to ("cxygxsdzzxx" to "T_XG_XS_ZZQK"), "7" to ("cxxsxyddklsjl" to "T_ZXDK_SQ"), "8" to ("cxxssyddklsjl" to "T_ZXDK_SYD"), "9" to ("cxygxsddkxx" to "T_XG_XS_DKQK"), "10" to ("cxxswjcffzsj" to "T_XSCF_CF"), "11" to ("xbcxxszxjlsjl" to "T_ZXJ_PDXX"))
        val sources = if (group.text("FZDM") == "WJCFQK") listOf("10") else group.text("SJLY").split(',').filter { it.isNotBlank() }
        return sources.flatMap { id ->
            val (action, table) = standard[id] ?: error("学校新增了记录来源")
            val query = if (module in setOf("JXJ", "RYCH") && id in setOf("1", "2", "3", "10")) "${action}kz" else action
            val spec = JsonObject(group + mapOf("FZYSB" to JsonPrimitive(table), "FZBDDZ" to JsonPrimitive(query)))
            rows(shared("modules/applyForm/getStuDtjlMess.do", actionParams(spec, source)))
        }
    }
    override fun validate(application: GrowthAwardApplication, values: Map<String, List<Map<String, String>>>, selections: Map<String, Set<String>>, consents: Set<String>) {
        application.groups.forEach { group ->
            if (group.readOnly) return@forEach
            val entries = values[group.id].orEmpty()
            when (group.mode) {
                "consent" -> require(group.consentText.isNotBlank() && group.id in consents) { "请阅读并同意学校完整${group.title}" }
                "selection" -> {
                    val selected = selections[group.id].orEmpty(); require(selected.size <= group.maximum && selected.all { id -> group.rows.any { it.text("WID") == id } }) { "${group.title}选择数量或内容无效" }
                    if (group.raw.text("FZLX") == "4" && group.raw.text("SFBT") == "1") require(selected.isNotEmpty()) { "请至少选择一条${group.title}" }
                }
                else -> {
                    require(entries.size <= if (group.mode == "multiple") group.maximum else Int.MAX_VALUE) { "${group.title}超过学校允许的记录数量" }
                    val errors = growthFormErrors(group.fields, entries); require(errors.isEmpty()) { errors.joinToString("\n") }
                    if (group.mode == "signature") require(group.fields.size == 1 && (!group.fields.single().required || entries.firstOrNull()?.get(group.fields.single().name)?.isNotBlank() == true)) { "请完成${group.title}" }
                    if (group.mode == "language") require(entries.map { it["YY"].orEmpty() }.distinct().size == entries.size) { "语言名称不能重复" }
                    if (group.id == "SQCSFZ" && entries.firstOrNull()?.get("SQLYLBDM").orEmpty().contains("H")) require(!entries.firstOrNull()?.get("SQLY").isNullOrBlank()) { "选择其他申请理由后，请填写申请陈述" }
                }
            }
        }
        val family = application.groups.firstOrNull { it.id == "JTCYFZ" }
        val economy = values["JTJJQKFZ"]?.firstOrNull()?.get("JTRKS")?.toIntOrNull()
        if (family != null && economy != null) require(economy == values[family.id].orEmpty().size + 1) { "家庭人口总数应等于家庭成员数加本人" }
    }
    override suspend fun signature(): GrowthSignatureRequest {
        val data = shared("HandwrittenSignature/getQrcodeData.do") as? JsonObject ?: error("学校未返回签名二维码")
        val id = data.text("wid"); require(id.isNotBlank())
        return GrowthSignatureRequest(id, growthUrl(data.text("qrcodeUrl")))
    }
    override suspend fun signatureResult(request: GrowthSignatureRequest, group: GrowthAwardGroup): String? {
        val data = shared("HandwrittenSignature/checkComplete.do", mapOf("wid" to request.id)) as? JsonObject ?: error("学校未返回签名状态")
        if (data.text("flag") != "1") return null
        require(group.fields.size == 1)
        val synced = shared("ExtendApplyForm/syncSignature.do", mapOf("orgin" to data.text("token"), "FZYSB" to group.raw.text("FZYSB"), "FJZD" to group.fields.single().name), write = true) as? JsonObject ?: error("学校未确认签名同步")
        return synced.text("token").also { require(it.isNotBlank()) { "签名附件标识缺失" } }
    }
    override suspend fun submit(application: GrowthAwardApplication, values: Map<String, List<Map<String, String>>>, selections: Map<String, Set<String>>, consents: Set<String>) =
        submit(application, values, selections, consents, onWriteStarted = {})

    override suspend fun submit(application: GrowthAwardApplication, values: Map<String, List<Map<String, String>>>, selections: Map<String, Set<String>>, consents: Set<String>, onWriteStarted: () -> Unit) {
        validate(application, values, selections, consents)
        require(api.ownStudent() == application.student) { "登录身份已变化，请重新打开申请" }; qualified(application.source)
        // 分组字数下限由学校配置，正式写入任何资料前先完成所有校验。
        for (group in application.groups.filter { !it.readOnly && it.id in setOf("SQLYFZ", "SQCSFZ", "TJLYFZ") }) {
            val rules = rows(shared("modules/applyForm/queryFzzdsx.do", mapOf("ZLDM" to application.source.text(kindId), "FZDM" to group.id)))
            for (rule in rules) {
                val min = rule.text("ZSXX").toIntOrNull() ?: continue
                if (rule.text("ZDDM") in setOf("SQLY", "TJLY")) require(values[group.id]?.firstOrNull()?.get(rule.text("ZDDM")).orEmpty().length >= min) { "${group.title}至少填写 $min 字" }
            }
        }
        // 所有只读预检均通过，此后开始执行实际写入。
        onWriteStarted()
        val final = application.business.filterKeys { it !in setOf("FJ", "WID") }.toMutableMap()
        for (group in application.groups.filter { !it.readOnly }) {
            val entries = values[group.id].orEmpty()
            fun row(index: Int, value: Map<String, String>) = buildJsonObject {
                val id = value["WID"].orEmpty()
                val old = if (group.mode in setOf("multiple", "language")) {
                    if (id.isBlank()) {
                        if (group.mode == "language" && value["LX"] in setOf("1", "2")) group.rows.firstOrNull { it.text("LX") == value["LX"] } else null
                    } else group.rows.firstOrNull { it.text("WID") == id } ?: error("申请资料记录标识不一致")
                } else group.rows.getOrNull(index)
                group.fields.forEach { field -> put(field.name, if (field.hidden || field.readOnly) old?.get(field.name).growthText() else value[field.name].orEmpty()) }
                if (old?.text("WID").orEmpty().isNotBlank()) put("WID", old!!.getValue("WID"))
                if (group.mode == "language") {
                    val languageType = old?.text("LX").orEmpty().ifBlank { "3" }
                    put("LX", languageType)
                    if (languageType in setOf("1", "2")) put("YY", if (languageType == "1") "英语" else "日语")
                }
            }
            val clean = entries.mapIndexed(::row)
            when (group.mode) {
                "consent" -> final["SFGX"] = JsonPrimitive("1")
                "selection" -> {
                    val key = when (group.raw.text("FZLX")) { "4" -> "HJJL"; "24" -> "ZZQK"; "25" -> "DKQK"; else -> null }
                    if (key != null) final[key] = JsonPrimitive(selections[group.id].orEmpty().joinToString(","))
                }
                "signature" -> group.fields.forEach { final[it.name] = JsonPrimitive(entries.firstOrNull()?.get(it.name).orEmpty()) }
                "language" -> shared("ExtendApplyForm/saveYyspForm.do", mapOf("MKDM" to module, "FZDM" to group.id, "LIST" to JsonArray(clean).toString()), write = true)
                "multiple" -> {
                    // 多表单的新增、修改、删除也更新本人公共资料，统一核对页须明确列出。
                    val existing = clean.map { it.text("WID") }.filter { it.isNotBlank() }.toSet()
                    for (old in group.rows.filter { it.text("WID").isNotBlank() && it.text("WID") !in existing }) shared("modules/applyForm/deleteFormXx.do", mapOf("WID" to old.text("WID"), "FZYSB" to group.raw.text("FZYSB"), "RZTYPE" to "3", "MKDM" to module), write = true)
                    for (entry in clean) saveGroup(group, application, entry, if (entry.text("WID").isBlank()) "1" else "2")
                }
                "form" -> {
                    val entry = clean.singleOrNull() ?: error("学校单表单记录数量异常")
                    if (group.raw.text("FZLX") == "23") final["FJ"] = JsonPrimitive(entry.text("FJ"))
                    else if (group.raw.text("FZYSB") == model) final.putAll(entry)
                    else saveGroup(group, application, entry, "2")
                }
            }
        }
        if (module == "RYCH" && final["JEF"] != null) final["JE"] = final.getValue("JEF")
        val root = api.request("$prefix/executeModeInfo.do", mapOf("INDATA" to JsonObject(final).toString(), "MODE" to model, "ACTIONTYPE" to "ADD") + application.source.text("ZNBMDM").takeIf { it.isNotBlank() }?.let { mapOf("ZNBMDM" to it) }.orEmpty(), write = true)
        require(root.text("returnCode") == "#E000000000000" && (root["data"] as? JsonObject)?.text("flag") == "1") { (root["data"] as? JsonObject)?.text("message").orEmpty().ifBlank { "学校未确认申请结果，请返回记录核实" } }
    }
    private suspend fun saveGroup(group: GrowthAwardGroup, application: GrowthAwardApplication, entry: JsonObject, operation: String) {
        val path = if (group.raw.text("FZYSB") == "T_XG_JBXX") "saveFormJbxx" else "saveFormXx"
        shared("modules/applyForm/$path.do", growthValues(entry) + mapOf("RZTYPE" to operation, "MKDM" to module, "FZYSB" to group.raw.text("FZYSB"), "FZDM" to group.id, "ZLDM" to application.source.text(kindId)), write = true)
    }
}
