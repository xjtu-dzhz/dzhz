package com.xjtu.toolbox.archive.sync

import com.xjtu.toolbox.archive.StoreValue
import com.xjtu.toolbox.card.CampusCardSnapshot
import com.xjtu.toolbox.card.mergedWith
import com.xjtu.toolbox.util.AppJson
import com.xjtu.toolbox.util.GameRecordKeys
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * 两边的内容都要留下的：合成一份，不比新旧。
 *
 * 校园卡流水在各台设备上长短不一，学校又只留一段时间，按新旧取一份会让短的盖掉长的，丢了就取不回来。
 * 小游戏的成绩只增不减，取大的那个，见 [GameRecordKeys]。
 * `usage_log` 的游戏游玩时长按天字典做 max 并集，`cleared|*` 校验 ISO 日期后取较晚者。
 */
internal object SyncValueUnion {

    /** 返回 null 表示这个键不归这里管、有一边没有或读不懂，照常比新旧。 */
    fun merge(local: TypedEntry?, remote: TypedEntry?): TypedEntry? {
        if (local == null || remote == null || local.hash == remote.hash) return null
        if (GameRecordKeys.growsOnly(local.base, local.key)) return larger(local, remote)
        if (local.base == "usage_log") return mergeUsageLog(local, remote)
        if (local.base != "campus_card_data_cache" || local.key != "snapshot") return null
        val mine = local.snapshot() ?: return null
        val theirs = remote.snapshot() ?: return null
        return when (val merged = mine.mergedWith(theirs)) {
            mine -> local
            theirs -> remote
            else -> {
                val value = StoreValue.S(AppJson.encodeToString(CampusCardSnapshot.serializer(), merged))
                local.copy(value = value, at = listOfNotNull(local.at, remote.at).maxOrNull(), hash = SyncValueCodec.hashValue(value))
            }
        }
    }

    private fun mergeUsageLog(local: TypedEntry, remote: TypedEntry): TypedEntry? {
        if (local.key.startsWith("cleared|")) {
            val lDate = (local.value as? StoreValue.S)?.v?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            val rDate = (remote.value as? StoreValue.S)?.v?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            return when {
                lDate != null && rDate != null -> if (rDate > lDate) remote else local
                lDate != null -> local
                rDate != null -> remote
                else -> null
            }
        }
        if (!local.key.startsWith("game_playtime|") || local.key.count { it == '|' } != 2) return null
        val lDays = local.usageDays() ?: return null
        val rDays = remote.usageDays() ?: return null
        val merged = buildMap<String, Map<String, Long>> {
            (lDays.keys + rDays.keys).sorted().forEach { day ->
                val lItems = lDays[day].orEmpty()
                val rItems = rDays[day].orEmpty()
                val items = buildMap<String, Long> {
                    (lItems.keys + rItems.keys).sorted().forEach { item ->
                        put(item, maxOf(lItems[item] ?: 0L, rItems[item] ?: 0L))
                    }
                }
                put(day, items)
            }
        }
        val encoded = JsonObject(
            merged.entries.associate { (day, items) ->
                day to JsonObject(items.entries.associate { (item, count) -> item to JsonPrimitive(count) })
            },
        ).toString()
        val value = StoreValue.S(encoded)
        return local.copy(value = value, at = listOfNotNull(local.at, remote.at).maxOrNull(), hash = SyncValueCodec.hashValue(value))
    }

    private fun larger(local: TypedEntry, remote: TypedEntry): TypedEntry? {
        val order = compareNumbers(local.value, remote.value) ?: return null
        return if (order > 0) local else if (order < 0) remote else null
    }

    /** 有一边不是整数时返回 null。 */
    fun compareNumbers(a: StoreValue, b: StoreValue): Int? = a.number()?.let { x -> b.number()?.let { y -> x.compareTo(y) } }

    private fun StoreValue.number(): Long? = when (this) {
        is StoreValue.I -> v.toLong()
        is StoreValue.L -> v
        else -> null
    }

    private fun TypedEntry.snapshot(): CampusCardSnapshot? =
        (value as? StoreValue.S)?.let { runCatching { AppJson.decodeFromString(CampusCardSnapshot.serializer(), it.v) }.getOrNull() }

    private fun TypedEntry.usageDays(): Map<String, Map<String, Long>>? {
        val raw = (value as? StoreValue.S)?.v ?: return null
        val obj = runCatching { AppJson.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        return buildMap {
            obj.forEach { (day, el) ->
                val itemsObj = runCatching { el.jsonObject }.getOrNull() ?: return null
                val items = buildMap<String, Long> {
                    itemsObj.forEach { (item, countEl) ->
                        val v = runCatching { countEl.jsonPrimitive.longOrNull }.getOrNull() ?: return null
                        put(item, v)
                    }
                }
                put(day, items)
            }
        }
    }
}
