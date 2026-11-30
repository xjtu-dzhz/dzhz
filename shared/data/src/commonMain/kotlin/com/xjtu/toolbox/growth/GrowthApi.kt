package com.xjtu.toolbox.growth

import com.xjtu.toolbox.auth.AuthExpiredException
import com.xjtu.toolbox.auth.SiteSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID

data class GrowthDocument(
    val fields: List<GrowthField>, val values: Map<String, String>, val settings: JsonObject,
    val writable: Boolean, val message: String, val isUpdate: Boolean = false,
)
data class GrowthAttachment(val name: String, val url: String)

/** 原站的 JSON 包装请求与 EMAP 普通表单请求必须区分；写操作从不自动重放。 */
class GrowthApi(private val site: SiteSession, val service: GrowthService) {
    private var serverDate: String? = null
    private var serverDateStale = false

    private suspend fun request(path: String, body: RequestBody, write: Boolean = false, onWriteStarted: () -> Unit = {}): JsonObject {
        val url = growthUrl(if (path.startsWith("/") || path.startsWith("https://")) path else "${service.base}/$path")
        val req = Request.Builder().url(url).header("X-Requested-With", "XMLHttpRequest")
            .header("Accept", "application/json").header("Referer", service.index).post(if (write) body.growthOneShot() else body).build()
        return withContext(Dispatchers.IO) {
            if (write) onWriteStarted()
            val response = if (write) site.client.newBuilder().retryOnConnectionFailure(false)
                .followRedirects(false).followSslRedirects(false).build().newCall(req).execute()
            else site.executeWithReAuth(req, followRedirects = false)
            response.use { reply ->
                val text = reply.body.string()
                if (site.isAuthFailureResponse(reply, text.take(8192))) throw AuthExpiredException(service.title)
                if (!reply.isSuccessful) throw IOException("${service.title}返回 HTTP ${reply.code}")
                reply.header("Date")?.let { date ->
                    val parsed = runCatching {
                        ZonedDateTime.parse(date, DateTimeFormatter.RFC_1123_DATE_TIME).withZoneSameInstant(ZoneId.of("Asia/Shanghai")).toLocalDate().toString()
                    }.getOrNull()
                    if (parsed != null) {
                        serverDate = parsed
                        serverDateStale = false
                    }
                }
                val root = runCatching { growthJson.parseToJsonElement(text) as? JsonObject }.getOrNull()
                    ?: throw IOException("学校系统未返回有效数据，请刷新或重新登录")
                if (root["loginURL"] != null) throw AuthExpiredException(service.title)
                if (root["code"] != null && root.text("code") != "0") throw IOException(root.text("msg").ifBlank { "学校系统请求失败" })
                if (root["success"] != null && !root.flag("success")) throw IOException(root.text("msg").ifBlank { "学校系统操作失败" })
                root
            }
        }
    }

    private suspend fun plain(path: String, values: Map<String, String> = emptyMap(), write: Boolean = false): JsonObject =
        request(path, FormBody.Builder().apply { values.forEach { (key, value) -> add(key, value) } }.build(), write)

    private suspend fun wrapped(path: String, values: JsonObject = JsonObject(emptyMap()), write: Boolean = false, onWriteStarted: () -> Unit = {}): JsonElement? {
        val body = FormBody.Builder().add("data", values.toString()).build()
        val root = request(path, body, write, onWriteStarted)
        // code 缺失不能把写入当成功，也不能用空对象掩盖协议变化。
        if (root.text("code") != "0") throw IOException("学校系统返回了无法确认的结果，请刷新核实")
        return root["data"]
    }

    suspend fun load(): GrowthDocument = if (service == GrowthService.HOLIDAY) loadHoliday() else loadHousing()

    private suspend fun loadHoliday(): GrowthDocument {
        val index = wrapped(service.probe) as? JsonObject ?: error("假期登记首页数据不完整")
        val page = index.text("PAGE")
        if (page == "WXDJ") return GrowthDocument(emptyList(), emptyMap(), JsonObject(emptyMap()), false, "暂无可登记的假期，可查看登记历史")
        require(page in setOf("WDJ", "YDJ")) { "学校返回了未知登记状态，请在原系统核实" }
        if (page == "YDJ") {
            val wid = (index["SQOBJ"] as? JsonObject)?.text("WID").orEmpty()
            require(wid.isNotBlank()) { "学校没有返回登记记录编号" }
            return holidayDetail(wid).copy(writable = true, isUpdate = true, message = "已登记，可查看或变更登记信息")
        }
        val meta = plain("modules/register.do", mapOf("*json" to "1"))
        val fields = growthFields(meta, "xsdjjjrbddz")
        val settings = index["SZOBJ"] as? JsonObject ?: error("学校没有返回开放假期信息")
        val phone = wrapped("modules/apply/getStuPhone.do") as? JsonObject ?: JsonObject(emptyMap())
        val values = phone.mapValues { it.value.growthText() }.toMutableMap().apply {
            put("DZ_NF", settings.text("DZ_NF")); put("DJXN", settings.text("DJXN"))
            put("JJRDM", settings.text("JJRDM")); put("JJRDM_DISPLAY", settings.text("JJRMC"))
        }
        return GrowthDocument(fields, values, settings, true, "请按实际情况填写离校或留校信息")
    }

