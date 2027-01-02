package com.xjtu.toolbox.core.net

import com.xjtu.toolbox.network.l10n.NetworkStrings
import com.xjtu.toolbox.inbox.InboxItem
import com.xjtu.toolbox.inbox.InboxSource
import com.xjtu.toolbox.inbox.InboxStore
import com.xjtu.toolbox.util.arr
import com.xjtu.toolbox.util.isObject
import com.xjtu.toolbox.util.safeString
import io.ktor.client.HttpClient
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonObject
import kotlin.time.Clock
import kotlin.time.Instant

/** 消息收纳的网页端取数，走 `:server`（`docs/api-contract.md`）（Android 端走 `:shared:data` 的 `SchoolInbox`）。 */
class CampusInboxApi(
    private val client: HttpClient,
    private val baseUrl: String = "",
) : InboxSource {

    /** 与 `:shared:data` 的 `SchoolInbox.TTL_MS` 同一个值（30 分钟）。 */
    private val ttlMs: Long = 30L * 60 * 1000

    override suspend fun refresh(account: String?) {
        val data = client.serveData(NetworkStrings.current.inboxRefresh, baseUrl, "/api/inbox")
        val now = Clock.System.now().toEpochMilliseconds()
        // 各接口互不影响（失败的保留上次结果）
        runCatching { InboxStore.post(parseItems(data.arr("messages")), account) }
        runCatching {
            (data["todos"] as? JsonObject)?.forEach { (category, items) ->
                InboxStore.setTodos(category, parseItems(items as? JsonArray), account)
            }
        }
        InboxStore.setSchoolFetchedAt(now, account)
    }

    override fun isDue(account: String?, now: Long): Boolean =
        now - InboxStore.load(account).schoolFetchedAt >= ttlMs

    /** serve 的 `messages[]` / `todos[分类][]` 是同一份形状（见 `InboxItemDto` 的投影）。 */
    private fun parseItems(element: JsonArray?): List<InboxItem> =
        element.orEmpty().mapNotNull { itemElement ->
            if (!itemElement.isObject) return@mapNotNull null
            val item = itemElement.jsonObject
            val id = item["id"].safeString().trim()
            if (id.isEmpty()) return@mapNotNull null
            InboxItem(
                id = id,
                category = item["category"].safeString(),
                source = item["source"].safeString(),
                title = item["title"].safeString(),
                body = item["body"].safeString(),
                // 契约：时间一律 ISO-8601 带时区；`null` = 没有（这里落 0，模型上就是「没有」）
                time = isoEpochMs(item["time"].safeString()),
                route = item["route"].safeString().takeIf { it.isNotBlank() },
                expiresAt = isoEpochMs(item["expiresAt"].safeString()),
                doneTitle = item["doneTitle"].safeString(),
            )
        }

    /** `2026-10-09T23:52:00+08:00` → epoch 毫秒；空串/解不出就是 0（模型里「没有」的那个值）。 */
    private fun isoEpochMs(raw: String): Long =
        raw.takeIf { it.isNotBlank() }
            ?.let { runCatching { Instant.parse(it).toEpochMilliseconds() }.getOrNull() }
            ?: 0L
}
