package com.xjtu.toolbox.library

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LibrarySeatRecommendationsTest {
    private val campus = LibraryCampus.XINGQING
    private val area = "west3B"

    @Test
    fun `有插座的空位排在更好坐的空位前面并跳过自己的座位`() {
        val seats = listOf(seat("037"), seat("038"), seat("039"), seat("040", PlanSeat.INSIDE))
        val comfort = mapOf("037" to comfort(1f), "038" to comfort(0.9f), "039" to comfort(0.5f))
        val plan = PlanDockContext(true, seats, null, { it.seatId != "038" }, comfort)

        assertEquals(
            listOf(
                SeatRecommendation(area, "039", RecommendationReason.SOCKET),
                SeatRecommendation(area, "038", RecommendationReason.COMFORT),
            ),
            recommend(plan = plan, mySeatId = "037"),
        )
    }

    @Test
    fun `未刷新的平面图不推荐缓存里的空位`() {
        val plan = PlanDockContext(false, listOf(seat("038")), null, { true }, emptyMap())
        assertTrue(recommend(plan = plan).isEmpty())
    }

    @Test
    fun `上次座位已占用时按当前列表推荐相邻空位`() {
        val last = SeatSuggestion.Free(LastSeat(campus.id, area, "038"))
        val list = listOf(SeatInfo("038", false), SeatInfo("039", true), SeatInfo("040", true))

        assertEquals(listOf(SeatRecommendation(area, "039", RecommendationReason.NEARBY)), recommend(list = list, last = last))
    }

    @Test
    fun `没有历史和设施数据时不推荐`() {
        assertTrue(recommend(list = listOf(SeatInfo("037", false), SeatInfo("038", true))).isEmpty())
    }

    @Test
    fun `上次预约的座位在别的区域时带上区域名`() {
        val last = SeatSuggestion.Free(LastSeat(campus.id, "north4west", "038"))
        assertEquals(
            listOf(SeatRecommendation("north4west", "038", RecommendationReason.LAST, otherArea = "north4west 的名字")),
            recommend(list = listOf(SeatInfo("038", true)), last = last),
        )
    }

    private fun recommend(
        plan: PlanDockContext? = null,
        list: List<SeatInfo> = emptyList(),
        mySeatId: String? = null,
        last: SeatSuggestion? = null,
    ) = seatRecommendations(area, plan, list, mySeatId, last, campus) { "$it 的名字" }

    private fun comfort(score: Float) = SeatComfort.Comfort(score, wallSides = 0, aisleSides = 0, crowd = 0f)

    private fun seat(id: String, status: Int = PlanSeat.FREE) = PlanSeat(seatId = id, status = status)
}
