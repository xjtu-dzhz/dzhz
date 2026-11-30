package com.xjtu.toolbox.growth

import com.xjtu.toolbox.FakeCampusProxy
import com.xjtu.toolbox.auth.*
import com.xjtu.toolbox.network.PersistentCookieJar
import com.xjtu.toolbox.platform.KeyValueStore
import com.xjtu.toolbox.platform.dataRootOverride
import com.xjtu.toolbox.inbox.*
import java.nio.file.Files
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import com.xjtu.toolbox.util.CampusZoneId
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException
import java.util.UUID
import kotlin.test.*

class GrowthMessagesJvmTest {
    private fun session(handler: (Interceptor.Chain) -> Response): GrowthPortalSession {
        FakeCampusProxy.installFakeUpstreams()
        return GrowthPortalSession().apply {
            bind(SessionBackend(AccessMode.NORMAL, PersistentCookieJar("messages_${UUID.randomUUID()}"), SiteSnapshots(MemoryStore()), webVpnInterceptor = Interceptor(handler)))
        }
    }
    private fun reply(chain: Interceptor.Chain, body: String) = Response.Builder().request(chain.request())
        .protocol(Protocol.HTTP_1_1).code(200).message("OK").body(body.toResponseBody("application/json".toMediaType())).build()

    @Test fun 消息分页采用门户的JSON表单协议并保留正文() = runBlocking<Unit> {
        val api = GrowthMessagesApi(session { chain ->
            assertEquals("$GROWTH_PORTAL_BASE/modules/pubWork/getMsgList.do", chain.request().url.toString())
            val form = chain.request().body.growthTestBody() as FormBody
            assertEquals("data", form.name(0))
            val payload = Json.parseToJsonElement(form.value(0)).jsonObject
            assertEquals(2, payload["pageNumber"]?.jsonPrimitive?.int)
            assertEquals(20, payload["pageSize"]?.jsonPrimitive?.int)
            reply(chain, """{"code":"0","data":[{"XXZT":"办理提醒","XXNR":"<b>请核对资料</b>","PCURL":"/xsfw/sys/example/index.do"}]}""")
        })
        val page = api.messages(2)
        assertFalse(page.hasMore)
        assertEquals("办理提醒", page.messages.single().title)
        assertEquals("<b>请核对资料</b>", page.messages.single().content)
        assertEquals("https://ss.xjtu.edu.cn/xsfw/sys/example/index.do", page.messages.single().link)
    }

    @Test fun 满页还有下一页而空页结束() = runBlocking<Unit> {
        val full = GrowthMessagesApi(session { reply(it, """{"code":0,"data":[{"XXZT":"消息"}]}""") }).messages(1, 1)
        assertTrue(full.hasMore)
        val empty = GrowthMessagesApi(session { reply(it, """{"code":0,"data":[]}""") }).messages(1)
        assertFalse(empty.hasMore); assertTrue(empty.messages.isEmpty())
    }

    @Test fun 接口变化不能静默显示无消息() = runBlocking<Unit> {
        for (body in listOf("""{"code":0,"data":{}}""", """{"code":0,"data":[null]}""", "<html>login</html>", """{"data":[]}""")) {
            assertFailsWith<IOException> { GrowthMessagesApi(session { reply(it, body) }).messages(1) }
        }
    }

    @Test fun 门户身份探针不能把匿名或错误响应当登录成功() = runBlocking<Unit> {
        for (body in listOf("""{"code":0,"data":{}}""", """{"code":1,"data":{"userName":"学生"}}""", "<html>login</html>")) {
            assertEquals(false, session { reply(it, body) }.probeSessionValid())
        }
        assertEquals(true, session { chain ->
            assertTrue(chain.request().url.encodedPath.endsWith("/modules/pubWork/getUserInfo.do"))
            reply(chain, """{"code":0,"data":{"userName":"学生"}}""")
        }.probeSessionValid())
    }

    @Test fun 消息跳转排除脚本外站明文与携带凭据的地址() {
        listOf("javascript:alert(1)", "https://evil.example/xsfw/", "//evil.example/xsfw/", "http://ss.xjtu.edu.cn/xsfw/", "https://u:p@ss.xjtu.edu.cn/xsfw/", "https://ss.xjtu.edu.cn/other/").forEach { assertNull(growthMessageLink(it)) }
        assertNotNull(growthMessageLink("/xsfw/sys/xggzptapp/*default/index.do"))
    }

    @Test fun 收纳使用学校消息标识及上海时区发送时间() = runBlocking<Unit> {
        val api = GrowthMessagesApi(session { reply(it, """{"code":0,"data":[{"WID":"msg-1","XXZT":"<b>办理提醒</b>","XXNR":"<p>请核对资料</p>","FSSJ":"09:10","XXFSSJ":"2026-11-30 09:10:11","PCURL":"/xsfw/sys/jbxxapp/*default/index.do"}]}""") })
        val message = api.messages(1).messages.single()
        val expected = LocalDateTime.of(2026, 11, 30, 9, 10, 11).atZone(CampusZoneId).toInstant().toEpochMilli()
        assertEquals(expected, message.time)
        val item = GrowthInbox.items(listOf(message, message)).single()
        assertEquals("growth:msg-1", item.id)
        assertEquals(InboxCategories.school("成长支持事务"), item.category)
        assertEquals("办理提醒", item.title)
        assertEquals("请核对资料", item.body)
        assertTrue(item.route.orEmpty().startsWith("browser?url="))
    }

