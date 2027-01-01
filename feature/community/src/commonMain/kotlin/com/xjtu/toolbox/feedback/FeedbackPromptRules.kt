package com.xjtu.toolbox.feedback

import com.xjtu.toolbox.util.AppSession
import com.xjtu.toolbox.util.AppUsage
import com.xjtu.toolbox.util.UsageLog
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus

/** 上次问过以后（没问过的从头算）用了多少。 */
internal data class FeedbackUse(
    /** 在这个版本上打开过盒子的天数。 */
    val versionDays: Int,
    /** 打开过盒子的天数。 */
    val days: Int,
    /** 打开功能的次数。底栏切页不在内，只看课表的人靠 [seconds] 看得出来。 */
    val opens: Long,
    /** 前台总时长。 */
    val seconds: Long,
)

/** 「用得怎么样」什么时候问。一个版本最多问一次由 [FeedbackStore] 管，这里只看用得够不够。 */
internal object FeedbackPromptRules {
    /** 上次划掉没答，或者没有使用记录可看时，隔这么多天。 */
    const val GAP_DAYS = 18
    private const val VERSION_DAYS = 3
    private const val USED_DAYS = 10
    private const val OPENS = 20
    private const val SECONDS = 60 * 60

    /**
     * [use] 为 null 是没有记录可看（没登录、关了使用记录），只看日子：[versionSeen] 装上这个版本满 3 天，
     * 从 [since]（上次问，没问过的是第一次用盒子）起满 [GAP_DAYS]。
     * [declineOver] 是上次划掉没答的，隔够了没有。
     */
    fun isDue(use: FeedbackUse?, declineOver: Boolean, versionSeen: LocalDate, since: LocalDate, today: LocalDate): Boolean =
        if (use == null) today >= versionSeen.plus(VERSION_DAYS, DateTimeUnit.DAY) && today >= since.plus(GAP_DAYS, DateTimeUnit.DAY)
        else declineOver && use.versionDays >= VERSION_DAYS && use.days >= USED_DAYS && (use.opens >= OPENS || use.seconds >= SECONDS)

    /** [account] 从 [askedOn] 的第二天起用了多少；读盘，放后台。 */
    fun useOf(account: String, askedOn: LocalDate?, versionSeen: LocalDate, today: LocalDate): FeedbackUse {
        val from = askedOn?.plus(1, DateTimeUnit.DAY) ?: today.minus(UsageLog.KEEP_DAYS, DateTimeUnit.DAY)
        val rows = AppUsage.between(minOf(from, versionSeen), today)
        val days = rows.filter { it.second == "launch" }.map { it.first }.distinct()
        return FeedbackUse(
            versionDays = days.count { it >= versionSeen },
            days = days.count { it >= from },
            opens = rows.filter { it.first >= from && it.second.startsWith("open:") }.sumOf { it.third },
            seconds = AppSession.days(from, today, account).sumOf { it.seconds },
        )
    }
}
