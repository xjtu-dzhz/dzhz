package com.xjtu.toolbox.core.net

import com.xjtu.toolbox.network.l10n.NetworkStrings
import com.xjtu.toolbox.notification.MergedNotificationPage
import com.xjtu.toolbox.notification.NoticeSource
import com.xjtu.toolbox.notification.Notification
import com.xjtu.toolbox.notification.NotificationPage
import com.xjtu.toolbox.notification.NotificationSource
import com.xjtu.toolbox.util.arr
import com.xjtu.toolbox.util.isObject
import com.xjtu.toolbox.util.safeBoolean
import com.xjtu.toolbox.util.safeString
import com.xjtu.toolbox.util.todayOnCampus
import io.ktor.client.HttpClient
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** 通知的网页端取数，走 `:server`（`docs/api-contract.md`）（Android 端走 `:app` 的 jsoup 爬虫）。 */
class CampusNoticeApi(
    private val client: HttpClient,
    private val baseUrl: String = "",
) : NoticeSource {

    override suspend fun page(source: NotificationSource, page: Int): NotificationPage {
        val data = getList(listOf(source), page)
        return NotificationPage(items = parseItems(data), hasMore = data["hasMore"].safeBoolean())
    }

    override suspend fun merged(sources: List<NotificationSource>, page: Int): MergedNotificationPage {
        if (sources.isEmpty()) return MergedNotificationPage(emptyList(), emptySet(), false)
        val data = getList(sources, page)
        // 没拉到的源，给的是来源代码
        val skipped = data.arr("skipped").orEmpty().mapNotNull { sourceOf(it.safeString()) }.toSet()
        val items = parseItems(data)
        val merged = MergedNotificationPage(
            items = items,
            skipped = skipped,
            hasMore = data["hasMore"].safeBoolean(),
        )
        val reached = data["reached"] as? JsonObject ?: return merged
        return merged.copy(
            reached = reached.entries.mapNotNull { (code, date) ->
                sourceOf(code)?.let { source -> runCatching { source to LocalDate.parse(date.safeString()) }.getOrNull() }
            }.toMap(),
        )
    }

    override suspend fun search(sources: List<NotificationSource>, keyword: String): MergedNotificationPage {
        if (sources.isEmpty()) return MergedNotificationPage(emptyList(), emptySet(), false)
        val data = client.serveData(
            NetworkStrings.current.noticeSiteSearch,
            baseUrl,
            "/api/notification/search",
            listOf(
                "sources" to sources.joinToString(",") { it.name },
                "keyword" to keyword,
            ),
        )
        return MergedNotificationPage(
            items = parseItems(data),
            skipped = data.arr("skipped").orEmpty().mapNotNull { sourceOf(it.safeString()) }.toSet(),
            hasMore = false,
        )
    }

    private suspend fun getList(sources: List<NotificationSource>, page: Int): JsonObject {
        return client.serveData(
            NetworkStrings.current.noticeLoad,
            baseUrl,
            "/api/notification/list",
            listOf(
                "sources" to sources.joinToString(",") { it.name },
                "page" to page.coerceAtLeast(1).toString(),
            ),
        )
    }

    private fun parseItems(data: JsonObject): List<Notification> =
        data.arr("items").orEmpty().mapNotNull { element ->
            if (!element.isObject) return@mapNotNull null
            val item = element.jsonObject
            val source = sourceOf(item["source"].safeString()) ?: return@mapNotNull null
            val title = item["title"].safeString().trim()
            val link = item["link"].safeString().trim()
            if (title.isEmpty() || link.isEmpty()) return@mapNotNull null
            val date = runCatching { LocalDate.parse(item["date"].safeString()) }.getOrNull()
            Notification(
                title = title,
                link = link,
                source = source,
                description = item["description"].safeString(),
                tags = item.arr("tags").orEmpty().map { it.safeString() }.filter { it.isNotBlank() },
                date = date ?: todayOnCampus(),
                dated = date != null && item["dated"]?.safeBoolean() ?: true,
            )
        }

    private fun sourceOf(code: String): NotificationSource? =
        NotificationSource.entries.firstOrNull { it.name == code.trim().uppercase() }
}
