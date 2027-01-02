package com.xjtu.toolbox.card

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.datetime.LocalDate

class MealReportTest {

    private fun tx(time: String, merchant: String, amount: Double) =
        Transaction(time = time, merchant = merchant, amount = amount)

    private val sample = listOf(
        tx("2026-03-01 07:12:00", "康桥苑一楼包子", -4.0),
        tx("2026-03-01 12:05:00", "康桥苑二楼盖饭", -14.0),
        tx("2026-03-02 07:40:00", "康桥苑一楼包子", -5.0),
        tx("2026-03-02 22:30:00", "梧桐苑烧烤", -26.0),
        tx("2026-03-03 01:10:00", "瑞幸咖啡", -9.9),
        tx("2026-03-03 15:00:00", "超市", -30.0),
        tx("2026-03-04 09:00:00", "充值", 100.0),
    )

    @Test
    fun `算出顿数、最常去的食堂、最早最晚`() {
        val r = MealReport.build(sample)!!
        assertEquals(5, r.meals)
        assertEquals(58.9, r.mealSpend, 0.001)
        assertEquals(88.9, r.totalSpend, 0.001)
        assertEquals(LocalDate(2026, 3, 1), r.from)
        assertEquals(LocalDate(2026, 3, 3), r.to)
        assertEquals("康桥苑" to 3, r.canteen)
        assertEquals("康桥苑一楼包子" to 2, r.stall)
        assertEquals("2026-03-01 07:12:00", r.earliest?.time)
        // 凌晨一点那杯咖啡算前一天深夜，比 22:30 还晚
        assertEquals("2026-03-03 01:10:00", r.latest?.time)
        assertEquals(2, r.breakfastDays)
        assertEquals(2, r.lateNights)
        assertEquals(1, r.drinks)
        assertEquals(-26.0, r.priciest!!.amount, 0.001)
        assertEquals("早八战神", r.persona)
    }

    /** 打了饭又去旁边窗口添个菜，是一顿，不是两顿；和分析页的顿数、每顿多少钱对得上。 */
    @Test
    fun `一顿刷几次卡只算一顿，也只算去了一次`() {
        val extra = tx("2026-03-01 12:09:00", "康桥苑二楼盖饭", -3.0)
        val r = MealReport.build(sample + extra)!!
        assertEquals(5, r.meals)
        assertEquals("康桥苑" to 3, r.canteen)
        assertEquals(1, r.favoriteMerchants.toMap()["康桥苑二楼盖饭"])
        val times = analyzeMealTimes(sample + extra).first
        assertEquals(times.values.sumOf { it.count }, r.meals)
        assertEquals(CampusCardAnalysis.perMeal(times)!!, r.avgMeal, 0.001)
    }

    @Test
    fun `十点多吃的也算早饭，和分析页一致`() {
        assertEquals(3, MealReport.build(sample + tx("2026-03-05 10:30:00", "康桥苑一楼包子", -4.0))!!.breakfastDays)
    }

    @Test
    fun `没写商户名的是一顿饭，但不是一家档口`() {
        val unnamed = (5..9).map { tx("2026-03-0$it 12:00:00", "电子账户", -12.0) }
        val r = MealReport.build(sample + unnamed)!!
        assertEquals(10, r.meals)
        assertEquals("康桥苑一楼包子" to 2, r.stall)
    }

    @Test
    fun `没吃过饭返回 null`() {
        assertNull(MealReport.build(listOf(tx("2026-03-03 15:00:00", "超市", -30.0))))
    }

    /** 商户名看不出卖什么的也是吃饭花的钱，归「其他」排在最后；漏掉它，各类加起来就比餐饮总额少。 */
    @Test
    fun `主食构成加起来等于餐饮总额`() {
        val all = sample + tx("2026-03-04 12:00:00", "康桥苑一楼档口", -80.0)
        val food = breakdownFood(all)
        assertEquals(categorizeSpending(all).getValue("餐饮"), food.values.sum(), 0.001)
        assertEquals("其他" to 80.0, food.entries.last().toPair())
    }
}
