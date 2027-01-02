package com.xjtu.toolbox.notification

import com.xjtu.toolbox.util.safeStringOrNull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

class PicksByLevelTest {
    private fun layout(vararg picks: String) = picksByLevel(picks.map { Json.parseToJsonElement(it).jsonObject })
        .map { (level, group) -> level to group.map { it["title"].safeStringOrNull() } }

    @Test fun heavierGroupsComeFirstAndKeepTheirOrder() = assertEquals(
        listOf(3 to listOf("丙", "戊"), 2 to listOf("乙"), 1 to listOf("甲", "丁")),
        layout(
            """{"title":"甲","level":1}""", """{"title":"乙","level":"2"}""", """{"title":"丙","level":3}""",
            """{"title":"丁","level":1}""", """{"title":"戊","level":3}""",
        ),
    )

    /** 档次是模型写的，写错、漏写都不能让这条消失。 */
    @Test fun anUnknownLevelStillShows() = assertEquals(
        listOf(1 to listOf("没写", "写错", "超出")),
        layout("""{"title":"没写"}""", """{"title":"写错","level":"高"}""", """{"title":"超出","level":9}"""),
    )

    @Test fun nothingToShowMeansNoGroups() = assertEquals(emptyList(), layout())
}
