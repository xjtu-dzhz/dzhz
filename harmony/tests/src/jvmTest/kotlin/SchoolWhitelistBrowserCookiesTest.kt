package com.xjtu.toolbox.auth

import com.xjtu.toolbox.archive.StoredArchiveZip
import com.xjtu.toolbox.browser.SCHOOL_COOKIE_HOSTS
import com.xjtu.toolbox.officialservices.OfficialServicesQuery
import com.xjtu.toolbox.platform.BoundedZip
import com.xjtu.toolbox.platform.JvmZipCodec
import com.xjtu.toolbox.platform.keyValueStore
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SchoolWhitelistBrowserCookiesTest {
    @Test
    fun schoolCookieHostsMatchAndroidWhitelistExactly() {
        assertEquals(16, SCHOOL_COOKIE_HOSTS.size)
        assertEquals(
            setOf(
                "login.xjtu.edu.cn", "cas.xjtu.edu.cn", "org.xjtu.edu.cn",
                "jwxt.xjtu.edu.cn", "ywtb.xjtu.edu.cn",
                "kq.xjtu.edu.cn", "bk-kq.xjtu.edu.cn", "yjs-kq.xjtu.edu.cn",
                "ncard.xjtu.edu.cn", "rg.lib.xjtu.edu.cn", "jwapp.xjtu.edu.cn",
                "lg.xjtu.edu.cn", "lms-new.xjtu.edu.cn", "lms-h5.xjtu.edu.cn", "webvpn.xjtu.edu.cn",
                "identity1.xjtu.edu.cn",
            ),
            SCHOOL_COOKIE_HOSTS.toSet(),
        )
    }

    @Test
    fun officialServicesRawJsonCacheContractIsolatesAccountsAndPreservesFullDetails() {
        val sampleRaw = """
            {
              "code": 0,
              "message": "ok",
              "data": [
                {
                  "label": "教学",
                  "services": [
                    {
                      "id": "svc-1",
                      "serviceName": "课程表",
                      "serviceUrl": "https://jwxt.xjtu.edu.cn/",
                      "iconUrl": "https://superapp.xjtu.edu.cn/icon.png",
                      "serviceDepartmentName": "教务处",
                      "serviceDesc": "查看本学期课表",
                      "servicePhone": "029-82660000",
                      "needLocalNetWork": true
                    }
                  ]
                }
              ]
            }
        """.trimIndent()
        val storeA = keyValueStore("official_services_cache_" + casSha256("u1".encodeToByteArray()).toHexString())
        val storeB = keyValueStore("official_services_cache_" + casSha256("u2".encodeToByteArray()).toHexString())
        try {
            storeA.putStringDurably(OfficialServicesQuery.CACHE_KEY, sampleRaw)
            assertNull(storeB.getString(OfficialServicesQuery.CACHE_KEY))

            val restored = assertNotNull(storeA.getString(OfficialServicesQuery.CACHE_KEY))
            assertEquals(sampleRaw, restored)
            val parsed = OfficialServicesQuery.parse(restored).single().services.single()
            assertEquals("https://jwxt.xjtu.edu.cn/", parsed.url)
            assertEquals("https://superapp.xjtu.edu.cn/icon.png", parsed.icon)
            assertEquals("查看本学期课表", parsed.description)
            assertTrue(parsed.campusOnly)

            storeB.putStringDurably(OfficialServicesQuery.CACHE_KEY, """{"code":0,"data":[]}""")
            storeA.erasePartition()
            assertNull(storeA.getString(OfficialServicesQuery.CACHE_KEY))
            assertNotNull(storeB.getString(OfficialServicesQuery.CACHE_KEY))
        } finally {
            storeA.erasePartition()
            storeB.erasePartition()
        }
    }

    @Test
    fun scoreReportCanonicalArchiveEntryRoundTripsSymmetrically() {
        val store = keyValueStore("score_report_2253415556")
        try {
            val canonical = """{"at":1700000000000,"grades":[{"course":"高数","score":"95"}]}"""
            store.putStringDurably("score_report_2253415556", canonical)
            val rel = "accounts/_2253415556/files/schedule/score_report.json"
            val zip = StoredArchiveZip.encode(
                mapOf(
                    "manifest.json" to """{"format":"xjtu-toolbox-archive","version":1}""",
                    rel to assertNotNull(store.getString("score_report_2253415556")),
                ),
            )
            val reader = BoundedZip(zip, 100, 1024L * 1024, JvmZipCodec)
            val bytes = ByteArray(reader.size(rel))
            var offset = 0
            reader.read(rel) { chunk, count ->
                chunk.copyInto(bytes, offset, 0, count)
                offset += count
            }
            val roundTripped = bytes.decodeToString(throwOnInvalidSequence = true)
            val obj = Json.parseToJsonElement(roundTripped) as JsonObject
            assertEquals(1700000000000L, (obj["at"] as JsonPrimitive).longOrNull)
            assertEquals(1, (obj["grades"] as JsonArray).size)
            assertEquals(canonical, roundTripped)
        } finally {
            store.erasePartition()
        }
    }
}
