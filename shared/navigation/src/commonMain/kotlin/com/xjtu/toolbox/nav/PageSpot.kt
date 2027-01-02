package com.xjtu.toolbox.nav

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import com.xjtu.toolbox.util.decodeUrlComponentOrNull
import com.xjtu.toolbox.util.encodeUrlComponent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeSource

/**
 * 打开一页时停在哪一处：加餐券的「可领取」、场馆的「我的订单」、某一天的考试。
 *
 * 写在地址后面（`coupon?at=AVAILABLE`），通知、待办、小组件存的都是地址，带着走就行；[appRouteOf] 照样认得出是哪一页。
 * 打开前 [request]，页面用 [OnPageSpot] 取走，只用一次；页面没开成的，过了 [KEEP] 作废，不带到以后那次。
 * 取值由各页自己定，认不出的当没写。
 */
object PageSpot {
    internal const val PARAM = "at"

    /** 够先登录一次学校、输完短信验证码。 */
    private val KEEP = 3.minutes

    internal class Pending(val pageId: String, val spot: String) {
        val since = TimeSource.Monotonic.markNow()
    }

    internal val pending = MutableStateFlow<Pending?>(null)

    /** [route] 自己不带参数时才写得进去。 */
    fun address(route: AppRoute, spot: String?): String =
        if (spot.isNullOrEmpty() || '?' in route.id) route.id else "${route.id}?$PARAM=${encodeUrlComponent(spot)}"

    /** 照 [address] 打开一页之前调。没写停在哪的，把上次没用上的清掉。 */
    fun request(address: String?) {
        val spot = address?.let(::spotOf)
        pending.value = if (spot == null) null else Pending(address.substringBefore('?'), spot)
    }

    fun take(route: AppRoute): String? {
        val now = pending.value?.takeIf { it.pageId == route.id } ?: return null
        return now.spot.takeIf { pending.compareAndSet(now, null) && now.since.elapsedNow() < KEEP }
    }

    private fun spotOf(address: String): String? = address.substringAfter('?', "").split('&')
        .firstOrNull { it.startsWith("$PARAM=") }?.substringAfter('=')
        ?.let { decodeUrlComponentOrNull(it) }?.takeIf { it.isNotBlank() }
}

/** [route] 这一页被要求停在某一处时调 [onSpot]；已经开着的页也收得到。 */
@Composable
fun OnPageSpot(route: AppRoute, onSpot: (String) -> Unit) {
    val act by rememberUpdatedState(onSpot)
    LaunchedEffect(route) { PageSpot.pending.filterNotNull().collect { PageSpot.take(route)?.let(act) } }
}
