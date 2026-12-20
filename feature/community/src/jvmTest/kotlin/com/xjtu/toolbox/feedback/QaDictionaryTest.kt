package com.xjtu.toolbox.feedback

import java.io.File
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class QaDictionaryTest {
    @Test fun embeddedDictionaryMatchesSourceAndUsesValidTerms() {
        assertEquals(File("dictionary/qa.json").readText(), QA_DICTIONARY_JSON)
        val data = Json.decodeFromString<QaLexicon>(QA_DICTIONARY_JSON)
        val seen = mutableSetOf<String>()
        fun checkTerm(term: String) {
            assertTrue(term.isNotBlank() && term == term.trim().foldWidth(), "词条为空或未规范化：$term")
        }
        for (group in data.synonyms) {
            assertTrue(group.size >= 2, "同义词组至少包含两个词：$group")
            assertTrue(group.first().matches(Regex("[一-鿿]+|[a-z0-9]+")), "首词应为纯中文或字母数字：$group")
            for (term in group) {
                checkTerm(term)
                assertTrue(seen.add(term), "问答同义词重复：$term")
                assertEquals(group, queryParts(term, drafting = false).single(), term)
            }
        }
        data.expandWhenAlone.forEach { (word, targets) ->
            checkTerm(word)
            assertTrue(targets.isNotEmpty() && targets.all { it in seen }, "单向扩展目标需在同义词组中：$word")
            val parts = queryParts(word, drafting = false).single()
            assertTrue(parts.containsAll(targets), word)
        }
        with(data.filters) { (stopWords + draftOnly + noServiceExpansion).forEach(::checkTerm) }
    }

    @Test fun layersDoNotTurnRelatedSearchTermsIntoDraftDuplicates() {
        val card = FeedbackPublicQa("校园卡余额", "")
        assertEquals(card, searchQa("餐卡", listOf(card)).singleOrNull()?.qa)
        val timetable = FeedbackPublicQa("日程", "")
        assertEquals(timetable, searchQa("课程", listOf(timetable)).single().qa)
        assertTrue(searchQa("课程", listOf(timetable), drafting = true).isEmpty())
        assertTrue(searchQa("今天", listOf(timetable)).isEmpty())
        assertTrue(queryParts("希望支持一下", drafting = true).isEmpty())
        assertEquals(listOf(listOf("支持")), queryParts("希望支持一下", drafting = false))
    }
}
