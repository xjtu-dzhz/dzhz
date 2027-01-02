package com.xjtu.toolbox.venue

import com.xjtu.toolbox.core.net.CampusVenueApi
import com.xjtu.toolbox.core.net.createToolboxClient
import com.xjtu.toolbox.platform.keyValueStore
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/** `CampusVenueApi`（Web 端的场馆取数）的字段映射测试。 */
class VenueMappingTest {

    private fun apiFor(vararg bodies: Pair<String, String>): CampusVenueApi {
        val byPath = bodies.toMap()
        val engine = MockEngine { request ->
            respond(
                content = byPath[request.url.encodedPath] ?: error("不该请求 ${request.url.encodedPath}"),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
            )
        }
        return CampusVenueApi(createToolboxClient(engine = engine))
    }

    @Test
    fun venuesWithoutIdAreDroppedAndMissingAdvanceFallsBack() = runTest {
        val venues = apiFor("/api/venue/products" to """{"code":0,"data":{"venues":[
            {"id":341,"name":"博物馆负一层匹克球场","address":"创新港校区","iconType":"icon-tennis","advanceDay":3,"advanceNum":2},
            {"id":42,"name":"文体中心羽毛球馆","address":null,"iconType":null,"advanceDay":null,"advanceNum":null},
            {"id":null,"name":"没有 id 的一行"}]}}""").venues()
        assertEquals(listOf(341, 42), venues.map { it.id })
        assertEquals(3 to 2, venues[0].advanceDay to venues[0].advanceNum)
        assertEquals(7 to 8, venues[1].advanceDay to venues[1].advanceNum)
        assertNull(venues[1].address)
    }

    @Test
    fun slotsSortByTimeThenArea() = runTest {
        val slots = apiFor("/api/venue/slots" to """{"code":0,"data":{"slots":[
            {"areaDetailId":"4546755","areaName":"场地1","stockId":"464285","date":"2026-10-09","timeSlot":"18:00-19:00","price":9.999,"allCount":2,"usingNum":0,"surplus":2},
            {"areaDetailId":"4546757","areaName":"场地3","stockId":"464286","date":"2026-10-09","timeSlot":"08:00-09:00","price":9.999,"allCount":1,"usingNum":1,"surplus":0}]}}""")
            .slots(serviceId = 42, date = "2026-10-09")
        assertEquals(listOf("场地3", "场地1"), slots.map { it.areaName })
        assertEquals(4546757L, slots[0].areaDetailId)
        assertFalse(slots[0].isAvailable)
        assertTrue(slots[1].isAvailable)
        assertEquals("42", slots[1].serviceid)
    }

    @Test
    fun orderTotalStaysNullWhenServerDoesNotKnow() = runTest {
        val page = apiFor("/api/venue/orders" to """{"code":0,"data":{"page":1,"size":20,"total":null,"hasMore":true,"orders":[
            {"orderId":"1000000000000002","status":0,"createdAt":"2026-05-22 20:43:00","price":29.997,
             "details":[{"date":"2026-05-24","timeSlot":"18:00-19:00","areaName":"场地1","price":9.999,"serviceId":"42","serviceName":"羽毛球馆"}]}]}}""")
            .orders(page = 1, pageSize = 20)
        assertNull(page.total)
        assertTrue(page.hasMore)
        assertEquals("18:00-19:00", page.orders.single().details.single().timeSlot)
        assertTrue(page.orders.single().canPay)
    }

    @Test
    fun favoritesRoundTripInLocalStorage() = runTest {
        val api = apiFor()
        // jvm 上的 `keyValueStore` 现在真落盘 ⇒ 先清干净，测试之间不互相污染
        keyValueStore("venue_favorites").clear()
        assertEquals(emptySet(), api.favorites())
        assertTrue(api.toggleFavorite(42))
        assertTrue(api.toggleFavorite(341))
        assertEquals(setOf(42, 341), api.favorites())
        assertFalse(api.toggleFavorite(42))
        assertEquals(setOf(341), api.favorites())
    }
}
