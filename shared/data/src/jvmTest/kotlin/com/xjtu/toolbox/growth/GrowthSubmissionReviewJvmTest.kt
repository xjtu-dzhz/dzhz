package com.xjtu.toolbox.growth

import com.xjtu.toolbox.FakeCampusProxy
import com.xjtu.toolbox.auth.*
import com.xjtu.toolbox.network.PersistentCookieJar
import com.xjtu.toolbox.platform.KeyValueStore
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException
import java.util.UUID
import kotlin.test.*

class GrowthSubmissionReviewJvmTest {
    private fun obj(vararg pairs: Pair<String, String>) = JsonObject(pairs.associate { it.first to JsonPrimitive(it.second) })
    private fun site(handler: (Request) -> String): SiteSession {
        FakeCampusProxy.installFakeUpstreams()
        return GrowthSession(GrowthService.HOLIDAY).apply {
            bind(SessionBackend(AccessMode.NORMAL, PersistentCookieJar("submission-${UUID.randomUUID()}"), SiteSnapshots(MemoryStore()),
                webVpnInterceptor = Interceptor { chain ->
                    Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body(handler(chain.request()).toResponseBody()).build()
                }))
        }
    }

    @Test fun unreadableCommitmentConfigurationNeverMeansDisabled() = runBlocking<Unit> {
        listOf("null", "[]", "\"unknown\"").forEach { data ->
            val api = GrowthApi(site { """{"code":"0","data":$data}""" }, GrowthService.HOLIDAY)
            assertFailsWith<IllegalStateException> { api.commitments() }
        }
        val api = GrowthApi(site { error("No request") }, GrowthService.HOLIDAY)
        listOf("", "true", "2").forEach { flag ->
            assertFailsWith<IllegalArgumentException> { api.commitmentText(obj("SFKQLXCN" to flag), mapOf("JJRQXLX" to "1")) }
        }
        assertNull(api.commitmentText(obj("SFKQLXCN" to "0"), mapOf("JJRQXLX" to "1")))
        assertFailsWith<IllegalArgumentException> { api.commitmentText(obj("SFKQLXCN" to "1", "LXCN" to "<p>&nbsp;</p>", "CURTIME" to "read-id"), mapOf("JJRQXLX" to "1")) }
        assertFailsWith<IllegalArgumentException> { api.commitmentText(obj("SFKQLXCN" to "1", "LXCN" to "学校承诺"), mapOf("JJRQXLX" to "1")) }
    }

    @Test fun enabledCommitmentIsRequiredAndOnlyConfirmedBranchIsWritten() = runBlocking<Unit> {
        val sent = mutableListOf<JsonObject>()
        val api = GrowthApi(site { request ->
            val form = request.body.growthTestBody() as FormBody
            sent += Json.parseToJsonElement(form.value(0)).jsonObject.getValue("data").jsonObject
            """{"code":"0","data":{}}"""
        }, GrowthService.HOLIDAY)
        val document = GrowthDocument(listOf(GrowthField(obj("name" to "JJRQXLX"))), emptyMap(), obj(), true, "")
        val values = mapOf("JJRQXLX" to "1")
        var started = false
        assertFailsWith<IllegalArgumentException> { api.submit(document, values, false, onWriteStarted = { started = true }) }
        assertFalse(started); assertTrue(sent.isEmpty())
        val setting = obj("SFKQLXCN" to "1", "LXCN" to "离校承诺", "SFKQZXCN" to "0", "CURTIME" to "read-id")
        api.submit(document, values, false, setting) { started = true }
        assertTrue(started); assertEquals("1", sent.last()["SFYDCNS"].growthText()); assertEquals("read-id", sent.last()["YDSJ"].growthText())
        api.submit(document, mapOf("JJRQXLX" to "2"), false, setting)
        assertNull(sent.last()["SFYDCNS"]); assertNull(sent.last()["YDSJ"])
    }

    @Test fun awardPreparesEveryGroupBeforeAnyMutation() = runBlocking<Unit> {
        var writes = 0; var started = false
        val award = GrowthAwardApi(GrowthBusinessApi(site { request ->
            when {
                request.method == "GET" -> "<script>window.xsbh = 'own';</script>"
                request.url.encodedPath.endsWith("checkSubmitApply.do") -> """{"returnCode":"#E000000000000","data":{"flag":"1"}}"""
                else -> { writes++; error("Must not write") }
            }
        }, GrowthBusinessType.SCHOLARSHIP))
        val first = GrowthAwardGroup(obj("FZDM" to "first", "ZXXS" to "2", "FZYSB" to "T_XG_JTCY"),
            listOf(GrowthField(obj("name" to "NAME"))), listOf(obj("WID" to "old")))
        val later = GrowthAwardGroup(obj("FZDM" to "later", "ZXXS" to "1"), emptyList(), emptyList())
        val application = GrowthAwardApplication("测试", "own", obj("JXJDM" to "project"), obj(), listOf(first, later))
        val values = mapOf("first" to listOf(mapOf("NAME" to "新资料")))
        assertFailsWith<IllegalStateException> { award.submit(application, values, emptyMap(), emptySet()) { started = true } }
        assertEquals(0, writes); assertFalse(started)
        val badId = values + ("first" to listOf(mapOf("WID" to "unknown"))) + ("later" to listOf(emptyMap()))
        assertFailsWith<IllegalStateException> { award.submit(application, badId, emptyMap(), emptySet()) { started = true } }
        assertEquals(0, writes); assertFalse(started)
    }

    @Test fun housingPreflightFailureDoesNotSignalWriteButTransportFailureDoes() = runBlocking<Unit> {
        var writes = 0; var started = false
        val api = GrowthApi(site { writes++; throw IOException("write failed") }, GrowthService.HOUSING)
        val document = GrowthDocument(listOf(GrowthField(obj("name" to "DATE", "xtype" to "date-local"))), emptyMap(), obj(), true, "")
        assertFailsWith<IllegalArgumentException> { api.submit(document, mapOf("DATE" to "invalid"), true, onWriteStarted = { started = true }) }
        assertEquals(0, writes); assertFalse(started)
        assertFailsWith<IOException> { api.submit(document, mapOf("DATE" to "2026-12-01"), true, onWriteStarted = { started = true }) }
        assertEquals(1, writes); assertTrue(started)
    }

    private class MemoryStore : KeyValueStore {
        override fun getString(key: String): String? = null
        override fun putString(key: String, value: String?) {}
        override fun getBoolean(key: String, default: Boolean) = default
        override fun putBoolean(key: String, value: Boolean) {}
        override fun getInt(key: String, default: Int) = default
        override fun putInt(key: String, value: Int) {}
        override fun getStringSet(key: String): Set<String>? = null
        override fun putStringSet(key: String, value: Set<String>) {}
        override fun remove(key: String) {}
        override fun contains(key: String) = false
        override fun clear() {}
    }
}
