package com.xjtu.toolbox.growth

import com.sun.net.httpserver.HttpServer
import com.xjtu.toolbox.FakeCampusProxy
import com.xjtu.toolbox.FakeUpstreamProxySelector
import com.xjtu.toolbox.auth.*
import com.xjtu.toolbox.network.PersistentCookieJar
import com.xjtu.toolbox.platform.KeyValueStore
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException
import java.net.InetSocketAddress
import java.time.ZonedDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.*

class GrowthReviewJvmTest {
    private fun obj(vararg pairs: Pair<String, String>) = JsonObject(pairs.associate { it.first to JsonPrimitive(it.second) })
    private fun field(name: String, vararg properties: Pair<String, String>) = GrowthField(obj("name" to name, *properties))
    private fun item(raw: JsonObject = obj()) = GrowthBusinessItem("测试项目", emptyList(), raw)
    private fun form(request: Request) = request.body.growthTestBody() as FormBody
    private fun values(request: Request) = form(request).let { form -> (0 until form.size).associate { form.name(it) to form.value(it) } }
    private fun payload(request: Request) = Json.parseToJsonElement(values(request).getValue("data")).jsonObject
    private fun site(handler: Interceptor): SiteSession {
        FakeCampusProxy.installFakeUpstreams()
        return object : SiteSession("review-${UUID.randomUUID()}", "测试", mustUseWebVpn = false) {
            override suspend fun runLogin(username: String, password: String) {}
        }.apply { bind(SessionBackend(AccessMode.NORMAL, PersistentCookieJar("growth-review-${UUID.randomUUID()}"), SiteSnapshots(MemoryStore()), webVpnInterceptor = handler)) }
    }
    private fun api(type: GrowthBusinessType, handler: (Request) -> String) = GrowthBusinessApi(site(Interceptor { chain ->
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
            .body(handler(chain.request()).toResponseBody("application/json".toMediaType())).build()
    }), type)
    private fun student(request: Request) = if (request.method == "GET") "<script>window.xsbh = 'own-student';</script>" else null

    @Test fun 编辑后的申请字段覆盖旧业务默认值且保留元数据() = runBlocking<Unit> {
        var sent: JsonObject? = null
        val award = GrowthAwardApi(api(GrowthBusinessType.SCHOLARSHIP) { request -> student(request) ?: when {
            request.url.encodedPath.endsWith("checkSubmitApply.do") -> """{"returnCode":"#E000000000000","data":{"flag":"1"}}"""
            request.url.encodedPath.endsWith("executeModeInfo.do") -> {
                sent = Json.parseToJsonElement(values(request).getValue("INDATA")).jsonObject
                """{"returnCode":"#E000000000000","data":{"flag":"1"}}"""
            }
            else -> error("Unexpected request")
        } })
        val old = obj("SQLY" to "旧申请理由", "PROJECT" to "学校项目", "WID" to "old", "FJ" to "old-file")
        val group = GrowthAwardGroup(obj("FZDM" to "apply", "ZXXS" to "1", "FZYSB" to "T_JXJ_PDXX"), listOf(field("SQLY")), listOf(old))
        award.submit(GrowthAwardApplication("奖学金", "own-student", obj("JXJDM" to "project"), old, listOf(group)), mapOf("apply" to listOf(mapOf("SQLY" to "本人新填写的申请理由"))), emptyMap(), emptySet())
        assertEquals("本人新填写的申请理由", sent?.get("SQLY").growthText())
        assertEquals("学校项目", sent?.get("PROJECT").growthText()); assertEquals("old", sent?.get("WID").growthText())
    }

    @Test fun 无可见正文的承诺不能提交() {
        val award = GrowthAwardApi(api(GrowthBusinessType.GRANT) { error("No requests") })
        listOf("<b></b>", "<p>&nbsp;</p>", "<script>hidden()</script>").forEach { html ->
            val group = GrowthAwardGroup(obj("FZDM" to "notice", "FZLX" to "16"), emptyList(), emptyList(), html)
            assertTrue(group.consentText.isBlank())
            assertFailsWith<IllegalArgumentException> { award.validate(GrowthAwardApplication("", "own", obj(), obj(), listOf(group)), emptyMap(), emptyMap(), setOf("notice")) }
        }
    }

