package com.xjtu.toolbox.agent

import com.xjtu.toolbox.util.DailyCounters
import com.xjtu.toolbox.util.JournalClock
import kotlinx.datetime.LocalDate

/**
 * 和小岱的交互次数，按账号分开记，给学期总结用。
 * 项：`msg` 发消息、`chat` 开新对话、`tool:<名>` 调工具、`hour:<0–23>` 发消息时的钟点。
 */
object AgentUsage {
    private val counters = DailyCounters("agent_usage", perAccount = true, mixedBefore = false)

    fun message(newChat: Boolean) {
        counters.add("msg")
        if (newChat) counters.add("chat")
        counters.add("hour:${JournalClock.now().hour}")
    }

    fun tool(name: String) = counters.add("tool:$name")

    fun between(from: LocalDate, to: LocalDate) = counters.between(from, to)
}
