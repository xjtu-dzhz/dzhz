package com.xjtu.toolbox.harmony

import com.xjtu.toolbox.account.DEMO_ACCOUNT_ID
import com.xjtu.toolbox.nav.XjtuDeepLink
import com.xjtu.toolbox.nav.appRouteOf
import com.xjtu.toolbox.notification.TimedReminder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * 校车快发车、场馆快开始的提醒，和待办、占座并在同一份 `localReminderSync` 快照里交给系统，到点由系统弹出。
 * 每次都交整份，漏掉的那条会被系统撤掉，所以已经弹过、还没过时的要带着 `delivered` 一起交。
 */
internal object TimedReminderPlan {
    const val DELIVERED_KEY = "timed_reminders_delivered"
    private const val FIRST_ID = 0x700000
    private const val ID_MASK = 0xfffff

    class Batch(val payload: String, internal val slots: Map<Int, String>, internal val delivered: Set<String>)

    fun append(
        payloadJson: String,
        account: String?,
        items: List<TimedReminder>,
        deliveredKeys: Set<String>,
        digest: (String) -> String,
    ): Batch {
        val base = Json.parseToJsonElement(payloadJson.ifBlank { "[]" }).jsonArray
        val taken = base.mapNotNullTo(HashSet()) { it.jsonObject["id"]?.jsonPrimitive?.intOrNull }
        val slots = LinkedHashMap<Int, String>()
        val payload = buildJsonArray {
            base.forEach(::add)
            if (account != DEMO_ACCOUNT_ID) for (item in items) {
                val key = digest(Json.encodeToString(listOf("timed", account.orEmpty(), item.id, item.at.toString())))
                // 编号跟着内容走：按次序排的话，前一条过时后面的会换编号，还挂着的通知就被系统撤掉了
                var index = key.take(5).toInt(16)
                while (!taken.add(FIRST_ID + index)) index = (index + 1) and ID_MASK
                val id = FIRST_ID + index
                slots[id] = key
                addJsonObject {
                    put("id", id)
                    put("key", key)
                    put("deadlineMs", item.at)
                    put("title", item.title)
                    put("text", item.text)
                    put("clickUri", appRouteOf(item.route)?.let { XjtuDeepLink.linkFor(it) } ?: "xjtu://inbox")
                    put("delivered", key in deliveredKeys)
                }
            }
        }.toString()
        return Batch(payload, slots, deliveredKeys intersect slots.values.toSet())
    }

    /** 从回执里摘掉 [batch] 的那几条，剩下的交给待办和占座；弹过的有变化就用 [save] 记下。 */
    fun strip(resultJson: String, batch: Batch, save: (Set<String>) -> Unit): String {
        val root = Json.parseToJsonElement(resultJson).jsonObject
        val ids = root["delivered"]?.jsonArray ?: return resultJson
        val (timed, rest) = ids.partition { it.jsonPrimitive.intOrNull in batch.slots }
        val delivered = batch.delivered + timed.mapNotNull { batch.slots[it.jsonPrimitive.intOrNull] }
        if (delivered != batch.delivered) save(delivered)
        if (timed.isEmpty()) return resultJson
        return buildJsonObject {
            for ((key, value) in root) if (key != "delivered") put(key, value)
            put("delivered", buildJsonArray { rest.forEach(::add) })
        }.toString()
    }

    /** 下次要重交的时刻：到点要弹的，或者弹过之后过时要撤的。 */
    fun nextWakeMs(items: List<TimedReminder>, nowMs: Long): Long? =
        items.minOfOrNull { if (it.at > nowMs) it.at else it.until }
}