    private fun hardshipGroups(awardRows: List<JsonObject> = emptyList()) = listOf(
        GrowthAwardGroup(obj("FZDM" to "basic", "ZXXS" to "1", "READONLY" to "true"), emptyList(), listOf(obj())),
        GrowthAwardGroup(obj("FZDM" to "application", "ZXXS" to "1"), listOf(field("DZ_SFZXBTZ")), listOf(obj("DZ_SFZXBTZ" to "1"))),
        GrowthAwardGroup(obj("FZDM" to "evaluation", "ZXXS" to "1"), emptyList(), listOf(obj())),
        GrowthAwardGroup(obj("FZDM" to "award_0", "ZXXS" to "2"), emptyList(), awardRows),
        GrowthAwardGroup(obj("FZDM" to "amounts", "ZXXS" to "2"), listOf(field("XH", "readonly" to "true"), field("MC"), field("SQJE"), field("FJZL")), emptyList()),
    )
    private fun hardshipApplication(groups: List<GrowthAwardGroup>) = GrowthAwardApplication("补助", "own-student", obj("KNBZDM" to "project", "PDXN" to "2026"), obj("DZ_SFZXBTZ" to "1"), groups)
    private fun hardshipValues() = mapOf("application" to listOf(mapOf("DZ_SFZXBTZ" to "1")), "evaluation" to listOf(emptyMap()), "amounts" to listOf(mapOf("MC" to "生活费", "SQJE" to "10.50", "FJZL" to "synthetic-token")))

    @Test fun 新专项额度不发送客户端序号且未保存行可直接移除() = runBlocking<Unit> {
        var saved: JsonObject? = null
        val api = GrowthHardshipApi(api(GrowthBusinessType.HARDSHIP) { request -> student(request) ?: when {
            request.url.encodedPath.endsWith("checkStuApplyInfo.do") || request.url.encodedPath.endsWith("saveStuApplyInfo.do") -> """{"returnCode":"#E000000000000","data":{"FLAG":"1"}}"""
            request.url.encodedPath.endsWith("getSqedList.do") || request.url.encodedPath.endsWith("getGrjcList.do") -> """{"code":"0","data":[]}"""
            request.url.encodedPath.endsWith("saveSqed.do") -> { saved = payload(request); """{"code":"0","data":{}}""" }
            else -> error("Unexpected request")
        } })
        val groups = hardshipGroups(); val amounts = groups.last()
        assertTrue(api.newRecord(amounts, emptyList()).isEmpty())
        assertTrue(api.canRemove(amounts, 0, listOf(emptyMap(), emptyMap())))
        api.submit(hardshipApplication(groups), hardshipValues(), emptyMap(), setOf("promise1", "promise2"))
        assertNotNull(saved); assertNull(saved?.get("XH")); assertEquals("10.50", saved?.get("SQJE").growthText())
    }

    @Test fun 后续分组快照变化时不先删除前一组资料() = runBlocking<Unit> {
        var writes = 0
        val old = obj("WID" to "old", "LY" to "1")
        val api = GrowthHardshipApi(api(GrowthBusinessType.HARDSHIP) { request -> student(request) ?: when {
            request.url.encodedPath.endsWith("checkStuApplyInfo.do") -> """{"returnCode":"#E000000000000","data":{"FLAG":"1"}}"""
            request.url.encodedPath.endsWith("getGrjcList.do") -> """{"code":"0","data":[{"FZXX":[$old]}]}"""
            request.url.encodedPath.endsWith("getSqedList.do") -> """{"code":"0","data":[{"WID":"changed","XH":"1"}]}"""
            else -> { writes++; error("Must not write") }
        } })
        assertFailsWith<IllegalArgumentException> { api.submit(hardshipApplication(hardshipGroups(listOf(old))), hardshipValues(), emptyMap(), setOf("promise1", "promise2")) }
        assertEquals(0, writes)
    }

