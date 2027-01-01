package com.xjtu.toolbox.card

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MealHabitsTest {
    private val today = LocalDate(2026, 12, 28)
    private fun tx(ago: Int, clock: String, merchant: String = "梧桐苑餐厅", amount: Double = -10.0) =
        Transaction(time = "${today.minus(ago, DateTimeUnit.DAY)} $clock:00", merchant = merchant, amount = amount)

    private fun facts(vararg tx: Transaction) = mealFactsOf(mergeMealDays(emptyList(), tx.toList(), today), today, checkedAt = null)

    @Test
    fun `只看近三周，不含今天，洗澡算刷过卡不算吃饭`() {
        val facts = facts(
            tx(0, "07:30"), tx(1, "07:30"), tx(1, "09:10"), tx(2, "12:00"), tx(3, "08:00", merchant = "康桥浴室"),
            tx(21, "07:30"), tx(22, "07:30"), tx(4, "08:00", amount = 100.0),
        )
        assertEquals(4, facts.cardDays)
        assertEquals(2, facts.breakfastDays)
        assertTrue(facts.hadBreakfast)
        assertEquals(today, facts.lastUsed)
    }

    @Test
    fun `平时吃晚饭的时刻取中间那天，记录太少不算`() {
        assertNull(facts(tx(1, "18:00"), tx(2, "18:00"), tx(3, "18:00"), tx(4, "18:00")).usualDinner)
        val usual = facts(tx(1, "17:10"), tx(2, "18:00"), tx(2, "20:30"), tx(3, "18:20"), tx(4, "21:00"), tx(5, "17:40")).usualDinner
        assertEquals(18 * 60, usual)
    }

    @Test
    fun `今天和平时用同一个时段，五点前吃的、认不出的档口都算晚饭`() {
        assertTrue(facts(tx(0, "16:50")).hadDinner)
        assertTrue(facts(tx(0, "18:10", merchant = "某某科技")).hadDinner)
        assertEquals(false, facts(tx(0, "18:10", merchant = "康桥浴室")).hadDinner)
    }

    @Test
    fun `后取到的并进来，只有半天的不盖掉原来的`() {
        val saved = mergeMealDays(emptyList(), listOf(tx(1, "07:30"), tx(1, "18:00"), tx(21, "18:00")), today)
        val merged = mergeMealDays(saved, listOf(tx(1, "19:00"), tx(0, "07:40")), today)
        assertEquals(MealDay("2026-12-27", breakfast = true, dinner = 18 * 60), merged.single { it.day == "2026-12-27" })
        assertEquals(3, merged.size)
        assertEquals(2, mergeMealDays(merged, emptyList(), LocalDate(2026, 12, 29)).size, "过了三周的去掉")
    }
}