    suspend fun history(page: Int): List<JsonObject> = growthRows(plain("modules/register/xsdjlsjlbg.do",
        mapOf("pageNumber" to page.toString(), "pageSize" to "20")))

    private fun normalizeLoadedDates(fields: List<GrowthField>, values: MutableMap<String, String>) {
        // 学校返回的可编辑日期可能带有时间部分（如 2026-11-30 00:00:00），统一裁成 yyyy-MM-dd，避免未改字段校验失败。
        val datePrefix = Regex("^\\d{4}-\\d{2}-\\d{2}\\s+.*")
        fields.filter { it.kind.startsWith("date") && !it.hidden && !it.readOnly }.forEach { field ->
            val raw = values[field.name].orEmpty()
            if (datePrefix.matches(raw)) values[field.name] = raw.take(10)
        }
    }

    suspend fun holidayDetail(wid: String): GrowthDocument {
        val result = wrapped("modules/apply/getCurStuApply.do", buildJsonObject { put("WID", wid) }) as? JsonObject
            ?: error("登记详情数据不完整")
        val data = result["DATA"] as? JsonObject ?: error("学校未返回该登记记录")
        val meta = plain("modules/register.do", mapOf("*json" to "1"))
        val fields = growthFields(meta, "xsdjjjrbddz")
        val values = data.mapValues { it.value.growthText() }.toMutableMap()
        normalizeLoadedDates(fields, values)
        return GrowthDocument(fields, values,
            result["SZOBJ"] as? JsonObject ?: JsonObject(emptyMap()), false, "登记详情")
    }

    private suspend fun loadHousing(): GrowthDocument {
        val info = wrapped(service.probe) as? JsonObject ?: error("住宿申请首页数据不完整")
        val meta = plain("modules/xwzssq.do", mapOf("*json" to "1"))
        val row = growthRows(plain("modules/xwzssq/xssqbd.do", mapOf("WID" to info.text("WID")))).firstOrNull().orEmpty()
        val fields = growthFields(meta, "xssqbd")
        val values = row.mapValues { it.value.growthText() }.toMutableMap()
        if (info.flag("canApply")) info.filterKeys { it != "WID" }.forEach { (key, value) -> values[key] = value.growthText() }
        normalizeLoadedDates(fields, values)
        return GrowthDocument(fields, values, info, info.flag("canApply"),
            if (info.flag("canApply")) "填写申请后可保存草稿，或核对后提交审核" else "当前申请暂不可修改，请查看审核状态")
    }

    suspend fun options(field: GrowthField, parent: String = ""): List<GrowthOption> {
        require(field.optionsUrl.isNotBlank()) { "该字段没有选项地址" }
        return growthOptions(plain(field.optionsUrl, if (field.kind == "tree") mapOf("pId" to parent) else emptyMap()))
    }

    suspend fun commitments(): JsonObject = wrapped("modules/apply/getCommitmentSetting.do") as? JsonObject
        ?: error("学校承诺书配置无法读取，请刷新后重试")

    /** 只有学校明确关闭当前去向的承诺书时才允许省略，未知配置不能视为关闭。 */
    fun commitmentText(setting: JsonObject, values: Map<String, String>): String? {
        val stay = values["JJRQXLX"] == "2"
        val enabled = setting.text(if (stay) "SFKQZXCN" else "SFKQLXCN")
        require(enabled in setOf("0", "1")) { "学校承诺书开关无法识别，请刷新后重试" }
        if (enabled == "0") return null
        val content = setting.text(if (stay) "ZXCN" else "LXCN")
        require(org.jsoup.Jsoup.parse(content).text().replace('\u00a0', ' ').isNotBlank()) { "学校承诺书内容为空，请到原系统核实" }
        require(setting.text("CURTIME").isNotBlank()) { "学校未返回承诺书阅读标识，请刷新后重试" }
        return content
    }

