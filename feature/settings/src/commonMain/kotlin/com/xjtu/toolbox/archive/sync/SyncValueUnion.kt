package com.xjtu.toolbox.archive.sync

import com.xjtu.toolbox.archive.StoreValue
import com.xjtu.toolbox.card.CampusCardSnapshot
import com.xjtu.toolbox.card.mergedWith
import com.xjtu.toolbox.util.AppJson
import com.xjtu.toolbox.util.GameRecordKeys

/**
 * 两边的内容都要留下的：合成一份，不比新旧。
 *
 * 校园卡流水在各台设备上长短不一，学校又只留一段时间，按新旧取一份会让短的盖掉长的，丢了就取不回来。
 * 小游戏的成绩只增不减，取大的那个，见 [GameRecordKeys]。
 */
internal object SyncValueUnion {

    /** 返回 null 表示这个键不归这里管、有一边没有或读不懂，照常比新旧。 */
    fun merge(local: TypedEntry?, remote: TypedEntry?): TypedEntry? {
        if (local == null || remote == null || local.hash == remote.hash) return null
        if (GameRecordKeys.growsOnly(local.base, local.key)) return larger(local, remote)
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
}
