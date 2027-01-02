package com.xjtu.toolbox.util

import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.platform.keyValueStoreRootOverride
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Clock
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime

class JournalClockTest {
    private val previous = keyValueStoreRootOverride
    private fun at(year: Int, month: Int, day: Int, hour: Int = 12) = campusEpochMsOf(LocalDateTime(year, month, day, hour, 0))

    @BeforeTest fun setUp() { keyValueStoreRootOverride = Files.createTempDirectory("journal-clock-").toFile() }
    @AfterTest fun tearDown() { keyValueStoreRootOverride = previous }

    @Test
    fun `手机调到年底，对过以后还按实际的日子`() {
        JournalClock.checked(serverMs = at(2027, 6, 5), deviceMs = at(2027, 12, 26))
        assertEquals(at(2027, 6, 6), JournalClock.nowMs(at(2027, 12, 27)))
    }

    @Test
    fun `没联网时把手机时间调回来了，不再按旧的差去改`() {
        JournalClock.checked(serverMs = at(2027, 6, 5), deviceMs = at(2027, 12, 26))
        assertEquals(at(2027, 6, 7), JournalClock.nowMs(at(2027, 6, 7)))
    }

    @Test
    fun `对好以后手机时间往回调，不早于对好的那一刻`() {
        JournalClock.checked(serverMs = at(2027, 6, 5), deviceMs = at(2027, 6, 5))
        assertEquals(at(2027, 6, 5), JournalClock.nowMs(at(2026, 1, 1)))
    }

    @Test
    fun `手机慢十分钟，一直开着也不跳回没纠正的时间`() {
        JournalClock.checked(serverMs = at(2027, 6, 5) + 4 * 60_000, deviceMs = at(2027, 6, 5) - 6 * 60_000)
        assertEquals(at(2027, 6, 5, 13) + 10 * 60_000, JournalClock.nowMs(at(2027, 6, 5, 13)))
    }

    @Test
    fun `手机慢了几个月，调回来以后不再加上那个差`() {
        JournalClock.checked(serverMs = at(2027, 6, 5), deviceMs = at(2027, 1, 5))
        assertEquals(at(2027, 6, 7), JournalClock.nowMs(at(2027, 6, 7)))
    }

    @Test
    fun `打开时记下的时刻早于对好的那一刻，照原样挪`() {
        val device = Clock.System.now().toEpochMilliseconds()
        JournalClock.checked(serverMs = device, deviceMs = device)
        assertEquals(device - 20 * 60_000, JournalClock.alignMs(device - 20 * 60_000))
    }

    @Test
    fun `差几分钟不改`() {
        JournalClock.checked(serverMs = at(2027, 6, 5), deviceMs = at(2027, 6, 5) + 3 * 60_000)
        assertEquals(at(2027, 6, 6), JournalClock.nowMs(at(2027, 6, 6)))
    }

    @Test
    fun `手机时间跳到好几年后，旧记录不删`() {
        val old = LocalDate(2026, 12, 1)
        UsageLog.add("games", "2048", 5, old, "a")
        val waiting = """{"2026-12-02":{"2048":4}}"""
        fun settle() = keyValueStore("usage_recent_a").putString("games", waiting)
        fun total() = UsageLog.rows("games", old, LocalDate(2026, 12, 2), "a").sumOf { it.amount }

        // 从没和官网对过，不知道真过了多久
        settle()
        assertNull(JournalClock.keepSince())
        assertEquals(9L, total())

        val device = Clock.System.now().toEpochMilliseconds()
        JournalClock.checked(at(2027, 1, 2), device)
        settle()
        assertEquals(9L, total())

        JournalClock.checked(at(2029, 6, 1), device)
        settle()
        assertEquals(0L, total(), "真过了两年多才清")
    }
}
