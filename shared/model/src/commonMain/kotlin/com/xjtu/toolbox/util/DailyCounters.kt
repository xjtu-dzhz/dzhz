package com.xjtu.toolbox.util

import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.account.DEMO_ACCOUNT_ID
import com.xjtu.toolbox.platform.KeyValueStore
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.platform.synchronizedBlock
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
    private val store: KeyValueStore
        get() {
            val account = AccountContext.activeAccountId?.takeIf { perAccount && it != DEMO_ACCOUNT_ID } ?: return keyValueStore(storeName)
            val own = keyValueStore(storeName + AccountContext.suffixFor(account))
            val shared = keyValueStore(storeName)
            val pending = read(shared)
            if (pending.isNotEmpty()) {
                val merged = read(own).toMutableMap()
                for ((key, amount) in pending) merged[key] = (merged[key] ?: 0L) + amount
                own.putString(KEY, AppJson.encodeToString(merged))
                shared.remove(KEY)
            }
            return own
        }

    fun add(item: String, amount: Long = 1, date: LocalDate = todayOnCampus()) {
        if (amount <= 0) return
        synchronizedBlock(lock) {
            val own = store
            val oldest = date.minus(KEEP_DAYS, DateTimeUnit.DAY).toString()
            val map = read(own).filterKeys { it.substringBefore('|') >= oldest }.toMutableMap()
            val key = "$date|$item"
            map[key] = (map[key] ?: 0L) + amount
            own.putString(KEY, AppJson.encodeToString(map))
        }
    }

    /** [from]..[to] 之间的记录：(日期, 项, 数)。 */
    fun between(from: LocalDate, to: LocalDate): List<Triple<LocalDate, String, Long>> = synchronizedBlock(lock) { read(store) }.mapNotNull { (k, n) ->
        val date = runCatching { LocalDate.parse(k.substringBefore('|')) }.getOrNull() ?: return@mapNotNull null
        Triple(date, k.substringAfter('|'), n).takeIf { date in from..to }
    }

    private fun read(store: KeyValueStore): Map<String, Long> =
        runCatching { AppJson.decodeFromString<Map<String, Long>>(store.getString(KEY) ?: "{}") }.getOrDefault(emptyMap())

    private companion object {
        const val KEY = "counts"
        // 年度手账到次年 12 月 25 日还能重算，要用到前一年 1 月的记录
        const val KEEP_DAYS = 760
        val lock = Any()
    }
}
