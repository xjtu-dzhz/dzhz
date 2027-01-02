package com.xjtu.toolbox.harmony

import com.xjtu.toolbox.notification.ExamReminderPlan
import com.xjtu.toolbox.schedule.ExamItem
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Pure-KMP planner for bounded exact-time HarmonyOS schedule proxy reminders.
 *
 * Notification IDs strictly stay within `0x810000..0x81000f`, disjoint from
 * plugins (`0x500000..0x6fffff`), local self-todo/study-seat (`0x700000..0x7fffff`),
 * and agent alarms (`0x800000..0x80ffff`).
 */
object ScheduleProxyReminderPlan {
    const val PROXY_BASE = 0x810000
    const val PROXY_MAX = 0x81000f
    const val MAX_PROXY_REMINDERS = 12
    const val HORIZON_MS = 72L * 3_600_000L
    const val MIN_LEAD_MS = 60_000L
    const val DEFAULT_CLICK_URI = "xjtu://schedule"
    private const val MAX_TITLE_LEN = 80
    private const val MAX_TEXT_LEN = 160
    private val CLICK_URI_PATTERN = Regex("^xjtu://[a-z_]{1,32}$")

    data class ScheduleProxyEvent(
        val triggerAtMs: Long,
        val title: String,
        val text: String,
        val key: String,
        val clickUri: String = DEFAULT_CLICK_URI,
    )

    data class PlannedProxyReminder(
        val id: Int,
        val key: String,
        val deadlineMs: Long,
        val title: String,
        val text: String,
        val clickUri: String,
    )

    fun planProxyReminders(
        events: List<ScheduleProxyEvent>,
        nowMs: Long,
    ): List<PlannedProxyReminder> {
        val minTrigger = nowMs + MIN_LEAD_MS
        val maxTrigger = nowMs + HORIZON_MS
        return events.asSequence()
            .filter { it.triggerAtMs in minTrigger..maxTrigger }
            .filter { it.title.isNotBlank() && it.clickUri.matches(CLICK_URI_PATTERN) }
            .sortedWith(compareBy<ScheduleProxyEvent> { it.triggerAtMs }.thenBy { it.key })
            .distinctBy { it.key }
            .take(MAX_PROXY_REMINDERS)
            .mapIndexed { index, event ->
                val id = PROXY_BASE + index
                check(id in PROXY_BASE..PROXY_MAX)
                PlannedProxyReminder(
                    id = id,
                    key = event.key,
                    deadlineMs = event.triggerAtMs,
                    title = event.title.trim().take(MAX_TITLE_LEN),
                    text = event.text.trim().take(MAX_TEXT_LEN),
                    clickUri = event.clickUri,
                )
            }
            .toList()
    }

    fun encodeProxyReminders(items: List<PlannedProxyReminder>): String = buildJsonArray {
        items.take(MAX_PROXY_REMINDERS).forEach { item ->
            addJsonObject {
                put("id", item.id)
                put("key", item.key)
                put("deadlineMs", item.deadlineMs)
                put("title", item.title.take(MAX_TITLE_LEN))
                put("text", item.text.take(MAX_TEXT_LEN))
                put("clickUri", item.clickUri)
            }
        }
    }.toString()

    /** 系统的答复是不是整份都收下了；名额不够、要重试、没发出去的都不算。 */
    fun acceptedAll(result: String): Boolean = runCatching {
        val reply = Json.parseToJsonElement(result).jsonObject
        reply["limited"]?.jsonPrimitive?.booleanOrNull == false && reply["retry"]?.jsonPrimitive?.booleanOrNull == false
    }.getOrDefault(false)

    /** 考试提醒，时刻和文字与其他端同一份。 */
    fun examEvents(exams: List<ExamItem>, nowMs: Long, digest: (String) -> String): List<ScheduleProxyEvent> {
        val window = (nowMs + MIN_LEAD_MS)..(nowMs + HORIZON_MS)
        val events = mutableListOf<ScheduleProxyEvent>()
        for (ring in ExamReminderPlan.rings(exams)) {
            if (ring.at !in window) continue
            val message = ExamReminderPlan.messageOn(exams, ring.date, ring.at) ?: continue
            val text = message.lines.ifEmpty { listOf(message.text) }.joinToString(" · ")
            val key = digest("sched-exam|${ring.date}|${ring.at}|${ring.keys.sorted()}|${message.title}|$text").lowercase()
            events.add(ScheduleProxyEvent(ring.at, message.title, text, key, DEFAULT_CLICK_URI))
        }

        return events
    }
}
