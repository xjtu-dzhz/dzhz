package com.xjtu.toolbox.web

import com.xjtu.toolbox.core.net.ApiMode
import com.xjtu.toolbox.core.net.createToolboxClient
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.schedule.CustomCourse
import com.xjtu.toolbox.schedule.KeyValueCustomCourseStore
import com.xjtu.toolbox.schedule.ScheduleCapability
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest

class WebScheduleOwnerTest {
    @Test
    fun switchRefreshAndBackendChangesNeverShowAnotherOwnersRows() = runTest {
        var key = "alice"
        val engine = MockEngine { request ->
            val json = when (request.url.encodedPath) {
                "/api/accounts" -> """{"code":0,"data":{"authenticated":true,"activeScheduleKey":"$key",
                    "accounts":[{"id":"same****mask","active":true}]}}"""
                "/api/status" -> """{"authenticated":true,"username":"$key"}"""
                else -> error("Unexpected path")
            }
            respond(json, headers = headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val storage = keyValueStore("test-web-schedule-owners")
        storage.clear()
        try {
            createToolboxClient(engine = engine).use { client ->
                suspend fun open(mode: ApiMode = ApiMode.SERVE): WebScheduleHost =
                    WebScheduleHost(client, mode, assertNotNull(readScheduleOwner(client, mode)))
                // 每次打开重新构造 Store，模拟本地表在浏览器刷新后重新读入。
                suspend fun read(host: WebScheduleHost) =
                    KeyValueCustomCourseStore(storage).observeByTerm(host.login.accountId, "term").first().map { it.courseName }
                suspend fun add(host: WebScheduleHost, name: String) {
                    assertTrue(ScheduleCapability.CUSTOM_COURSE_EDIT in host.honored)
                    KeyValueCustomCourseStore(storage).insert(CustomCourse(
                        accountId = host.login.accountId, courseName = name, weekBits = "10",
                        dayOfWeek = 1, startSection = 1, endSection = 2, termCode = "term",
                    ))
                }

                add(open(), "A")
                key = "bob"
                assertTrue(read(open()).isEmpty())
                add(open(), "B")
                assertEquals(listOf("B"), read(open()))
                assertTrue(read(open(ApiMode.CAMPUS_API)).isEmpty())
                add(open(ApiMode.CAMPUS_API), "Campus B")
                key = "alice"
                assertEquals(listOf("A"), read(open()))
                assertTrue(read(open(ApiMode.CAMPUS_API)).isEmpty())
                key = "bob"
                assertEquals(listOf("Campus B"), read(open(ApiMode.CAMPUS_API)))
                assertEquals(listOf("B"), read(open()))
            }
        } finally {
            storage.clear()
        }
    }

    @Test
    fun unresolvedServerMustNotFallbackToDisplayIdOrLegacyRows() = runTest {
        val engine = MockEngine {
            respond("""{"code":0,"data":{"authenticated":true,"accounts":[{"id":"masked","active":true}]}}""",
                headers = headersOf(HttpHeaders.ContentType, "application/json"))
        }
        createToolboxClient(engine = engine).use { client ->
            assertNull(readScheduleOwner(client, ApiMode.SERVE))
            val host = WebScheduleHost(client, ApiMode.SERVE)
            assertTrue(host.login.accountId.isNotBlank())
            assertFalse(ScheduleCapability.CUSTOM_COURSE_EDIT in host.honored)
        }
    }
}
