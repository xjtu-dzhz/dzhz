package com.xjtu.toolbox.schedule

import kotlinx.datetime.LocalDate

/** 打开日程页时停在哪：考试提醒点进来要看到那场考试，不是今天的课。 */
object ScheduleSpot {
    private const val EXAM = "exam"

    /** 学期栏，考试列在那里。 */
    const val EXAMS = "exams"

    /** [date] 那天的考试。 */
    fun exam(date: LocalDate): String = "$EXAM:$date"

    /** [spot] 说的是哪天的考试；不是 [exam] 写的为 null。 */
    fun examDate(spot: String): LocalDate? =
        spot.removePrefix("$EXAM:").takeIf { it != spot }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
}
