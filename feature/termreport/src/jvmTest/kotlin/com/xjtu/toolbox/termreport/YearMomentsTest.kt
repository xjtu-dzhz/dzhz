package com.xjtu.toolbox.termreport

import com.xjtu.toolbox.card.Transaction
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 年度札记「那一刻」的几页：只说本机真记下的，说不准的宁可不说。 */
class YearMomentsTest {
    private fun tx(d: LocalDate, hm: String, where: String, amount: Double = -12.0) =
        Transaction(time = "$d $hm:00", merchant = where, amount = amount)

    private val spring = KnownTerm("2025-2026-2", "春季学期", "2026-02-23", "2026-07-05", 19)

    @Test
    fun lateNightPrefersTheLatestAndKnowsExamWeek() {
        val hours = mapOf(LocalDate(2026, 3, 10) to setOf(1), LocalDate(2026, 6, 28) to setOf(3, 14))
        val n = lateNight(hours, emptyList(), listOf(spring))!!
        assertEquals(LocalDate(2026, 6, 28), n.date)
        assertEquals("3 点多", n.clock)
        assertTrue(n.examWeek, "6.28 在春季学期最后两周")
        assertEquals(2, n.nights)
    }

    @Test
    fun aLateSwipeGivesMinutesAndPlace() {
        val d = LocalDate(2026, 5, 9)
        val n = lateNight(mapOf(d to setOf(3)), listOf(tx(d, "03:12", "康桥苑一楼")), emptyList())!!
        assertEquals("3:12", n.clock)
        assertEquals("康桥苑", n.where)
        assertEquals(1, n.nights, "同一晚只算一个")
    }

    @Test
    fun `有放下手机的时刻就用它，那晚不再看几点开过盒子`() {
        val night = LocalDate(2026, 5, 8)
        val morning = LocalDate(2026, 5, 9)
        val hours = mapOf(morning to setOf(3), LocalDate(2026, 5, 20) to setOf(1))
        val n = lateNight(hours, emptyList(), emptyList(), mapOf(night to 26 * 60 + 13, LocalDate(2026, 5, 10) to 23 * 60))!!
        assertEquals(LateNight(morning, "2:13", null, examWeek = false, nights = 2, byPhone = true, phoneNights = 2), n)
        assertEquals(false, lateNight(hours, emptyList(), emptyList())!!.byPhone)
    }

    @Test
    fun noLateNightWhenNothingAfterMidnight() {
        val d = LocalDate(2026, 5, 9)
        assertNull(lateNight(mapOf(d to setOf(22, 23)), listOf(tx(d, "07:10", "康桥苑一楼")), emptyList()))
    }

    @Test
    fun newYearEveDinnerAtSchool() {
        val eve = LocalDate(2026, 2, 16)
        val stays = stayDays(2026, LocalDate(2026, 12, 26), listOf(tx(eve, "12:00", "梧桐苑一楼"), tx(eve, "18:12", "康桥苑一楼")))
        assertEquals(listOf("除夕"), stays.map { it.name })
        assertEquals("18:12，在康桥苑吃了年夜饭", stays.single().line)
    }

    @Test
    fun noStayWithoutASwipeThatDay() {
        assertTrue(stayDays(2026, LocalDate(2026, 12, 26), listOf(tx(LocalDate(2026, 2, 10), "12:00", "康桥苑"))).isEmpty())
    }

    @Test
    fun winterTripTellsTheLastAndFirstMealNotTheBathhouse() {
        val txs = listOf(
            tx(LocalDate(2026, 1, 17), "07:40", "康桥苑一楼"), tx(LocalDate(2026, 1, 17), "21:30", "东区温泉浴室"),
            tx(LocalDate(2026, 2, 23), "09:10", "自助补卡机"), tx(LocalDate(2026, 2, 23), "12:05", "梧桐苑二楼"),
        )
        val t = trips(listOf(LocalDate(2026, 1, 18) to 36), txs).single()
        assertEquals("寒假", t.label)
        assertEquals("7:40，在康桥苑", t.leave)
        assertEquals("12:05，在梧桐苑", t.back)
        assertEquals("梧桐苑", t.backPlace)
    }

    @Test
    fun placesAreOnlyEverWhereYouAte() {
        val day = LocalDate(2026, 4, 18)
        for (shop in listOf("东区温泉浴室", "兴华超市", "自助补卡机", "自助售货机")) {
            val swipe = tx(day, "02:10", shop)
            assertNull(mealPlace(swipe), shop)
            assertNull(lateNight(emptyMap(), listOf(swipe), emptyList()), shop)
            assertNull(DayTraces.of(null, listOf(swipe), emptyList(), emptyList(), emptyMap()).line(day, mutableSetOf())?.takeIf { shop in it }, shop)
        }
    }

