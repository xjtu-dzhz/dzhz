package com.xjtu.toolbox.feedback

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class QaSearchTest {
    // 前两条标题取自公开问答；回答及其余用例为合成数据。
    private val ranking = FeedbackPublicQa("为什么我的小游戏成绩没有进排名", "请检查网络")
    private val windows = FeedbackPublicQa("Windows版多项功能不可用，窄屏布局怪异", "开发版 dev 也会修复")
    private val timetable = FeedbackPublicQa("课程表页面打不开了", "请重新登录")
    private val card = FeedbackPublicQa("校园卡余额不正确", "请刷新")
    private val map = FeedbackPublicQa("校园地图在哪里", "从首页进入")
    private val answerOnly = FeedbackPublicQa("希望恢复旧版", "旧版没有地图")
    private val qa = listOf(ranking, windows, timetable, card, answerOnly, map)

    @Test fun aliasesAndFragmentsHighlightTheMatchedText() {
        val match = searchQa("课表打不开", qa).first()
        assertEquals(timetable, match.qa)
        assertTrue("课程表" in match.terms && "不开" in match.terms)
        assertEquals(card, searchQa("饭卡余额", qa).first().qa)
        assertEquals(ranking, searchQa("GPA", qa).first().qa)
        assertEquals(windows, searchQa("DEV", qa).first().qa)
    }

    @Test fun pinyinMatchesTitlesAndFindsTheDisplaySpan() {
        assertEquals(timetable, searchQa("kebiao", qa).first().qa)
        assertEquals(card, searchQa("fanka", qa).first().qa)
        assertEquals(map, searchQa("ditu", qa).first().qa)
        assertEquals("地图", matchedPinyin(map.question, "ditu"))
    }

    @Test fun draftIgnoresPolitePhrasesAndRanksTitlesAboveAnswers() {
        assertEquals(listOf(map, answerOnly), searchQa("希望加个地图", qa, drafting = true).map { it.qa })
        assertTrue(searchQa("为什么不能这样", qa, drafting = true).isEmpty())
        assertTrue(searchQa("礼貌投稿，可以加个功能吗", qa, drafting = true).isEmpty())
        assertEquals(map, searchQa("地图", qa, drafting = true).first().qa)
    }

    @Test fun oneOfThreeTitleHitsOnlyQualifiesForSearch() {
        assertEquals(listOf(map), searchQa("地图 公交 地铁", qa).map { it.qa })
        assertTrue(searchQa("地图 公交 地铁", qa, drafting = true).isEmpty())
    }

    @Test fun blankSearchAndTiesKeepServerOrderAndOnlyThreeSuggestions() {
        assertEquals(qa, searchQa("  ", qa).map { it.qa })
        val many = (1..6).map { FeedbackPublicQa("地图$it", "") }
        assertEquals(many.take(3), searchQa("地图", many, drafting = true).map { it.qa })
    }
}
