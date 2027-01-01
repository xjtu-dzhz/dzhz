package com.xjtu.toolbox.util

import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.account.DEMO_ACCOUNT_ID
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.platform.keyValueStoreRootOverride
import com.xjtu.toolbox.settings.SettingsStore
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.minus
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class UsageLogTest {
    private val previous = keyValueStoreRootOverride
    private val account = "a"
    private val synced get() = keyValueStore("usage_log_a")
    private val recent get() = keyValueStore("usage_recent_a")
    private val longAgo = LocalDate(2026, 12, 1)

    @BeforeTest fun setUp() {
        keyValueStoreRootOverride = Files.createTempDirectory("usage-log-").toFile()
        AccountContext.activeAccountId = account
    }

    @AfterTest fun tearDown() {
        keyValueStoreRootOverride = previous
        AccountContext.activeAccountId = null
    }

    private fun total(name: String, from: LocalDate, to: LocalDate = from) = UsageLog.rows(name, from, to, account).sumOf { it.amount }

    @Test
    fun `几台设备各写各的一份，用的时候加在一起`() {
        UsageLog.add("games", "2048", 5, longAgo, account)
        val fromOtherPhone = synced.keys().single()
        val before = synced.getString(fromOtherPhone)
        // 换一台手机，旧手机那份同步过来了
        keyValueStore("usage_device").clear()
        UsageLog.add("games", "2048", 2, longAgo, account)
        assertEquals(7L, total("games", longAgo))
        assertEquals(before, synced.getString(fromOtherPhone))
    }

    @Test
    fun `当天的不进同步的那份，过后才并过去，并到一半重来也不多算`() {
        val today = todayOnCampus()
        UsageLog.add("games", "2048", 3, today, account)
        assertTrue(synced.keys().isEmpty())
        assertEquals(3L, total("games", today))

        val old = today.minus(3, DateTimeUnit.DAY)
        val waiting = """{"$old":{"2048":4}}"""
        repeat(2) {
            recent.putString("games", waiting)
            assertEquals(4L, total("games", old))
        }
        assertTrue(synced.keys().isNotEmpty())
        assertTrue(old.toString() !in recent.getString("games").orEmpty())
    }

    @Test
    fun `关了记录和演示账号都不记`() {
        UsageLog.add("games", "2048", 1, longAgo, DEMO_ACCOUNT_ID)
        SettingsStore().yearRecords = false
        UsageLog.add("games", "2048", 1, longAgo, account)
        DailyCounters("game_playtime", perAccount = true).add("2048", 1, longAgo)
        SettingsStore().yearRecords = true
        assertEquals(0L, total("games", longAgo))
        assertEquals(0, UsageLog.rows("games", longAgo, longAgo, DEMO_ACCOUNT_ID).size)
        assertEquals(emptyList(), DailyCounters("game_playtime", perAccount = true).between(longAgo, longAgo))
    }

    @Test
    fun `小岱早先的计数还在同步，只读不动，新的另记`() {
        val before = keyValueStore("agent_usage_a")
        before.putString("counts", """{"$longAgo|msg":5}""")
        val counters = DailyCounters("agent_usage", perAccount = true, mixedBefore = false)
        counters.add("msg", 2, longAgo)
        assertEquals(listOf(Triple(longAgo, "msg", 7L)), counters.between(longAgo, longAgo))
        assertEquals("""{"$longAgo|msg":5}""", before.getString("counts"))
    }

    private fun at(day: Int, hour: Int, minute: Int) = campusEpochMsOf(LocalDateTime(2026, 12, day, hour, minute))

    private fun use(from: Long, to: Long) {
        AppSession.start(from).record()
        AppSession.stop()!!.record(to)
    }

    @Test
    fun `凌晨四点前算前一晚，跨过四点也留在开始的那天`() {
        use(at(5, 8, 0), at(5, 8, 10))
        use(at(6, 0, 30), at(6, 1, 10))
        use(at(6, 3, 50), at(6, 4, 20))
        use(at(6, 9, 0), at(6, 9, 1))
        val days = AppSession.days(LocalDate(2026, 12, 1), LocalDate(2026, 12, 31), account)
        assertEquals(
            listOf(
                UsedDay(LocalDate(2026, 12, 5), 8 * 60, 28 * 60 - 1, 80 * 60),
                UsedDay(LocalDate(2026, 12, 6), 9 * 60, 9 * 60 + 1, 60),
            ),
            days,
        )
    }

    @Test
    fun `用到一半切了账号，时长归开始时的那个`() {
        val session = AppSession.start(at(5, 8, 0))
        AccountContext.activeAccountId = "b"
        session.record(at(5, 8, 10))
        val day = LocalDate(2026, 12, 5)
        assertEquals(600L, AppSession.days(day, day, "a").single().seconds)
        assertEquals(emptyList(), AppSession.days(day, day, "b"))
    }

    @Test
    fun `清空后新旧计数都没有了`() {
        keyValueStore("game_playtime_a").putString("counts", """{"$longAgo|2048":5}""")
        UsageLog.add("game_playtime", "2048", 1, longAgo, account)
        UsageLog.add("game_playtime", "2048", 1, account = account)
        UsageLog.clear(account)
        assertEquals(emptyList(), DailyCounters("game_playtime", perAccount = true).between(longAgo, todayOnCampus()))
    }
}
