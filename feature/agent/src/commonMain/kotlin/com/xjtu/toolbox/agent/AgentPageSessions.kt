package com.xjtu.toolbox.agent

import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.platform.keyValueStore

/**
 * 再叫小岱时接哪段对话，按账号分开记：
 * - 点开小岱、按住说话：[resumable]，刚聊过的接着聊，不管在哪一页；
 * - 页面气泡里的提问：[recent]，这页上次那段 1 小时内还动过才接（模型端的提示词缓存还热着，也还记得刚才聊的）。
 */
object AgentPageSessions {
    private val store by lazy { keyValueStore("agent_page_sessions") }
    private const val FRESH_MS = 60 * 60 * 1000L
    private const val RESUME_MS = 10 * 60 * 1000L
    private const val CLOSED = "@closed"

    private fun key(page: String) = page + AccountContext.safeSuffix()

    /** [page] 上次那段对话的 id；没有、已删、或超过 1 小时没动过返回 null。 */
    internal fun recent(page: String, sessions: List<AgentSession>, now: Long): String? {
        val id = store.getString(key(page)) ?: return null
        return sessions.firstOrNull { it.id == id && now - it.updatedAt < FRESH_MS }?.id
    }

    internal fun remember(page: String, sessionId: String?) {
        if (sessionId != null) store.putString(key(page), sessionId)
    }

    /** 卡片收起时停在哪段对话；[sessionId] 为 null 是停在新对话上。 */
    internal fun closed(sessionId: String?, now: Long) = store.putString(key(CLOSED), "$now|${sessionId.orEmpty()}")

    /**
     * 刚聊过、该接着聊的那段：收起时停着的那段，收起后又有新消息的算有新消息的那段。
     * 离收起或最后一条消息（取晚的）超过 10 分钟就不接，返回 null。
     */
    fun resumable(sessions: List<AgentSession>, now: Long): String? {
        val latest = latest(sessions) ?: return null
        val record = store.getString(key(CLOSED))
        val closedAt = record?.substringBefore('|')?.toLongOrNull() ?: 0L
        val (id, at) = if (record != null && closedAt >= latest.updatedAt) record.substringAfter('|') to closedAt
            else latest.id to latest.updatedAt
        return id.takeIf { now - at < RESUME_MS && sessions.any { it.id == id && it.isChat } }
    }

    /** 最近聊过的一段。 */
    internal fun latest(sessions: List<AgentSession>): AgentSession? = sessions.filter { it.isChat }.maxByOrNull { it.updatedAt }

    /** 推送记录不能对话，空会话没东西可接。 */
    private val AgentSession.isChat: Boolean get() = id != AgentPushFocus.SESSION_ID && !empty
}
