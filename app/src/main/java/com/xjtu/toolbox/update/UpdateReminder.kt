package com.xjtu.toolbox.update

/** 新版本弹窗点了「稍后提醒」以后什么时候再弹：3 天后一次，再过 7 天一次，之后这个版本不再弹。 */
internal object UpdateReminder {
    private const val DAY_MS = 24 * 60 * 60 * 1000L
    private val GAPS = listOf(3 * DAY_MS, 7 * DAY_MS)

    /** [postponed] 是推迟过几次，[lastAt] 是上次推迟的时刻。 */
    fun isDue(postponed: Int, lastAt: Long, now: Long): Boolean =
        postponed == 0 || GAPS.getOrNull(postponed - 1)?.let { now - lastAt >= it } == true

    /** 这次是最后一回弹。 */
    fun isLast(postponed: Int): Boolean = postponed >= GAPS.size
}
