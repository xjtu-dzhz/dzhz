package com.xjtu.toolbox.fitness

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Test
import kotlin.test.*

class CampusFitnessApiTest {
    @Test fun noticeAttachmentsResolveAgainstSchoolPageAndRejectUnsafeSchemes() = runBlocking<Unit> {
        val api = CampusFitnessApi { _, _, _, _ ->
            Json.parseToJsonElement("""{"content":"<p>公告正文</p><a href='/uploads/notice.pdf'>附件</a><img src='../../../images/test.jpg'><a href='https://example.org/file.pdf'>外链</a><a href='http://example.org/plain'>明文</a><a href='javascript:alert(1)'>脚本</a>"}""")
        }
        val notice = api.notice("test")
        assertEquals(listOf(
            "https://tyxylp.xjtu.edu.cn/uploads/notice.pdf",
            "https://tyxylp.xjtu.edu.cn/bdlp_h5_fitness_test/images/test.jpg",
            "https://example.org/file.pdf",
        ), notice.links)
        assertTrue(notice.information.fields.any { it.value.contains("公告正文") })
    }
    @Test fun graduationUsesSchoolScoreAndHandlesResultEnvelope() = runBlocking<Unit> {
        val api = CampusFitnessApi { path, _, legacy, write ->
            assertEquals("fitness/getGraduationScore", path)
            assertTrue(legacy)
            assertFalse(write)
            Json.parseToJsonElement("""{"result":true,"data":{"scoreTotal":"免测","scoreGrade":"免测","allScore":false,"score1":0}}""")
        }
        assertEquals(listOf(SportsField("毕业分数", "免测"), SportsField("毕业等级", "免测")), api.graduation().fields)
        val denied = CampusFitnessApi { _, _, _, _ -> Json.parseToJsonElement("""{"result":false,"msg":"尚未毕业"}""") }
        assertFailsWith<IllegalStateException> { denied.graduation() }
    }

    @Test fun qrCodeUsesOfficialStudentNumberRatherThanOtherQrMetadata() = runBlocking<Unit> {
        val api = CampusFitnessApi { path, _, legacy, write ->
            assertEquals("WpLogin/UserInfo", path)
            assertFalse(legacy)
            assertFalse(write)
            Json.parseToJsonElement("""{"number":"test-student","qrcode_info":"not-the-code"}""")
        }
        assertEquals("test-student", api.qrCode())
    }

    @Test fun exemptionPolicySurvivesEnvelopeAndChangedPolicyPreventsWriting() = runBlocking<Unit> {
        var writes = 0
        var changed = false
        val api = CampusFitnessApi { path, _, _, write ->
            if (write) writes++
            assertEquals("Free/getYear", path)
            decodeSportsResponse("""{"status":1,"data":"2026","freeType":2,"miance":"0","hideBmi":$changed}""", keepEnvelope = true)
        }
        val form = api.form()
        assertTrue(form.wholeTest)
        assertFalse(form.allowDeferred)
        val value = SportsExemptionSubmission(false, "测试原因", (1..7).toSet(), emptyList())
        changed = true
        assertFailsWith<IllegalStateException> { api.submit(form, value) }
        assertEquals(0, writes)
    }

    @Test fun exemptionSubmitUsesIndexedPhotosAndNoWriteDuringFormOrHistoryReads() = runBlocking<Unit> {
        var writes = 0
        val photo = "data:" + "image/jpeg;base64," + "dGVzdA=="
        val api = CampusFitnessApi { path, fields, legacy, write ->
            assertTrue(legacy)
            if (write) {
                writes++
                assertEquals("Free/setFree", path)
                assertEquals("1", fields["free_type"])
                assertEquals("3,4", fields["item"])
                assertEquals(photo, fields["photo[0]"])
                Json.parseToJsonElement("{}")
            } else when (path) {
                "Free/getYear" -> Json.parseToJsonElement("""{"data":"2026","freeType":1,"miance":"0","hideBmi":true}""")
                "Free/getFreeRecord" -> Json.parseToJsonElement("[]")
                else -> error(path)
            }
        }
        val form = api.form()
        assertTrue(api.exemptions().isEmpty())
        assertEquals(0, writes)
        assertFailsWith<IllegalArgumentException> { api.submit(form, SportsExemptionSubmission(true, "原因", setOf(3), emptyList())) }
        assertFailsWith<IllegalArgumentException> { api.submit(form, SportsExemptionSubmission(false, "原因", setOf(1), emptyList())) }
        api.submit(form, SportsExemptionSubmission(false, "原因", setOf(4, 3), listOf(photo)))
        assertEquals(1, writes)
    }

    @Test fun reviewedExemptionCannotBeCancelledAndDetailsKeepMaterials() = runBlocking<Unit> {
        var writes = 0
        val api = CampusFitnessApi { path, fields, _, write ->
            if (write) writes++
            assertEquals("Free/getFreeRecordDetail", path)
            assertEquals("request-test", fields["free_id"])
            Json.parseToJsonElement("""{"describe":"<p>申请原因</p>","showCancel":false,"type2":"已审核","photo":[{"photo_url":"https://tyxylp.xjtu.edu.cn/test.jpg"}]}""")
        }
        val detail = api.exemption("request-test")
        assertFalse(detail.canCancel)
        assertEquals(1, detail.document.links.size)
        assertFailsWith<IllegalStateException> { api.cancel("request-test") }
        assertEquals(0, writes)
    }

    @Test fun moduleLaunchRejectsForeignOriginsAndSignsOnlySchoolUrls() {
        val tokens = mapOf("uid" to "test-user", "token" to "test-token", "school_id" to "test-school", "student_num" to "test-student")
        for (url in listOf("https://example.com/view", "//example.com/view", "javascript:alert(1)", "http://tyxylp.xjtu.edu.cn/test")) {
            assertFails { FitnessProtocol.buildModuleUrl(tokens, url) }
        }
        val url = FitnessProtocol.buildModuleUrl(tokens, "/bdlp_h5_fitness_test/view/fitness/homepage/graduation.html").toHttpUrl()
        assertEquals("test-user", url.queryParameter("uid"))
        assertEquals(32, url.queryParameter("sign")!!.length)
    }
}
