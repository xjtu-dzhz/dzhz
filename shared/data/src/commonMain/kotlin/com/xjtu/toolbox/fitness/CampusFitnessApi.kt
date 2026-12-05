package com.xjtu.toolbox.fitness

import kotlinx.serialization.json.*
import org.jsoup.Jsoup
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Verified against the public notice, apply, item and graduation pages; no local score estimates. */
internal class CampusFitnessApi(private val transport: CampusSportsTransport) {
    private suspend fun read(path: String, vararg fields: Pair<String, String>, legacy: Boolean = true) =
        transport.request(path, fields.toMap(), legacy, false)

    suspend fun modules(): List<SportsFitnessModule> =
        read("Discover/getSubModuleV330", "module_id" to "141", legacy = false).sportsList().map {
            SportsFitnessModule(it.sportsText("module_id"), it.sportsText("module_name"),
                it.sportsText("module_url"), sportsPlainText(it.sportsText("msg")))
        }

    suspend fun notices(page: Int): List<SportsFitnessRecord> =
        read("News/getSchoolNoticeList", "page" to page.toString(), "notice_type" to "1", "type" to "1")
            .sportsList().map { SportsFitnessRecord(it.sportsText("id"), sportsPlainText(it.sportsText("title")), it.sportsText("create_time")) }

    suspend fun notice(id: String): SportsFitnessDocument {
        require(id.isNotBlank())
        val data = read("News/getSchoolNoticeDetail", "id" to id).sportsObject()
        val content = data.sportsText("content")
        val page = "${FitnessProtocol.ORIGIN}/bdlp_h5_fitness_test/view/main/notice/notice-detail.html".toHttpUrl()
        val html = Jsoup.parse(content, page.toString())
        val links = if (data.sportsText("content_type") == "2" || data.sportsText("content_preview") == "1") {
            listOfNotNull(page.resolve(content)?.toString())
        } else html.select("a[href], img[src]").map { it.absUrl(if (it.tagName() == "a") "href" else "src") }
        return SportsFitnessDocument(
            SportsInformation(data.sportsText("title"), listOf(
                SportsField("发布时间", data.sportsText("create_time")),
                SportsField("正文", sportsPlainText(content)),
            )), links.filter { it.toHttpUrlOrNull()?.let { url -> url.isHttps && url.username.isEmpty() && url.password.isEmpty() } == true }.distinct(),
        )
    }

    suspend fun graduation(): SportsInformation {
        // This endpoint uses result/msg, unlike the usual status/info envelope.
        val root = read("fitness/getGraduationScore").sportsObject()
        check(root.sportsText("result") in setOf("1", "true")) { root.sportsText("msg").ifBlank { "学校暂未返回毕业分数" } }
        val data = root["data"]?.sportsObject() ?: throw CampusSportsFailure("学校未返回毕业分数")
        val defs = listOf("scoreTotal" to "毕业分数", "scoreGrade" to "毕业等级") +
            if (data.sportsText("allScore") in setOf("1", "true")) listOf(
                "score1" to "大一分数", "score2" to "大二分数", "score3" to "大三分数", "score4" to "大四分数",
            ) else emptyList()
        return SportsInformation("毕业分数", sportsFields(data, defs))
    }

    suspend fun qrCode(): String {
        val data = read("WpLogin/UserInfo", legacy = false).sportsObject()
        // pages_mine/ewm renders studentNum, rather than qrcode_info.
        return data.sportsText("number").ifBlank { data.sportsText("student_num") }
            .ifBlank { throw CampusSportsFailure("学校暂未返回学号，无法生成体测二维码。") }
    }

    suspend fun form(): SportsExemptionForm {
        // Keep sibling policy fields (freeType/miance/hideBmi), which the generic data unwrap would lose.
        val root = read("Free/getYear").sportsObject()
        val year = (root["data"] as? JsonPrimitive)?.content.orEmpty()
        check(year.isNotBlank()) { "学校未返回可申请学年" }
        return SportsExemptionForm(year, root.sportsText("freeType") == "2", root.sportsText("miance") != "0",
            root.sportsText("hideBmi") in setOf("1", "true"))
    }

    suspend fun exemptions(): List<SportsFitnessRecord> =
        read("Free/getFreeRecord").sportsList().map {
            SportsFitnessRecord(it.sportsText("free_id"), "${it.sportsText("year_num")}年", sportsPlainText(it.sportsText("type")))
        }

    suspend fun exemption(id: String): SportsExemptionDetail {
        require(id.isNotBlank())
        val data = read("Free/getFreeRecordDetail", "free_id" to id).sportsObject()
        val links = (data["photo"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.sportsText("photo_url") }
        return SportsExemptionDetail(SportsFitnessDocument(SportsInformation("申请详情", sportsFields(data, listOf(
            "year_num" to "学年", "free_type" to "申请类型", "describe" to "申请原因", "free_time" to "申请时间",
            "deal_time" to "审核时间", "reason" to "备注", "type1" to "院系初审", "type2" to "学校终审",
        ))), links), data.sportsText("showCancel") in setOf("1", "true"))
    }

    suspend fun submit(form: SportsExemptionForm, value: SportsExemptionSubmission) {
        check(form == form()) { "申请学年或条件已变化，请刷新后重新填写。" }
        require(!value.deferred || form.allowDeferred) { "学校未开放缓测申请" }
        require(value.reason.isNotBlank()) { "请填写申请原因" }
        require(value.items.isNotEmpty() && value.items.all { it in 1..7 }) { "请选择申请项目" }
        val permitted = (1..7).filter { !form.hideBmi || it !in 1..2 }.toSet()
        require(if (form.wholeTest) value.items == (1..7).toSet() else permitted.containsAll(value.items)) { "申请项目不符合学校要求" }
        require(value.photos.size <= 3 && value.photos.all { it.startsWith("data:image/jpeg;base64,") && it.length <= 3_000_000 })
        val fields = buildMap {
            put("free_type", if (value.deferred) "2" else "1")
            put("describe", value.reason.trim())
            put("item", value.items.sorted().joinToString(","))
            value.photos.forEachIndexed { index, photo -> put("photo[$index]", photo) }
        }
        transport.request("Free/setFree", fields, true, true)
    }

    suspend fun cancel(id: String) {
        check(exemption(id).canCancel) { "申请已不允许取消，请刷新查看审核状态。" }
        transport.request("Free/cancelFreeApply", mapOf("id" to id), true, true)
    }

    suspend fun item(year: String, item: Int): SportsInformation {
        require(year.isNotBlank() && item in 1..7)
        val data = read("Report/getItemDetails", "item_num" to item.toString(), "year_num" to year).sportsObject()
        val info = data["info"]?.sportsObject()
        val fields = info?.let { sportsFields(it, listOf("value_1" to "成绩", "value_2" to "体重", "grade" to "等级")) }.orEmpty()
        val history = (data["list"] as? JsonArray).orEmpty().map { element ->
            val row = element.sportsObject()
            SportsField(row.sportsText("exam_time"), listOf(row.sportsText("value_1"), row.sportsText("value_2")).filter(String::isNotBlank).joinToString(" / "))
        }
        return SportsInformation(FITNESS_ITEM_DEFS[item - 1].second, fields + history)
    }
}
