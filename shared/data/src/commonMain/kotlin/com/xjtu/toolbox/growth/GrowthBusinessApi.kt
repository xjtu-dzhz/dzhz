package com.xjtu.toolbox.growth

import com.xjtu.toolbox.auth.AuthExpiredException
import com.xjtu.toolbox.auth.SiteSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.IOException

/** 学校真实应用名。路由只接受此表中的业务，不能把外部路径作为带会话的接口执行。 */
enum class GrowthBusinessType(val appName: String, val title: String, val probe: String, val metadataProbe: Boolean = false) {
    GREEN("lstdapp", "绿色通道", "commoncall/callQuery/T_YX_LSTD_SZ-DATAMODEL-QUERY.do"),
    SCHOLARSHIP("jxjapp", "奖学金", "modules/apply.do", true),
    PROFILE("jbxxapp", "基本信息", "modules/infoStudent/getStuBatchInfo.do"),
    POVERTY("knsapp", "家庭经济困难学生", "modules/poorApply/checkApply.do"),
    GRANT("zxj", "助学金", "modules/apply.do", true),
    HONOR("rychapp", "荣誉称号", "modules/apply.do", true),
    JOB("qgzxapp", "勤工助学", "modules/qgzx/studentApplyJob/queryApplyJobSetting.do"),
    HARDSHIP("knbzapp", "临时困难补助", "modules/apply.do", true),
    LOAN("zxdkapp", "助学贷款", "modules/loanStudent/getStuApplyInfo.do"),
    FUNDS("zzffglappxjtu", "学生资助资金发放", "zzffcxController/getSetInfo.do"),
    EXAM("zxksappxjtu", "在线考试", "zxks/getXsAvaliablePaper.do"),
    SURVEY("xgwjdcapp", "学工问卷调查", "modules/wjlb.do", true),
    COUNSELOR("fdykhapp", "辅导员评价", "Fdykhxspf/getXspfInfo.do"),
    COUNSELING("xlzxapp", "心理咨询", "wdyyController/getSettingMap.do"),
    PSYCHOMETRIC("xlpcapp", "心理测评", "modules/stuSurveyTest/getOpenPcList.do"),
    FOOTPRINT("sjcjyqapp", "成长印记", "xssjcj/getXssjcjCards.do"),
    MENTOR("xgdslxapp", "导师遴选", "myTeacher/getMyTeacherData.do"),
    CREDIT("kwxfappxjtu", "课外8学分", "studentPub/getCurFa.do"),
    ARCHIVE("xsczdaappxjtu", "学生成长档案", "czda/getBaseInfo.do"),
    CLASSROOM("zxktappxjtu", "在线课堂", "modules/wdkc.do", true);
    val base get() = "https://ss.xjtu.edu.cn/xsfw/sys/$appName"
    val index get() = "$base/*default/index.do"
    val siteKey get() = "ss_growth_$appName"
}

data class GrowthBusinessItem(val title: String, val values: List<Pair<String, String>>, val raw: JsonObject)
data class GrowthBusinessSection(val title: String, val items: List<GrowthBusinessItem>, val empty: String = "暂无记录")
data class GrowthBusinessPage(val sections: List<GrowthBusinessSection>, val hasMore: Boolean = false)
enum class GrowthBusinessAction(val title: String) { APPLY_MENTOR("申请该导师"), RECALL_MENTOR("撤回导师申请"), FUNDS_HANDLED("确认已按发放失败说明处理"), GREEN_WITHDRAW("撤回绿色通道申请") }

