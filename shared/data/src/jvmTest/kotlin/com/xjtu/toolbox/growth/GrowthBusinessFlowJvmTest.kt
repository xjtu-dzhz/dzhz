package com.xjtu.toolbox.growth

import com.xjtu.toolbox.FakeCampusProxy
import com.xjtu.toolbox.auth.*
import com.xjtu.toolbox.network.PersistentCookieJar
import com.xjtu.toolbox.platform.KeyValueStore
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException
import java.util.UUID
import kotlin.test.*

class GrowthBusinessFlowJvmTest {
    private fun api(type: GrowthBusinessType = GrowthBusinessType.GREEN, handler: (Interceptor.Chain) -> Response): GrowthBusinessApi {
        FakeCampusProxy.installFakeUpstreams()
        val session = GrowthBusinessSession(type)
        session.bind(SessionBackend(AccessMode.NORMAL, PersistentCookieJar("growth_flow_${UUID.randomUUID()}"), SiteSnapshots(MemoryStore()), webVpnInterceptor = Interceptor(handler)))
        return GrowthBusinessApi(session, type)
    }
    private fun reply(chain: Interceptor.Chain, body: String) = Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
        .code(200).message("OK").body(body.toResponseBody("application/json".toMediaType())).build()
    private fun objectOf(vararg pairs: Pair<String, String>) = JsonObject(pairs.associate { it.first to JsonPrimitive(it.second) })

    @Test fun 公共表单参数与普通EMAP参数分开封装() = runBlocking<Unit> {
        val calls = mutableListOf<Request>()
        val api = api { calls += it.request(); reply(it, """{"code":"0","data":{}}""") }
        api.shared("modules/applyForm/getFzxx.do", mapOf("ZLDM" to "sample", "TYPE" to "1"))
        val body = calls.single().body.growthTestBody() as FormBody
        assertEquals("data", body.name(0)); assertEquals(1, body.size)
        assertEquals(objectOf("ZLDM" to "sample", "TYPE" to "1"), Json.parseToJsonElement(body.value(0)))
        assertEquals("/xsfw/sys/swpubapp/modules/applyForm/getFzxx.do", calls.single().url.encodedPath)
        api.request("modules/apply.do", mapOf("*json" to "1"))
        assertEquals("*json", (calls.last().body.growthTestBody() as FormBody).name(0))
    }

    @Test fun 仅许可指定跨应用审核查询且拒绝任意路径() = runBlocking<Unit> {
        var count = 0
        val api = api { count++; reply(it, "{}") }
        assertFailsWith<IllegalArgumentException> { api.requestValue("anything.do", emptyMap(), appName = "stateapp") }
        assertFailsWith<IllegalArgumentException> { api.requestValue("x.do", emptyMap(), appName = "unknown") }
        assertFailsWith<IllegalArgumentException> { api.request("../other.do", emptyMap()) }
        assertFailsWith<IllegalArgumentException> { api.request("https://other.invalid/x", emptyMap()) }
        assertEquals(0, count)
    }

    @Test fun 成长业务写入断线不自动重放() = runBlocking<Unit> {
        var count = 0
        val api = api { count++; throw IOException("connection closed after sending") }
        assertFailsWith<IOException> { api.wrapped("studentApply/saveStudentApplyInfo.do", write = true) }
        assertEquals(1, count)
    }

    @Test fun 审核流必须由学校提供合法下一步() = runBlocking<Unit> {
        val api = api { chain ->
            val form = chain.request().body.growthTestBody() as FormBody
            val params = (0 until form.size).associate { form.name(it) to form.value(it) }
            assertEquals("lstdapp", params["app"])
            val query = Json.parseToJsonElement(params.getValue("T_GG_ZTJ_LCSL_QUERY")).jsonObject
            assertEquals("LSTDSHLC", query["LCDM"].growthText()); assertEquals("LSTDSZ", query["SLDM"].growthText()); assertEquals("0", query["DQZTDM"].growthText())
            reply(chain, """{"code":"0","datas":{"T_GG_ZTJ_LCSL_QUERY":{"rows":[]}}}""")
        }
        assertFailsWith<IllegalArgumentException> { GrowthGreenApi(api).nextState() }
    }

    @Test fun 学校承诺正文保留完整占位与布尔区块() {
        val group = objectOf("TITLE" to "本人承诺", "GXTSSM" to "1", "CNR" to "资料真实")
        assertEquals("本人承诺：资料真实", growthConsentText("{{TITLE}}：{{#GXTSSM}}{{{CNR}}}{{/GXTSSM}}{{^GXTSSM}}不展示{{/GXTSSM}}", group))
        assertFailsWith<IllegalArgumentException> { growthConsentText("{{MISSING}}", group) }
        assertFailsWith<IllegalArgumentException> { growthConsentText("{{#GXTSSM}}未结束", group) }
    }

