package com.xjtu.toolbox.growth

import com.xjtu.toolbox.auth.AuthExpiredException
import com.xjtu.toolbox.auth.SiteSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.time.*

const val GROWTH_SPACE_BASE = "https://tuanwei.xjtu.edu.cn/apply/"
private val spaceZone = ZoneId.of("Asia/Shanghai")

data class GrowthSpacePlace(val id: Int, val title: String)
data class GrowthSpaceResource(val id: Int, val place: Int, val title: String, val device: Boolean,
    val startHour: Int, val endHour: Int, val capacity: Int, val minimum: Int, val notice: String)
data class GrowthSpaceReservation(val id: Int, val resource: Int, val activity: String, val organization: String,
    val scale: String, val phone: String, val start: String, val end: String, val status: Int, val reason: String)
data class GrowthSpaceSlot(val start: LocalDateTime, val end: LocalDateTime)
data class GrowthSpacePage(val rows: List<GrowthSpaceReservation>, val total: Int)
data class GrowthSpaceDraft(val resource: Int, val activity: String, val organization: String, val scale: String,
    val phone: String, val date: String, val start: String, val end: String, val id: Int? = null) {
    fun times(): Pair<ZonedDateTime, ZonedDateTime> {
        val day = runCatching { LocalDate.parse(date) }.getOrElse { throw IllegalArgumentException("请选择有效日期") }
        fun time(text: String) = runCatching { LocalTime.parse(text) }.getOrElse { throw IllegalArgumentException("请按 HH:mm 填写时间") }
        val from = day.atTime(time(start)).atZone(spaceZone)
        val to = if (end == "24:00") day.plusDays(1).atStartOfDay(spaceZone) else day.atTime(time(end)).atZone(spaceZone)
        return from to to
    }
    fun validate(resource: GrowthSpaceResource, board: List<GrowthSpaceSlot>, now: Instant = Instant.now()) {
        require(this.resource == resource.id) { "申请资源已变化，请重新选择" }
        require(activity.isNotBlank() && activity.length <= 300) { "活动名称须在 1 至 300 字之间" }
        require(organization.isNotBlank() && organization.length <= 300) { "申请组织须在 1 至 300 字之间" }
        require(phone.matches(Regex("1\\d{10}"))) { "请填写有效的 11 位手机号" }
        val count = scale.toIntOrNull()
        require(count != null && count > 0) { "活动人数须为正整数" }
        val (from, to) = times()
        require(from.toInstant().isAfter(now) && to.isAfter(from)) { "开始时间须晚于当前时间，结束时间须晚于开始时间" }
        val opening = from.toLocalDate().atTime(resource.startHour.coerceIn(0, 23), 0).atZone(spaceZone)
        val closing = if (resource.endHour == 24) from.toLocalDate().plusDays(1).atStartOfDay(spaceZone) else from.toLocalDate().atTime(resource.endHour.coerceIn(0, 23), 0).atZone(spaceZone)
        require(resource.startHour in 0..23 && resource.endHour in 1..24 && from >= opening && to <= closing) { "请选择资源开放时间内的时段" }
        require(board.none { from.toLocalDateTime() < it.end && to.toLocalDateTime() > it.start }) { "所选时段已被占用，请刷新后重新选择" }
    }
}