/** 按业务区分 JSON 包装、EMAP 表格及旧版 commoncall 三种协议。 */
class GrowthBusinessApi(private val site: SiteSession, val type: GrowthBusinessType) {
    fun formIO() = GrowthFormIO(site, type.index)
    internal suspend fun publicTemplate(path: String): String = withContext(Dispatchers.IO) {
        require(type == GrowthBusinessType.HARDSHIP && path == "modules/apply/grant/grantPage.html")
        val req = Request.Builder().url("${type.base}/*default/$path").header("Referer", type.index).build()
        site.executeWithReAuth(req, followRedirects = false).use {
            val body = it.body.string()
            if (site.isAuthFailureResponse(it, body.take(4096))) throw AuthExpiredException(type.title)
            require(it.isSuccessful && body.length in 1..1_048_576) { "学校未返回申请承诺正文" }
            val decoded = (runCatching { Json.parseToJsonElement(body) }.getOrNull() as? JsonPrimitive)?.contentOrNull ?: body
            require(decoded.trimStart().startsWith("<")) { "学校申请模板格式变化" }
            decoded
        }
    }
    internal suspend fun awardConsentTemplate(): String = withContext(Dispatchers.IO) {
        val url = "https://ss.xjtu.edu.cn/xsfw/sys/swpubapp/sqszpubjs/new_apply/html/formcxcn.html"
        site.executeWithReAuth(Request.Builder().url(url).header("Referer", type.index).build(), followRedirects = false).use {
            val body = it.body.string()
            val text = (runCatching { Json.parseToJsonElement(body) }.getOrNull() as? JsonPrimitive)?.contentOrNull ?: body
            if (site.isAuthFailureResponse(it, text.take(8192))) throw AuthExpiredException(type.title)
            require(it.isSuccessful && text.length in 1..1_048_576 && !text.contains("<script", true)) { "学校未返回可安全展示的承诺模板" }
            text
        }
    }
    internal suspend fun video(token: String, offset: Long, length: Long): GrowthMediaInput = withContext(Dispatchers.IO) {
        require(type == GrowthBusinessType.CLASSROOM && token.matches(Regex("[A-Za-z0-9_-]+")) && offset >= 0 && (length == -1L || length > 0))
        val url = "${type.base}/WdkcController/getVideoUrl.do".toHttpUrl().newBuilder().addQueryParameter("TOKEN", token).build()
        val request = Request.Builder().url(url).header("Referer", type.index).apply {
            if (offset > 0 || length > 0) header("Range", "bytes=$offset-${if (length > 0) offset + length - 1 else ""}")
        }.build()
        // 不把含会话的请求或视频内容转交给站外重定向。
        val reply = site.client.newBuilder().followRedirects(false).followSslRedirects(false).build().newCall(request).execute()
        try {
            if (site.isAuthFailureResponse(reply, "")) throw AuthExpiredException(type.title)
            require(reply.isSuccessful && (offset == 0L || reply.code == 206)) { "学校未返回可播放的视频分段，请刷新课程登录" }
            require(reply.body.contentType()?.type != "text") { "学校视频会话已失效，请刷新课程" }
            GrowthMediaInput(reply.body.byteStream(), reply.body.contentLength(), reply::close)
        } catch (e: Exception) { reply.close(); throw e }
    }
    private val empty = JsonObject(emptyMap())
    internal suspend fun request(path: String, params: Map<String, String>, reauth: Boolean = true, write: Boolean = false): JsonObject =
        requestValue(path, params, reauth, write) as? JsonObject ?: throw IOException("学校没有返回有效业务对象")
    internal suspend fun shared(path: String, params: Map<String, String>, write: Boolean = false): JsonObject =
        requestValue(path, mapOf((if (path.startsWith("baseInfoSet/")) "requestParamStr" else "data") to JsonObject(params.mapValues { JsonPrimitive(it.value) }).toString()), write = write, appName = "swpubapp") as? JsonObject ?: throw IOException("学校没有返回有效公共表单")
    internal suspend fun requestValue(path: String, params: Map<String, String>, reauth: Boolean = true, write: Boolean = false, appName: String = type.appName): JsonElement = withContext(Dispatchers.IO) {
        require(appName == type.appName || appName == "swpubapp" || appName == "stateapp" && path == "modules/showprocess/T_GG_ZTJ_LCSL_QUERY.do")
        require(!path.startsWith('/') && !path.contains(":") && !path.contains(".."))
        val req = Request.Builder().url("https://ss.xjtu.edu.cn/xsfw/sys/$appName/$path").header("Referer", type.index).header("X-Requested-With", "XMLHttpRequest")
            .post(FormBody.Builder().apply { params.forEach { (k, v) -> add(k, v) } }.build().let { if (write) it.growthOneShot() else it }).build()
        val loginEpoch = site.loginEpoch
        val reply = if (write) site.client.newBuilder().retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false).build().newCall(req).execute()
            else if (reauth) site.executeWithReAuth(req, followRedirects = false) else site.client.newBuilder().followRedirects(false).followSslRedirects(false).build().newCall(req).execute()
        reply.use {
            val text = it.body.string()
            if (site.isAuthFailureResponse(it, text.take(8192))) throw AuthExpiredException(type.title, failedLoginEpoch = loginEpoch)
            if (!it.isSuccessful) throw IOException("${type.title}返回 HTTP ${it.code}")
            val root = runCatching { Json.parseToJsonElement(text) }.getOrNull() ?: throw IOException("学校没有返回有效业务数据")
            if (root is JsonObject) {
                if (root["loginURL"] != null) throw AuthExpiredException(type.title, failedLoginEpoch = loginEpoch)
                if (root["code"] != null && root.text("code") != "0") throw IOException(root.text("msg").ifBlank { "学校业务请求失败" })
                if (root["success"] != null && !root.flag("success")) throw IOException(root.text("msg").ifBlank { "学校未确认业务结果" })
                if (root["resultCode"] != null && root.text("resultCode") != "00000") throw IOException(root.text("msg").ifBlank { "学校旧版业务请求失败" })
                if (root["returnCode"] != null && root.text("returnCode") != "#E000000000000") throw IOException(root.text("description").ifBlank { "学校业务请求失败" })
            }
            root
        }
    }
    internal suspend fun wrapped(path: String, data: JsonElement = empty, write: Boolean = false): JsonElement? {
        val common = type == GrowthBusinessType.PROFILE && path in setOf(
            "modules/infoStudent/getStuBatchInfo.do", "modules/infoStudent/getStuFieldSet.do",
            "modules/infoStudent/getStuBaseInfo.do", "modules/infoStudent/getStuFamilyInfo.do", "modules/infoStudent/getStuExtendInfo.do",
        ) ||
            type == GrowthBusinessType.POVERTY && path.startsWith("modules/poorApply/")
        val root = request(path, mapOf((if (common) "requestParamStr" else "data") to data.toString()), write = write)
        if (root.text("code") != "0" && root.text("returnCode") != "#E000000000000") throw IOException("学校业务结果格式发生变化")
        return root["data"]
    }
    private suspend fun table(module: String, model: String, page: Int, params: Map<String, String> = emptyMap()): Pair<List<JsonObject>, Boolean> {
        val root = request("modules/$module/$model.do", params + mapOf("pageNumber" to "$page", "pageSize" to "20"))
        val data = (root["datas"] as? JsonObject)?.get(model) as? JsonObject ?: throw IOException("学校未返回 $model 记录")
        val rows = array(data["rows"])
        val total = data["totalSize"].growthText().toIntOrNull()
        return rows to if (total != null) page * 20 < total else rows.size == 20
    }
    private val metadataByModule = mutableMapOf<String, JsonObject>()
    private suspend fun metadata(module: String, model: String): List<GrowthField> {
        val root = metadataByModule[module] ?: request("modules/$module.do", mapOf("*json" to "1"))
        return growthFields(root, model).also { metadataByModule[module] = root }
    }
    private suspend fun optionalMetadata(module: String, model: String): List<GrowthField>? = try {
        metadata(module, model)
    } catch (e: Exception) {
        when (e) {
            is CancellationException, is AuthExpiredException -> throw e
            is IOException, is IllegalStateException -> null
            else -> throw e
        }
    }
    private fun array(value: JsonElement?): List<JsonObject> = (value as? JsonArray)?.map { it as? JsonObject ?: throw IOException("学校业务条目格式发生变化") }
        ?: throw IOException("学校业务列表格式发生变化")
    private fun obj(value: JsonElement?): JsonObject = value as? JsonObject ?: throw IOException("学校业务详情格式发生变化")
    private fun section(title: String, rows: List<JsonObject>, model: List<GrowthField>, preserveLegacy: Boolean = false): GrowthBusinessSection {
        val visible = model.filter { !it.hidden && it.name.isNotBlank() }.associate { it.name to it.caption }
        val allowed = if (preserveLegacy) visible + legacyGrowthCaptions.filterKeys { key ->
            model.none { it.name == key || it.name == "${key}_DISPLAY" }
        } else visible
        val hidden = model.filter { it.hidden }.mapTo(HashSet()) { it.name.removeSuffix("_DISPLAY") }
        return businessSection(title, rows, allowed, allowRawTitles = preserveLegacy, hiddenTitles = hidden)
    }
    private fun section(title: String, rows: List<JsonObject>, captions: Map<String, String> = emptyMap(), empty: String = "暂无记录") =
        businessSection(title, rows, captions + legacyGrowthCaptions.filterKeys { it !in captions }, empty, allowRawTitles = true)

    private fun businessSection(title: String, rows: List<JsonObject>, captions: Map<String, String>, empty: String = "暂无记录", allowRawTitles: Boolean, hiddenTitles: Set<String> = emptySet()): GrowthBusinessSection {
        val prepared = rows.map { row -> captions.mapNotNull { (key, caption) ->
            displayValue(row, key).takeIf(String::isNotBlank)?.let { Triple(key, caption, it) }
        }.distinctBy { it.second } }
        val constant = if (rows.size > 1) prepared.first().filter { field -> prepared.all { field in it } }.map { it.first }.toSet() else emptySet()
        val titleKeys = when (type) {
            GrowthBusinessType.FUNDS -> listOf("ZZZLDM_DISPLAY", "XMMC")
            GrowthBusinessType.ARCHIVE -> listOf("MC", "JXJMC", "RYCHMC", "HDMC", "LWTM", "ZLMC", "BY12", "XSZZ")
            else -> emptyList()
        } + listOf("TITLE", "JXJMC", "ZXJMC", "RYCHMC", "KNBZMC", "GWMC", "KCMC", "WJMC", "DSXM", "ZXSXM", "NRMC", "XM", "NRFLMC")
        val visibleTitles = titleKeys.filter { key ->
            val baseKey = key.removeSuffix("_DISPLAY")
            baseKey !in hiddenTitles && (allowRawTitles || key in captions || baseKey in captions)
        }
        return GrowthBusinessSection(title, rows.mapIndexed { index, row ->
            val fields = prepared[index]
            val name = visibleTitles.firstNotNullOfOrNull { displayValue(row, it).takeIf(String::isNotBlank) }
                ?: fields.firstOrNull { it.first !in constant && it.first !in setOf("XH", "XSBH") }?.third ?: title
            GrowthBusinessItem(name, fields.map { it.second to it.third }, row)
        }, empty)
    }

    private fun displayValue(row: JsonObject, key: String): String =
        if (key.endsWith("_DISPLAY")) row.text(key) else row.text("${key}_DISPLAY").ifBlank { row.text(key) }

    val tabs: List<String> get() = when (type) {
        GrowthBusinessType.SCHOLARSHIP, GrowthBusinessType.GRANT, GrowthBusinessType.HONOR, GrowthBusinessType.HARDSHIP -> listOf("可申请项目", "申请记录")
        GrowthBusinessType.PROFILE -> listOf("基本信息", "家庭成员", "教育经历")
        GrowthBusinessType.JOB -> listOf("在岗情况", "可申请岗位", "申请记录")
        GrowthBusinessType.POVERTY -> listOf("申请设置", "认定记录")
        GrowthBusinessType.COUNSELING -> listOf("我的预约", "咨询安排", "预约说明")
        GrowthBusinessType.MENTOR -> listOf("我的导师", "可选导师", "申请记录")
        else -> listOf(type.title)
    }
    suspend fun probe(): Boolean = runCatching {
        val params = if (type.metadataProbe) mapOf("*json" to "1") else if (type == GrowthBusinessType.GREEN)
            commonParams("T_YX_LSTD_SZ", "DATAMODEL", empty) else if (type == GrowthBusinessType.ARCHIVE)
            mapOf("data" to buildJsonObject { put("XSBH", ownStudent(reauth = false)); put("PAGENUMBER", 1) }.toString())
            else if (type == GrowthBusinessType.PROFILE) mapOf("requestParamStr" to buildJsonObject { put("XSBH", ownStudent(reauth = false)) }.toString())
            else if (type == GrowthBusinessType.POVERTY) mapOf("requestParamStr" to "{}")
            else mapOf("data" to "{}")
        val root = request(type.probe, params, reauth = false)
        if (type.metadataProbe) root["models"] is JsonArray else root.text("code") == "0" || root.text("resultCode") == "00000" || root.text("returnCode") == "#E000000000000"
    }.getOrElse { if (it is kotlinx.coroutines.CancellationException) throw it; if (it is IOException && it !is AuthExpiredException) throw it; false }

    suspend fun load(tab: String = tabs.first(), page: Int = 1): GrowthBusinessPage {
        require(page > 0 && tab in tabs)
        return when (type) {
            GrowthBusinessType.SCHOLARSHIP, GrowthBusinessType.GRANT, GrowthBusinessType.HONOR -> awards(tab, page)
            GrowthBusinessType.HARDSHIP -> {
                val model = if (tab == "申请记录") "cxxsysqknbzjl" else "xsdcxknbzxx"
                val captions = metadata("apply", model)
                val (rows, more) = table("apply", model, page, if (tab == "申请记录") mapOf("XSBH" to ownStudent(), "querySetting" to "[]") else mapOf("TJ1" to "1", "TJ2" to "1", "TJ3" to "1", "FHTJ" to ""))
                GrowthBusinessPage(listOf(section(tab, rows, captions)), more)
            }
            GrowthBusinessType.PROFILE -> {
                if (tab == "教育经历") {
                    val data = wrapped("modules/ekdz/getJyjlInfo.do", buildJsonObject { put("XSBH", ownStudent()) })
                    return GrowthBusinessPage(listOf(section(tab, if (data is JsonObject) listOf(data) else array(data),
                        mapOf("JDXX" to "就读学校", "JDXL" to "就读学历", "KSNY" to "开始年月", "JSNY" to "结束年月", "ZMR" to "证明人"))))
                }
                val (path, captions) = when (tab) {
                    "家庭成员" -> "modules/infoStudent/getStuFamilyInfo.do" to metadata("wdxx", "sqsz_cxxsjtcybd")
                    else -> "modules/infoStudent/getStuBaseInfo.do" to metadata("wdxx", "bjxsjbxxbd")
                }
                val data = wrapped(path, buildJsonObject { put("XSBH", ownStudent()) })
                GrowthBusinessPage(listOf(section(tab, if (data is JsonObject) listOf(data) else array(data), captions)))
            }
            GrowthBusinessType.POVERTY -> {
                val data = wrapped(if (tab == "认定记录") "modules/poorApply/getAllPoorHistory.do" else "modules/poorApply/getPoorSet.do")
                GrowthBusinessPage(listOf(section(tab, if (data is JsonObject) listOf(data) else array(data))))
            }
            GrowthBusinessType.JOB -> jobs(tab, page)
            GrowthBusinessType.GREEN -> green()
            GrowthBusinessType.LOAN -> {
                val data = obj(wrapped("modules/loanStudent/getLoanApply.do"))
                val policy = obj(wrapped("modules/loanStudent/getStuApplyInfo.do"))
                val entries = GrowthLoanKind.entries.filter { when (it) { GrowthLoanKind.CAMPUS -> policy.flag("SHOWXYDDK"); GrowthLoanKind.INTENTION -> policy.flag("SHOWDKYX"); GrowthLoanKind.ORIGIN -> true } }.map { kind -> buildJsonObject { put("TITLE", kind.title); put("_loanKind", kind.name) } }
                GrowthBusinessPage(listOf(section("贷款办理", entries)) + data.mapNotNull { (key, value) -> if (value is JsonArray && key != "SHLC") section(if (key == "HDDK") "获得贷款" else "贷款记录", array(value)) else null })
            }
            GrowthBusinessType.FUNDS -> {
                val captions = metadata("ffjl", "cxffjlbg")
                val (rows, more) = table("ffjl", "cxffjlbg", page)
                val settings = array(wrapped("zzffcxController/getSetInfo.do"))
                val settingsModel = if (settings.isEmpty()) null else optionalMetadata("ffjl", "cxzzffglbd")
                val settingsSection = if (settingsModel == null) section("发放说明", settings) else section("发放说明", settings, settingsModel, preserveLegacy = true)
                GrowthBusinessPage(listOf(section("发放记录", rows, captions), settingsSection), more)
            }
            GrowthBusinessType.EXAM -> GrowthBusinessPage(listOf(section("考试与练习", array(wrapped("zxks/getXsAvaliablePaper.do")), mapOf("WJMC" to "考试名称"))))
            GrowthBusinessType.SURVEY -> {
                val captions = metadata("wjlb", "cxwjlbkp")
                val (rows, more) = table("wjlb", "cxwjlbkp", page)
                GrowthBusinessPage(listOf(section("我的问卷", rows, captions)), more)
            }
            GrowthBusinessType.COUNSELOR -> {
                val info = obj(wrapped("Fdykhxspf/getXspfInfo.do"))
                val term = info["XNXQ"] as? JsonObject
                if (term == null || term.text("DQXN").isBlank()) GrowthBusinessPage(listOf(section("待评价辅导员", emptyList(), empty = "学校当前没有开放评价周期")))
                else {
                    val captions = metadata("xspf", "hqxspfkp")
                    val root = request("modules/xspf/hqxspfkp.do", mapOf("XN" to term.text("DQXN"), "XQ" to term.text("DQXQ")))
                    GrowthBusinessPage(listOf(section("待评价辅导员", growthRows(root), captions)))
                }
            }
            GrowthBusinessType.COUNSELING -> {
                val path = when (tab) { "我的预约" -> "getZxyyList"; "咨询安排" -> "getTeacherArrange"; else -> "getSettingMap" }
                val data = wrapped("wdyyController/$path.do")
                GrowthBusinessPage(listOf(section(tab, if (data is JsonObject) listOf(data) else array(data))))
            }
            GrowthBusinessType.PSYCHOMETRIC -> GrowthBusinessPage(listOf(section("开放测评", array(wrapped("modules/stuSurveyTest/getOpenPcList.do")))))
            GrowthBusinessType.FOOTPRINT -> {
                val cards = array(wrapped("xssjcj/getXssjcjCards.do"))
                GrowthBusinessPage(cards.map { row -> section(row.text("NRFLMC").ifBlank { "成长印记" }, array(row["items"] ?: JsonArray(emptyList()))) })
            }
            GrowthBusinessType.MENTOR -> mentors(tab, page)
            GrowthBusinessType.CREDIT -> {
                val plan = obj(wrapped("studentPub/getCurFa.do"))
                val id = plan.text("FADM"); require(id.isNotBlank()) { "学校未返回当前培养方案" }
                val info = obj(wrapped("studentPub/getCourseInfo.do", buildJsonObject { put("FADM", id) }))
                val courses = array(info["KCLIST"])
                GrowthBusinessPage(listOf(section("培养方案", listOf(plan)), section("总体情况", listOfNotNull(info["ZTQK"] as? JsonObject)), section("课程完成情况", courses)))
            }
            GrowthBusinessType.ARCHIVE -> {
                // 原站本人档案页从 index 注入 xsbh，不能使用跨服务或本地缓存的另一身份。
                val student = ownStudent()
                val rows = array(wrapped("czda/getBaseInfo.do", buildJsonObject { put("XSBH", student); put("PAGENUMBER", page) }))
                val modules = listOf(
                    Triple("xsrzList", "学生任职", mapOf("XSZZ" to "组织名称", "ZW" to "职务", "YL1" to "加入时间", "YL2" to "离职时间")),
                    Triple("xmjsList", "项目竞赛", mapOf("BY11" to "获奖项目", "BY12" to "项目名称", "BY13" to "参与情况", "BY15" to "获奖等级")),
                    Triple("jxjList", "奖学金", mapOf("JXJMC" to "奖学金名称", "JXJDJ" to "奖学金等级", "PDXN_DISPLAY" to "评定学年")),
                    Triple("grrychList", "个人荣誉称号", mapOf("RYCHMC" to "荣誉名称", "PDXN_DISPLAY" to "评定学年")),
                    Triple("zszlList", "行业证书及专利", mapOf("ZLMC" to "专利名称", "YL1_DISPLAY" to "类别", "ZLBH" to "授权号", "HDSJ" to "获批时间")),
                    Triple("xslwList", "学生论文", mapOf("LWTM" to "论文名称", "FBQK" to "发表期刊", "FBRQ" to "发表时间", "YL1" to "收录情况")),
                    Triple("sxzzllxxList", "思想政治理论学习", mapOf("KSYF" to "时间", "HDMC" to "学习内容", "SC" to "时长")),
                    Triple("djxgsjhdList", "党建相关活动及实践", mapOf("KSYF" to "时间", "HDMC" to "学习内容", "SC" to "时长")),
                    Triple("zyfwList", "志愿服务", mapOf("KSYF" to "时间", "HDMC" to "服务内容", "SC" to "时长")),
                    Triple("qtjcbxList", "其他杰出表现", mapOf("BY1" to "作品名称", "BY2" to "类别", "BY3" to "发布时间", "BY4" to "发布场合", "BY5" to "主办单位")),
                    Triple("synlList", "素养能力", mapOf("MC" to "能力项目", "JFZ" to "积分值", "FZ" to "分值")))
                val sections = rows.flatMap { row -> listOf(section("成长档案", listOf(row))) + modules
                    .mapNotNull { (key, name, captions) -> (row[key] as? JsonArray)?.let { section(name, array(it), captions) } } }
                GrowthBusinessPage(sections)
            }
            GrowthBusinessType.CLASSROOM -> {
                val captions = metadata("wdkc", "cxwdkckp")
                val (rows, more) = table("wdkc", "cxwdkckp", page)
                GrowthBusinessPage(listOf(section("我的课程", rows, captions)), more)
            }
        }
    }
    private suspend fun awards(tab: String, page: Int): GrowthBusinessPage {
        val scholarship = type == GrowthBusinessType.SCHOLARSHIP
        val honor = type == GrowthBusinessType.HONOR
        val history = if (scholarship) "cxxsysqjxjjl" else if (honor) "cxxsysqrychjl" else "cxxsysqzxjjl"
        if (tab == "申请记录") {
            val captions = metadata("apply", history)
            val (rows, more) = table("apply", history, page, mapOf("XSBH" to ownStudent()))
            return GrowthBusinessPage(listOf(section(tab, rows, captions)), more)
        }
        val captions = metadata("apply", if (honor) "cxksqrych" else "xsdcxjzxx")
        val data = obj(wrapped("modules/${if (scholarship) "scholarShipApply" else "studentApply"}/getJxsqInfo.do", buildJsonObject {
            put("TJLX", "1"); put("FHTJ", ""); put("querySetting", "[]"); put("PAGENUM", page); put("PAGESIZE", 20)
        }))
        val rows = array(data["DATAS"])
        return GrowthBusinessPage(listOf(section(tab, rows, captions)), data["total"].growthText().toIntOrNull()?.let { page * 20 < it } ?: (rows.size == 20))
    }
    private suspend fun jobs(tab: String, page: Int): GrowthBusinessPage {
        if (tab == "可申请岗位") {
            val check = wrapped("modules/qgzx/studentApplyJob/checkStudentApplyProcess.do") as? JsonObject
                ?: return GrowthBusinessPage(listOf(section(tab, emptyList(), empty = "当前没有可申请的勤工助学岗位")))
            val captions = metadata("wdqgzx", "ksqdgwcardsfy")
            val params = mapOf("SFKSQ" to check.text("SFKSQ"), "SSYXDM" to check.text("SSYXDM"), "XSLXDM" to check.text("XSLXDM"),
                "SSSY" to check.text("SYDM"), "XSNJ" to check.text("XZNJ")) + if (check.text("XQMC").isNotBlank()) mapOf("XQMC" to check.text("XQDM")) else emptyMap()
            val (rows, more) = table("wdqgzx", "ksqdgwcardsfy", page, params)
            return GrowthBusinessPage(listOf(section(tab, rows, captions)), more)
        }
        val data = obj(wrapped("modules/qgzx/studentApplyJob/${if (tab == "申请记录") "queryStudentApplyRecord" else "queryStudentJobs"}.do"))
        val current = data["DQXNSG"] as? JsonObject
        return GrowthBusinessPage(listOf(section("当前学年", current?.get("SGXX")?.let(::array).orEmpty()),
            section("历史记录", data["LSXNSG"]?.let(::array).orEmpty())))
    }
    private suspend fun mentors(tab: String, page: Int): GrowthBusinessPage {
        if (tab == "可选导师") {
            val captions = metadata("wdds", "cxxssqdskpdz")
            val (rows, more) = table("wdds", "cxxssqdskpdz", page)
            return GrowthBusinessPage(listOf(section(tab, rows, captions)), more)
        }
        if (tab == "申请记录") return GrowthBusinessPage(listOf(section(tab, array(wrapped("myTeacher/getApplyTeacherRecords.do")))))
        val data = obj(wrapped("myTeacher/getMyTeacherData.do"))
        return GrowthBusinessPage(listOf(section("当前导师", array(data["DQDS_LIST"])), section("历史导师", array(data["LSDS_LIST"]))))
    }
    private fun commonParams(action: String, kind: String, data: JsonObject) = mapOf("requestParams" to data.toString(), "actionType" to kind, "actionName" to action, "dataModelAction" to "QUERY")
    internal suspend fun common(action: String, kind: String, data: JsonObject = empty): List<JsonObject> {
        val root = request("commoncall/callQuery/$action-$kind-QUERY.do", commonParams(action, kind, data))
        require(root.text("resultCode") == "00000") { "学校未确认绿色通道查询结果" }
        return array(root["data"])
    }
    private suspend fun green(): GrowthBusinessPage {
        val api = GrowthGreenApi(this); val year = api.year()
        val records = api.history()
        val next = if (records.any { it.text("SHZT") !in setOf("", "0", "99") }) api.nextState() else ""
        val entries = if (records.any { it.text("HJXN") == year }) emptyList() else listOf(buildJsonObject { put("TITLE", "申请绿色通道"); put("HJXN", year); put("_greenEntry", "1") })
        return GrowthBusinessPage(listOf(section("申请设置", common("T_YX_LSTD_SZ", "DATAMODEL")), section("绿色通道办理", entries + records.map { JsonObject(it + mapOf("_greenEntry" to JsonPrimitive("1"), "_canWithdraw" to JsonPrimitive(next.isNotBlank() && it.text("SHZT") == next))) })))
    }
    fun actions(tab: String, item: GrowthBusinessItem): List<GrowthBusinessAction> = when {
        type == GrowthBusinessType.MENTOR && tab == "可选导师" && item.raw.text("RZDM").isNotBlank() && item.raw.text("MXZT") != "1" -> listOf(GrowthBusinessAction.APPLY_MENTOR)
        type == GrowthBusinessType.MENTOR && tab == "申请记录" && item.raw.text("WID").isNotBlank() && item.raw.text("SHZT") == "0" -> listOf(GrowthBusinessAction.RECALL_MENTOR)
        type == GrowthBusinessType.FUNDS && item.raw.text("FFZT") == "2" && item.raw.text("SFCL") !in setOf("1", "2") && item.raw.text("WID").isNotBlank() -> listOf(GrowthBusinessAction.FUNDS_HANDLED)
        type == GrowthBusinessType.GREEN && item.raw.flag("_canWithdraw") -> listOf(GrowthBusinessAction.GREEN_WITHDRAW)
        else -> emptyList()
    }
    suspend fun perform(action: GrowthBusinessAction, tab: String, item: GrowthBusinessItem) {
        require(action in actions(tab, item)) { "该条目当前不可执行此操作" }
        if (action == GrowthBusinessAction.GREEN_WITHDRAW) { GrowthGreenApi(this).withdraw(item); return }
        val (path, data) = when (action) {
            GrowthBusinessAction.APPLY_MENTOR -> "myTeacher/applyTeacher.do" to buildJsonObject { put("RZDM", item.raw.text("RZDM")) }
            GrowthBusinessAction.RECALL_MENTOR -> "myTeacher/recallApplyTeacher.do" to buildJsonObject { put("WID", item.raw.text("WID")) }
            GrowthBusinessAction.FUNDS_HANDLED -> "zzffcxController/updateZzffxxInfo.do" to buildJsonObject { put("WID", item.raw.text("WID")); put("SFCL", "2") }
            GrowthBusinessAction.GREEN_WITHDRAW -> error("绿色通道使用独立审核流程")
        }
        val root = request(path, mapOf("data" to data.toString()), write = true)
        if (root.text("code") != "0") throw IOException("学校未确认办理结果，请刷新记录核实")
    }
    internal suspend fun ownStudent(reauth: Boolean = true): String = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(type.index).build()
        (if (reauth) site.executeWithReAuth(req, followRedirects = false) else site.client.newBuilder().followRedirects(false).followSslRedirects(false).build().newCall(req).execute()).use {
            val page = it.body.string()
            if (site.isAuthFailureResponse(it, page.take(4096))) throw AuthExpiredException(type.title)
            if (!it.isSuccessful) throw IOException("成长档案首页读取失败")
            val metaText = Regex("""(?:var\s+|window\.)?pageMeta\s*=\s*(\{.*?\})\s*;""", RegexOption.DOT_MATCHES_ALL).find(page)?.groupValues?.get(1)
            val meta = metaText?.let { text -> runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() }
            val params = meta?.get("params") as? JsonObject
            (params?.get("USERID").growthText().ifBlank { params?.get("userId").growthText() }
                .ifBlank { Regex("""(?:window\.)?xsbh\s*=\s*["']([^"']+)["']""").find(page)?.groupValues?.get(1).orEmpty() })
                .takeIf { value -> value.isNotBlank() && value != "guest" && value.matches(Regex("[A-Za-z0-9_-]+")) }
                ?: throw IOException("学校未返回本人业务身份")
        }
    }
}
