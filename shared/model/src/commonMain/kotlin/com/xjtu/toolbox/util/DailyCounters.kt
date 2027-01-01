package com.xjtu.toolbox.util

import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.platform.KeyValueStore
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.platform.synchronizedBlock
import com.xjtu.toolbox.settings.SettingsStore
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus

/**
 * 按天累加的本机计数（小游戏时长、和小岱的交互次数），给学期总结用，不上传。
 *
 * [perAccount]：每个账号各记各的，新的都记进 [UsageLog]，按设备分开。早先的每个账号一份
 * `「yyyy-MM-dd|项」→ 数` 的 JSON，留着不再改，读的时候加在一起；小岱那份旧版本还在同步，搬走会被当成删除。
 * 还没认出账号时先另放一份，之后并给下一个用到的账号；[mixedBefore] 的那几项，
 * 分账号之前混在一起的旧数据在这台设备上只并一次，再从旧存档里导进来也不重复加。
 */
class DailyCounters(private val storeName: String, private val perAccount: Boolean = false, private val mixedBefore: Boolean = true) {
    private fun storeOf(account: String?): KeyValueStore {
        if (!perAccount) return keyValueStore(storeName)
        if (!mixedBefore) return keyValueStore(storeName + AccountContext.suffixFor(account))
        val waiting = keyValueStore(storeName + AccountContext.suffixFor(null))
        val id = account ?: return waiting
        val suffix = AccountContext.suffixFor(id)
        // 并不过去（磁盘满、只读）就先留在原处，下次再并
        runCatching {
            handOverMixed(suffix)
            handOver(waiting, suffix)
            if (waiting.getString(KEY) != null) waiting.clear()
        }
        return keyValueStore(storeName + suffix)
    }

    /** 分账号之前的那一份：并过就在 [MOVED] 里记下，之后再出现的（从旧存档导进来的）直接丢掉。 */
    private fun handOverMixed(suffix: String) {
        val mixed = keyValueStore(storeName)
        if (mixed.getString(KEY) == null) return
        val moved = keyValueStore(MOVED)
        if (moved.getString(storeName) == null) {
            handOver(mixed, suffix)
            moved.putStringDurably(storeName, suffix)
        }
        mixed.clear()
    }

    /**
     * 把 [from] 里的加给 [suffix]，不清空：先记下给谁、这次的编号，再写好那一份（编号一起写进去）。
     * 清空之前被杀掉，下次照着记的接着做，不会加两遍，也不会给错人。
     */
    @OptIn(ExperimentalUuidApi::class)
    private fun handOver(from: KeyValueStore, suffix: String) {
        val pending = read(from)
        if (pending.isEmpty()) return
        val claim = from.getString(CLAIM) ?: "$suffix|${Uuid.random()}".also { from.putStringDurably(CLAIM, it) }
        val owner = keyValueStore(storeName + claim.substringBefore('|'))
        val mark = MARK + claim.substringAfter('|')
        val had = read(owner)
        if (mark in had) return
        val merged = had.filterKeys { !it.startsWith(MARK) }.toMutableMap()
        for ((key, amount) in pending) merged[key] = (merged[key] ?: 0L) + amount
        merged[mark] = 0L
        owner.putStringDurably(KEY, AppJson.encodeToString(merged))
    }

    /** 在后台写时，[account] 要在排队之前取好，免得排队期间切了账号记到别人名下。 */
    fun add(item: String, amount: Long = 1, date: LocalDate = todayOnCampus(), account: String? = AccountContext.activeAccountId) {
        if (amount <= 0) return
        if (perAccount && account != null) {
            // 先把没认出账号时另放的并给当前账号，拖久了说不清是谁的
            synchronizedBlock(lock) { storeOf(account) }
            return UsageLog.add(storeName, item, amount, date, account)
        }
        if (!SettingsStore().yearRecords) return
        synchronizedBlock(lock) {
            val own = storeOf(account)
            val oldest = date.minus(UsageLog.KEEP_DAYS, DateTimeUnit.DAY).toString()
            val map = read(own).filterKeys { it.substringBefore('|') >= oldest }.toMutableMap()
            val key = "$date|$item"
            map[key] = (map[key] ?: 0L) + amount
            own.putString(KEY, AppJson.encodeToString(map))
        }
    }

    /** [from]..[to] 之间的记录：(日期, 项, 数)，几台设备的加在一起，同一天同一项只有一条。 */
    fun between(from: LocalDate, to: LocalDate): List<Triple<LocalDate, String, Long>> {
        val account = AccountContext.activeAccountId
        val cleared = account?.takeIf { perAccount }?.let(UsageLog::clearedThrough)
        val before = synchronizedBlock(lock) { read(storeOf(account)) }.mapNotNull { (k, n) ->
            val date = runCatching { LocalDate.parse(k.substringBefore('|')) }.getOrNull() ?: return@mapNotNull null
            Triple(date, k.substringAfter('|'), n).takeIf { date in from..to && UsageLog.counts(date, cleared) }
        }
        if (!perAccount) return before
        return (before + UsageLog.rows(storeName, from, to, account).map { Triple(it.date, it.item, it.amount) })
            .groupBy({ it.first to it.second }, { it.third }).map { (at, amounts) -> Triple(at.first, at.second, amounts.sum()) }
    }

    private fun read(store: KeyValueStore): Map<String, Long> =
        runCatching { AppJson.decodeFromString<Map<String, Long>>(store.getString(KEY) ?: "{}") }.getOrDefault(emptyMap())

    private companion object {
        const val KEY = "counts"
        const val CLAIM = "claim"
        /** 哪些计数的旧数据已经在这台设备上并过；不进存档。 */
        const val MOVED = "daily_counters_moved"
        /** 并过来的编号也存在那份 JSON 里，日期都以数字开头，不会撞上。 */
        const val MARK = "@"
        val lock = Any()
    }
}
