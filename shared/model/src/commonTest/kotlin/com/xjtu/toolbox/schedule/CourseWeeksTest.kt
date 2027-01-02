package com.xjtu.toolbox.schedule

import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 课表口径测试。 */
class CourseWeeksTest {

    @Test
    fun singleWeekAndRange() {
        assertEquals(listOf(16), parseWeeksText("16周"))
        assertEquals(listOf(1, 2, 3), parseWeeksText("1-3周"))
    }

    @Test
    fun oddEvenSegmentsArePerSegment() {
        // 单双周是**逐段**的属性，不是整串的属性 —— 上游最常见的形状
        assertEquals(listOf(5, 7), parseWeeksText("5-7周(单)"))
        assertEquals(listOf(6), parseWeeksText("5-7周(双)")) // 双周取偶数：5-7 里只剩 6
        assertEquals(
            listOf(1, 2, 3, 5, 7, 9, 10, 11, 12, 14, 15, 16),
            parseWeeksText("1-3周,5-7周(单),9-12周,14-16周"), // 实测报文里的原样
        )
    }

    @Test
    fun garbageIsSkippedNotThrown() {
        // 与权威实现的一处有意差异：解析不了的段落**跳过**而不是抛异常（这里跑在用户面前）
        assertTrue(parseWeeksText(null).isEmpty())
        assertTrue(parseWeeksText("").isEmpty())
        assertTrue(parseWeeksText("待定").isEmpty())
        assertTrue(parseWeeksText("17-15周").isEmpty())
        assertEquals(listOf(1, 2), parseWeeksText("1-2周, 待定"))
    }

    @Test
    fun termStartDrivesWeekMath() {
        val termStart = LocalDate.parse("2026-09-14") // 2026-2027-1 的第 1 周周一
        assertEquals(1, termStart.weekOf("2026-09-14")) // 开学当天
        assertEquals(1, termStart.weekOf("2026-09-20")) // 第 1 周周日
        assertEquals(2, termStart.weekOf("2026-09-21")) // 第 2 周周一
        assertEquals(1, termStart.weekOf("2026-09-01")) // 开学前 → 夹到第 1 周
        assertEquals(21, termStart.weekOf("2027-02-01")) // 由调用方按 totalWeeks 再夹
        assertEquals(LocalDate.parse("2026-09-17"), termStart.dateOf(1, 4)) // 第 1 周周四
        assertEquals(LocalDate.parse("2026-09-24"), termStart.dateOf(2, 4)) // 第 2 周周四
    }
}
