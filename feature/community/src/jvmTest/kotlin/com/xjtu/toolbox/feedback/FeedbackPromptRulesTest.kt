package com.xjtu.toolbox.feedback

import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.platform.keyValueStoreRootOverride
import com.xjtu.toolbox.util.AppSession
import com.xjtu.toolbox.util.AppUsage
import com.xjtu.toolbox.util.campusEpochMsOf
import java.nio.file.Files
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FeedbackPromptRulesTest {
    private val previous = keyValueStoreRootOverride
    private val today = LocalDate(2026, 12, 20)
    private val enough = FeedbackUse(versionDays = 3, days = 10, opens = 20, seconds = 0)

    @BeforeTest fun setUp() {
        keyValueStoreRootOverride = Files.createTempDirectory("feedback-rules-").toFile()
        AccountContext.activeAccountId = "a"
    }

    @AfterTest fun tearDown() {
        keyValueStoreRootOverride = previous
        AccountContext.activeAccountId = null
    }

    private fun due(use: FeedbackUse?, declineOver: Boolean = true, since: LocalDate = today, versionSeen: LocalDate = since) =
        FeedbackPromptRules.isDue(use, declineOver, versionSeen, since, today)

    @Test
    fun `天数和用量都够了才问，划掉过的还要等够`() {
        assertTrue(due(enough))
        assertFalse(due(enough.copy(versionDays = 2)))
        assertFalse(due(enough.copy(days = 9)))
        assertFalse(due(enough.copy(opens = 19)))
        // 只看课表的人不记打开功能，看时长
        assertTrue(due(enough.copy(opens = 0, seconds = 3600)))
        assertFalse(due(enough, declineOver = false))
    }

    @Test
    fun `没有使用记录的只看隔了多少天`() {
        assertFalse(due(null, since = today.minus(17, DateTimeUnit.DAY)))
        assertTrue(due(null, since = today.minus(18, DateTimeUnit.DAY)))
        assertFalse(due(null, since = today.minus(18, DateTimeUnit.DAY), versionSeen = today.minus(2, DateTimeUnit.DAY)), "刚升级的先用几天")
    }

    @Test
    fun `只算上次问过以后的，一天开几次也是一天`() {
        val asked = today.minus(5, DateTimeUnit.DAY)
        for (n in -2..3) {
            val day = asked.plus(n, DateTimeUnit.DAY)
            AppUsage.add("launch", 4, day)
            AppUsage.add("open:score", 2, day)
            val noon = campusEpochMsOf(LocalDateTime(day, LocalTime(12, 0)))
            AppSession.start(noon).record(noon + 600_000)
        }
        val use = FeedbackPromptRules.useOf("a", asked, versionSeen = asked.plus(2, DateTimeUnit.DAY), today)
        assertEquals(FeedbackUse(versionDays = 2, days = 3, opens = 6, seconds = 1800), use)
        assertEquals(6, FeedbackPromptRules.useOf("a", null, versionSeen = today, today).days)
    }
}