/** 团委公共资源系统的 REST 接口，与 EMAP 会话和 JSON 包装协议分别处理。 */
class GrowthSpaceApi(private val site: SiteSession) {
    private suspend fun request(path: String, method: String = "GET", data: JsonObject? = null): JsonElement? = withContext(Dispatchers.IO) {
        val url = GROWTH_SPACE_BASE.toHttpUrl().resolve("api/v4/$path") ?: error("无效资源接口")
        require(url.host == "tuanwei.xjtu.edu.cn" && url.encodedPath.startsWith("/apply/api/v4/"))
        val builder = Request.Builder().url(url).header("Referer", GROWTH_SPACE_BASE).header("Accept", "application/json")
        if (method != "GET") builder.method(method,
            (if (method == "DELETE") "" else (data ?: JsonObject(emptyMap())).toString()).toRequestBody("application/json".toMediaType()).growthOneShot())
        val req = builder.build()
        val loginEpoch = site.loginEpoch
        val reply = if (method == "GET") site.executeWithReAuth(req, followRedirects = false) else site.client.newBuilder()
            .retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false).build().newCall(req).execute()
        reply.use {
            val text = it.body.string()
            if (it.code in setOf(401, 403) || site.isAuthFailureResponse(it, text.take(4096))) throw AuthExpiredException("公共空间申请", failedLoginEpoch = loginEpoch)
            if (!it.isSuccessful) throw IOException("公共资源服务返回 HTTP ${it.code}")
            val root = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: throw IOException("公共资源服务没有返回有效数据")
            if (root["success"].growthText() != "true") throw IOException(root["message"].growthText().ifBlank { "学校未确认操作结果" })
            root["data"]
        }
    }
    suspend fun places(): List<GrowthSpacePlace> = array(request("places")).map { GrowthSpacePlace(it.int("id"), it.text("place_name")) }
    suspend fun resources(): List<GrowthSpaceResource> = array(request("resources")).map {
        GrowthSpaceResource(it.int("id"), it.int("place_id"), it.text("resource_name"), it.int("device") == 1,
            it.int("start"), it.int("end"), it.int("capacity"), it.int("minimum"), it.text("other"))
    }
    suspend fun reservations(page: Int): GrowthSpacePage {
        require(page > 0)
        val data = request("apply?limit=20&page=$page") as? JsonObject ?: throw IOException("申请记录格式发生变化")
        return GrowthSpacePage(array(data["data"]).map { GrowthSpaceReservation(it.int("id"), it.int("resource_id"),
            it.text("activity"), it.text("organization"), it.text("apply_scale"), it.text("phone"), it.text("start_time"), it.text("end_time"),
            it.int("status"), it.text("reason")) }, data.int("total"))
    }
    suspend fun board(resource: Int, date: LocalDate): List<GrowthSpaceSlot> {
        require(resource > 0)
        val from = date.atStartOfDay(spaceZone).toEpochSecond()
        val to = date.plusDays(1).atStartOfDay(spaceZone).toEpochSecond() - 1
        return array(request("board?resource_id=$resource&start_time=$from&end_time=$to")).map {
            fun parse(key: String) = runCatching { LocalDateTime.parse(it.text(key).replace(' ', 'T')) }
                .getOrElse { throw IOException("学校返回了无法识别的占用时段") }
            GrowthSpaceSlot(parse("start_time"), parse("end_time"))
        }
    }
    /** 调用前由 UI 展示资源完整条款、申请内容并取得确认；不重试任何写入。 */
    suspend fun save(draft: GrowthSpaceDraft, resource: GrowthSpaceResource, acceptedNotice: Boolean, onWriteStarted: () -> Unit = {}) {
        require(acceptedNotice) { "请阅读并同意当前资源的使用要求" }
        // 编辑时 board 包含本记录，不用客户端剔除猜测；冲突最终由服务器校验。
        val board = if (draft.id == null) board(resource.id, LocalDate.parse(draft.date)) else emptyList()
        draft.validate(resource, board)
        val (from, to) = draft.times()
        onWriteStarted()
        request("apply", if (draft.id == null) "POST" else "PUT", buildJsonObject {
            if (draft.id == null) put("resource_id", draft.resource) else put("id", draft.id)
            put("activity", draft.activity); put("organization", draft.organization); put("apply_scale", draft.scale)
            put("phone", draft.phone); put("start_time", from.toEpochSecond()); put("end_time", to.toEpochSecond())
        })
    }
    suspend fun cancel(id: Int) { require(id > 0); request("apply/$id", "DELETE") }

    private fun array(value: JsonElement?): List<JsonObject> = (value as? JsonArray)?.map {
        it as? JsonObject ?: throw IOException("公共资源条目格式发生变化")
    } ?: throw IOException("公共资源列表格式发生变化")
    private fun JsonObject.int(key: String): Int = get(key).growthText().toIntOrNull() ?: throw IOException("公共资源数据缺少 $key")
}
