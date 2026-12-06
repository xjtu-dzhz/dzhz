package com.xjtu.toolbox.demo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.datetime.LocalDate

/** 演示模式总闸与假数据的自洽性（#843）。 */
class DemoFlagTest {

    @Test
    fun `set 后 active 生效且幂等`() {
        DemoFlag.set(false)
        assertFalse(DemoFlag.active)
        DemoFlag.set(true)
        assertTrue(DemoFlag.active)
        // 幂等：重复 set 同一值不炸
        DemoFlag.set(true)
        assertTrue(DemoFlag.active)
        DemoFlag.set(false)
        assertFalse(DemoFlag.active)
    }

    @Test
    fun `listener 收到切换通知`() {
        var observed = false
        val listener = { observed = DemoFlag.active }
        DemoFlag.addListener(listener)
        try {
            DemoFlag.set(true)
            assertTrue(observed)
            DemoFlag.set(false)
            assertFalse(observed)
        } finally {
            DemoFlag.set(false)
        }
    }

    @Test
    fun `课表 weekBits 与学期周数自洽`() {
        DummyStudent.schedule.courses.forEach { course ->
            assertEquals("weekBits 长度应等于学期周数", 16, course.weekBits.length)
            assertTrue("workday 应在 1..7", course.dayOfWeek in 1..7)
            assertTrue(course.startSection in 1..13)
            assertTrue(course.endSection >= course.startSection)
        }
    }

    @Test
    fun `学期起点永远是两周前的周一`() {
        val today = LocalDate(2026, 12, 5) // 周六
        val start = DummyStudent.termStartDate(today)
        // kotlinx: Monday.dayOfWeek.ordinal == 1
        assertEquals(0, start.dayOfWeek.ordinal) // kotlinx DayOfWeek 零基，0 = 周一
        // 周一起算第 1 周：两周前的周一 → 当周周六落在第 3 周
        assertEquals(3, DummyStudent.weekOf(today))
    }

    @Test
    fun `卡流水时间倒序且余额衔接`() {
        val txs = DummyStudent.transactionsOn(LocalDate(2026, 12, 5))
        assertTrue(txs.size >= 2)
        assertTrue(txs[0].time >= txs.last().time)
        // 最新一笔的交易后余额 = 卡面余额
        assertEquals(DummyStudent.cardInfo.balance, txs[0].balance, 1e-6)
    }

    @Test
    fun `成绩每学期科目非空且学期号不空`() {
        DummyStudent.termScores.forEach { term ->
            assertTrue(term.termCode.isNotBlank())
            assertTrue(term.scoreList.isNotEmpty())
        }
    }
}
