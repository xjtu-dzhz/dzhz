package com.xjtu.toolbox.util

import com.xjtu.toolbox.account.AccountContext
import kotlin.concurrent.Volatile
import kotlin.time.Clock
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus

/**
 * 盒子在前台的一段，从打开到退到后台。每天只留第一次和最后一次的时刻、前台总时长，中间几点用过不记。
 * 凌晨 [DAY_STARTS_AT] 点前算前一晚，时刻从那天零点数起，过了零点的超过 24 小时。
 */
class AppSession private constructor(private val startMs: Long, account: String?) {
    @Volatile
    private var account = account

    @Volatile
    private var dropped = false

    /** 打开时先记一次时刻，免得之后被系统直接杀掉、这一天什么都没留下；退出时再补上最后的时刻和时长。 */
    fun record(endMs: Long? = null) {
        if (dropped) return
        val start = campusDateTimeOf(JournalClock.alignMs(startMs))
        val late = start.hour < DAY_STARTS_AT
        val date = if (late) start.date.minus(1, DateTimeUnit.DAY) else start.date
        val first = start.hour * 60 + start.minute + if (late) DAY_MINUTES else 0
        val seconds = ((endMs ?: startMs) - startMs).coerceIn(0, MAX_MS) / 1000
        // 用到凌晨四点以后的，还算在开始的那一天
        val last = (first + seconds / 60).coerceAtMost(DAY_MINUTES + DAY_STARTS_AT * 60L - 1)
        // 冷启动时可能还没认出账号，第一次记的时候定下来
        val owner = account ?: AccountContext.activeAccountId.also { account = it }
        UsageLog.edit(UsageLog.DAY, date, owner) { day ->
            day[FIRST] = minOf(day[FIRST] ?: Long.MAX_VALUE, first.toLong())
            day[LAST] = maxOf(day[LAST] ?: 0L, last)
            if (seconds > 0) day[SECONDS] = (day[SECONDS] ?: 0L) + seconds
        }
    }

    companion object {
        private const val FIRST = "first"
        private const val LAST = "last"
        private const val SECONDS = "seconds"
        private const val DAY_STARTS_AT = 4
        private const val DAY_MINUTES = 24 * 60

        /** 单次超过这么久多半是忘了关，按上限记。 */
        private const val MAX_MS = 4 * 60 * 60 * 1000L

        @Volatile
        private var current: AppSession? = null

        fun start(nowMs: Long = Clock.System.now().toEpochMilliseconds()): AppSession =
            AppSession(nowMs, AccountContext.activeAccountId).also { current = it }

        /** 结束当前这一段；没有开始过就是 null。 */
        fun stop(): AppSession? = current.also { current = null }

        /** 删掉了 [accountId]：当前这一段要是它的就不记了，免得退到后台时又写出一份。 */
        fun forget(accountId: String) {
            // 打开时那一笔可能还在等对时，也不能再写
            current?.takeIf { it.account == accountId }?.let { it.dropped = true; current = null }
        }

        /** [from]..[to] 之间每天的使用，几台设备合在一起。 */
        fun days(from: LocalDate, to: LocalDate, account: String? = AccountContext.activeAccountId): List<UsedDay> =
            UsageLog.rows(UsageLog.DAY, from, to, account).groupBy { it.date }.map { (date, rows) ->
                fun of(item: String) = rows.filter { it.item == item }.map { it.amount }
                UsedDay(date, of(FIRST).minOrNull()?.toInt(), of(LAST).maxOrNull()?.toInt(), of(SECONDS).sum())
            }.sortedBy { it.date }
    }
}

/** 一天的使用：[firstMinute]、[lastMinute] 从当天零点数起，次日凌晨的超过 1440。 */
data class UsedDay(val date: LocalDate, val firstMinute: Int?, val lastMinute: Int?, val seconds: Long)
