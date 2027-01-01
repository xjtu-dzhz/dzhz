package com.xjtu.toolbox.home

import com.xjtu.toolbox.library.LibrarySeatFact
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.util.campusEpochMsOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDateTime

class HomeStatSourcesTest {
    /** 登记漏了的话，取回来的内容首页永远显示不出来，后台还每轮白取。 */
    @Test
    fun `每个来源的摘要都读得到`() {
        val now = 1_800_000_000_000L
        val store = HomeStatStore(MemoryCache { now }) { now }
        for (route in HomeStatRoutes.PUBLIC + HomeStatRoutes.SCHOOL) {
            assertTrue(HomeStatRoutes.has(route))
            if (route == AppRoute.CampusCard || route == AppRoute.YellowPage) continue
            store.push(route, HomeStat("内容"))
            assertTrue(route.id in HomeStatRoutes.SUMMARIES, route.id)
        }
    }

    @Test
    fun `校车和空教室的摘要十分钟后不再显示`() {
        var now = 1_800_000_000_000L
        val store = HomeStatStore(MemoryCache { now }) { now }
        for (route in listOf(AppRoute.CampusBus, AppRoute.EmptyRoom, AppRoute.Judge)) store.push(route, HomeStat("内容"))
        now += 10 * 60_000L + 1
        assertNull(store.pushed(AppRoute.CampusBus))
        assertNull(store.pushed(AppRoute.EmptyRoom))
        assertEquals("内容", store.pushed(AppRoute.Judge)?.value)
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
}
