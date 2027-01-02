package com.xjtu.toolbox.core.net

import com.xjtu.toolbox.network.l10n.NetworkStrings
import com.xjtu.toolbox.util.AppJson
import com.xjtu.toolbox.util.arr
import com.xjtu.toolbox.util.encodeUrlComponent
import com.xjtu.toolbox.util.isNull
import com.xjtu.toolbox.util.safeBoolean
import com.xjtu.toolbox.util.safeDouble
import com.xjtu.toolbox.util.safeInt
import com.xjtu.toolbox.util.safeString
import com.xjtu.toolbox.venue.AreaSlot
import com.xjtu.toolbox.venue.BookingResult
import com.xjtu.toolbox.venue.CaptchaData
import com.xjtu.toolbox.venue.OrderActionResult
import com.xjtu.toolbox.venue.OrderDetail
import com.xjtu.toolbox.venue.OrderInfo
import com.xjtu.toolbox.venue.OrderPage
import com.xjtu.toolbox.venue.PendingOrder
import com.xjtu.toolbox.venue.Venue
import com.xjtu.toolbox.venue.VenueFavorites
import com.xjtu.toolbox.venue.VenueSource
import io.ktor.client.HttpClient
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** 体育场馆的网页端取数，走 `:server`（`docs/api-contract.md`）（Android 端走 `:shared:data` 的 `AppVenueSource`）。 */
class CampusVenueApi(
    private val client: HttpClient,
    private val baseUrl: String = "",
) : VenueSource {

    /** 能不能在屏上下单（见 [VenueSource.canBook]）。 */
    override val canBook: Boolean get() = true

    /** 能不能取消订单（见 [VenueSource.canCancel]）。 */
    override val canCancel: Boolean get() = true

    /** 支付前要先去这个站点的登录页过一遍（`:app` 的内置浏览器带着 App 的统一认证 cookie，一般免输密码）。 */
    override val browserLoginUrl: String get() = ""

    override suspend fun venues(): List<Venue> {
        val data = getData("/api/venue/products")
        return data.arr("venues").orEmpty().mapNotNull { element ->
            val row = element as? JsonObject ?: return@mapNotNull null
            val id = row["id"].safeInt()
            if (id <= 0) return@mapNotNull null
            Venue(
                id = id,
                name = row["name"].safeString().trim(),
                address = row["address"].safeString().trim().takeIf { it.isNotBlank() },
                iconType = row["iconType"].safeString().trim().takeIf { it.isNotBlank() },
                advanceDay = row["advanceDay"].safeInt().takeIf { it > 0 } ?: 7,
                advanceNum = row["advanceNum"].safeInt().takeIf { it > 0 } ?: 8,
            )
        }
    }

    override suspend fun slots(serviceId: Int, date: String): List<AreaSlot> {
        val data = getData(
            "/api/venue/slots",
            "serviceId" to serviceId.toString(),
            "date" to date,
        )
        return data.arr("slots").orEmpty().mapNotNull { element ->
            val row = element as? JsonObject ?: return@mapNotNull null
            AreaSlot(
                areaDetailId = row["areaDetailId"].safeString().trim().toLongOrNull() ?: 0L,
                // 空白时给「预订」（同上）
                areaName = row["areaName"].safeString().trim().ifBlank { NetworkStrings.current.venueDefaultAreaName },
                stockId = row["stockId"].safeString().trim().toLongOrNull() ?: 0L,
                timeSlot = row["timeSlot"].safeString(),
                price = row["price"].safeDouble(),
                date = row["date"].safeString().takeIf { it.isNotBlank() } ?: date,
                allCount = row["allCount"].safeInt(),
                usingNum = row["usingNum"].safeInt(),
                surplus = row["surplus"].safeInt(),
                serviceid = row["serviceid"].safeString().ifBlank { serviceId.toString() },
            )
        }.sortedWith(compareBy({ it.timeSlot }, { it.areaName }))
    }

    override suspend fun orders(page: Int, pageSize: Int): OrderPage {
        val data = getData(
            "/api/venue/orders",
            "page" to page.toString(),
            "size" to pageSize.toString(),
        )
        val orders = data.arr("orders").orEmpty().mapNotNull { element ->
            val row = element as? JsonObject ?: return@mapNotNull null
            OrderInfo(
                orderId = row["orderId"].safeString(),
                status = row["status"].safeInt(),
                createdAt = row["createdAt"].safeString(),
                price = row["price"].safeDouble(),
                details = row.arr("details").orEmpty().mapNotNull { detailElement ->
                    val detail = detailElement as? JsonObject ?: return@mapNotNull null
                    OrderDetail(
                        date = detail["date"].safeString(),
                        timeSlot = detail["timeSlot"].safeString(),
                        areaName = detail["areaName"].safeString(),
                        price = detail["price"].safeDouble(),
                        serviceId = detail["serviceId"].safeString(),
                        serviceName = detail["serviceName"].safeString(),
                    )
                },
            )
        }
        return OrderPage(
            orders = orders,
            page = data["page"].safeInt(page),
            pageSize = data["size"].safeInt(pageSize),
            // 上游给不了总数就是 null（不拿这一页的条数冒充）
            total = if (data["total"].isNull) null else data["total"].safeInt(),
            hasMore = data["hasMore"].safeBoolean(),
        )
    }

    // ─── 写路径────────────────────────────

    /** 支付页地址（屏上那个「去支付」把它交给宿主打开，见 `VenueScreen` 的 `pay`）。 */
    override fun paymentUrl(orderId: String): String =
        "$baseUrl$VENUE_PAY_PATH?orderId=${encodeUrlComponent(orderId)}"

    /** `GET /api/venue/captcha?serviceId=`：把挑战拿回浏览器里画。 */
    override suspend fun captcha(serviceId: Int): CaptchaData {
        val data = getData("/api/venue/captcha", "serviceId" to serviceId.toString())
        return CaptchaData(
            id = data["captchaId"].safeString(),
            backgroundImage = data["backgroundImage"].safeString(),
            sliderImage = data["sliderImage"].safeString(),
            bgWidth = data["bgWidth"].safeInt(),
            bgHeight = data["bgHeight"].safeInt(),
            sliderWidth = data["sliderWidth"].safeInt(),
            sliderHeight = data["sliderHeight"].safeInt(),
        )
    }

    /** `prepareOrder` 不发请求：上游 `param` 信封由服务端拼。 */
    override fun prepareOrder(serviceId: Int, selections: List<AreaSlot>): PendingOrder {
        return PendingOrder(
            AppJson.encodeToString(selections.map { BookingSelection(it.stockId, it.areaDetailId) }),
        )
    }

    /** `POST /api/venue/book` */
    override suspend fun submitBooking(
        serviceId: Int,
        pendingOrder: PendingOrder,
        captchaId: String,
        sliderTrackJson: String,
    ): BookingResult {
        val selections = runCatching {
            AppJson.decodeFromString<List<BookingSelection>>(pendingOrder.rawParamJson)
        }.getOrElse { error("booking must call prepareOrder first") }
        val body = buildJsonObject {
            put("serviceId", serviceId)
            putJsonArray("selections") {
                selections.forEach { selection ->
                    addJsonObject {
                        put("stockId", selection.stockId)
                        put("areaDetailId", selection.areaDetailId)
                    }
                }
            }
            put("captchaId", captchaId)
            put("sliderTrack", sliderTrackJson)
        }.toString()
        val outcome = client.serveAction(baseUrl, VENUE_BOOK_PATH, body)
        return BookingResult(
            success = outcome.ok,
            orderId = outcome.data?.get("orderId").safeString().takeIf { it.isNotBlank() },
            price = outcome.data?.get("price").safeDouble() ?: 0.0,
            message = outcome.message,
        )
    }

    /** `POST /api/venue/cancel`：一次普通 POST，不需要滑块。 */
    override suspend fun cancelOrder(orderId: String): OrderActionResult {
        val body = buildJsonObject { put("orderId", orderId) }.toString()
        val outcome = client.serveAction(baseUrl, VENUE_CANCEL_PATH, body)
        return OrderActionResult(outcome.ok, outcome.message)
    }

    // ─── 收藏（走共享落盘）───────────────────────────────────

    /**
     * 已收藏的场馆 id。
     *
     * 落盘交给 [VenueFavorites]（`:shared:model`，`:shared:data` 的 `AppVenueSource` 用的也是它）：同一个 store
     * （`venue_favorites`）、同一个键（`favorite_venue_ids`），值类型统一是 `getStringSet/putStringSet`。
     * 以前这里自己用 `getString/split(',')` 读，同一个键被两种值类型写过 ⇒ 跨端导入档案时
     * `ClassCastException`。
     */
    override suspend fun favorites(): Set<Int> = VenueFavorites.all()

    override suspend fun toggleFavorite(venueId: Int): Boolean = VenueFavorites.toggle(venueId)

    private suspend fun getData(path: String, vararg query: Pair<String, String>): JsonObject =
        client.serveData(NetworkStrings.current.venueModuleName, baseUrl, path, query.toList())

    private companion object {
        /** 下单。 */
        const val VENUE_BOOK_PATH = "/api/venue/book"

        /** 取消订单。 */
        const val VENUE_CANCEL_PATH = "/api/venue/cancel"

        /** 支付那一跳：serve 的代跳端点（302 → 80 端口那台站点上的支付页地址）。 */
        const val VENUE_PAY_PATH = "/api/venue/pay"
        // 收藏的键名/落盘形态统一由 `:shared:model` 的 `VenueFavorites` 管，这里不再自带一份。
    }
}

/** 一次下单要带上的场地明细（只带服务端用到的两个 id）。 */
@Serializable
internal data class BookingSelection(val stockId: Long, val areaDetailId: Long)