    @Test fun 新贷款联系人保存失败不删除旧联系人() = runBlocking<Unit> {
        val calls = mutableListOf<String>()
        val loan = GrowthLoanApi(api(GrowthBusinessType.LOAN) { request -> student(request) ?: when {
            request.url.encodedPath.endsWith("getStuApplyInfo.do") -> """{"code":"0","data":{"SHOWXYDDK":true}}"""
            else -> { calls += request.url.pathSegments.last(); throw IOException("save interrupted") }
        } })
        val contact = GrowthAwardGroup(obj("FZDM" to "LOAN_CONTACTS", "ZXXS" to "2"), listOf(field("NAME")), listOf(obj("WID" to "old", "NAME" to "旧联系人")))
        val application = GrowthAwardApplication("贷款", "own-student", obj("_loanKind" to "CAMPUS"), obj(), listOf(contact))
        assertFailsWith<IOException> { loan.submit(application, mapOf(contact.id to listOf(mapOf("NAME" to "新联系人"))), emptyMap(), emptySet()) }
        assertEquals(listOf("saveLoanLinkPeople.do"), calls)
    }

    @Test fun 贷款多次写入只触发一次写入回调且前置失败不触发() = runBlocking<Unit> {
        var open = true; var started = 0
        val calls = mutableListOf<String>()
        val loan = GrowthLoanApi(api(GrowthBusinessType.LOAN) { request -> student(request) ?: when {
            request.url.encodedPath.endsWith("getStuApplyInfo.do") -> """{"code":"0","data":{"SHOWXYDDK":$open}}"""
            else -> { assertEquals(1, started); calls += request.url.pathSegments.last(); """{"returnCode":"#E000000000000","data":{}}""" }
        } })
        val contact = GrowthAwardGroup(obj("FZDM" to "LOAN_CONTACTS", "ZXXS" to "2"), listOf(field("NAME")), listOf(obj("WID" to "old", "NAME" to "联系人")))
        val student = GrowthAwardGroup(obj("FZDM" to "LOAN_STUDENT", "ZXXS" to "1"), listOf(field("DKXN")), listOf(obj("DKXN" to "2026")))
        val application = GrowthAwardApplication("贷款", "own-student", obj("_loanKind" to "CAMPUS"), obj(), listOf(contact, student))
        val values = mapOf(contact.id to listOf(mapOf("WID" to "old", "NAME" to "联系人")), student.id to listOf(mapOf("DKXN" to "2026")))
        loan.submit(application, values, emptyMap(), emptySet()) { started++ }
        assertEquals(listOf("saveLoanLinkPeople.do", "submitLoanApply.do"), calls); assertEquals(1, started)
        open = false; started = 0
        assertFails { loan.submit(application, values, emptyMap(), emptySet()) { started++ } }
        assertEquals(0, started); assertEquals(2, calls.size)
    }

    @Test fun 后续分组标识异常时不先写入前一组申请资料() = runBlocking<Unit> {
        var writes = 0; var started = 0
        val award = GrowthAwardApi(api(GrowthBusinessType.SCHOLARSHIP) { request -> student(request) ?: when {
            request.url.encodedPath.endsWith("checkSubmitApply.do") -> """{"returnCode":"#E000000000000","data":{"flag":"1"}}"""
            else -> { writes++; error("Must not write") }
        } })
        val groups = listOf("first", "second").map { GrowthAwardGroup(obj("FZDM" to it, "ZXXS" to "2", "FZYSB" to "T_OTHER"), listOf(field("NAME")), listOf(obj("WID" to "$it-old", "NAME" to "旧"))) }
        assertFails {
            award.submit(GrowthAwardApplication("奖学金", "own-student", obj("JXJDM" to "project"), obj(), groups),
                mapOf("first" to listOf(mapOf("WID" to "first-old", "NAME" to "新")), "second" to listOf(mapOf("WID" to "gone", "NAME" to "新"))), emptyMap(), emptySet()) { started++ }
        }
        assertEquals(0, writes); assertEquals(0, started)
    }

    @Test fun 住宿提交前置失败不触发写入回调() = runBlocking<Unit> {
        var started = 0
        val api = GrowthApi(site(Interceptor { chain -> Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body("""{"code":"0"}""".toResponseBody()).build() }), GrowthService.HOUSING)
        val document = GrowthDocument(listOf(field("KSRQ", "xtype" to "date-local")), emptyMap(), obj(), true, "")
        assertFailsWith<IllegalArgumentException> { api.submit(document, mapOf("KSRQ" to "无效日期"), true) { started++ } }
        assertEquals(0, started)
        api.submit(document, mapOf("KSRQ" to "2026-12-01"), true) { started++ }
        assertEquals(1, started)
    }

