package com.xjtu.toolbox.termreport

import com.xjtu.toolbox.card.Transaction
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 毕业那学期的「最后一次」：按学籍认毕业学期；人还在学校时不说「最后一顿」。 */
class TermFarewellTest {
    private fun tx(d: LocalDate, hm: String, where: String) = Transaction(time = "$d $hm:00", merchant = where, amount = -12.0)

    @Test
    fun graduatingTermFollowsGradeAndSchooling() {
        assertTrue(isGraduatingTerm("2025-2026-2", StudentYears(2022, 4)))
        assertFalse(isGraduatingTerm("2025-2026-1", StudentYears(2022, 4)), "秋季学期还没毕业")
        assertFalse(isGraduatingTerm("2025-2026-2", StudentYears(2022, 5)), "五年制明年才毕业")
        assertTrue(isGraduatingTerm("2026-2027-2", StudentYears(2022, 5)))
        assertFalse(isGraduatingTerm("2025-2026-2", null))
    }

    @Test
    fun lastMealOnceLeftEvenIfTheLastSwipeWasAShop() {
        val txs = listOf(tx(LocalDate(2026, 6, 28), "12:10", "梧桐苑一楼"), tx(LocalDate(2026, 7, 2), "08:41", "兴华超市"))
        assertEquals(LocalDate(2026, 6, 28) to "12:10，在梧桐苑", lastMealOf(txs, today = LocalDate(2026, 7, 10)))
    }

    @Test
    fun stillOnCampusMeansNoLastYet() {
        val txs = listOf(tx(LocalDate(2026, 7, 8), "12:10", "梧桐苑一楼"))
        assertNull(lastMealOf(txs, today = LocalDate(2026, 7, 9)))
    }
}
