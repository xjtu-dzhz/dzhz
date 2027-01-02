package com.xjtu.toolbox.termreport

import com.xjtu.toolbox.card.CampusCardSnapshot
import com.xjtu.toolbox.card.CardInfo
import com.xjtu.toolbox.card.Transaction
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MealStoryTest {
    private fun visit(month: Int, day: Int, place: String, minute: Int = 12 * 60, slot: String = "午餐") =
        MealVisit(LocalDate(2026, month, day), slot, minute, place, canteenOf(place))

    /** 从 [month] 月 [day] 日起，连着 [n] 天午饭都在 [place]。 */
    private fun run(month: Int, day: Int, n: Int, place: String) =
        (0 until n).map { visit(month, day, place).copy(date = LocalDate(2026, month, day).plus(it, DateTimeUnit.DAY)) }

    private fun tx(time: String, merchant: String, amount: Double = -8.0) = Transaction(time = time, merchant = merchant, amount = amount)

    @Test
    fun `同一顿在一处刷几次卡只算去了一次`() {
        val visits = mealVisits(
            listOf(
                tx("2026-03-02 12:10:00", "康桥苑一楼面食"), tx("2026-03-02 12:12:30", "康桥苑一楼面食", -2.0),
                tx("2026-03-02 17:40:00", "康桥苑一楼面食"), tx("2026-03-03 12:05:00", "梧桐苑二楼小炒"),
            ),
        )
        assertEquals(listOf(12 * 60 + 10, 17 * 60 + 40, 12 * 60 + 5), visits.map { it.minute })
        assertEquals(listOf("康桥苑", "康桥苑", "梧桐苑"), visits.map { it.canteen })
    }

    @Test
    fun `没吃几顿的月份跳过，凑不到半年不排`() {
        val months = (3..7).flatMap { run(it, 1, 6, "康桥苑一楼面食") }
        assertEquals(emptyList(), monthlyPlaces(months + run(8, 1, 3, "朗园")))
        assertEquals((3..7).toList() + 9, monthlyPlaces(months + run(8, 1, 3, "朗园") + run(9, 1, 5, "朗园")).map { it.month })
    }

    @Test
    fun `连着几天断了就重新数`() {
        val visits = run(4, 1, 3, "康桥苑一楼面食") + run(4, 5, 4, "康桥苑一楼面食") + run(5, 1, 2, "朗园")
        assertEquals(PlaceStreak("康桥苑一楼面食", LocalDate(2026, 4, 5), 4), longestStreak(visits))
        assertNull(longestStreak(run(5, 1, 2, "朗园")))
    }

    @Test
    fun `后来还在学校吃了很久，才说再没去过`() {
        val before = run(3, 1, 12, "梧桐苑二楼麻辣烫")
        assertNull(fadedPlace(before + run(3, 20, 20, "康桥苑一楼面食"), 40), "可能只是放假了")
        assertEquals(
            FadedPlace("梧桐苑二楼麻辣烫", 12, LocalDate(2026, 3, 1), LocalDate(2026, 3, 12)),
            fadedPlace(before + run(3, 20, 60, "康桥苑一楼面食"), 40),
        )
    }

    @Test
    fun `上下半年比的是占比，吃得少的半年不比`() {
        val first = run(3, 1, 60, "康桥苑") + run(5, 1, 20, "朗园")
        val second = run(9, 1, 20, "康桥苑") + run(10, 1, 40, "朗园")
        val (more, less) = canteenShares(first + second, LocalDate(2026, 7, 1))
        assertEquals(CanteenShare("朗园", 25, 67), more)
        assertEquals(CanteenShare("康桥苑", 75, 33), less)
        assertEquals(null to null, canteenShares(first + run(9, 1, 39, "朗园"), LocalDate(2026, 7, 1)))
    }

    @Test
    fun `一顿跑了两个食堂，常去的那家占比不变`() {
        val both = run(3, 1, 40, "康桥苑") + run(9, 1, 40, "康桥苑") + run(9, 1, 40, "朗园")
        val (more, less) = canteenShares(both, LocalDate(2026, 7, 1))
        assertEquals(CanteenShare("朗园", 0, 100), more)
        assertNull(less)
    }

    @Test
    fun `没写商户名的那笔也算几点吃的`() {
        val txs = (0 until 20).flatMap {
            val d = LocalDate(2026, 3, 1).plus(it, DateTimeUnit.DAY)
            listOf(tx("$d 11:30:00", "电子账户"), tx("$d 12:15:00", "康桥苑一楼面食"))
        }
        val story = mealStory(txs, days = 130, split = LocalDate(2026, 5, 1))!!
        assertEquals(11 * 60 + 30, story.clocks.single().usual)
        assertEquals(listOf("康桥苑" to 20), story.canteens)
    }

    @Test
    fun `学期短，门槛跟着放低，前后两半按给的那天分`() {
        fun lunches(from: LocalDate, n: Int, merchant: String) =
            (0 until n).map { tx("${from.plus(it, DateTimeUnit.DAY)} 12:05:00", merchant) }
        val txs = lunches(LocalDate(2026, 3, 1), 45, "梧桐苑二楼麻辣烫") + lunches(LocalDate(2026, 5, 1), 45, "康桥苑一楼面食")
        val term = mealStory(txs, days = 130, split = LocalDate(2026, 5, 1))!!
        assertEquals(CanteenShare("康桥苑", 0, 100), term.more)
        assertNull(mealStory(txs, days = 365, split = LocalDate(2026, 7, 1))!!.more, "下半年还没吃")

        val short = txs.take(20) + txs.takeLast(25)
        assertEquals("梧桐苑二楼麻辣烫", mealStory(short, 130, LocalDate(2026, 5, 1))!!.faded?.place)
        assertEquals(45, mealStory(short, 130, LocalDate(2026, 5, 1))!!.receipt?.count)
        val year = mealStory(short, 365, LocalDate(2026, 7, 1))!!
        assertNull(year.faded)
        assertNull(year.receipt)
    }

    @Test
    fun `几点吃按当天第一次刷卡算，记得太少的那顿不说`() {
        val lunch = run(3, 1, 20, "康桥苑").mapIndexed { i, v -> v.copy(minute = if (i < 10) 11 * 60 + 30 else 12 * 60 + 30) }
        val again = visit(3, 1, "朗园", 13 * 60)
        val dinner = run(3, 1, 19, "康桥苑").map { it.copy(slot = "晚餐", minute = 18 * 60) }
        assertEquals(listOf(MealClock("午餐", 11 * 60 + 30, 12 * 60, 12 * 60 + 30)), mealClocks(lunch + again + dinner))
    }

    @Test
    fun `换没换口味，照百分比说`() {
        fun line(more: CanteenShare?, less: CanteenShare?) = changedLine(MealSpan.YEAR, more, less)!!
        assertTrue("上半年常去康桥苑，下半年常去朗园" in line(CanteenShare("朗园", 25, 67), CanteenShare("康桥苑", 75, 33)))
        val stillFirst = line(CanteenShare("朗园", 2, 12), CanteenShare("康桥苑", 60, 45))
        assertFalse("下半年常去朗园" in stillFirst, stillFirst)
        val always = line(CanteenShare("康桥苑", 35, 50), CanteenShare("朗园", 30, 15))
        assertFalse("上半年常去朗园" in always, always)
        val dropped = line(CanteenShare("朗园", 4, 14), CanteenShare("康桥苑", 40, 16))
        assertFalse("没落下" in dropped, dropped)
        assertFalse("才吃熟" in line(CanteenShare("康桥苑", 35, 50), null))
        assertTrue("才吃熟" in line(CanteenShare("康桥苑", 4, 20), null))
    }

    /** 校园卡存着的那份够长就直接用，只到年中的不能当成整年。 */
    @Test
    fun `流水先用存着的，没齐不当成齐了`() = runBlocking {
        val env = FakeTermReportEnv(
            card = CampusCardSnapshot(
                CardInfo(), listOf(tx("2027-06-04 12:00:00", "康桥苑"), tx("2027-02-03 12:00:00", "朗园"), tx("2026-12-30 12:00:00", "梧桐苑")),
                "2026-09-01", "2027-06-04", transactionsComplete = true,
            ),
        )
        assertEquals(listOf("朗园"), termCardTransactions(env, "a", "2026-2027-1", LocalDate(2027, 1, 1), LocalDate(2027, 3, 1))?.map { it.merchant })
        assertNull(termCardTransactions(env, "a", "2026-2027-2", LocalDate(2027, 3, 1), LocalDate(2027, 7, 4)))
        assertFalse(yearCardComplete(env, "a", 2027, LocalDate(2027, 6, 4)), "存的那天还没过完，晚上的可能没有")
        assertEquals(2, yearCardTransactions(env, "a", 2027, LocalDate(2027, 6, 1))?.size, "去年的不算")
        assertFalse(yearCardComplete(env, "a", 2027, LocalDate(2027, 12, 26)))
    }

    @Test
    fun `海报上最常去的和猜食堂那页是同一家`() {
        val card = demoTermReport().card!!
        assertEquals("自选餐" to 80, card.copy(eating = MealStory(canteens = listOf("自选餐" to 80, "康桥苑" to 60))).topCanteen)
        assertEquals(card.meal?.canteen, card.copy(eating = null).topCanteen)
    }

    private fun report(meals: MealStory?) = YearReport(2026, LocalDate(2026, 1, 1), LocalDate(2026, 12, 26),
        null, null, null, null, null, null, null, null, null, meals = meals, author = "<b>小明")

    @Test
    fun `猜食堂只标一个答案，名字转义，前两名一样多就不猜`() {
        val html = report(MealStory(canteens = listOf("康<桥苑" to 30, "梧桐苑" to 20, "朗园" to 10))).toHtml()
        assertEquals(1, Regex("class=\"gs-o right\"").findAll(html).count())
        assertTrue("class=\"gs-o right\" data-n=\"30\"><span>康&lt;桥苑</span>" in html)
        assertFalse("data-toc=\"先猜一下\"" in report(MealStory(canteens = listOf("a" to 30, "b" to 30, "c" to 10))).toHtml())
    }

    @Test
    fun `小票的金额能打码，长度按一笔一行算`() {
        val receipt = MealReceipt(listOf(ReceiptLine("康桥苑", 612, 7458.7)), null, 612, 7458.7)
        assertEquals(244, receipt.lengthCm)
        val html = report(MealStory(receipt = receipt)).toHtml()
        assertEquals(2, Regex("<span class=\"sens\">7458.70</span>").findAll(html).count())
        assertTrue("有 2.4 米长" in html)
    }

    @Test
    fun `末页写对干支，称呼转义，没有流水也有这一页`() {
        val html = report(null).toHtml()
        assertTrue("二〇二六　岁在丙午" in html && "&lt;b&gt;小明　著" in html)
        assertFalse("写成<br>" in html)
        assertEquals("丁未", ganzhi(2027))
    }

    @Test
    fun `学期札记用学期的叫法，猜过食堂就不再列一遍最常去`() {
        val html = demoTermReport().toHtml()
        assertTrue("这学期，<br>你在哪儿吃得最多？" in html && "前半学期常去梧桐苑，后半学期常去南洋餐厅" in html)
        assertFalse("上半年" in html || "下半年" in html)
        val meals = html.substringAfter("data-toc=\"吃饭\"").substringBefore("</section>")
        assertTrue("一般 <em>12:11</em>" in meals)
        assertFalse("最常去" in meals)
        assertTrue(".gs-o{" in html && ".rc{" in html && ".cp-f{" in html, "这几页的样式学期札记也要有")
    }

    @Test
    fun `学期札记的末页按开学那年写干支`() {
        val autumn = demoTermReport()
        assertTrue("二〇二五年秋　岁在乙巳" in autumn.toHtml(), "放寒假时还没过年")
        val spring = autumn.copy(term = autumn.term.copy(code = "2025-2026-2", start = "2026-03-02", end = "2026-07-12"))
        assertTrue("二〇二六年春　岁在丙午" in spring.toHtml())
    }

    @Test
    fun `课连着上要几天，不到三天不说`() {
        assertEquals("486 节课，不吃不睡连着上，要上 17 天", Equivalents.nonstopLine(486))
        assertNull(Equivalents.nonstopLine(86))
        assertTrue("要上 28 天" in demoYearReport().toHtml())
    }
}
