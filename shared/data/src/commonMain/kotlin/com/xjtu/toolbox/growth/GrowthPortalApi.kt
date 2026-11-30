package com.xjtu.toolbox.growth

import com.xjtu.toolbox.auth.AuthExpiredException
import com.xjtu.toolbox.auth.SiteSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import java.io.IOException

data class GrowthApplication(val id: String, val title: String, val path: String, val starred: Boolean) {
    val launchUrl: String get() = "$GROWTH_PORTAL_BASE/modules/pubWork/appShow.do".toHttpUrl().newBuilder().addQueryParameter("id", id).build().toString()
    val serviceKey: String? get() = growthServiceKey(path)
}
data class GrowthApplicationGroup(val id: String, val title: String, val applications: List<GrowthApplication>)
/** 学校返回的分组属于当前用户的门户配置，不能用作 App 的通用服务分类。 */
data class GrowthDirectory(val personalGroups: List<GrowthApplicationGroup>, val favorites: List<GrowthApplication>, val common: List<GrowthApplication>) {
    val applications: List<GrowthApplication> get() =
        (personalGroups.flatMap { it.applications } + favorites + common).distinctBy { it.id }
    val categories: List<GrowthApplicationGroup> get() = GrowthServiceCategory.entries.mapNotNull { category ->
        applications.filter { growthServiceCategory(it.serviceKey) == category }.sortedWith(
            compareBy<GrowthApplication> { growthServiceOrder(it.serviceKey) }.thenBy { it.title }.thenBy { it.id },
        ).takeIf { it.isNotEmpty() }?.let { GrowthApplicationGroup(category.name, category.title, it) }
    }
}
data class GrowthAnnouncement(val id: String, val title: String, val link: String?, val external: Boolean)

/** Protocol verified against the portal's personal group responses and yyCard/head templates. */
class GrowthPortalApi(private val site: SiteSession) {
    private suspend fun request(path: String, values: JsonObject = buildJsonObject {}, write: Boolean = false): JsonElement? = withContext(Dispatchers.IO) {
        val req = Request.Builder().url("$GROWTH_PORTAL_BASE/$path")
            .header("Referer", GROWTH_PORTAL_INDEX).header("X-Requested-With", "XMLHttpRequest")
            .post(FormBody.Builder().add("data", values.toString()).build().let { if (write) it.growthOneShot() else it }).build()
        val response = if (write) site.client.newBuilder().retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false).build().newCall(req).execute()
            else site.executeWithReAuth(req, followRedirects = false)
        response.use { reply ->
            val text = reply.body.string()
            if (site.isAuthFailureResponse(reply, text.take(8192))) throw AuthExpiredException("成长支持")
            if (!reply.isSuccessful) throw IOException("成长支持返回 HTTP ${reply.code}")
            val root = runCatching { growthJson.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: throw IOException("学校未返回有效数据")
            if (root["loginURL"] != null) throw AuthExpiredException("成长支持")
            if (root["code"].growthText() != "0") throw IOException(root["msg"].growthText().ifBlank { "学校服务请求失败" })
            root["data"]
        }
    }

    private fun rows(data: JsonElement?): List<JsonObject> = (data as? JsonArray)?.map {
        it as? JsonObject ?: throw IOException("学校服务条目格式异常")
    } ?: throw IOException("学校服务目录格式发生变化")

    private fun applications(data: JsonElement?): List<GrowthApplication> = rows(data).map { row ->
        val id = row["YYID"].growthText()
        val title = row["YYMC"].growthText()
        require(id.isNotBlank() && title.isNotBlank()) { "学校服务缺少标识或名称" }
        GrowthApplication(id, title, row["FWDZ"].growthText(), row["SFSC"].growthText() == "1")
    }.distinctBy { it.id }

    suspend fun directory(): GrowthDirectory = coroutineScope {
        val groups = rows(request("modules/xszm/getFzxx.do")).distinctBy { it["FZDM"].growthText() }
            .filterNot { it["FZDM"].growthText() == "SCYY" }
        val favorites = async { applications(request("modules/xszm/getFxYy.do", buildJsonObject { put("FZDM", "SCYY") })) }
        val common = async { rows(request("modules/xszm/getCyfw.do")) }
        val loaded = groups.map { group -> async {
            val id = group["FZDM"].growthText()
            val title = group["FZMC"].growthText()
            require(id.isNotBlank() && title.isNotBlank()) { "学校个人分组缺少标识或名称" }
            GrowthApplicationGroup(id, title, applications(request("modules/xszm/getFxYy.do", buildJsonObject { put("FZDM", id) })))
        } }.map { it.await() }
        val favoriteApps = favorites.await()
        val catalog = loaded.flatMap { it.applications } + favoriteApps
        val commonApps = common.await().map { row ->
            catalog.firstOrNull { it.id == row["YYID"].growthText() ||
                (it.path == row["FWDZ"].growthText() && it.title == row["YYMC"].growthText()) }
                ?: applications(JsonArray(listOf(row))).single()
        }.distinctBy { it.id }
        GrowthDirectory(loaded, favoriteApps, commonApps)
    }

    suspend fun favorite(id: String, value: Boolean) {
        require(id.isNotBlank())
        request("modules/xszm/${if (value) "scyy" else "qxscyy"}.do", buildJsonObject { put("YYID", id) }, write = true)
    }

    suspend fun announcements(page: Int): List<GrowthAnnouncement> {
        require(page > 0)
        return rows(request("modules/tz/getTz.do", buildJsonObject { put("PAGENUM", page); put("PAGESIZE", 20) })).map { row ->
            val title = row["TITLE"].growthText()
            require(title.isNotBlank()) { "学校公告缺少标题" }
            GrowthAnnouncement(row["WID"].growthText(), title, growthMessageLink(row["PCURL"].growthText()), row["NRLX"].growthText() == "2")
        }
    }
}