    @Test fun 事务消息重复刷新保留已读清除状态并按发送时间过期() {
        val now = System.currentTimeMillis()
        val item = GrowthInbox.items(listOf(GrowthMessage("提醒", "正文", null, "same", now - 1000))).single()
        val first = InboxRules.merge(InboxData(), listOf(item), now)
        val read = InboxRules.clear(first, listOf(item.id), now)
        val refreshed = InboxRules.merge(read, listOf(item), now + 1000)
        assertEquals(1, refreshed.messages.size)
        assertEquals(read.readAt, refreshed.readAt)
        assertEquals(read.cleared, refreshed.cleared)
        assertTrue(InboxRules.groups(refreshed, now + 1000).isEmpty())
        val expired = InboxRules.merge(refreshed, listOf(item), now + InboxRules.KEEP_MS)
        assertTrue(expired.messages.isEmpty())
        assertTrue(InboxRules.merge(expired, listOf(item), now + InboxRules.KEEP_MS + 1000).messages.isEmpty())
        assertFailsWith<IOException> { GrowthInbox.items(listOf(GrowthMessage("无标识", "正文", null))) }
    }

    @Test fun 一网通办失败仍收纳成长支持消息且不串账号() = withInboxManager(ywtbFails = true, growthFails = false) { manager, account ->
        runBlocking { assertFailsWith<IOException> { AppInboxSource(manager).refresh(account) } }
        assertEquals(listOf("growth:growth-new"), InboxStore.load(account).messages.map { it.id })
        val fetchedAt = InboxStore.load(account).growthFetchedAt
        assertTrue(fetchedAt > 0)
        assertFalse(GrowthInbox.isDue(account, fetchedAt + SchoolInbox.TTL_MS - 1))
        assertTrue(GrowthInbox.isDue(account, fetchedAt + SchoolInbox.TTL_MS))
        assertTrue(InboxStore.load("other-$account").messages.isEmpty())
    }

    @Test fun 成长支持失败保留旧消息并正常收纳其他学校消息() = withInboxManager(ywtbFails = false, growthFails = true) { manager, account ->
        InboxStore.post(InboxItem("growth:old", GrowthInbox.category, GrowthInbox.SOURCE, "旧提醒", time = System.currentTimeMillis()), account)
        runBlocking { assertFailsWith<IOException> { AppInboxSource(manager).refresh(account) } }
        assertEquals(setOf("growth:old", "school:school-new"), InboxStore.load(account).messages.map { it.id }.toSet())
        assertEquals(0L, InboxStore.load(account).growthFetchedAt)
    }

    private fun withInboxManager(ywtbFails: Boolean, growthFails: Boolean, block: (SessionManager, String) -> Unit) {
        FakeCampusProxy.installFakeUpstreams()
        val previousRoot = dataRootOverride
        dataRootOverride = Files.createTempDirectory("growth-inbox-test").toFile()
        try {
            val account = "growth-inbox-${UUID.randomUUID()}"
            val manager = SessionManager().apply { setCredentials(account, "synthetic-password") }
            val timestamp = LocalDateTime.now(CampusZoneId).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
            fun register(key: String, fails: Boolean) {
                val site = object : SiteSession(key, key, mustUseWebVpn = false) {
                    override suspend fun runLogin(username: String, password: String) { if (fails) throw IOException("synthetic source unavailable") }
                }
                manager.register(site)
                site.bind(SessionBackend(AccessMode.NORMAL, PersistentCookieJar("inbox-${UUID.randomUUID()}"), SiteSnapshots(MemoryStore()), webVpnInterceptor = Interceptor { chain ->
                    val body = when {
                        chain.request().url.encodedPath.endsWith("getMsgList.do") -> """{"code":0,"data":[{"WID":"growth-new","XXZT":"成长提醒","XXFSSJ":"$timestamp"}]}"""
                        chain.request().url.host == "message-service.xjtu.edu.cn" -> """{"code":0,"data":[{"id":"school-new","title":"学校提醒","appName":"学校","editTime":"$timestamp"}]}"""
                        else -> """{"code":0,"data":[]}"""
                    }
                    reply(chain, body)
                }))
            }
            register("ywtb", ywtbFails)
            register("ss_growth", growthFails)
            block(manager, account)
        } finally { dataRootOverride = previousRoot }
    }

    private class MemoryStore : KeyValueStore {
        private val values = mutableMapOf<String, String>()
        override fun getString(key: String): String? = values[key]
        override fun putString(key: String, value: String?) { if (value == null) values.remove(key) else values[key] = value }
        override fun getBoolean(key: String, default: Boolean) = values[key]?.toBooleanStrictOrNull() ?: default
        override fun putBoolean(key: String, value: Boolean) { values[key] = value.toString() }
        override fun getInt(key: String, default: Int) = values[key]?.toIntOrNull() ?: default
        override fun putInt(key: String, value: Int) { values[key] = value.toString() }
        override fun remove(key: String) { values.remove(key) }
        override fun getStringSet(key: String): Set<String>? = null
        override fun putStringSet(key: String, value: Set<String>) {}
        override fun contains(key: String) = values.containsKey(key)
        override fun clear() { values.clear() }
    }
}
