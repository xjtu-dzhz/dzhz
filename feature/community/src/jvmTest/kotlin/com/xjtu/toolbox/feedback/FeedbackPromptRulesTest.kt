package com.xjtu.toolbox.feedback

import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.platform.keyValueStoreRootOverride
import com.xjtu.toolbox.util.AppUsage
import java.nio.file.Files
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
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

    private fun due(use: FeedbackUse?, declineOver: Boolean = true, since: LocalDate = today) =
        FeedbackPromptRules.isDue(use, declineOver, since, today)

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
    }

    @Test
    fun `只算上次问过以后的，一天开几次也是一天`() {
        val asked = today.minus(5, DateTimeUnit.DAY)
        for (n in -2..3) {
            val day = asked.plus(n, DateTimeUnit.DAY)
            AppUsage.add("launch", 4, day)
            AppUsage.add("open:score", 2, day)
        }
        val use = FeedbackPromptRules.useOf("a", asked, versionSeen = asked.plus(2, DateTimeUnit.DAY), today)
        assertEquals(FeedbackUse(versionDays = 2, days = 3, opens = 6, seconds = 0), use)
        assertEquals(6, FeedbackPromptRules.useOf("a", null, versionSeen = today, today).days)
    }
}
