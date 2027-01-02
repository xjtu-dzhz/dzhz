package com.xjtu.toolbox.core.net

import com.xjtu.toolbox.fitness.FitnessSource
import com.xjtu.toolbox.fitness.fitnessItemName
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.test.runTest

/** `CampusFitnessApi`（Web 端的体测取数）的测试。 */
class CampusFitnessApiTest {

    private val yearsPayload = """
        {"http":200,"url":"/api/fitness/years","code":0,"data":{
          "years":[
            {"year":2026,"yearNum":"2026","name":"2026-2027学年","checked":true},
            {"year":2025,"yearNum":"2025","name":"2025-2026学年","checked":false}
          ],
          "showYears":["2026","2025"],
          "currentYear":"2026",
          "env":{"systemStatus":1,"showStatus":1}
        }}
    """.trimIndent()

    private fun apiFor(vararg bodies: Pair<String, String>): FitnessSource {
        val byPath = bodies.toMap()
        val engine = MockEngine { request ->
            val body = byPath.entries.firstOrNull { request.url.encodedPath.endsWith(it.key) }?.value
                ?: error("测试没有为 ${request.url.encodedPath} 准备响应")
            respond(
                content = body,
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType to listOf("application/json")),
            )
        }
        return CampusFitnessApi(createToolboxClient(engine = engine))
    }

    @Test
    fun yearsMappingKeepsUpstreamFields() = runTest {
        val years = apiFor("/api/fitness/years" to yearsPayload).years()
        assertEquals(2, years.size)
        assertEquals("2026", years[0].yearNum)
        assertEquals("2026-2027学年", years[0].name)
        assertEquals(true, years[0].checked)
        assertEquals(false, years[1].checked)
    }

    @Test
    fun yearsWithoutYearNumAreDropped() = runTest {
        val payload = """{"code":0,"data":{"years":[{"year":2026,"yearNum":null,"name":"无名"},{"yearNum":"2025","name":"2025-2026学年"}]}}"""
        val years = apiFor("/api/fitness/years" to payload).years()
        assertEquals(listOf("2025"), years.map { it.yearNum })
        assertEquals("2025-2026学年", years[0].name)
    }

    @Test
    fun sexNamesUseTheSameBranchAsApp() = runTest {
        // sex 缺失时用默认支，否则同一项在两端名字不同。
        assertEquals("引体向上", fitnessItemName("pull_and_sit", ""))
        assertEquals("仰卧起坐", fitnessItemName("pull_and_sit", "女"))
        assertEquals("1000 米", fitnessItemName("run", ""))
        assertEquals("800 米", fitnessItemName("run", "女"))
        assertEquals("50 米", fitnessItemName("50m", "女"))
    }

    @Test
    fun envelopeErrorIsSurfacedNotSwallowed() = runTest {
        val payload = """{"code":1,"message":"体测 /fitness/fitnessYear HTTP 502"}"""
        val api = apiFor("/api/fitness/years" to payload)
        val e = assertFailsWith<IllegalStateException> { api.years() }
        assertEquals(true, e.message?.contains("HTTP 502"))
    }
}
