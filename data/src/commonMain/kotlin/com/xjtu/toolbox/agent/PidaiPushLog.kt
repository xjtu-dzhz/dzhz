// l10n-ignore-file（会话正文里的日期）
package com.xjtu.toolbox.agent

import com.xjtu.toolbox.data.l10n.DataStrings
import com.xjtu.toolbox.util.AppJson
import com.xjtu.toolbox.util.campusClockText
import com.xjtu.toolbox.util.campusDateTimeOf
import com.xjtu.toolbox.util.weekdayZh
import kotlinx.coroutines.CancellationException
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.number
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.put

/** 把小岱推送全文追加到「推送记录」会话及其模型历史（#194）。 */
internal object PidaiPushLog {
    /** 推送种类，由任务 key 推出：早报、晚间预告、周报或用户交代的定时任务。 */
    private fun kindOf(key: String): String = when (key) {
        PidaiBriefRules.Kind.MORNING.key -> DataStrings.current.pidaiBriefLabelMorning
        PidaiBriefRules.Kind.EVENING.key -> DataStrings.current.pidaiBriefLabelEvening
        PidaiBriefRules.Kind.WEEKLY.key -> DataStrings.current.pidaiBriefLabelWeekly
        else -> DataStrings.current.pidaiBriefLabelTask
    }

    /** 气泡首行：标题，第二行日期时间与种类，记录多了也分得清是哪天哪一条。 */
    private fun header(title: String, kind: String, at: Long): String {
        val day = campusDateTimeOf(at).date
        return "**$title**\n\n_${day.month.number}月${day.day}日 ${weekdayZh(day.dayOfWeek.isoDayNumber)} ${campusClockText(at)} · ${kind}_"
    }

    /** @return 写进去了没有；点通知时按 [at] 定位。 */
    fun append(sessions: AgentSessionPersistence, key: String, title: String, body: String, at: Long): Boolean = try {
        // 后台模型输出里的 markdown 链接 / 图片拆掉，气泡里不出现可点的外链
        val content = "${header(title, kindOf(key), at)}\n\n${body.replace("](", "] (")}"
        sessions.update(AgentPushFocus.SESSION_ID, AgentPushFocus.SESSION_TITLE, lockTitle = true) { old ->
            val history = runCatching { AppJson.parseToJsonElement(old.llmHistory).jsonArray.toList() }.getOrDefault(emptyList()) +
                buildJsonObject {
                    put("role", "assistant")
                    put("content", content)
                }
            old.copy(
                messages = old.messages + StoredMessage(role = "assistant", content = content, timestamp = at),
                llmHistory = JsonArray(history).toString(),
            )
        }
        AgentPushFocus.notifyAppended()
        true
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        false
    }
}
