package com.xjtu.toolbox.settings

import com.xjtu.toolbox.core.net.createToolboxClient
import com.xjtu.toolbox.util.AppJson
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.encodeURLParameter
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** 爱发电上的一个型号。[left] 是本月还剩几份，`null` = 没写。 */
internal data class SponsorOption(val sku: String, val name: String, val price: String, val left: Int?)

/**
 * 爱发电的投喂入口。用「商品」而不是订阅方案：付一次算一次，没有月份可选；
 * 每月上限靠商品库存，卖完就停，名称、价格、库存都以爱发电为准，改了不用发版。
 */
internal object Sponsor {
    /** 商品编号；空着时设置里不显示入口。 */
    const val PLAN_ID = ""

    const val MAX_NAME = 20

    @Serializable
    private class Reply(val ec: Int, val data: Data? = null) {
        @Serializable
        class Data(val list: List<Sku> = emptyList())

        @Serializable
        class Sku(@SerialName("sku_id") val id: String, val name: String = "", val price: String = "", val stock: JsonPrimitive? = null)
    }

    fun parse(body: String): List<SponsorOption>? = runCatching {
        AppJson.decodeFromString<Reply>(body).takeIf { it.ec == 200 }?.data?.list
            ?.map { SponsorOption(it.id, it.name, it.price.removeSuffix(".00"), it.stock?.contentOrNull?.toIntOrNull()) }
            ?.takeIf { it.isNotEmpty() }
    }.getOrNull()

    /** 取不到时返回 `null`，由界面改为直接打开商品页。 */
    suspend fun load(): List<SponsorOption>? = try {
        withTimeoutOrNull(6_000) {
            createToolboxClient().use { client ->
                val reply = client.get("https://ifdian.net/api/creator/get-plan-skus?plan_id=$PLAN_ID&is_ext=")
                if (reply.status.isSuccess()) parse(reply.bodyAsText()) else null
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    val itemUrl get() = "https://ifdian.net/item/$PLAN_ID"

    /** [name] 进留言框，付款前看得到也能改；[source] 是版本号和系统，随订单返回，不含账号信息。 */
    fun payUrl(sku: String, name: String, source: String, plan: String = PLAN_ID): String = buildString {
        append("https://ifdian.net/order/create?product_type=1&plan_id=").append(plan)
        append("&sku=").append("""[{"sku_id":"$sku","count":1}]""".encodeURLParameter())
        append("&custom_order_id=").append("dzhz_$source".encodeURLParameter())
        name.trim().take(MAX_NAME).takeIf { it.isNotEmpty() }?.let { append("&remark=").append("称呼：$it".encodeURLParameter()) }
    }
}
