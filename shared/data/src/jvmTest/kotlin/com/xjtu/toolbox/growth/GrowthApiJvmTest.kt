package com.xjtu.toolbox.growth

import com.xjtu.toolbox.auth.*
import com.xjtu.toolbox.FakeCampusProxy
import com.xjtu.toolbox.network.PersistentCookieJar
import com.xjtu.toolbox.library.TestRsaKey
import com.xjtu.toolbox.platform.KeyValueStore
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException
import java.util.UUID
import kotlin.test.*

class GrowthApiJvmTest {
    private fun session(service: GrowthService, handler: (Interceptor.Chain) -> Response): GrowthSession {
        // 与既有假上游测试共用初始化顺序，不能提前冻结基础客户端的系统代理/信任库。
        FakeCampusProxy.installFakeUpstreams()
        val site = GrowthSession(service)
        site.bind(SessionBackend(AccessMode.NORMAL, PersistentCookieJar("growth_test_${UUID.randomUUID()}"), SiteSnapshots(MemoryStore()), webVpnInterceptor = Interceptor(handler)))
        return site
    }
    private fun api(service: GrowthService, handler: (Interceptor.Chain) -> Response) = GrowthApi(session(service, handler), service)
    private fun reply(chain: Interceptor.Chain, body: String, code: Int = 200) = Response.Builder().request(chain.request())
        .protocol(Protocol.HTTP_1_1).code(code).message("test").header("Content-Type", "application/json")
        .body(body.toResponseBody("application/json".toMediaType())).build()

    @Test fun 未开放假期只读取首页不编造登记表单() = runBlocking<Unit> {
        var count = 0
        val api = api(GrowthService.HOLIDAY) { count++; reply(it, """{"code":"0","data":{"PAGE":"WXDJ"}}""") }
        val document = api.load()
        assertFalse(document.writable); assertTrue(document.fields.isEmpty()); assertEquals(1, count)
    }

    @Test fun 假期提交使用双层data() = runBlocking<Unit> {
        var count = 0
        val api = api(GrowthService.HOLIDAY) { chain ->
            count++
            assertEquals("/xsfw/sys/jjrlfxapp/modules/holiday/SaveRegister.do", chain.request().url.encodedPath)
            val body = chain.request().body.growthTestBody() as FormBody
            val outer = growthJson.parseToJsonElement(body.value(0)) as JsonObject
            assertEquals("2", (outer["data"] as JsonObject)["JJRQXLX"].growthText())
            reply(chain, """{"code":"0","data":{}}""")
        }
        val field = GrowthField(buildJsonObject { put("name", "JJRQXLX") })
        api.submit(GrowthDocument(listOf(field), emptyMap(), JsonObject(emptyMap()), true, ""), mapOf("JJRQXLX" to "2"), false,
            buildJsonObject { put("SFKQZXCN", "0") })
        assertEquals(1, count)
    }

    @Test fun 草稿不能混入正式提交标记或页面状态() = runBlocking<Unit> {
        val api = api(GrowthService.HOUSING) { chain ->
            val payload = growthJson.parseToJsonElement((chain.request().body.growthTestBody() as FormBody).value(0)) as JsonObject
            assertNull(payload["SUBMIT"]); assertNull(payload["canApply"])
            reply(chain, """{"code":"0"}""")
        }
        api.submit(GrowthDocument(emptyList(), emptyMap(), JsonObject(emptyMap()), true, ""), mapOf("SUBMIT" to "1", "canApply" to "true"), true)
    }

    @Test fun 写入断线不自动再提交() = runBlocking<Unit> {
        var count = 0
        val api = api(GrowthService.HOUSING) { count++; throw IOException("connection lost after sending") }
        assertFailsWith<IOException> { api.submit(GrowthDocument(emptyList(), emptyMap(), JsonObject(emptyMap()), true, ""), emptyMap(), true) }
        assertEquals(1, count)
    }

    @Test fun 缺少成功码不能当作提交成功() = runBlocking<Unit> {
        val api = api(GrowthService.HOUSING) { reply(it, """{"message":"unknown"}""") }
        assertFailsWith<IOException> { api.submit(GrowthDocument(emptyList(), emptyMap(), JsonObject(emptyMap()), true, ""), emptyMap(), true) }
    }

    @Test fun 两个应用各自初始化角色且SSO路径不提交密码() = runBlocking<Unit> {
        GrowthService.entries.forEach { service ->
            val requests = mutableListOf<Request>()
            val site = session(service) { chain ->
                val req = chain.request(); requests += req
                when {
                    req.url.encodedPath.endsWith("/cas/jwt/publicKey") -> reply(chain, TestRsaKey.publicKeyBase64)
                    req.url.encodedPath.endsWith("index.do") -> reply(chain, "<script>var WIS_CONFIG={APPID: '123456'};</script>")
                    req.url.encodedPath.endsWith("getAppConfig.do") -> {
                        assertEquals(service.appName, req.url.queryParameter("appName"))
                        assertEquals("123456", req.url.queryParameter("appId"))
                        reply(chain, """{"HEADER":{"dropMenu":[{"id":"student-role","active":true}]}}""")
                    }
                    req.url.encodedPath.contains("/changeAppRole/${service.appName}/student-role.do") -> reply(chain, """{"success":true}""")
                    req.url.encodedPath.endsWith("setXgCommonAppRole.do") -> reply(chain, """{"returnCode":"#E000000000000"}""")
                    req.url.encodedPath.endsWith(service.probe) -> reply(chain, """{"code":"0","data":{}}""")
                    else -> error("unexpected request ${req.url}")
                }
            }
            site.ensureLogin("sample-user", "sample-password", userInitiated = true)
            assertTrue(site.hasLogin)
            assertEquals(1, requests.count { it.url.encodedPath.endsWith("getAppConfig.do") })
            assertEquals(1, requests.count { it.url.encodedPath.contains("/changeAppRole/${service.appName}/student-role.do") })
            requests.filter { it.method == "POST" }.forEach { request ->
                val form = request.body.growthTestBody() as FormBody
                when {
                    request.url.encodedPath.endsWith(service.probe) -> { assertEquals("data", form.name(0)); assertEquals("{}", form.value(0)) }
                    request.url.encodedPath.endsWith("setXgCommonAppRole.do") -> { assertEquals("requestParamStr", form.name(0)); assertEquals("student-role", growthJson.parseToJsonElement(form.value(0)).jsonObject["ROLEID"].growthText()) }
                    else -> assertEquals(0, form.size)
                }
                assertTrue((0 until form.size).none { form.value(it).contains("sample-password") })
            }
        }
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
