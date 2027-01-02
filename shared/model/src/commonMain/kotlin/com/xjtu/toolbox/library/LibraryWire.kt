package com.xjtu.toolbox.library

import kotlinx.serialization.Serializable

// 网页接口 `/api/library*` 的数据格式：服务端写、网页端读，两边用同一份。

/** `GET /api/library/campus` 的 `data`。 */
@Serializable
data class LibraryCampusData(
    val current: LibraryCampusDto? = null,
    val campuses: List<LibraryCampusDto> = emptyList(),
    val queryableFloors: List<String>? = null,
    /** 能力开关：本部署能预约/换座/执行动作。 */
    val canBook: Boolean = false,
    /** 能力开关：布局与平面图端点都在。 */
    val hasSeatPlan: Boolean = false,
)

@Serializable
data class LibraryCampusDto(val code: String = "", val name: String = "")

/** `GET /api/library/areas` 的 `data`。 */
@Serializable
data class LibraryAreasData(
    val floor: String? = null,
    val areaCount: Int = 0,
    /** 每一层都拉到了才为 true；有楼层失败时区域表不全，客户端不能据此判「外校区」。 */
    val complete: Boolean = true,
    val areas: List<LibraryAreaRow> = emptyList(),
    /** 区域码 → 空座/总数；只有 `scount` 里**有统计**的区域才在（`:data` 同判据）。 */
    val totals: Map<String, AreaTotals> = emptyMap(),
)

@Serializable
data class LibraryAreaRow(
    val code: String = "",
    val name: String = "",
    val floor: String? = null,
    /** 统计没到 = null（不拿 0 冒充「满了」）。 */
    val available: Int? = null,
    val total: Int? = null,
)

@Serializable
data class AreaTotals(val available: Int = 0, val total: Int = 0)

/** `GET /api/library/seats` 的 `data`。 */
@Serializable
data class LibrarySeatsData(
    val area: String = "",
    val total: Int = 0,
    val available: Int = 0,
    val seats: List<SeatRow> = emptyList(),
)

@Serializable
data class SeatRow(val seatId: String = "", val available: Boolean = false)

/** `GET /api/library/my` 的 `data`。 */
@Serializable
data class MyBookingData(
    /** `null` = 页面明确说「没有预约」。 */
    val my: MyBookingInfoDto? = null,
)

@Serializable
data class MyBookingInfoDto(
    val seatId: String? = null,
    val area: String? = null,
    val statusText: String? = null,
    /** 「取消预约」「入馆签到」… → 上游那条动作地址。 */
    val actionUrls: Map<String, String> = emptyMap(),
)
