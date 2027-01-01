package com.xjtu.toolbox.util

import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.platform.keyValueStoreRootOverride
import java.nio.file.Files
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AskPacingTest {
    private val previous = keyValueStoreRootOverride
    private val start = LocalDate(2027, 1, 30)

    @BeforeTest fun setUp() { keyValueStoreRootOverride = Files.createTempDirectory("ask-pacing-").toFile() }
    @AfterTest fun tearDown() { keyValueStoreRootOverride = previous }

    private fun day(n: Int) = start.plus(n, DateTimeUnit.DAY)

    @Test
    fun `没答应就隔得越来越久再问，用完间隔就停`() {
        val pacing = AskPacing(keyValueStore("ask"), "update", listOf(3, 7))
        assertEquals(listOf(true, false), listOf(pacing.isDue(day(0)), pacing.isLast))
        // 同一天点两次只算一次
        repeat(2) { pacing.declined(day(0)) }
        assertEquals((0..3).map { it >= 3 }, (0..3).map { pacing.isDue(day(it)) })
        assertFalse(pacing.isLast)
        pacing.declined(day(3))
        assertEquals(listOf(false, true), listOf(9, 10).map { pacing.isDue(day(it)) })
        assertTrue(pacing.isLast)
        pacing.declined(day(10))
        assertFalse(pacing.isDue(day(400)))
    }

    @Test
    fun `一直按最后一个间隔问的不会停，答应了从头算`() {
        val pacing = AskPacing(keyValueStore("ask"), "feedback", listOf(18), repeatsLast = true)
        for (n in listOf(0, 18, 36)) {
            assertTrue(pacing.isDue(day(n)))
            pacing.declined(day(n))
            assertFalse(pacing.isDue(day(n + 17)))
        }
        pacing.accepted()
        assertTrue(pacing.isDue(day(37)))
    }
}
