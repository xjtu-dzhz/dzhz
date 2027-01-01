package com.xjtu.toolbox.home

import com.xjtu.toolbox.bus.BusRun
import com.xjtu.toolbox.bus.BusStop
import com.xjtu.toolbox.jwapp.ScoreItem
import com.xjtu.toolbox.library.LibrarySeatFact
import com.xjtu.toolbox.library.MyBookingInfo
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.util.campusEpochMsOf
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDateTime

class HomeStatSourcesTest {
    private inline fun <reified T> unused(): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, _, _ -> error("建来源时不该取数") } as T

    /** 成绩卡的明细写着分数，要跟着「隐藏余额和成绩」遮住。 */
    @Test
    fun gradeLinesCarryScoresAndAreMarkedSensitive() {
        val line = gradeLines(listOf(ScoreItem(courseName = "高等数学", score = "91"))).single()
        assertTrue("91" in line.text && line.sensitive)
    }

    /** 登记漏了的话，取回来的内容首页永远显示不出来，后台还每轮白取。 */
    @Test
    fun `每个来源都登记过`() {
        val host = unused<HomeStatsHost>()
        val sources = publicHomeSources(unused(), unused(), unused(), unused(), unused()) +
            schoolHomeSources(host, unused(), undergraduate = true)
        assertEquals(emptyList(), sources.map { it.route }.filterNot(HomeStatRoutes::has))
        assertTrue(schoolHomeSources(host, unused(), undergraduate = false).none { it.route == AppRoute.Iclassface })
    }

    @Test
    fun `校车和空教室的摘要过一会儿不再显示`() {
        var now = 1_800_000_000_000L
        val store = HomeStatStore(MemoryCache { now }) { now }
        for (route in listOf(AppRoute.CampusBus, AppRoute.EmptyRoom, AppRoute.Judge)) store.push(route, HomeStat("内容"))
        now += 20 * 60_000L + 1
        assertNull(store.pushed(AppRoute.CampusBus))
        assertNull(store.pushed(AppRoute.EmptyRoom))
        assertEquals("内容", store.pushed(AppRoute.Judge)?.value)
    }

    @Test
    fun `首页的下一班是那个方向最后一班时写明末班`() {
        fun run(time: String) = BusRun("3号线", time, "创新港班车", 45, 15, "陕A", "创新港", "思源中心", listOf(BusStop("创新港"), BusStop("思源中心")))
        val runs = listOf(run("17:30"), run("22:10"))
        assertEquals("创新港 → 思源中心 · 余 30 座", nextBusStat(runs, 17 * 60)?.detail)
        assertEquals("末班 · 创新港 → 思源中心 · 余 30 座", nextBusStat(runs, 18 * 60)?.detail)
        assertNull(nextBusStat(runs, 23 * 60))
    }

    @Test
    fun `学分保留半分，整数不带小数`() {
        assertEquals(listOf("112", "112.5", "0.5", "0"), listOf(112.0, 112.5, 0.5, 0.0).map(::creditText))
    }

    @Test
    fun `昨天查到的座位不显示`() {
        val at = campusEpochMsOf(LocalDateTime(2027, 1, 1, 22, 0))
        val seat = LibrarySeatFact("A12", "北楼", "已预约", emptyList(), at)
        assertEquals("北楼 · 已预约", seatHomeStat(seat, null, at + 60_000L)?.detail)
        assertNull(seatHomeStat(seat, null, campusEpochMsOf(LocalDateTime(2027, 1, 2, 8, 0))))
    }

    /** 座位只由本机记录给：摘要里也存一份的话，取消或隔天之后旧座位会再冒出来。 */
    @Test
    fun `有座位的预约不写进摘要`() {
        val now = 1_800_000_000_000L
        val store = HomeStatStore(MemoryCache { now }) { now }
        val booking = MyBookingInfo("A12", "北楼", "已预约", emptyMap())
        store.push(AppRoute.Library, bookingHomeStat(booking))
        assertNull(store.pushed(AppRoute.Library))
        store.push(AppRoute.Library, bookingHomeStat(booking.copy(seatId = null)))
        assertEquals("北楼 · 已预约", store.pushed(AppRoute.Library)?.detail)
    }
}
