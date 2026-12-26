package com.xjtu.toolbox.venue

import com.xjtu.toolbox.cache.SavedPages
import com.xjtu.toolbox.schedule.ScheduleCacheStore
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VenueOrderCacheTest {
    private val order = OrderInfo("court", 1, "", 0.0, emptyList())

    @Test
    fun cancelledOrderIsRemovedFromRemindersBeforeFollowUpFetch() = runTest {
        val owner = "venue-cancel-test"
        val store = OrderStore()
        val pages = SavedPages(store)
        VenueOrderCache.save(pages, owner, listOf(order))
        val syncedAt = VenueOrderCache.readForReminder(pages, owner)?.at
        val revision = VenueOrderCache.revision.value

        VenueOrderCache.cancel(pages, owner, order.orderId)

        val cancelled = VenueOrderCache.readForReminder(pages, owner)
        assertEquals(2, cancelled?.value?.single()?.status)
        assertEquals(syncedAt, cancelled?.at)
        assertNull(VenueOrderCache.read(pages, awaitPageSettled = false))
        assertTrue(VenueOrderCache.revision.value > revision)

        // 取消前已发出的查询仍可能返回旧状态。
        VenueOrderCache.save(pages, owner, listOf(order))
        assertEquals(2, VenueOrderCache.readForReminder(pages, owner)?.value?.single()?.status)
    }

    @Test
    fun reminderUsesLatestAccountSnapshotWhenDiskWriteFails() = runTest {
        val owner = "venue-write-failure-test"
        val store = OrderStore()
        val pages = SavedPages(store)
        VenueOrderCache.save(pages, owner, listOf(order))
        store.failWrites = true

        VenueOrderCache.save(pages, owner, listOf(order.copy(status = 2)))

        assertEquals(1, VenueOrderCache.read(pages, awaitPageSettled = false)?.value?.single()?.status)
        assertEquals(2, VenueOrderCache.readForReminder(pages, owner)?.value?.single()?.status)
        val anotherAccount = SavedPages(OrderStore())
        assertNull(VenueOrderCache.readForReminder(anotherAccount, "another-venue-account"))
    }
}

private class OrderStore : ScheduleCacheStore {
    private val values = mutableMapOf<String, String>()
    var failWrites = false

    override fun readJson(key: String, ttlMs: Long) = values[key]
    override fun readJsonStale(key: String) = values[key]
    override fun ageMsOfJson(key: String): Long? = 0L.takeIf { key in values }
    override fun dropJson(key: String) {
        values.remove(key)
    }

    override fun writeJson(key: String, json: String) {
        check(!failWrites)
        values[key] = json
    }
}
