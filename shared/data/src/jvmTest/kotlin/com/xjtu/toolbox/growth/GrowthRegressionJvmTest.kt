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
import java.util.UUID
import kotlin.test.*

class GrowthRegressionJvmTest {
    private fun api(type: GrowthBusinessType, handler: (Request) -> String): GrowthBusinessApi {
        FakeCampusProxy.installFakeUpstreams()
        val session = GrowthBusinessSession(type)
        val interceptor = Interceptor { chain -> Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
            .code(200).message("OK").body(handler(chain.request()).toResponseBody("application/json".toMediaType())).build() }
        session.bind(SessionBackend(AccessMode.NORMAL, PersistentCookieJar("growth_regression_${UUID.randomUUID()}"), SiteSnapshots(MemoryStore()), webVpnInterceptor = interceptor))
        return GrowthBusinessApi(session, type)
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

    @Test fun common读取使用requestParamStr且兼容学校returnCode() = runBlocking<Unit> {
        listOf(GrowthBusinessType.PROFILE to "modules/infoStudent/getStuBaseInfo.do", GrowthBusinessType.POVERTY to "modules/poorApply/getPoorSet.do").forEach { (type, path) ->
            val api = api(type) { req ->
                val body = req.body.growthTestBody() as FormBody
                assertEquals("requestParamStr", body.name(0)); assertEquals(1, body.size)
                """{"returnCode":"#E000000000000","data":{"ok":true}}"""
            }
            assertEquals("true", api.wrapped(path)?.jsonObject?.get("ok").growthText())
        }
    }

    @Test fun 公共资料配置和审核流程采用各自协议() = runBlocking<Unit> {
        val api = api(GrowthBusinessType.PROFILE) { req ->
            val expected = if (req.url.encodedPath.contains("baseInfoSet")) "requestParamStr" else "data"
            assertEquals(expected, (req.body.growthTestBody() as FormBody).name(0))
            """{"returnCode":"#E000000000000","data":[]}"""
        }
        api.shared("baseInfoSet/getSetFzInfo.do", mapOf("APP" to "jbxxapp"))
        api.wrapped("modules/infoStudent/getLcslInfo.do")
        api.shared("modules/applyForm/getFzxx.do", emptyMap())
    }

    @Test fun 补助记录传递当前学校身份且保持EMAP分页() = runBlocking<Unit> {
        val api = api(GrowthBusinessType.HARDSHIP) { req ->
            when {
                req.method == "GET" -> "<html><script>window.xsbh = 'own-student';</script></html>"
                req.url.encodedPath.endsWith("cxxsysqknbzjl.do") -> {
                    val body = req.body.growthTestBody() as FormBody
                    val params = (0 until body.size).associate { body.name(it) to body.value(it) }
                    assertEquals("own-student", params["XSBH"]); assertEquals("[]", params["querySetting"])
                    assertEquals("1", params["pageNumber"]); assertFalse("data" in params)
                    """{"code":"0","datas":{"cxxsysqknbzjl":{"rows":[],"totalSize":0}}}"""
                }
                else -> """{"models":[{"name":"cxxsysqknbzjl","controls":[{"name":"XSBH","caption":"学生编号"}]}]}"""
            }
        }
        assertTrue(api.load("申请记录").sections.single().items.isEmpty())
    }

    @Test fun 发放记录使用对应模型且不显示隐藏字段() = runBlocking<Unit> {
        var metadataCalls = 0
        val api = api(GrowthBusinessType.FUNDS) { request ->
            when (request.url.encodedPath.substringAfterLast('/')) {
                "ffjl.do" -> {
                    metadataCalls++
                    """{"models":[{"name":"cxffjlbg","controls":[{"name":"FFJE","caption":"实际发放"},{"name":"XMMC","caption":"内部项目","hidden":true}]},{"name":"cxzzffglbd","controls":[{"name":"FFJE","caption":"计划发放"},{"name":"XMMC","caption":"内部项目","hidden":true}]}]}"""
                }
                "cxffjlbg.do" -> """{"datas":{"cxffjlbg":{"rows":[{"FFJE":"12","FFJE_DISPLAY":"12元","XMMC":"内部名称"}],"totalSize":1}}}"""
                "getSetInfo.do" -> """{"code":"0","data":[{"FFJE":"30","FFSBNR":"学校发放说明","XMMC":"内部编号","XMMC_DISPLAY":"内部名称"}]}"""
                else -> error("unexpected request ${request.url.encodedPath}")
            }
        }
        val sections = api.load().sections
        assertEquals("12元", sections[0].items.single().title)
        assertEquals(listOf("实际发放" to "12元"), sections[0].items.single().values)
        assertEquals("30", sections[1].items.single().title)
        assertEquals(listOf("计划发放" to "30", "发放说明" to "学校发放说明"), sections[1].items.single().values)
        api.load()
        assertEquals(1, metadataCalls)
    }

    @Test fun 成长档案没有EMAP时保留原有字段与记录标题() = runBlocking<Unit> {
        val api = api(GrowthBusinessType.ARCHIVE) { request ->
            when (request.url.encodedPath.substringAfterLast('/')) {
                "index.do" -> "<html><script>window.xsbh = 'own-student';</script></html>"
                "getBaseInfo.do" -> """{"code":"0","data":[{"XM":"示例学生","DWDM_DISPLAY":"示例学院","jxjList":[{"JXJMC":"优秀奖学金","PDXN_DISPLAY":"2025-2026"}]}]}"""
                else -> error("unexpected request ${request.url.encodedPath}")
            }
        }
        val sections = api.load().sections
        assertEquals("示例学生", sections[0].items.single().title)
        assertTrue("学院" to "示例学院" in sections[0].items.single().values)
        assertEquals("优秀奖学金", sections[1].items.single().title)
        assertTrue("评定学年" to "2025-2026" in sections[1].items.single().values)
    }

    @Test fun 咨询支持学校同步成功但无data及无预选校区() = runBlocking<Unit> {
        val api = GrowthCounselingApi(api(GrowthBusinessType.COUNSELING) { req ->
            when (req.url.encodedPath.substringAfterLast('/')) {
                "checkCanApply.do" -> """{"code":"0"}"""
                "getTeacherArrange.do" -> """{"code":"0","data":[]}"""
                "getSettingMap.do" -> """{"code":"0","data":{"CURR_DATE":"2026-11-30","NEXT_FIRST":"2026-12-07","CURR_LAST":"2026-12-06","YYYS":"1","KYYSC":"14"}}"""
                "getNewGuid.do" -> """{"code":"0","data":{"GUID":"booking-id"}}"""
                "getStuData.do" -> """{"code":"0","data":null}"""
                else -> error("不应调用其他接口")
            }
        })
        val search = api.begin("2", "2")
        assertEquals("booking-id", search.id); assertEquals("", search.defaultCampus)
        assertEquals("2026-12-07", search.dates.first()); assertEquals("2026-12-14", search.dates.last())
    }

    private fun item(json: String) = GrowthBusinessItem("", emptyList(), Json.parseToJsonElement(json).jsonObject)

    @Test fun 资金汇总区分应发实发去重且不把缺失或错误金额当作零() {
        val a = item("""{"WID":"a","ZZZLDM_DISPLAY":"国家助学金","PDXN_DISPLAY":"2026-2027","YFJE":"1000.10","SFJE":"900.05","FFZT":"2"}""")
        val b = item("""{"WID":"b","PDXN_DISPLAY":"2026-2027","YFJE":"100.20","SFJE":"0"}""")
        val funds = growthFunds(listOf(a, a, b))
        assertEquals(2, funds.size); assertEquals("国家助学金", funds.first().name)
        val year = growthFundYears(funds).single()
        assertEquals(110030L, year.due); assertEquals(90005L, year.paid)
        assertEquals("900.05", growthMoney(year.paid)); assertTrue(funds.first().failed)
        listOf("", "NaN", "-1", "1.234", "99999999999999999999999999").forEach {
            assertNull(growthFund(item("""{"SFJE":"$it"}""").raw).paid)
        }
        assertNull(growthFundTotal(listOf(100L, null)))
        assertNull(growthFundTotal(listOf(Long.MAX_VALUE, 1L)))
    }

    @Test fun 雷达保留全部八个维度并区分超出刻度与缺失() {
        val items = (1..8).map { item("""{"MC":"能力$it","JFZ":"${if (it == 8) "" else if (it == 1) "138" else "54"}"}""") }
        val abilities = growthAbilities(items)
        assertEquals(8, abilities.size); assertEquals(138.0, abilities.first().points)
        assertEquals(100f, abilities.first().plotted); assertNull(abilities.last().points)
        assertNull(abilities.last().plotted)
    }
}