    @Test fun 鉴权失败探测返回失效而普通网络失败继续抛出() = runBlocking<Unit> {
        val expired = GrowthBusinessApi(site(Interceptor { chain -> Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(401).message("Unauthorized").body("".toResponseBody()).build() }), GrowthBusinessType.FUNDS)
        assertFalse(expired.probe())
        val offline = api(GrowthBusinessType.FUNDS) { throw IOException("offline") }
        assertFailsWith<IOException> { offline.probe() }
    }

    @Test fun 取卷解析失败保留开始标识且不再次发送开始请求() = runBlocking<Unit> {
        var writes = 0
        val exam = GrowthExamApi(api(GrowthBusinessType.EXAM) { request ->
            writes++
            if (request.url.encodedPath.endsWith("queryPaperAllQuestionList.do")) """{"code":"0","data":{"kssj":"start-id","pager":{"WJDM":"paper"},"allQuestions":[{"TMDM":"q","TMLX":"9"}]}}"""
            else """{"code":"0","data":{}}"""
        })
        assertFails { exam.start("paper") }; assertEquals("start-id", exam.pendingAttempt("paper"))
        assertFailsWith<IllegalArgumentException> { exam.start("paper") }; assertEquals(2, writes)
    }

    @Test fun 空卡片不阻止项目加载且身份改变后不能提交成长记录() = runBlocking<Unit> {
        var currentStudent = "own-student"; var writes = 0; var malformedItems = false
        val api = GrowthFootprintApi(api(GrowthBusinessType.FOOTPRINT) { request ->
            if (request.method == "GET") "<script>window.xsbh = '$currentStudent';</script>" else when {
                request.url.encodedPath.endsWith("getXssjcjCards.do") -> """{"code":"0","data":[${if (malformedItems) "{\"items\":{}}" else "{}"},{"items":[{"NRDM":"entry","SJLY":"sample","NRMC":"测试项目"}]}]}"""
                request.url.encodedPath.endsWith("getCjxMap.do") -> """{"code":"0","data":{"CJXDM":"sample","CJXBM":"table"}}"""
                request.url.encodedPath.endsWith("getNrMessage.do") -> """{"code":"0","data":{"NRDM":"entry","canWh":true,"SFKQSH":"0"}}"""
                request.url.encodedPath.endsWith("sample_page.do") -> """{"models":[{"name":"sample_form_action","controls":[{"name":"VALUE"}]}]}"""
                else -> { writes++; error("Must not write") }
            }
        })
        val item = item(obj("NRDM" to "entry", "SJLY" to "sample"))
        val form = api.form(item, null, GrowthFootprintAction.SAVE)
        val application = form.load(item)
        currentStudent = "other-student"
        assertFailsWith<IllegalArgumentException> { form.submit(application, mapOf("record" to listOf(mapOf("VALUE" to "本人的草稿"))), emptyMap(), emptySet()) }
        assertEquals(0, writes)
        malformedItems = true
        assertFailsWith<IllegalStateException> { form.load(item) }
    }

    @Test fun 空评分结果不能当作未及格且明确未及格可正常展示() = runBlocking<Unit> {
        var result = "{}"
        val exam = GrowthExamApi(api(GrowthBusinessType.EXAM) { """{"code":"0","data":$result}""" })
        val paper = GrowthExamPaper("paper", "考试", "", "start", 0, emptyList())
        assertFailsWith<IllegalArgumentException> { exam.submit(paper, emptyMap(), false) }
        result = """{"isPass":false,"score":20,"passScore":60,"todayRemain":0}"""
        assertFalse(exam.submit(paper, emptyMap(), false).passed)
    }

    @Test fun 固定选项核对分数和提交相同且评分空值不能提交() {
        val api = GrowthEvaluationApi(api(GrowthBusinessType.COUNSELOR) { error("No requests") })
        val q = GrowthEvaluationQuestion(obj("TMDM" to "q", "TMLX" to "1", "FZ" to "2"), listOf(GrowthEvaluationOption(obj("XXDM" to "a", "FZ" to "2")), GrowthEvaluationOption(obj("XXDM" to "b", "FZ" to "5"))))
        val values = mapOf("q" to "b", "q:score" to "2")
        assertEquals("5", api.optionScore(q, values))
        assertEquals("5", api.payload(GrowthEvaluation(obj(), listOf(q), false), values).single().jsonObject["FZ"].growthText())
        assertFailsWith<IllegalStateException> { api.payload(GrowthEvaluation(obj(), listOf(GrowthEvaluationQuestion(obj("TMDM" to "score", "TMLX" to "2", "FZ" to "10"), emptyList())), false), emptyMap()) }
    }

