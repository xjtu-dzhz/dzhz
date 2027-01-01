package com.xjtu.toolbox.settings

import com.xjtu.toolbox.core.net.createToolboxClient
import com.xjtu.toolbox.util.AppJson
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.encodeURLParameter
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable

internal sealed interface SponsorStock {
    data object Loading : SponsorStock
    data object Unknown : SponsorStock
    data object Full : SponsorStock

    /** 官网按北京时间汇总本月订单，爱发电库存只限制实际可购买的数量。 */
    data class Available(val sku: String, val left: Int, val stock: Int?) : SponsorStock {
        val most: Int get() = minOf(left, stock ?: Sponsor.MAX_YUAN, Sponsor.MAX_YUAN)
    }
}

internal object Sponsor {
    const val BOARD_URL = "https://dzhz.top/sponsors"
    private const val API = "https://dzhz.top/api/sponsors"
    private const val PLAN_ID = "cad018c801e811f2ac1652540083324c"

    /** 爱发电商品页，只在读不到余量时作后备：那边只按库存限购，不知道每月目标，本月已满时不要给。 */
    const val ITEM_URL = "https://ifdian.net/item/$PLAN_ID"

    const val MAX_NAME = 20
    const val MAX_MESSAGE = 500
    const val MAX_YUAN = 10

    @Serializable
    private class Board(val capCents: Int, val monthCents: Int)

    @Serializable
    private class Item(val planId: String, val sku: String, val stock: Int? = null)

    fun parse(boardBody: String, itemBody: String): SponsorStock {
        val board = runCatching { AppJson.decodeFromString<Board>(boardBody) }.getOrNull()
            ?: return SponsorStock.Unknown
        if (board.capCents <= 0 || board.monthCents < 0) return SponsorStock.Unknown
        val left = (board.capCents - board.monthCents) / 100
        if (left <= 0) return SponsorStock.Full
        val item = runCatching { AppJson.decodeFromString<Item>(itemBody) }.getOrNull()
            ?: return SponsorStock.Unknown
        if (item.planId != PLAN_ID || !item.sku.matches(Regex("[a-f0-9]{32}")) || (item.stock ?: 0) < 0) {
            return SponsorStock.Unknown
        }
        return SponsorStock.Available(item.sku, left, item.stock)
    }

    suspend fun load(): SponsorStock = try {
        withTimeoutOrNull(6_000) {
            createToolboxClient().use { client ->
                suspend fun read(url: String) = client.get(url).takeIf { it.status.isSuccess() }?.bodyAsText().orEmpty()
                val item = async { read("$API/item") }
                parse(read(API), item.await())
            }
        } ?: SponsorStock.Unknown
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        SponsorStock.Unknown
    }

    /** 后台按第一行的称呼和后续留言分别审核。 */
    fun remark(name: String, message: String): String {
        val display = name.trim().lineSequence().first().take(MAX_NAME)
        val note = message.trim().take(MAX_MESSAGE)
        if (display.isEmpty() && !note.startsWith("称呼：") && !note.startsWith("称呼:")) return note // l10n-ignore
        return "称呼：$display".let { if (note.isEmpty()) it else "$it\n$note" } // l10n-ignore
    }

    fun payUrl(sku: String, yuan: Int, name: String, source: String, message: String = ""): String = buildString {
        append("https://ifdian.net/order/create?product_type=1&plan_id=").append(PLAN_ID)
        append("&sku=").append("""[{"sku_id":"$sku","count":$yuan}]""".encodeURLParameter())
        append("&custom_order_id=").append("dzhz_$source".encodeURLParameter())
        val remark = remark(name, message)
        if (remark.isNotEmpty()) append("&remark=").append(remark.encodeURLParameter())
    }
}
