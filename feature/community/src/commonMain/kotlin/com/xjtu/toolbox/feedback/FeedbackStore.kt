package com.xjtu.toolbox.feedback

import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.platform.AnonymousId
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.platform.secureRandomInt
import com.xjtu.toolbox.settings.SettingsStore
import com.xjtu.toolbox.util.AppJson
import com.xjtu.toolbox.util.AskPacing
import com.xjtu.toolbox.util.campusDateTimeOf
import com.xjtu.toolbox.util.todayOnCampus
import kotlin.time.Clock
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** 反馈的本地账本。 */
open class FeedbackStore(private val preferencesName: String, private val clock: Clock = Clock.System) {

    /** `by lazy`：Android 的 `keyValueStore` 要等 `initAndroidPlatform` 交进 `Context`。 */
    private val store by lazy { keyValueStore(preferencesName) }

    /** 匿名标识，用来把同一个人的多条反馈串起来，不含学号。 */
    fun anonId(): String = AnonymousId.get()

    /** 工单号：10 位大写十六进制。 */
    fun newTicket(): String = "T" + randomHex(10).uppercase()

    /**
     * 「我提过的」工单，最新在前。
     *
     * 版本评价不算工单（后台只确认已读、不回复），旧版本记在本地的那些（分类 `版本评价`）在这里滤掉；
     * 下一次 [addTicket] 重写账本时它们也就不再存。
     */
    fun tickets(): List<Ticket> {
        val raw = store.getString(K_TICKETS) ?: return emptyList()
        val arr = runCatching { AppJson.parseToJsonElement(raw).jsonArray }.getOrNull() ?: return emptyList()
        return arr.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            Ticket(
                id = o.text("id"),
                category = o.text("category"),
                content = o.text("content"),
                createdAt = o.text("at").toLongOrNull() ?: 0L,
            )
        }.filterNot { it.category.trim().startsWith(VERSION_RATING) }
            .sortedByDescending { it.createdAt }
    }

    /** 不设上限：这是用户查回复的唯一地方，删掉旧的等于把回复一起丢了。 */
    fun addTicket(ticket: Ticket) {
        fun Ticket.asJson() = buildJsonObject {
            put("id", id)
            put("category", category)
            put("content", content)
            put("at", createdAt)
        }
        val first = ticket.asJson()
        if (prependTicket?.invoke(preferencesName, ticket.id, first.toString()) == true) return
        val arr = buildJsonArray {
            add(first)
            tickets().forEach { add(it.asJson()) }
        }
        store.putString(K_TICKETS, arr.toString())
    }

    /** 发一条工单并记进账本，返回工单号；发不出去抛异常，不记。[sent] 是实际发出去的正文，比本机记的 [content] 多诊断信息。 */
    suspend fun send(source: FeedbackSource, category: String, content: String, sent: String = content, contact: String = ""): String {
        val ticket = newTicket()
        source.submit(ticket = ticket, category = category, content = sent, contact = contact, anonId = anonId())
        addTicket(Ticket(ticket, category, content, now()))
        return ticket
    }

    /**
     * 已读过的回复：存「工单号#回复内容的指纹」，回复内容变了（开发者补了一句）就重新算新回复。
     * 只有看过「我的反馈」页签才记已读。
     */
    fun unread(replies: Map<String, FeedbackReply>): Set<String> {
        val read = store.getStringSet(K_READ).orEmpty()
        return replies.filter { (id, r) -> readKey(id, r) !in read }.keys
    }

    fun markRead(replies: Map<String, FeedbackReply>) {
        if (replies.isEmpty()) return
        store.putStringSet(K_READ, store.getStringSet(K_READ).orEmpty() + replies.map { (id, r) -> readKey(id, r) })
    }

    private fun readKey(id: String, reply: FeedbackReply) = "$id#${reply.text.hashCode()}"

    /** 写了一半的反馈：退出页面不丢，发出去才清掉。 */
    var draft: String
        get() = store.getString(K_DRAFT).orEmpty()
        set(value) = store.putString(K_DRAFT, value)

    /** 反馈页顶上「盒子做什么」那张说明关掉过没有。 */
    var scopeNoticeClosed: Boolean
        get() = store.getString(K_SCOPE_CLOSED) == "1"
        set(value) = store.putString(K_SCOPE_CLOSED, if (value) "1" else "0")

    /** 上次拉到的回复：进页面先拿它画，新的到了再换。 */
    fun cachedReplies(): Map<String, FeedbackReply> {
        val raw = store.getString(K_REPLY_CACHE) ?: return emptyMap()
        val obj = runCatching { AppJson.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return emptyMap()
        return buildMap {
            obj.keys.forEach { k ->
                val o = obj[k] as? JsonObject ?: return@forEach
                put(k, FeedbackReply(o.text("text"), o.text("time"), o.text("by"), feedbackHistoryOf(o["history"])))
            }
        }
    }

    fun cacheReplies(replies: Map<String, FeedbackReply>) {
        val obj = buildJsonObject {
            replies.forEach { (k, v) ->
                put(k, buildJsonObject {
                    put("text", v.text)
                    put("time", v.time)
                    put("by", v.by)
                    put("history", AppJson.encodeToJsonElement(v.history))
                })
            }
        }
        store.putString(K_REPLY_CACHE, obj.toString())
    }

    /** 上次替「我的」页查回复的时刻。 */
    var repliesCheckedAt: Long
        get() = store.getString(K_REPLIES_CHECKED)?.toLongOrNull() ?: 0L
        set(value) = store.putString(K_REPLIES_CHECKED, value.toString())

    fun cachedPublicQa(): List<FeedbackPublicQa> {
        val raw = store.getString(K_PUBLIC_QA) ?: return emptyList()
        val arr = runCatching { AppJson.parseToJsonElement(raw).jsonArray }.getOrNull() ?: return emptyList()
        return arr.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val q = o.text("q")
            val a = o.text("a")
            if (q.isBlank() || a.isBlank()) null else FeedbackPublicQa(q, a, o.text("c"), o.text("b"))
        }
    }

    fun cachePublicQa(items: List<FeedbackPublicQa>) {
        val arr = buildJsonArray {
            items.forEach {
                add(buildJsonObject { put("q", it.question); put("a", it.answer); put("c", it.category); put("b", it.by) })
            }
        }
        store.putString(K_PUBLIC_QA, arr.toString())
    }


    // ---- 定点弹问卷的节流 ----

    /** 第一次见到这个版本是哪天；换了版本就重新记。 */
    fun versionSeen(versionCode: Int): LocalDate {
        val seen = store.getString(K_VERSION_SEEN)?.split(':')
        if (seen?.firstOrNull()?.toIntOrNull() == versionCode) {
            seen.getOrNull(1)?.toLongOrNull()?.let { return campusDateTimeOf(it).date }
        }
        if (store.getString(K_FIRST_SEEN) == null) store.putString(K_FIRST_SEEN, seen?.getOrNull(1) ?: now().toString())
        store.putString(K_VERSION_SEEN, "$versionCode:${now()}")
        return todayOnCampus(clock)
    }

    /** 第一次见到盒子是哪天，换版本不重新算；早先没单独记的，是见到当前版本那天。 */
    private fun firstSeen(versionSeen: LocalDate): LocalDate =
        store.getString(K_FIRST_SEEN)?.toLongOrNull()?.let { minOf(campusDateTimeOf(it).date, versionSeen) } ?: versionSeen

    /** 该不该问一次用得怎么样：每个版本最多一次，用得够了才问，见 [FeedbackPromptRules]。要算使用记录，放后台。 */
    fun shouldPrompt(versionCode: Int, isConfigured: Boolean): Boolean {
        if (!isConfigured || store.getString(K_PROMPT_DONE)?.toIntOrNull() == versionCode) return false
        val versionSeen = versionSeen(versionCode)
        val askedOn = store.getString(K_PROMPT_AT)?.toLongOrNull()?.let { campusDateTimeOf(it).date }
        val today = todayOnCampus(clock)
        val use = AccountContext.activeAccountId?.takeIf { SettingsStore().yearRecords }
            ?.let { FeedbackPromptRules.useOf(it, askedOn, versionSeen, today) }
        return FeedbackPromptRules.isDue(use, pacing.isDue(today), versionSeen, askedOn ?: firstSeen(versionSeen), today)
    }

    /** 问过了。划走也算问过，这个版本不再问；[answered] 为 false 时下次隔久一点。 */
    fun markPrompted(versionCode: Int, answered: Boolean) {
        store.putString(K_PROMPT_AT, now().toString())
        store.putString(K_PROMPT_DONE, versionCode.toString())
        if (answered) pacing.accepted() else pacing.declined(todayOnCampus(clock))
    }

    private val pacing by lazy { AskPacing(store, K_PROMPT_DECLINED, listOf(FeedbackPromptRules.GAP_DAYS), repeatsLast = true) }


    data class Ticket(
        val id: String,
        val category: String,
        val content: String,
        val createdAt: Long,
    )

    /** 键值缝只有字符串一档，`Long`/`Int` 存成字符串。 */
    private fun now(): Long = clock.now().toEpochMilliseconds()

    /** 与本机时间无关的随机串（[secureRandomInt] 是三端都有的那条缝）。 */
    private fun randomHex(length: Int): String =
        buildString(length) {
            repeat(length) { append(HEX[secureRandomInt(HEX.length)]) }
        }


    /** 取字段：缺字段、JSON null 都当空串。 */
    private fun JsonObject.text(key: String): String {
        val v = this[key] ?: return ""
        if (v is JsonNull) return ""
        return (v as? JsonPrimitive)?.content.orEmpty()
    }

    /** 反馈的四类。旧版的「功能坏了 / 有点难用 / 想要新功能」归进来，认不出的算「其他」；加入申请（[JOIN_US]）单独一类，不在表单里选。 */
    val CATEGORIES = listOf("有bug", "待改进", "新点子", "其他") // l10n-ignore

    fun normalizeCategory(raw: String): String = when (raw.trim()) {
        in CATEGORIES, JOIN_US -> raw.trim()
        "功能坏了" -> "有bug" // l10n-ignore
        "有点难用" -> "待改进" // l10n-ignore
        "想要新功能" -> "新点子" // l10n-ignore
        else -> "其他" // l10n-ignore
    }
    companion object : FeedbackStore("feedback") {
        val demo = FeedbackStore("feedback_demo")
        private const val K_TICKETS = "tickets"
        /** 版本评价的分类前缀，见 [tickets]。 */
        const val VERSION_RATING = "版本评价" // l10n-ignore
        /** 「加入我们」申请的分类，后台按它单列，见 [JoinUsForm]。 */
        const val JOIN_US = "加入申请" // l10n-ignore
        /** 仅支持按行存储的宿主安装。旧格式需要清理时返回 false，沿用原有过滤规则。 */
        @kotlin.concurrent.Volatile
        var prependTicket: ((store: String, id: String, payload: String) -> Boolean)? = null
        private const val K_READ = "read_replies"
        private const val K_PROMPT_AT = "prompt_last_at"
        private const val K_PROMPT_DONE = "prompt_done_version"
        private const val K_REPLY_CACHE = "reply_cache"
        private const val K_REPLIES_CHECKED = "replies_checked_at"
        private const val K_PUBLIC_QA = "public_qa"
        private const val K_DRAFT = "draft"
        private const val K_SCOPE_CLOSED = "scope_notice_closed"
        private const val K_PROMPT_DECLINED = "prompt_declined"
        private const val K_VERSION_SEEN = "prompt_version_seen"
        private const val K_FIRST_SEEN = "prompt_first_seen"
        private const val HEX = "0123456789abcdef"
    }
}
