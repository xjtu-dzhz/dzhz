package com.xjtu.toolbox.util

import com.xjtu.toolbox.platform.keyValueStoreRootOverride
import com.xjtu.toolbox.settings.SettingsStore
import com.xjtu.toolbox.util.ScreenChange.LOCKED
import com.xjtu.toolbox.util.ScreenChange.OFF
import com.xjtu.toolbox.util.ScreenChange.ON
import com.xjtu.toolbox.util.ScreenChange.POWER
import com.xjtu.toolbox.util.ScreenChange.UNLOCKED
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PhoneRestTest {
    private val previous = keyValueStoreRootOverride
    private val night = LocalDate(2026, 12, 5)
    private fun at(day: Int, hour: Int, minute: Int, second: Int = 0) = campusEpochMsOf(LocalDateTime(2026, 12, day, hour, minute, second))
    private fun moments(vararg all: Pair<Long, ScreenChange>) = all.map { (at, change) -> ScreenMoment(at, change) }

    /** 解锁用到 [to]，熄屏后锁上。 */
    private fun use(from: Long, to: Long) = moments(from to ON, from to UNLOCKED, to to OFF, to to LOCKED)

    private class Source(var granted: Boolean, var all: List<ScreenMoment>) : PhoneRestSource {
        var asked = 0
        override fun allowed() = granted
        override fun openSettings() = Unit
        override fun hasLock() = true
        override fun moments(fromMs: Long) = all.filter { it.atMs >= fromMs }.also { asked++ }
        override fun switched(on: Boolean) = Unit
    }

    @BeforeTest fun setUp() { keyValueStoreRootOverride = Files.createTempDirectory("phone-rest-").toFile() }
    @AfterTest fun tearDown() {
        keyValueStoreRootOverride = previous
        PhoneRest.source = null
    }

    @Test
    fun `取当晚最后一次，过了零点还算前一晚，四点半以后的按四点半`() {
        val all = use(at(5, 22, 0), at(5, 23, 0)) + use(at(6, 1, 50), at(6, 2, 13)) + use(at(6, 4, 0), at(6, 6, 0)) + use(at(6, 20, 0), at(6, 21, 40))
        assertEquals(mapOf(night to 28 * 60 + 30, LocalDate(2026, 12, 6) to 21 * 60 + 40), PhoneRest.nights(all, hasLock = true))
        assertEquals(mapOf(night to 26 * 60 + 13), PhoneRest.nights(all.take(8), hasLock = true))
    }

    @Test
    fun `没解锁的、看一眼时间的、白天的都不算`() {
        val lit = moments(at(6, 1, 0) to ON, at(6, 1, 10) to OFF)
        val glance = use(at(6, 2, 0), at(6, 2, 0, 20))
        val daytime = use(at(5, 15, 0), at(5, 16, 0)) + use(at(6, 5, 0), at(6, 5, 30))
        assertEquals(emptyMap(), PhoneRest.nights(daytime.take(4) + lit + glance + daytime.drop(4), hasLock = true))
        assertEquals(mapOf(night to 25 * 60 + 10), PhoneRest.nights(lit, hasLock = false), "没设锁屏的亮着就是在用")
    }

    @Test
    fun `熄屏后没锁上就又亮了，照样算在用`() {
        val back = moments(at(6, 1, 0) to ON, at(6, 1, 0) to UNLOCKED, at(6, 1, 5) to OFF, at(6, 1, 6) to ON, at(6, 1, 30) to OFF, at(6, 1, 30) to LOCKED)
        assertEquals(mapOf(night to 25 * 60 + 30), PhoneRest.nights(back, hasLock = true))
    }

    @Test
    fun `督学给过权限也不算打开，打开后补上这几天的，再取不累加`() {
        val source = Source(granted = true, all = use(at(6, 1, 0), at(6, 2, 13))).also { PhoneRest.source = it }
        PhoneRest.take("a", leastGapMs = 0, nowMs = at(6, 9, 0))
        assertEquals(0, source.asked)
        SettingsStore().phoneRest = true
        PhoneRest.take("a", nowMs = at(6, 9, 0))
        PhoneRest.take("a", nowMs = at(6, 9, 30))
        assertEquals(1, source.asked, "一小时内不重复取")
        PhoneRest.take("a", nowMs = at(6, 11, 0))
        assertEquals(mapOf(night to 26 * 60 + 13), PhoneRest.between(night, night, "a"))
        assertEquals("2:13", PhoneRest.lastNight("a", LocalDateTime(2026, 12, 6, 9, 0)))
    }

    @Test
    fun `正用着的时候取过一次，下次取到它结束`() {
        val source = Source(granted = true, all = use(at(6, 0, 30), at(6, 3, 0)).take(2)).also { PhoneRest.source = it }
        SettingsStore().phoneRest = true
        PhoneRest.take("a", nowMs = at(6, 1, 0))
        source.all = use(at(6, 0, 30), at(6, 3, 0))
        PhoneRest.take("a", nowMs = at(6, 9, 0))
        assertEquals(mapOf(night to 27 * 60), PhoneRest.between(night, night, "a"))
    }

    @Test
    fun `用着的时候没电或重启，那一段不算`() {
        val died = moments(at(5, 23, 0) to ON, at(5, 23, 0) to UNLOCKED, at(6, 8, 0) to POWER, at(6, 8, 1) to ON, at(6, 8, 1) to UNLOCKED, at(6, 8, 30) to OFF)
        assertEquals(emptyMap(), PhoneRest.nights(died, hasLock = true))
        assertEquals(mapOf(night to 22 * 60 + 30), PhoneRest.nights(use(at(5, 22, 0), at(5, 22, 30)) + died, hasLock = true))
    }

    @Test
    fun `换了账号、关过再开，都不补之前的`() {
        val source = Source(granted = true, all = use(at(5, 22, 0), at(5, 23, 0))).also { PhoneRest.source = it }
        SettingsStore().phoneRest = true
        PhoneRest.take("a", nowMs = at(5, 23, 30))
        PhoneRest.take("b", nowMs = at(6, 9, 0))
        assertEquals(mapOf(night to 23 * 60), PhoneRest.between(night, night, "a"))
        assertEquals(emptyMap(), PhoneRest.between(night, night, "b"))

        SettingsStore().yearRecords = false
        source.all += use(at(8, 22, 0), at(8, 23, 0))
        PhoneRest.take("b", nowMs = at(9, 9, 0))
        SettingsStore().yearRecords = true
        PhoneRest.take("b", nowMs = at(9, 11, 0))
        assertEquals(emptyMap(), PhoneRest.between(night, LocalDate(2026, 12, 8), "b"))
    }

    @Test
    fun `换账号后手机时间往回调，也不补到新账号名下`() {
        PhoneRest.source = Source(granted = true, all = use(at(5, 22, 0), at(5, 23, 0)))
        SettingsStore().phoneRest = true
        PhoneRest.take("a", nowMs = at(5, 21, 0))
        PhoneRest.take("b", nowMs = at(6, 9, 0))
        PhoneRest.take("b", leastGapMs = 0, nowMs = at(6, 8, 0))
        assertEquals(emptyMap(), PhoneRest.between(night, night, "b"))
    }

    @Test
    fun `没给权限打不开`() {
        PhoneRest.source = Source(granted = false, all = emptyList())
        assertFalse(PhoneRest.turnOn("a"))
        assertFalse(SettingsStore().phoneRest)
        (PhoneRest.source as Source).granted = true
        assertTrue(PhoneRest.turnOn("a") && PhoneRest.on)
    }
}
