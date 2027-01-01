package com.xjtu.toolbox.home

import com.xjtu.toolbox.home.SearchWords.Answer
import com.xjtu.toolbox.l10n.ResolvedLanguage
import com.xjtu.toolbox.nav.AppRoute
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

class SearchWordsTest {
    @Test fun embeddedWordsMatchTheSourceFiles() {
        val sources = File("search-words").listFiles()!!.filter { it.extension == "json" }
        val expected = sources.associate { it.nameWithoutExtension to Json.parseToJsonElement(it.readText()) }
        assertEquals(expected, Json.parseToJsonElement(SEARCH_WORDS_JSON).jsonObject.toMap())
    }

    @Test fun everyKeywordReachesItsServiceFirst() {
        val routes = AppServices.allFor(ResolvedLanguage.ZH_CN).associate { it.title to it.route.id }
        for ((title, words) in SearchWords.serviceKeywords) for (word in words) {
            assertEquals(routes.getValue(title), SearchWords.routesFor(word, loose = true).firstOrNull(), word)
        }
    }

    @Test fun looseMatchingFindsTheLongestWordInASentence() {
        assertEquals(AppRoute.JwappScore.id, SearchWords.routesFor("我想查一下挂科", loose = true).first())
        assertEquals(emptyList(), SearchWords.routesFor("我想查一下挂科", loose = false))
        // 「成绩单」比「成绩」长，只认长的
        assertEquals(listOf(AppRoute.Transcript.id), SearchWords.routesFor("哪里能打印成绩单", loose = true))
        // 「今天」太宽泛，字母词要整词对上
        assertEquals(emptyList(), SearchWords.routesFor("今天吃火锅", loose = true))
        assertEquals(emptyList(), SearchWords.routesFor("maple", loose = true))
        assertTrue(AppRoute.CampusCard.id in SearchWords.routesFor("xueshengka", loose = true))
    }

    @Test fun subjectDropsHowItIsAsked() {
        val asked = mapOf("校医院的电话是多少" to "校医院", "请问东一楼在哪里？" to "东一楼", "去主楼怎么走" to "主楼", "电话" to "", "kb" to "")
        for ((query, subject) in asked) assertEquals(subject, SearchWords.subjectOf(query), query)
    }

    @Test fun answersFollowWhatIsAsked() {
        val asked = mapOf(
            Answer.balance to listOf("还剩多少钱", "没钱了", "还有多少米", "饭卡余额"),
            Answer.week to listOf("现在第几周？", "这是几周"),
            Answer.next to listOf("下节课", "下节课在哪", "明天有课吗"),
            Answer.exam to listOf("什么时候考试", "下场考试", "期末考试"),
        )
        for ((answer, queries) in asked) for (query in queries) assertEquals(listOf(answer), SearchWords.answersFor(query), query)
        for (query in listOf("考试成绩", "校园卡", "花了多少钱", "没课", "还差多少学分", "上课视频")) {
            assertEquals(emptyList(), SearchWords.answersFor(query), query)
        }
    }
}