    @Test fun 经济调查按累计跳过规则排除未经过题目且拒绝无效选项() = runBlocking<Unit> {
        val api = GrowthPovertyApi(api(GrowthBusinessType.POVERTY) { error("不应发送网络请求") }).questionnaire()
        fun question(id: String, skip: String = "") = GrowthSurveyQuestion(buildJsonObject {
            put("TMDM", id); put("TMMC", id); put("TMLX", 1); put("_poverty", true)
            put("XXXX", buildJsonArray { add(buildJsonObject { put("XXDM", "a"); put("XXNR", "用户选项"); put("FZ", 2); if (skip.isNotBlank()) put("DZ_TGTM", skip) }) })
        })
        val survey = GrowthSurvey("survey", "调查", "", "", "", "", "", listOf(question("q1", "2"), question("q2"), question("q3")), emptyMap())
        val payload = api.payload(survey, mapOf("q1" to "a", "q2" to "过期答案", "q3" to "a"), false)
        assertEquals(listOf("q1", "q3"), payload.map { it.jsonObject["TMDM"].growthText() })
        assertEquals(2, payload.first().jsonObject.getValue("XZARRAY").jsonArray.single().jsonObject.getValue("FZ").jsonPrimitive.int)
        assertFailsWith<IllegalStateException> { api.payload(survey, mapOf("q1" to "other"), false) }
        assertFailsWith<IllegalArgumentException> { api.payload(survey, mapOf("q1" to "a"), true) }
    }

    @Test fun 学校拒绝咨询预约时不生成编号或读取临床资料() = runBlocking<Unit> {
        var count = 0
        val api = GrowthCounselingApi(api(GrowthBusinessType.COUNSELING) { chain ->
            count++; assertTrue(chain.request().url.encodedPath.endsWith("/checkCanApply.do"))
            reply(chain, """{"code":"0","data":{"flag":false}}""")
        })
        assertFailsWith<IllegalArgumentException> { api.begin("1", "2") }; assertEquals(1, count)
    }

    @Test fun 原生学校选项复用相同编号且不请求空字典地址() = runBlocking<Unit> {
        val transport = api { error("不应发送网络请求") }
        val field = GrowthField(buildJsonObject { put("name", "ANSWER"); put("nativeOptions", buildJsonArray { add(objectOf("id" to "a", "name" to "学校选项")) }) })
        assertEquals(listOf(GrowthOption("a", "学校选项", false)), transport.formIO().options(field))
    }

    @Test fun 视频进度拒绝无穷值和超出学校时长() = runBlocking<Unit> {
        val api = GrowthLearningApi(api(GrowthBusinessType.CLASSROOM) { error("无效进度不应发送请求") })
        val course = GrowthClassroomCourse("course", objectOf("KCZT" to "1"), emptyList())
        val video = GrowthClassroomVideo(course, "chapter", objectOf("SC" to "2", "WCSC" to "0"))
        assertFailsWith<IllegalArgumentException> { api.record(video, Double.POSITIVE_INFINITY) }
        assertFailsWith<IllegalArgumentException> { api.record(video, 500.0) }
        assertFalse(video.copy(course = course.copy(details = objectOf("KCZT" to "2"))).record)
    }

    @Test fun 导入成长记录和已提交审核记录不能编辑() {
        val api = GrowthFootprintApi(api(GrowthBusinessType.FOOTPRINT) { error("不应请求网络") })
        val category = GrowthFootprintCategory(objectOf("CJXDM" to "sample", "CJXBM" to "table", "NRID" to "entry"), "项目", emptyList(), true, true)
        assertFalse(api.editable(category, objectOf("FLAG" to "0", "SHZT" to "0")))
        assertFalse(api.editable(category, objectOf("FLAG" to "1", "SHZT" to "1")))
        assertTrue(api.editable(category, objectOf("FLAG" to "1", "SHZT" to "0")))
        assertFalse(api.editable(category.copy(canMaintain = false), objectOf("SHZT" to "0")))
    }

    @Test fun 公共空间结束24点为次日零点且不能越过开放时间() {
        val resource = GrowthSpaceResource(1, 1, "场地", false, 8, 24, 0, 0, "")
        val draft = GrowthSpaceDraft(1, "活动", "组织", "10", "13800000000", "2030-01-01", "23:00", "24:00")
        val (from, to) = draft.times()
        assertEquals(java.time.LocalDate.of(2030, 1, 2), to.toLocalDate())
        assertEquals(3600, java.time.Duration.between(from, to).seconds)
        val now = java.time.Instant.parse("2029-12-31T00:00:00Z")
        draft.validate(resource, emptyList(), now)
        assertFailsWith<IllegalArgumentException> { draft.validate(resource.copy(endHour = 23), emptyList(), now) }
        assertFailsWith<IllegalArgumentException> { draft.copy(start = "24:00").times() }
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
