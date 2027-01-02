package com.xjtu.toolbox.emptyroom

import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.platform.keyValueStoreRootOverride
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class KeyValueRoomStoreTest {
    private val previous = keyValueStoreRootOverride
    private val day = 86_400_000L
    private var now = 100 * day

    @BeforeTest fun setUp() { keyValueStoreRootOverride = Files.createTempDirectory("rooms-").toFile() }
    @AfterTest fun tearDown() { keyValueStoreRootOverride = previous }

    private fun reopened() = KeyValueRoomStore(now = { now }, open = { keyValueStore("empty_room_cache_a") })

    @Test
    fun `重开应用后过期的结果还能拿来垫着看`() {
        val rooms = listOf(RoomInfo("A-101", 60, listOf(0, 1)), RoomInfo("A-102", 0, listOf(1)))
        reopened().writeRoomList("a|today", rooms)
        now += 2 * day
        assertNull(reopened().readRoomList("a|today", 1))
        assertEquals(rooms, reopened().readRoomListStale("a|today"))
    }

    @Test
    fun `过了一周的清掉，座位数留着`() {
        reopened().writeJson("a|today", "[]")
        reopened().writeJson(EmptyRoomStore.SEAT_CACHE_KEY, "{}")
        now += 8 * day
        reopened().writeJson("b|later", "[]")
        assertNull(reopened().readJsonAnyAge("a|today"))
        assertEquals("{}", reopened().readJsonAnyAge(EmptyRoomStore.SEAT_CACHE_KEY))
    }
}
