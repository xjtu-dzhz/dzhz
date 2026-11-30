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

/** 学校服务元数据样本；个人分组仅用于验证协议，不能代表所有账号的配置。 */
class GrowthDirectoryJvmTest {
    private fun site(handler: (Interceptor.Chain) -> Response): GrowthPortalSession {
        FakeCampusProxy.installFakeUpstreams()
        return GrowthPortalSession().apply {
            bind(SessionBackend(AccessMode.NORMAL, PersistentCookieJar("directory_${UUID.randomUUID()}"), SiteSnapshots(MemoryStore()), webVpnInterceptor = Interceptor(handler)))
        }
    }
    private fun reply(chain: Interceptor.Chain, body: String) = Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
        .code(200).message("OK").body(body.toResponseBody("application/json".toMediaType())).build()

    @Test fun 个人分组中的二十三项样本服务按业务用途重新分类() = runBlocking<Unit> {
        val fixture = Json.parseToJsonElement(checkNotNull(javaClass.getResource("/growth/portal-directory.json")).readText()).jsonObject
        val api = GrowthPortalApi(site { chain ->
            val form = chain.request().body.growthTestBody() as FormBody
            assertEquals("data", form.name(0))
            val payload = Json.parseToJsonElement(form.value(0)).jsonObject
            val name = chain.request().url.pathSegments.last()
            val key = if (name == "getFxYy.do") "$name:${payload["FZDM"].growthText()}" else name
            reply(chain, fixture.getValue(key).toString())
        })
        val directory = api.directory()
        val apps = directory.applications
        assertEquals(23, apps.map { it.id }.distinct().size)
        assertEquals(listOf("学生事务", "奖励资助", "学习发展", "成长评价", "心理健康"), directory.categories.map { it.title })
        assertEquals(listOf(4, 9, 4, 4, 2), directory.categories.map { it.applications.size })
        assertEquals(GrowthBusinessType.entries.map { it.appName }.toSet() + setOf("jjrlfxapp", "xwzsappxjtu", "publicspace"), apps.map { it.serviceKey }.toSet())
        assertTrue(apps.all { it.launchUrl.startsWith("$GROWTH_PORTAL_BASE/modules/pubWork/appShow.do?id=") })
        assertTrue(directory.favorites.isEmpty())
    }

    @Test fun 改名合并重排个人分组不改变App分类或服务顺序() {
        val apps = listOf(
            GrowthApplication("loan", "助学贷款", "/sys/zxdkapp/*default/index.do", false),
            GrowthApplication("holiday", "假期去向登记", "/sys/jjrlfxapp/*default/index.do", false),
            GrowthApplication("profile", "基本信息", "/sys/jbxxapp/*default/index.do", false),
        )
        val first = GrowthDirectory(listOf(GrowthApplicationGroup("custom-a", "我自己的分类", apps)), emptyList(), emptyList())
        val second = GrowthDirectory(listOf(
            GrowthApplicationGroup("new-id-1", "收藏", listOf(apps[2], apps[0])),
            GrowthApplicationGroup("new-id-2", "随意命名", listOf(apps[1], apps[0])),
        ), emptyList(), emptyList())
        assertEquals(first.categories, second.categories)
        assertEquals(listOf("profile", "holiday"), first.categories.first().applications.map { it.id })
    }

    @Test fun 收藏和常用独有服务纳入总目录且未知服务保留() {
        val favorite = GrowthApplication("loan", "助学贷款", "/sys/zxdkapp/*default/index.do", true)
        val common = GrowthApplication("new", "学校新增服务", "/sys/newapp/*default/index.do", false)
        val directory = GrowthDirectory(emptyList(), listOf(favorite), listOf(favorite, common))
        assertEquals(listOf("loan", "new"), directory.applications.map { it.id })
        assertEquals(listOf("奖励资助", "其他服务"), directory.categories.map { it.title })
        assertEquals(listOf(favorite), directory.favorites)
    }

    @Test fun 不依赖个人分组也能加载收藏和常用条目() = runBlocking<Unit> {
        val api = GrowthPortalApi(site { chain ->
            val data = when (chain.request().url.pathSegments.last()) {
                "getFzxx.do" -> "[]"
                "getFxYy.do" -> """[{"YYID":"favorite","YYMC":"助学贷款","FWDZ":"/sys/zxdkapp/*default/index.do","SFSC":"1"}]"""
                "getCyfw.do" -> """[{"YYID":"common","YYMC":"假期去向登记","FWDZ":"/sys/jjrlfxapp/*default/index.do"}]"""
                else -> error("unexpected request")
            }
            reply(chain, """{"code":"0","data":$data}""")
        })
        val directory = api.directory()
        assertTrue(directory.personalGroups.isEmpty())
        assertEquals(setOf("favorite", "common"), directory.applications.map { it.id }.toSet())
        assertEquals(listOf("学生事务", "奖励资助"), directory.categories.map { it.title })
    }

    @Test fun 分类和原生路由只识别学校业务地址() {
        fun app(path: String) = GrowthApplication("id", "基本信息", path, false)
        assertEquals("jbxxapp", app("https://ss.xjtu.edu.cn/xsfw/sys/jbxxapp/*default/index.do").serviceKey)
        assertEquals("publicspace", app("https://tuanwei.xjtu.edu.cn/apply").serviceKey)
        listOf("https://example.com/sys/jbxxapp/index.do", "https://tuanwei.xjtu.edu.cn/apply-other", "http://ss.xjtu.edu.cn/sys/jbxxapp/index.do").forEach {
            assertNull(app(it).serviceKey)
            assertEquals(GrowthServiceCategory.OTHER, growthServiceCategory(app(it).serviceKey))
        }
    }

    @Test fun 收藏写入只发送YYID且中途断线不重放() = runBlocking<Unit> {
        var calls = 0
        val api = GrowthPortalApi(site { chain ->
            calls++
            assertTrue(chain.request().url.encodedPath.endsWith("/scyy.do"))
            val payload = Json.parseToJsonElement((chain.request().body.growthTestBody() as FormBody).value(0)).jsonObject
            assertEquals(setOf("YYID"), payload.keys)
            assertEquals("sample-id", payload["YYID"].growthText())
            throw IOException("connection closed after send")
        })
        assertFailsWith<IOException> { api.favorite("sample-id", true) }
        assertEquals(1, calls)
    }

    @Test fun 取消收藏使用独立接口且缺少成功码不当成功() = runBlocking<Unit> {
        val api = GrowthPortalApi(site { chain ->
            assertTrue(chain.request().url.encodedPath.endsWith("/qxscyy.do"))
            reply(chain, "{}")
        })
        assertFailsWith<IOException> { api.favorite("sample-id", false) }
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
