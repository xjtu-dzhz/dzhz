package com.xjtu.toolbox.util

import com.xjtu.toolbox.platform.KeyValueStore
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

/**
 * 主动问用户一件事的节奏：没答应就隔一阵再问。只管问过几次、隔多久，该不该在这时候问由用的地方自己判断。
 *
 * 第 n 次没答应之后隔 [gapDays] 的第 n 个天数；用完了就不再问，[repeatsLast] 时一直按最后一个。
 * 存在 [store] 的 [key]，写成 `次数|yyyy-MM-dd`。
 */
class AskPacing(
    private val store: KeyValueStore,
    private val key: String,
    private val gapDays: List<Int>,
    private val repeatsLast: Boolean = false,
) {
    private val saved: Pair<Int, LocalDate>?
        get() = store.getString(key)?.split('|')?.let { parts ->
            runCatching { parts[0].toInt() to LocalDate.parse(parts[1]) }.getOrNull()
        }

    fun isDue(today: LocalDate = todayOnCampus()): Boolean {
        val (times, last) = saved ?: return true
        val gap = gapDays.getOrNull(times - 1) ?: if (repeatsLast) gapDays.last() else return false
        return today >= last.plus(gap, DateTimeUnit.DAY)
    }

    /** 这次再不答应就不问了。 */
    val isLast: Boolean get() = !repeatsLast && (saved?.first ?: 0) >= gapDays.size

    /** 记一次没答应，同一天只算一次。 */
    fun declined(today: LocalDate = todayOnCampus()) {
        val before = saved
        if (before?.second != today) store.putString(key, "${(before?.first ?: 0) + 1}|$today")
    }

    /** 答应了，以前没答应的不再算。 */
    fun accepted() = store.remove(key)
}
