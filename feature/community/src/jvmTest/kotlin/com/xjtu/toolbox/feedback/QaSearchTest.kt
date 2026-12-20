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
        assertTrue(searchQa("GPA", qa).isEmpty())
        assertEquals(windows, searchQa("DEV", qa).first().qa)
    }

    @Test fun pinyinMatchesTitlesAndFindsTheDisplaySpan() {
        assertEquals(timetable, searchQa("kebiao", qa).first().qa)
        assertEquals(card, searchQa("fanka", qa).first().qa)
        assertEquals(map, searchQa("ditu", qa).first().qa)
        assertEquals(listOf(2..3), qaHighlights(map.question, listOf("ditu"), pinyin = true))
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

    // https://api.dzhz.top/feedback/public-qa 的公开条目节选。顺序特意让干扰项在前。
    private val library = FeedbackPublicQa("进入图书馆不会自动开启免打扰", "现在是需要主动刷新预约状态才会开")
    private val recharge = FeedbackPublicQa("校园卡充值，当前移动交大里的充值功能点进去登录后提示404", "充值可以使用支付宝或者移动交大官方应用")
    private val clock = FeedbackPublicQa("番茄钟每次切后台回来就会在专注和休息阶段来回跳。", "我好像没有复现诶，可以截图看看嘛")
    private val replay = FeedbackPublicQa("思源学堂点进去课程录播我看到居然提供了下载按钮", "是不是那个课程其实没有回放")
    private val tips = FeedbackPublicQa("礼貌投稿，桌面卡片可不可以做一个翻动效果", "收到，已转issue")
    private val location = FeedbackPublicQa("礼貌投稿，希望加一个校内的地图不用导航", "其实小岱是有校内地图的！")
    private val publicItems = listOf(ranking, windows, library, recharge, clock, replay, tips, location)

    @Test fun commonCampusQueriesRankTheRelevantPublicItemFirst() {
        for ((query, expected) in listOf(
            "图书馆勿扰" to library, "饭卡充值404" to recharge, "一卡通 登陆" to recharge,
            "番茄钟切后台" to clock, "回放下载" to replay, "widget翻动" to tips,
            "礼貌投稿，希望加个地图" to location, "windows 窄屏" to windows,
            "小游戏 排名" to ranking, "支付宝" to recharge,
        )) {
            assertEquals(expected, searchQa(query, publicItems).firstOrNull()?.qa, query)
            assertEquals(expected, searchQa(query, publicItems, drafting = true).firstOrNull()?.qa, query)
        }
    }

    @Test fun gradesAndAssistantExpandWithoutTreatingGameScoresAsGpa() {
        val gpa = FeedbackPublicQa("如何查询 GPA", "")
        val grades = FeedbackPublicQa("学业成绩更新", "")
        val assistant = FeedbackPublicQa("小岱的校内地图", "")
        val items = listOf(ranking, gpa, grades, assistant)
        for (query in listOf("课程成绩", "学业成绩", "成绩", "绩点")) {
            assertTrue(gpa in searchQa(query, items).map { it.qa }, query)
        }
        assertEquals(listOf(gpa, grades), searchQa("GPA", items, drafting = true).map { it.qa })
        assertEquals(ranking, searchQa("小游戏成绩", items).single().qa)
        assertEquals(assistant, searchQa("助手", items).single().qa)
        assertEquals(assistant, searchQa("AI", items, drafting = true).single().qa)
    }

    @Test fun contextAndAsciiWordBoundariesPreventFalseDuplicates() {
        val unrelated = listOf(
            FeedbackPublicQa("体育场馆预约", "教室座位"), FeedbackPublicQa("Email 收不到验证码", "mail"),
            FeedbackPublicQa("devtools", "4040"), ranking,
        )
        for (query in listOf("图书馆", "AI", "DEV", "404", "ＧＰＡ")) {
            assertTrue(searchQa(query, unrelated).isEmpty(), query)
        }
        assertTrue(searchQa("预约", listOf(FeedbackPublicQa("图书馆座位", ""))).isEmpty())
        val example = FeedbackPublicQa("Mail 和 ＡＩ", "AI")
        val result = searchQa("Ａｉ", listOf(example)).single()
        assertEquals(listOf(7..8), qaHighlights(example.question, result.terms, pinyin = true))
        assertEquals(listOf(0..1), qaHighlights(example.answer, result.terms, pinyin = false))
    }

    @Test fun verboseReportsKeepTheSymptomButPoliteBoilerplateAloneIsSilent() {
        val items = publicItems + FeedbackPublicQa("支持一个功能", "切后台回来")
        for (query in listOf(
            "请问一下，能不能加一个功能呢？", "礼貌投稿，希望可以新增一个功能，谢谢啊",
            "建议加个功能吧", "希望支持一下", "希望支持一下！", "能不能把功能加回来",
        )) {
            assertTrue(searchQa(query, items, drafting = true).isEmpty(), query)
        }
        val report = "补充操作细节\n".repeat(160) + "每次打开番茄钟切后台回来的时候，休息阶段会来回跳"
        assertEquals(clock, searchQa(report, publicItems, drafting = true).first().qa)
    }

    @Test fun exactPhraseWinsTiesAndInitialsHighlightTheOriginalTitle() {
        val exact = FeedbackPublicQa("饭卡充值", "入口")
        assertEquals(exact, searchQa("饭卡充值", listOf(recharge, exact)).first().qa)
        val hit = searchQa("dt", listOf(map)).single()
        assertEquals(listOf(2..3), qaHighlights(map.question, hit.terms, pinyin = true))
        assertTrue(qaHighlights(map.question, hit.terms, pinyin = false).isEmpty())
    }
}
