package com.xjtu.toolbox.library

import com.xjtu.toolbox.library.l10n.LibraryStringsTable

internal enum class RecommendationReason { SOCKET, COMFORT, LAST, NEARBY }

internal data class SeatRecommendation(
    val areaCode: String,
    val seatId: String,
    val reason: RecommendationReason,
    /** 座位在别的区域时的区域名：各区域的座号会重复，只写座号认不出是哪一个。 */
    val otherArea: String? = null,
) {
    fun label(strings: LibraryStringsTable): String = listOfNotNull(reasonLabel(strings), otherArea).joinToString(" · ")

    private fun reasonLabel(strings: LibraryStringsTable): String = when (reason) {
        RecommendationReason.SOCKET -> strings.recommendationSocket(seatId)
        RecommendationReason.COMFORT -> strings.recommendationComfort(seatId)
        RecommendationReason.LAST -> strings.recommendationLast(seatId)
        RecommendationReason.NEARBY -> strings.recommendationNearby(seatId)
    }
}

/**
 * 当前区域的推荐只使用已确认的座位状态。跨区域可以推荐同校区上次座位的查询结果。
 * 设施、舒适度和预约记录都没有时不推荐。
 */
internal fun seatRecommendations(
    areaCode: String,
    plan: PlanDockContext?,
    list: List<SeatInfo>,
    mySeatId: String?,
    last: SeatSuggestion?,
    campus: LibraryCampus,
    areaName: (String) -> String,
): List<SeatRecommendation> {
    if (areaCode.isEmpty() || plan?.fresh == false) return emptyList()
    val planSeats = plan?.seats.orEmpty()
    val states = if (plan != null) planSeats.associate { it.seatId to SeatOccupancy.of(it) }
    else list.associate { it.seatId to SeatOccupancy.of(it) }
    val free = planSeats.filter { it.available && it.seatId != mySeatId }
    val socket = plan?.let { bestSocketSeat(free, it.comfort, it.hasSocket) }
    val comfortable = plan?.let { SeatComfort.best(free.filter { seat -> seat != socket }, it.comfort, 1).firstOrNull() }
    val history = last?.takeIf { it.seat.campusId == campus.id }?.let {
        if (it.seat.areaCode == areaCode) suggestSeat(it.seat, campus, states) else it
    }
    return buildList {
        socket?.let { add(SeatRecommendation(areaCode, it.seatId, RecommendationReason.SOCKET)) }
        comfortable?.let { add(SeatRecommendation(areaCode, it.seatId, RecommendationReason.COMFORT)) }
        history?.recommendation()?.let {
            add(if (it.areaCode == areaCode) it else it.copy(otherArea = areaName(it.areaCode)))
        }
    }.distinctBy { it.areaCode to it.seatId }
}

private fun SeatSuggestion.recommendation(): SeatRecommendation? = when (this) {
    is SeatSuggestion.Free -> SeatRecommendation(seat.areaCode, seat.seatId, RecommendationReason.LAST)
    is SeatSuggestion.Taken -> nearby.firstOrNull()?.let { SeatRecommendation(seat.areaCode, it, RecommendationReason.NEARBY) }
    else -> null
}

internal fun bestSocketSeat(
    seats: List<PlanSeat>,
    comfort: Map<String, SeatComfort.Comfort>,
    hasSocket: (PlanSeat) -> Boolean,
): PlanSeat? = seats.asSequence().filter(hasSocket).maxByOrNull { comfort[it.seatId]?.score ?: 0f }
