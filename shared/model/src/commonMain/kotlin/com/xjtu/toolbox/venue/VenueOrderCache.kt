package com.xjtu.toolbox.venue

import com.xjtu.toolbox.cache.SavedPages
import com.xjtu.toolbox.cache.Saved
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Clock

object VenueOrderCache {
    private const val PAGE = "venue_orders"
    private val changes = MutableStateFlow(0)
    val revision = changes.asStateFlow()
    private val lock = Mutex()
    private val latest = mutableMapOf<String, Saved<List<OrderInfo>>>()
    private val cancellations = mutableMapOf<String, MutableSet<String>>()

    suspend fun read(pages: SavedPages, awaitPageSettled: Boolean = true) =
        pages.read<List<OrderInfo>>(PAGE, awaitPageSettled)

    /** 仍只缓存第一页。进程内快照优先，盘写失败时提醒也能读到最新状态。 */
    suspend fun save(pages: SavedPages, owner: String?, orders: List<OrderInfo>) = lock.withLock {
        val cancelledIds = owner?.let(cancellations::get).orEmpty()
        val snapshot = orders.map { if (it.orderId in cancelledIds) it.copy(status = 2) else it }
        if (!owner.isNullOrBlank()) latest[owner] = Saved(snapshot, Clock.System.now().toEpochMilliseconds())
        pages.write(PAGE, snapshot)
        changes.update { it + 1 }
    }

    suspend fun readForReminder(pages: SavedPages, owner: String): Saved<List<OrderInfo>>? = lock.withLock {
        latest[owner] ?: read(pages, awaitPageSettled = false)
    }

    /** 取消一旦成功，刷新订单失败也不能继续使用原来的确认状态。 */
    suspend fun cancel(pages: SavedPages, owner: String?, orderId: String) = lock.withLock {
        if (!owner.isNullOrBlank()) {
            cancellations.getOrPut(owner) { mutableSetOf() }.add(orderId)
            val before = latest[owner] ?: read(pages, awaitPageSettled = false)
            val orders = before?.value.orEmpty().map { if (it.orderId == orderId) it.copy(status = 2) else it }
            latest[owner] = Saved(orders, before?.at ?: Clock.System.now().toEpochMilliseconds())
        }
        pages.drop(PAGE)
        changes.update { it + 1 }
    }
}
