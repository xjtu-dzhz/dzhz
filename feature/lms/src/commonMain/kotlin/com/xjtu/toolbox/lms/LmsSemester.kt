package com.xjtu.toolbox.lms

/** 按日期推当前学期的标签（与思源课程的 semesterLabel 同一写法）。 */
internal fun currentLmsSemester(date: kotlinx.datetime.LocalDate): String = when (date.month.ordinal + 1) {
    1 -> "${date.year - 1}-${date.year} 秋"
    in 2..7 -> "${date.year - 1}-${date.year} 春"
    else -> "${date.year}-${date.year + 1} 秋"
}
