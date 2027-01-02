package com.xjtu.toolbox.core.net

import kotlinx.serialization.json.decodeFromJsonElement
import com.xjtu.toolbox.library.MyBookingData
import com.xjtu.toolbox.library.LibrarySeatsData
import com.xjtu.toolbox.library.LibraryAreaRow
import com.xjtu.toolbox.library.LibraryAreasData
import com.xjtu.toolbox.library.LibraryCampusData
import com.xjtu.toolbox.network.l10n.NetworkStrings
import com.xjtu.toolbox.library.AreaStats
import com.xjtu.toolbox.library.BookResult
import com.xjtu.toolbox.library.LibraryCampus
import com.xjtu.toolbox.library.LibrarySeatQr
import com.xjtu.toolbox.library.LibrarySeatStatus
import com.xjtu.toolbox.library.LibrarySource
import com.xjtu.toolbox.library.MyBookingInfo
import com.xjtu.toolbox.library.SeatInfo
import com.xjtu.toolbox.library.SeatLayout
import com.xjtu.toolbox.library.SeatResult
import com.xjtu.toolbox.util.AppJson
import io.ktor.client.HttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.JsonObject

/** 图书馆座位的网页端取数，走 `:server`（`docs/api-contract.md`）（Android 端走 `:app` 的 `AppLibrarySource`）。 */
class CampusLibraryApi(
    private val client: HttpClient,
    private val baseUrl: String = "",
) : LibrarySource {

    /** serve 的 `/api/library/campus` 报的两个能力开关（拉到响应后才更新）。 */
    private var serveCanBook = false
    private var serveHasSeatPlan = false

    /** 「我的预约」报出来的动作地址 → 动作文案（`actionUrls` 的反表）。 */
    private var serveUrlToLabel: Map<String, String> = emptyMap()

    /** [restoreCampus] 要用的进程级作用域。 */
    private val restoreScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** 能不能在屏上做预约 / 换座 / 退座（见 [LibrarySource.canBook]）。 */
    override val canBook: Boolean get() = serveCanBook

    /** 有没有座位布局与平面图（见 [LibrarySource.hasSeatPlan]）。 */
    override val hasSeatPlan: Boolean get() = serveHasSeatPlan && SERVE_PLAN_ENDPOINTS_READY

    // ─── 读 ────────────────────────────────────────────────────

    override suspend fun campus(): LibraryCampus? {
        val data = AppJson.decodeFromJsonElement<LibraryCampusData>(getData("/api/library/campus"))
        serveCanBook = data.canBook
        serveHasSeatPlan = data.hasSeatPlan
        return LibraryCampus.byId(data.current?.code?.trim())
    }

    override suspend fun areas(floorCode: String): Map<String, String> {
        val data = AppJson.decodeFromJsonElement<LibraryAreasData>(getData("/api/library/areas", "floor" to floorCode))
        // 与 :app 的 getFloorAreas 同一个判据：空白码/空白名跳过
        val rows = data.areas.filter { it.code.isNotBlank() && it.name.isNotBlank() }
        rows.forEach { rememberArea(it, floorCode) }
        return rows.associate { it.code to it.name }
    }

    override suspend fun seats(areaCode: String): SeatResult {
        val data = AppJson.decodeFromJsonElement<LibrarySeatsData>(getData("/api/library/seats", "area" to areaCode))
        val seats = data.seats.filter { it.seatId.isNotBlank() }
            .map { SeatInfo(seatId = it.seatId, available = it.available) }
            .sortedWith(SEAT_ORDER)
        // 附带的就是本端已经学到的那份区域统计，不为它多打一枪
        return SeatResult.Success(seats, areaStats())
    }

    /** 没有布局端点（见 [hasSeatPlan]）；屏与 ViewModel 都不会走到这里。 */
    override suspend fun seatLayout(areaCode: String): SeatLayout = noEndpoint(NetworkStrings.current.libraryFeatureSeatLayout)

    /** 没有平面图图片端点（见 [hasSeatPlan]）；屏与 ViewModel 都不会走到这里。 */
    override suspend fun planBase(areaCode: String): ByteArray? = noEndpoint(NetworkStrings.current.libraryFeaturePlanBase)

    /** 同上。 */
    override suspend fun planTiles(areaCode: String): Map<Int, ByteArray> = noEndpoint(NetworkStrings.current.libraryFeaturePlanTiles)

    override suspend fun myBooking(): Result<MyBookingInfo?> {
        val my = AppJson.decodeFromJsonElement<MyBookingData>(getData("/api/library/my")).my ?: return Result.success(null)
        serveUrlToLabel = my.actionUrls.entries.filter { it.value.isNotBlank() }.associate { (label, url) -> url.trim() to label }
        return Result.success(
            MyBookingInfo(
                seatId = blankToNull(my.seatId),
                area = blankToNull(my.area),
                statusText = blankToNull(my.statusText),
                actionUrls = my.actionUrls,
            ),
        )
    }

    /** 没有 `/qavail/` 这一档（那是 :app 直连图书馆站点的查询）；扫码那条入口只在 App 上，走不到这里。 */
    override suspend fun seatAvailability(qr: LibrarySeatQr): LibrarySeatStatus = noEndpoint(NetworkStrings.current.libraryFeatureSeatAvail)

    // ─── 本端已知的旁证（:`app` 那边是 LibraryApi 里那几张「学到的表」）──────

    override fun areaStats(): Map<String, AreaStats> = areaStats

    override fun areaNameOf(areaCode: String): String = areaNames[areaCode] ?: areaCode

    override fun floorOfArea(areaCode: String): String? = areaFloors[areaCode]

    /**
     * 与 `:shared:data` 的 `LibraryApi.isForeignArea` 同一个判据：**整个校区预热完**才下结论。
     * 只翻过一层楼时 [areaNames] 也不为空，那时拿它判「外校区」会把本校区别的楼层误判出去、拦下换座。
     */
    override fun isForeignArea(areaName: String?): Boolean {
        if (areaName.isNullOrBlank() || !campusWarmed) return false
        // ⚠️ 比的是**名字**那一侧，不是区域码
        return areaName !in areaNames.values
    }

    /** [warmCampusAreas] 拉到了**完整的**全校区区域表之后才为 true（serve 有楼层失败时回 `complete: false`）。 */
    private var campusWarmed = false

    override suspend fun warmCampusAreas(campus: LibraryCampus) {
        // 一次请求就是全校区那一份（区域名 + 楼层 + 空座统计）
        val data = AppJson.decodeFromJsonElement<LibraryAreasData>(getData("/api/library/areas"))
        // 整表替换，不往旧表里追加：上一个校区的区域留着，判外校区时会被当成本校区的
        forgetAreas()
        data.areas.forEach { rememberArea(it, null) }
        campusWarmed = data.complete
    }

    private fun forgetAreas() {
        areaNames = emptyMap()
        areaFloors = emptyMap()
        areaStats = emptyMap()
        campusWarmed = false
    }

    // ─── 写──────────────────────────

    /**
     * serve 回 409 是确定没切（返回 false）；其它失败（502 提交出错等）学校可能已经切了，抛出交给调用方按结果不明处理。
     * 切了或可能切了，学到的区域都作废，等下一次预热。
     */
    override suspend fun switchCampus(campus: LibraryCampus): Boolean {
        val outcome = client.serveAction(baseUrl, LIBRARY_ACTION_PATH, actionBody("switch_campus", "campus" to campus.id))
        if (outcome.ok) {
            forgetAreas()
            return true
        }
        if (outcome.code == 409) return false
        forgetAreas()
        throw IllegalStateException(outcome.message.ifBlank { NetworkStrings.current.librarySwitchCampusUnconfirmed })
    }

    override suspend fun bookSeat(seatId: String, areaCode: String, autoSwap: Boolean): BookResult =
        postAction("seat", "seatId" to seatId, "area" to areaCode, "autoSwap" to autoSwap.toString())

    override suspend fun swapSeat(seatId: String, areaCode: String): BookResult =
        postAction("change", "seatId" to seatId, "area" to areaCode)

    override suspend fun action(actionUrl: String): BookResult {
        // 地址 → 标签 → 动作码：地址必须是「我的预约」刚报出来的那一条（反表见 [myBooking]），
        // 标签在这四个里才有人画这个按钮（`/api/library/action` 的动作表）。
        val label = serveUrlToLabel[actionUrl]
            ?: throw IllegalStateException(NetworkStrings.current.libraryUnexpectedActionUrl(actionUrl))
        return postAction(SERVE_PAGE_ACTION_CODES[label]
            ?: throw IllegalStateException(NetworkStrings.current.libraryUnknownAction(label)))
    }

    /** 离开本页时把账号校区切回去（[restoreCampus] 的约定见 `LibrarySource`）。 */
    override fun restoreCampus(campus: LibraryCampus, onRestored: () -> Unit) {
        restoreScope.launch {
            if (runCatching { switchCampus(campus) }.getOrDefault(false)) onRestored()
        }
    }

    // ─── 内部 ──────────────────────────────────────────────────

    // 下面三张表在请求协程里写、在界面上读（areaStats() 还会被拷走）。commonMain 带 wasm 目标用不了
    // java.util.concurrent，于是每次写都换一张新的只读表：读的一方拿到的永远是完整快照，不会边遍历边被改。

    /** 区域码 → 中文名（`areas` / `warmCampusAreas` 学到的；与 `:app` 的 `learnedAreaNames` 同一件事）。 */
    private var areaNames: Map<String, String> = emptyMap()

    /** 区域码 → 所在楼层码（同一批请求里学到的）。 */
    private var areaFloors: Map<String, String> = emptyMap()

    /** 区域码 → 空座/总数（`:app` 的 `cachedAreaStats`）。 */
    private var areaStats: Map<String, AreaStats> = emptyMap()

    /** 把一行 `areas[]` 记进「学到的表」。[floorCode] 是行里 `floor` 为空时的兜底（就是请求的那一层）。 */
    private fun rememberArea(row: LibraryAreaRow, floorCode: String?) {
        val code = row.code
        if (code.isBlank()) return
        if (row.name.isNotBlank()) areaNames = areaNames + (code to row.name)
        val floor = blankToNull(row.floor) ?: floorCode
        if (floor != null) areaFloors = areaFloors + (code to floor)
        // total/available 缺一个就当上游没有这个区域的统计，不进表
        val total = row.total ?: return
        val available = row.available ?: return
        areaStats = areaStats + (code to AreaStats(available = available, total = total))
    }

    private fun noEndpoint(what: String): Nothing =
        throw RuntimeException(NetworkStrings.current.libraryNoEndpoint(what))

    private fun blankToNull(value: String?): String? = value?.trim()?.takeIf { it.isNotEmpty() }

    /** 打一发 `/api/library/action`，请求体手拼。 */
    private suspend fun postAction(action: String, vararg extra: Pair<String, String>): BookResult {
        val outcome = client.serveAction(baseUrl, LIBRARY_ACTION_PATH, actionBody(action, *extra))
        val verified = (outcome.data?.get("verified") as? JsonPrimitive)?.booleanOrNull ?: true
        return BookResult(outcome.ok, outcome.message, verified = verified)
    }

    private fun actionBody(action: String, vararg extra: Pair<String, String>): String =
        buildString {
            append("{\"action\":")
            append(AppJson.encodeToString(JsonPrimitive(action)))
            for ((key, value) in extra) {
                append(",\"$key\":")
                append(AppJson.encodeToString(JsonPrimitive(value)))
            }
            append('}')
        }

    private suspend fun getData(path: String, vararg query: Pair<String, String>): JsonObject =
        client.serveData(NetworkStrings.current.libraryModuleName, baseUrl, path, query.toList())

    private companion object {
        /** serve 契约里 library 写端点的路径。 */
        const val LIBRARY_ACTION_PATH = "/api/library/action"

        /** 「我的预约」页上那四个动作的文案 → 动作码（服务端那张「动作码 → 文案」表的反表）。 */
        val SERVE_PAGE_ACTION_CODES = mapOf(
            "入馆签到" to "signin", // l10n-ignore
            "中途离开" to "leave", // l10n-ignore
            "中途返回" to "back", // l10n-ignore
            "取消预约" to "cancel", // l10n-ignore
        )

        /** serve 契约里有没有座位布局 / 平面图端点。 */
        const val SERVE_PLAN_ENDPOINTS_READY = false

        // 收藏的存储名/键名搬去 LibraryFavorites 了（同一个名字，见类 KDoc）。

        /** 座位的显示顺序：与 `:app` 的 `getSeats` 同一个比较器（先按首个字母，再按数字部分）。 */
        val SEAT_ORDER = compareBy<SeatInfo>(
            { it.seatId.firstOrNull { c -> c.isLetter() } ?: ' ' },
            { it.seatId.filter { c -> c.isDigit() }.toIntOrNull() ?: 0 }
        )
    }
}