    suspend fun submit(document: GrowthDocument, values: Map<String, String>, draft: Boolean, commitment: JsonObject? = null, onWriteStarted: () -> Unit = {}) {
        require(document.writable) { "当前记录不可修改" }
        val normalized = GrowthRules.normalized(service, values, document.settings)
        // 仅校验用户可编辑的日期字段，隐藏或只读字段保留学校原值。
        document.fields.filter { it.kind.startsWith("date") && !it.hidden && !it.readOnly && !normalized[it.name].isNullOrBlank() }.forEach {
            require(runCatching { LocalDate.parse(normalized.getValue(it.name)) }.isSuccess) { "${it.caption}应为有效日期（yyyy-MM-dd）" }
        }
        require(service != GrowthService.HOUSING || normalized["SJH"].isNullOrBlank() || normalized["SJH"] != normalized["BZ2"]) { "个人手机号和紧急联系人电话不能相同" }
        if (!draft) require(GrowthRules.errors(service, document.fields, normalized).isEmpty()) { "请完善必填信息后再提交" }
        val needsCommitment = if (service == GrowthService.HOLIDAY) {
            require(!draft) { "假期登记不支持保存草稿" }
            commitmentText(requireNotNull(commitment) { "请先读取并确认学校承诺书配置" }, normalized) != null
        } else false
        val today = LocalDate.now(ZoneId.of("Asia/Shanghai")).toString()
        if (service == GrowthService.HOUSING && (serverDateStale || serverDate?.let { it < today } == true)) {
            serverDate = null
            serverDateStale = true
            plain(service.probe, mapOf("data" to "{}"))
            require(serverDate != null && !serverDateStale) { "学校未返回当前日期，请刷新住宿申请后重试" }
        }
        val payload = buildJsonObject {
            // 只发送该表单的字段，保留服务端提供的隐藏标识，不带 canApply 等页面状态。
            document.fields.filter { it.name != "SUBMIT" }.forEach { put(it.name, normalized[it.name].orEmpty()) }
            if (service == GrowthService.HOUSING) {
                put("CNRQ", serverDate ?: LocalDate.now(ZoneId.of("Asia/Shanghai")).toString())
                put("BRQM", normalized["BRQM"].orEmpty())
                if (!draft) put("SUBMIT", "1")
            } else {
                if (needsCommitment) { put("SFYDCNS", "1"); put("YDSJ", commitment!!.text("CURTIME")) }
            }
        }
        if (service == GrowthService.HOUSING) wrapped("xwzssq/submitData.do", payload, write = true, onWriteStarted = onWriteStarted)
        else wrapped("modules/holiday/${if (document.isUpdate) "dzSaveRegister" else "SaveRegister"}.do", buildJsonObject { put("data", payload) }, write = true, onWriteStarted = onWriteStarted)
    }

    suspend fun attachments(token: String): List<GrowthAttachment> {
        if (token.isBlank()) return emptyList()
        require(token.matches(Regex("[A-Za-z0-9_-]+"))) { "附件编号无效" }
        val root = plain("/xsfw/sys/emapcomponent/file/getUploadedAttachment/$token.do")
        return growthRows(root).mapNotNull { item ->
            val path = item.text("fileUrl").ifBlank { item.text("url") }
            if (path.isBlank()) null else GrowthAttachment(item.text("name").ifBlank { item.text("fileName") }.ifBlank { "附件" }, growthUrl(path))
        }
    }

    /** 与原站 cache-upload 相同的上传参数；选择文件即上传，但不会提交业务申请。 */
    suspend fun upload(field: GrowthField, oldToken: String, name: String, bytes: ByteArray, signature: Boolean = false, onWriteStarted: () -> Unit = {}): String {
        require(service == GrowthService.HOUSING) { "该业务不支持上传" }
        require(bytes.isNotEmpty() && bytes.size <= 10 * 1024 * 1024) { "文件须在 10 MB 以内" }
        val types = (field.parameters["type"] as? JsonArray)?.map { it.growthText() }
            ?: listOf("doc", "jpg", "png", "jpeg", "bmp", "docx", "zip", "rar", "pdf", "xls", "xlsx", "txt")
        require(name.substringAfterLast('.', "").lowercase() in types) { "不支持此文件格式" }
        if (oldToken.isNotBlank()) {
            val count = attachments(oldToken).size
            val limit = field.parameters["limit"].growthText().toIntOrNull() ?: 3
            require(count < limit) { "最多上传 $limit 个附件" }
        }
        val scope = if (oldToken.isBlank()) UUID.randomUUID().toString().replace("-", "") else oldToken.dropLast(1)
        val token = if (oldToken.isBlank()) scope + "1" else oldToken
        require(token.matches(Regex("[A-Za-z0-9_-]+"))) { "附件编号无效" }
        val params = field.parameters["uploadParam"] as? JsonObject ?: if (signature) buildJsonObject {
            put("authAppName", "swpubapp"); put("authBeanName", "filePubAuth"); put("tableName", "T_XG_XJXWZS_XS")
            put("fjzd", "BRQM"); put("appName", service.appName)
        } else error("学校未返回附件鉴权参数")
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("scope", scope).addFormDataPart("fileToken", token)
            .addFormDataPart("size", "10240").addFormDataPart("storeId", "file").addFormDataPart("isSingle", if (signature) "1" else "0")
        types.forEach { body.addFormDataPart("type", it) }
        params.forEach { (key, value) -> body.addFormDataPart(key, value.growthText()) }
        body.addFormDataPart("files[]", name.replace(Regex("[\\r\\n\\\"]"), "_"), bytes.toRequestBody("application/octet-stream".toMediaType()))
        val reply = request("/xsfw/sys/emapcomponent/file/uploadTempFileAsAttachment.do", body.build(), write = true, onWriteStarted = onWriteStarted)
        require(reply.flag("success")) { "学校未确认附件上传成功" }
        return token
    }

    val housingTemplate get() = "${service.base}/xwzssq/downloadAttachment.do?TOKEN=XJXWZS_ZQTYS"
}
