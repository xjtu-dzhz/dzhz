package com.xjtu.toolbox.growth

import com.xjtu.toolbox.auth.AuthExpiredException
import com.xjtu.toolbox.auth.SiteSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.FormBody
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.IOException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import com.xjtu.toolbox.util.CampusZoneId

const val GROWTH_PORTAL_BASE = "https://ss.xjtu.edu.cn/xsfw/sys/xggzptapp"
const val GROWTH_PORTAL_INDEX = "$GROWTH_PORTAL_BASE/*default/index.do?min=1"

data class GrowthMessage(val title: String, val content: String, val link: String?, val id: String = "", val time: Long = 0L)
data class GrowthMessagePage(val messages: List<GrowthMessage>, val hasMore: Boolean)

/** Only school links are opened; HTML/JavaScript supplied as message content is never executed. */
internal fun growthMessageLink(raw: String): String? {
    if (raw.isBlank()) return null
    val url = "$GROWTH_PORTAL_BASE/".toHttpUrl().resolve(raw.trim()) ?: return null
    return url.takeIf { it.scheme == "https" && it.host == "ss.xjtu.edu.cn" && it.port == 443 &&
        it.username.isEmpty() && it.password.isEmpty() && it.encodedPath.startsWith("/xsfw/") }?.toString()
}

class GrowthMessagesApi(private val site: SiteSession) {
    suspend fun messages(page: Int, pageSize: Int = 20): GrowthMessagePage = withContext(Dispatchers.IO) {
        require(page > 0 && pageSize in 1..100)
        val data = buildJsonObject { put("pageNumber", page); put("pageSize", pageSize) }
        val request = Request.Builder().url("$GROWTH_PORTAL_BASE/modules/pubWork/getMsgList.do")
            .header("Referer", GROWTH_PORTAL_INDEX).header("X-Requested-With", "XMLHttpRequest")
            .post(FormBody.Builder().add("data", data.toString()).build()).build()
        site.executeWithReAuth(request, followRedirects = false).use { response ->
            val body = response.body.string()
            if (site.isAuthFailureResponse(response, body.take(8192))) throw AuthExpiredException("成长支持消息")
            if (!response.isSuccessful) throw IOException("消息列表返回 HTTP ${response.code}")
            val root = runCatching { growthJson.parseToJsonElement(body) as? JsonObject }.getOrNull()
                ?: throw IOException("学校未返回有效消息数据")
            if (root["loginURL"] != null) throw AuthExpiredException("成长支持消息")
            if (root["code"].growthText() != "0") throw IOException(root["msg"].growthText().ifBlank { "读取消息失败" })
            val rows = root["data"] as? JsonArray ?: throw IOException("学校消息格式发生变化，请在原系统核实")
            val messages = rows.map { element ->
                val row = element as? JsonObject ?: throw IOException("学校消息条目格式异常")
                // 门户实际返回 WID、XXFSSJ/XXSJ（yyyy-MM-dd HH:mm:ss）；FSSJ 只有时分，不能单独作为时间。
                val timestamp = row["XXFSSJ"].growthText().ifBlank { row["XXSJ"].growthText() }
                val time = runCatching { LocalDateTime.parse(timestamp, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
                    .atZone(CampusZoneId).toInstant().toEpochMilli() }.getOrDefault(0L)
                GrowthMessage(row["XXZT"].growthText().ifBlank { "学校消息" }, row["XXNR"].growthText(),
                    growthMessageLink(row["PCURL"].growthText()), row["WID"].growthText(), time)
            }
            GrowthMessagePage(messages, rows.size >= pageSize)
        }
    }
}