    @Test fun 日期拒绝额外后缀并允许同一天() {
        val fields = listOf(field("START", "xtype" to "date-local"), field("END", "xtype" to "date-local", "checkType" to "after@START"))
        assertTrue(GrowthRules.errors(GrowthService.HOUSING, fields, mapOf("START" to "2026-12-01", "END" to "2026-12-01")).isEmpty())
        assertTrue(GrowthRules.errors(GrowthService.HOUSING, fields, mapOf("END" to "2026-12-01oops")).isNotEmpty())
        assertTrue(GrowthRules.errors(GrowthService.HOUSING, fields, mapOf("END" to "2026-12-01 00:00:00")).isNotEmpty())
    }

    @Test fun 门户识别拒绝非默认端口及用户信息() {
        listOf("https://ss.xjtu.edu.cn:444/sys/jbxxapp/index.do", "https://u:p@ss.xjtu.edu.cn/sys/jbxxapp/index.do", "https://u@tuanwei.xjtu.edu.cn/apply", "https://tuanwei.xjtu.edu.cn:444/apply").forEach { assertNull(growthServiceKey(it)) }
        assertEquals("jbxxapp", growthServiceKey("https://ss.xjtu.edu.cn:443/sys/jbxxapp/index.do"))
    }

    @Test fun 草稿含学校SUBMIT字段时仍去除正式标记并刷新跨日日期() = runBlocking<Unit> {
        val today = ZonedDateTime.now(ZoneId.of("Asia/Shanghai"))
        var sent: JsonObject? = null; var reads = 0
        val client = site(Interceptor { chain ->
            val writing = chain.request().url.encodedPath.endsWith("submitData.do")
            if (writing) sent = payload(chain.request()) else reads++
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .header("Date", (if (reads == 1) today.minusDays(1) else today).format(DateTimeFormatter.RFC_1123_DATE_TIME))
                .body("""{"code":"0","data":[]}""".toResponseBody()).build()
        })
        val api = GrowthApi(client, GrowthService.HOUSING)
        api.options(field("dictionary", "url" to "/xsfw/dictionary.do"))
        api.submit(GrowthDocument(listOf(field("SUBMIT")), emptyMap(), obj(), true, ""), mapOf("SUBMIT" to "1"), true)
        assertEquals(2, reads); assertNull(sent?.get("SUBMIT")); assertEquals(today.toLocalDate().toString(), sent?.get("CNRQ").growthText())
    }

    @Test fun 真实传输中五类写请求收到503和立即重试头均只发送一次() = runBlocking<Unit> {
        FakeCampusProxy.installFakeUpstreams(); FakeUpstreamProxySelector.port = 0
        val hits = AtomicInteger()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            hits.incrementAndGet(); exchange.requestBody.use { it.readBytes() }
            exchange.responseHeaders.add("Retry-After", "0")
            val bytes = "unavailable".toByteArray(); exchange.sendResponseHeaders(503, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val client = site(Interceptor { chain -> chain.proceed(chain.request().newBuilder().url("http://127.0.0.1:${server.address.port}/").build()) })
            val calls: List<suspend () -> Unit> = listOf(
                { GrowthApi(client, GrowthService.HOUSING).submit(GrowthDocument(emptyList(), emptyMap(), obj(), true, ""), emptyMap(), true) },
                { GrowthBusinessApi(client, GrowthBusinessType.GRANT).request("save.do", emptyMap(), write = true); Unit },
                { GrowthFormIO(client, GrowthBusinessType.GRANT.index).upload("", "file.pdf", byteArrayOf(1), listOf("pdf"), 10, 1); Unit },
                { GrowthPortalApi(client).favorite("sample", true) },
                { GrowthSpaceApi(client).cancel(1) },
            )
            calls.forEach { call -> hits.set(0); assertFailsWith<IOException> { call() }; assertEquals(1, hits.get()) }
            hits.set(0)
            assertFailsWith<IOException> { GrowthApi(client, GrowthService.HOUSING).options(field("choice", "url" to "/xsfw/choice.do")) }
            assertEquals(2, hits.get(), "对照读取应进入 OkHttp 的真实 503 follow-up 决策")
        } finally { server.stop(0) }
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
