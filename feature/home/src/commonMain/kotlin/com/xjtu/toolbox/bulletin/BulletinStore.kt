package com.xjtu.toolbox.bulletin

import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.platform.synchronizedBlock
import com.xjtu.toolbox.util.AppJson
import kotlinx.serialization.json.*
import kotlin.time.Clock
import kotlin.time.Instant

/** 公告本地状态：上次成功的 JSON 缓存、已关闭 / 已确认的 id。 */
class BulletinStore {
    private val prefs = keyValueStore(PREFS)

    var cachedJson: String?
        get() = prefs.getString(KEY_CACHE)
        internal set(value) {
            prefs.putString(KEY_CACHE, value)
        }

    /** 仅限公共公告源。首页只看当前源，历史独立保存本机曾适用的内容。 */
    fun cacheFeed(raw: String, version: String, versionCode: Int? = null): List<Bulletin> =
        updateHistory(raw, version, versionCode)

    internal fun updateHistory(
        raw: String?, version: String, versionCode: Int?, now: Instant = Clock.System.now(),
    ): List<Bulletin> = synchronizedBlock(historyLock) {
        val saved = prefs.getString(KEY_HISTORY)
        val archive = runCatching { saved?.let(BulletinRules::parsePayload) }.getOrNull()
            .orEmpty().associateByTo(linkedMapOf()) { it.id }
        // 仅迁移旧缓存时用本机关闭 / 确认记录证明先前版本适用过。
        val seen = if (saved == null) dismissedIds + ackedIds else emptySet()

        fun merge(json: String, legacy: Boolean): Boolean {
            val rows = feedRows(json) ?: return false
            val feed = BulletinRules.parsePayload(json)
            val excluded = feed.filter {
                !it.active || it.isPoll || it.synthesized || it.startsAt?.let { start -> start > now } == true
            }.mapTo(mutableSetOf()) { it.id }
            excluded += withdrawnIds(rows)
            excluded.forEach(archive::remove)
            if (legacy) feed.filter { it.id in seen && it.id !in excluded }.forEach { archive[it.id] = it }
            for (notice in bulletinHistory(feed, version, versionCode, now)) {
                if (notice.id !in excluded) archive[notice.id] = notice
            }
            return true
        }

        // 刷新时不将旧源里后来才到发布时间、却已不在新源的条目补进历史。
        if (saved == null || raw == null) cachedJson?.let { merge(it, legacy = true) }
        if (raw != null && merge(raw, legacy = false)) cachedJson = raw
        // 只存展示字段，不把过期升级动作、投票或其他收纳消息重新送进首页。
        val snapshot = buildJsonArray {
            for (item in archive.values) addJsonObject {
                put("id", item.id)
                put("title", item.title)
                put("body", item.body)
                put("level", item.level.name)
                item.url?.let { put("url", it) }
                item.startsAt?.let { put("startsAt", it.toString()) }
                item.endsAt?.let { put("endsAt", it.toString()) }
            }
        }.toString()
        if (snapshot != saved) prefs.putString(KEY_HISTORY, snapshot)
        archive.values.filter { it.startsAt?.let { start -> start <= now } != false }
            .sortedByDescending { it.startsAt }
    }

    private fun feedRows(raw: String): JsonArray? {
        val root = runCatching { AppJson.parseToJsonElement(raw) }.getOrNull()
        return (root as? JsonArray) ?: ((root as? JsonObject)?.get("bulletins") as? JsonArray)
    }

    // 仅含 id 和 active 的撤回记录没有标题，普通公告解析器会跳过。
    private fun withdrawnIds(rows: JsonArray): Set<String> {
        return rows.mapNotNullTo(mutableSetOf()) { row ->
            val obj = row as? JsonObject ?: return@mapNotNullTo null
            if ((obj["active"] as? JsonPrimitive)?.booleanOrNull != false) return@mapNotNullTo null
            (obj["id"] as? JsonPrimitive)?.contentOrNull?.trim()
        }
    }

    val dismissedIds: Set<String>
        get() = prefs.getStringSet(KEY_DISMISSED) ?: emptySet()

    val ackedIds: Set<String>
        get() = prefs.getStringSet(KEY_ACKED) ?: emptySet()

    fun dismiss(id: String) {
        val next = dismissedIds + id
        prefs.putStringSet(KEY_DISMISSED, next)
    }

    fun ack(id: String) {
        val next = ackedIds + id
        prefs.putStringSet(KEY_ACKED, next)
    }

    fun snooze(id: String) {
        snoozedIds += id
    }

    fun peekCached(): List<Bulletin> {
        val json = cachedJson ?: return emptyList()
        return BulletinRules.parsePayload(json)
    }

    /** 这台设备在某个投票里选了什么（反馈页显示「你投了」）；没投过返回 null。 */
    fun myVote(id: String): List<String>? =
        prefs.getString(KEY_VOTE_PREFIX + id)?.split(VOTE_SEP)?.filter { it.isNotEmpty() }

    /** 记下投票并标为已答（首页不再提示）。 */
    fun recordVote(id: String, selected: List<String>) {
        prefs.putString(KEY_VOTE_PREFIX + id, selected.joinToString(VOTE_SEP))
        ack(id)
    }

    companion object {
        private const val PREFS = "bulletin_store"
        private val historyLock = Any()
        private const val KEY_HISTORY = "notice_history_v1"
        private const val KEY_CACHE = "cached_json"
        private const val KEY_DISMISSED = "dismissed_ids"
        private const val KEY_ACKED = "acked_ids"
        private const val KEY_VOTE_PREFIX = "vote_"
        private const val VOTE_SEP = "\u001F"

        private val snoozedIds: MutableSet<String> = mutableSetOf()

        fun sessionSnoozedIds(): Set<String> = snoozedIds.toSet()
    }
}
