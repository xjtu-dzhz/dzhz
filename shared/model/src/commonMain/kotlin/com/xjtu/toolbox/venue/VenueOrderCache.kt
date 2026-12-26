package com.xjtu.toolbox.venue

import com.xjtu.toolbox.cache.SavedPages
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

object VenueOrderCache {
    private const val PAGE = "venue_orders"
    private val changes = MutableStateFlow(0)
    val revision = changes.asStateFlow()

    suspend fun read(pages: SavedPages, awaitPageSettled: Boolean = true) =
        pages.read<List<OrderInfo>>(PAGE, awaitPageSettled)

    suspend fun save(pages: SavedPages, orders: List<OrderInfo>) {
        pages.write(PAGE, orders)
        changes.update { it + 1 }
    }
}