    @Test
    fun aMealWithoutAMerchantNameHasNoPlace() {
        val lunch = tx(LocalDate(2026, 4, 18), "12:10", "电子账户")
        assertEquals("餐饮", com.xjtu.toolbox.card.categoryOf(lunch))
        assertNull(mealPlace(lunch))
        // 也还是一顿：说最后一顿、第一顿时不拿旁边写了地点的那顿顶替
        val named = tx(LocalDate(2026, 4, 17), "12:00", "康桥苑一楼")
        assertEquals(LocalDate(2026, 4, 18) to "12:10，在学校", lastMealOf(listOf(named, lunch), today = LocalDate(2026, 4, 30)))
    }

    @Test
    fun tripKeepsTheMealWhoseMerchantIsMissing() {
        val txs = listOf(
            tx(LocalDate(2026, 1, 16), "12:00", "康桥苑一楼"), tx(LocalDate(2026, 1, 17), "12:10", "电子账户"),
            tx(LocalDate(2026, 2, 23), "12:05", "电子账户"), tx(LocalDate(2026, 2, 24), "12:00", "梧桐苑二楼"),
        )
        val t = trips(listOf(LocalDate(2026, 1, 18) to 36), txs).single()
        assertEquals("12:10，在学校" to "12:05，在学校", t.leave to t.back)
        assertNull(t.backPlace)
    }

    @Test
    fun priciestMealAddsUpItsSwipes() {
        val txs = (1..12).map { tx(LocalDate(2026, 3, it), "12:00", "康桥苑一楼") } + listOf(
            tx(LocalDate(2026, 6, 20), "18:00", "梧桐苑二楼", -68.0),
            tx(LocalDate(2026, 6, 21), "18:00", "南洋餐厅", -40.0), tx(LocalDate(2026, 6, 21), "18:09", "南洋餐厅", -41.0),
        )
        val m = rareMoments(txs, emptyMap()).single { it.tag == "最贵的一顿" }
        assertEquals(LocalDate(2026, 6, 21), m.date)
        assertTrue("在南洋餐厅花了 ¥81" in m.line, m.line)
        val two = rareMoments(txs + tx(LocalDate(2026, 6, 21), "18:30", "梧桐苑二楼", -9.0), emptyMap()).single { it.tag == "最贵的一顿" }
        assertTrue("在学校里花了 ¥90" in two.line, two.line)
    }

    @Test
    fun gapsOutsideHolidaysAreNotTrips() {
        val txs = listOf(tx(LocalDate(2026, 4, 1), "12:00", "康桥苑"), tx(LocalDate(2026, 4, 12), "12:00", "康桥苑"))
        assertTrue(trips(listOf(LocalDate(2026, 4, 2) to 10), txs).isEmpty(), "四月的空档多半是缺流水，不当离校")
    }

    @Test
    fun windowOnlyWhenMoreSpecificThanCanteen() {
        fun days(n: Int, where: String) = List(n) { tx(LocalDate(2026, 3, it + 1), "12:00", where) }
        assertEquals("康桥苑二楼麻辣烫" to 9, topWindow(days(9, "康桥苑二楼麻辣烫")))
        assertNull(topWindow(days(9, "康桥苑")), "只有食堂名就没必要再说一遍")
        assertNull(topWindow(days(5, "康桥苑二楼麻辣烫") + days(5, "康桥苑二楼麻辣烫")), "一顿刷两次还是五次")
    }

    @Test
    fun rareMomentsPickOnceCanteenPriciestMealAndEarliestSwipe() {
        val txs = buildList {
            repeat(6) { i -> add(tx(LocalDate(2026, 3, i + 1), "12:00", "康桥苑一楼", -12.0)) }
            repeat(5) { i -> add(tx(LocalDate(2026, 4, i + 1), "12:00", "梧桐苑二楼", -14.0)) }
            add(tx(LocalDate(2026, 4, 18), "06:24", "康桥苑一楼", -6.0))
            add(tx(LocalDate(2026, 6, 21), "19:10", "南洋餐厅", -68.0))
            add(tx(LocalDate(2026, 10, 14), "12:18", "朗园餐厅", -15.0))
        }
        val moments = rareMoments(txs, emptyMap())
        assertEquals(listOf("最早的清晨", "最贵的一顿", "只去过一次"), moments.map { it.tag })
        assertTrue("朗园餐厅" in moments.last().line)
    }
}
