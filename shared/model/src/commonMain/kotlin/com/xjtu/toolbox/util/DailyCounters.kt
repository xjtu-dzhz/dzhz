package com.xjtu.toolbox.util

import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.account.DEMO_ACCOUNT_ID
import com.xjtu.toolbox.platform.KeyValueStore
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.platform.synchronizedBlock
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus

/**
 * 按天累加的本机计数（小游戏时长、和小岱的交互次数），给学期总结用，不上传。
 * 存成一份 `「yyyy-MM-dd|项」→ 数` 的 JSON；[KEEP_DAYS] 之前的自动丢掉。
 *
 * [perAccount]：每个账号各记各的。以前记在一起的、还没认出账号时记的，都并给接下来用到的第一个账号。
 */
class DailyCounters(private val storeName: String, private val perAccount: Boolean = false) {
    /** 当前账号那一份。没有账号、演示账号都用不带账号的那份，演示不能把真实账号的记录领走。 */
    private fun storeOf(account: String?): KeyValueStore {
        val shared = keyValueStore(storeName)
        val id = account?.takeIf { perAccount && it != DEMO_ACCOUNT_ID } ?: return shared
        val suffix = AccountContext.suffixFor(id)
        // 并不过去（磁盘满、只读）就先留在原处，下次再并
        runCatching { handOver(shared, suffix) }
        return keyValueStore(storeName + suffix)
    }

    /**
     * 把 [shared] 里的并给 [suffix]：先记下给谁、这次的编号，再写好那一份（编号一起写进去），最后清空原来的。
     * 中途被杀掉，下次照着记的接着做，不会加两遍，也不会给错人。
     */
    @OptIn(ExperimentalUuidApi::class)
    private fun handOver(shared: KeyValueStore, suffix: String) {
        val pending = read(shared)
        if (pending.isEmpty()) return
        val claim = shared.getString(CLAIM) ?: "$suffix|${Uuid.random()}".also { shared.putStringDurably(CLAIM, it) }
        val owner = keyValueStore(storeName + claim.substringBefore('|'))
        val mark = MARK + claim.substringAfter('|')
        val had = read(owner)
        if (mark !in had) {
            val merged = had.filterKeys { !it.startsWith(MARK) }.toMutableMap()
            for ((key, amount) in pending) merged[key] = (merged[key] ?: 0L) + amount
            merged[mark] = 0L
            owner.putStringDurably(KEY, AppJson.encodeToString(merged))
        }
        shared.clear()
    }

    /** 在后台写时，[account] 要在排队之前取好，免得排队期间切了账号记到别人名下。 */
    fun add(item: String, amount: Long = 1, date: LocalDate = todayOnCampus(), account: String? = AccountContext.activeAccountId) {
        if (amount <= 0) return
        synchronizedBlock(lock) {
            val own = storeOf(account)
            val oldest = date.minus(KEEP_DAYS, DateTimeUnit.DAY).toString()
            val map = read(own).filterKeys { it.substringBefore('|') >= oldest }.toMutableMap()
            val key = "$date|$item"
            map[key] = (map[key] ?: 0L) + amount
            own.putString(KEY, AppJson.encodeToString(map))
        }
    }

    /** [from]..[to] 之间的记录：(日期, 项, 数)。 */
    fun between(from: LocalDate, to: LocalDate): List<Triple<LocalDate, String, Long>> = synchronizedBlock(lock) { read(storeOf(AccountContext.activeAccountId)) }.mapNotNull { (k, n) ->
        val date = runCatching { LocalDate.parse(k.substringBefore('|')) }.getOrNull() ?: return@mapNotNull null
        Triple(date, k.substringAfter('|'), n).takeIf { date in from..to }
    }

    private fun read(store: KeyValueStore): Map<String, Long> =
        runCatching { AppJson.decodeFromString<Map<String, Long>>(store.getString(KEY) ?: "{}") }.getOrDefault(emptyMap())

    private companion object {
        const val KEY = "counts"
        const val CLAIM = "claim"
        /** 并过来的编号也存在那份 JSON 里，日期都以数字开头，不会撞上。 */
        const val MARK = "@"
        // 年度手账到次年 12 月 25 日还能重算，要用到前一年 1 月的记录
        const val KEEP_DAYS = 760
        val lock = Any()
    }
}
