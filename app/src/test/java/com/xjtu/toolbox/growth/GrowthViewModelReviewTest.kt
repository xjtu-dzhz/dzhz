package com.xjtu.toolbox.growth

import android.app.Application
import android.os.Looper
import com.xjtu.toolbox.auth.*
import com.xjtu.toolbox.network.PersistentCookieJar
import com.xjtu.toolbox.platform.KeyValueStore
import com.xjtu.toolbox.platform.initAndroidPlatform
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowSystemClock
import java.io.IOException
import java.time.Duration
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
class GrowthViewModelReviewTest {
    @Test fun explicitReloginWithoutEpochDoesNotReuseFreshLogin() = runBlocking {
        checkExplicitRelogin(failedEpochKnown = false, expectedLogins = 2)
    }

    @Test fun explicitReloginReusesAlreadyReplacedEpoch() = runBlocking {
        checkExplicitRelogin(failedEpochKnown = true, expectedLogins = 1)
    }

    private suspend fun checkExplicitRelogin(failedEpochKnown: Boolean, expectedLogins: Int) {
        initAndroidPlatform(RuntimeEnvironment.getApplication())
        val manager = SessionManager().apply { setCredentials("student", "test") }
        val logins = AtomicInteger()
        val site = object : SiteSession("growth-auth-${UUID.randomUUID()}", "测试", mustUseWebVpn = false) {
            override suspend fun runLogin(username: String, password: String) {
                logins.incrementAndGet()
            }
        }
        manager.register(site)
        val failedEpoch = site.loginEpoch.takeIf { failedEpochKnown }
        site.ensureLogin("student", "test")
        renewGrowthBusinessSession(manager, site.siteKey, AuthExpiredException(site.siteName, failedLoginEpoch = failedEpoch))
        assertEquals(expectedLogins, logins.get())
    }

    private fun obj(vararg pairs: Pair<String, String>) = JsonObject(pairs.associate { it.first to JsonPrimitive(it.second) })
    private val item = GrowthBusinessItem("测试", emptyList(), obj("WJDM" to "paper"))
    private fun unusedSite() = object : SiteSession("unused", "测试", mustUseWebVpn = false) {
        override suspend fun runLogin(username: String, password: String) {}
    }
    private fun until(check: () -> Boolean) {
        repeat(1000) { shadowOf(Looper.getMainLooper()).idle(); if (check()) return; Thread.sleep(5) }
        assertTrue("异步操作没有完成", check())
    }

    @Test fun localAwardAttachmentFailureKeepsDraftEditable() {
        val field = GrowthField(obj("name" to "FILE", "xtype" to "cache-upload"))
        val group = GrowthAwardGroup(obj("FZDM" to "form", "ZXXS" to "1"), listOf(field), listOf(obj("TEXT" to "保留的草稿")))
        val api = object : GrowthApplicationFormApi {
            override val files = GrowthFormIO(unusedSite(), GrowthBusinessType.GRANT.index)
            override suspend fun load(item: GrowthBusinessItem) = GrowthAwardApplication("测试", "own", obj(), obj(), listOf(group))
            override fun validate(application: GrowthAwardApplication, values: Map<String, List<Map<String, String>>>, selections: Map<String, Set<String>>, consents: Set<String>) {}
            override suspend fun submit(application: GrowthAwardApplication, values: Map<String, List<Map<String, String>>>, selections: Map<String, Set<String>>, consents: Set<String>, onWriteStarted: () -> Unit) { error("不应提交") }
        }
        val vm = GrowthAwardViewModel(api, item)
        until { vm.application != null && !vm.busy }
        vm.upload(group, 0, field, "missing.pdf") { throw IOException("document unavailable") }
        until { !vm.busy }
        assertFalse(vm.uncertain); assertEquals("保留的草稿", vm.values["form"]?.single()?.get("TEXT"))
        assertTrue(vm.notice.orEmpty().contains("重新选择"))
    }

    @Test fun oversizedLocalSurveyAttachmentKeepsAnswersEditable() {
        val q = GrowthSurveyQuestion(obj("TMDM" to "file", "TMLX" to "7"))
        val api = object : GrowthSurveySource {
            override val files = GrowthFormIO(unusedSite(), GrowthBusinessType.SURVEY.index)
            override suspend fun load(item: GrowthBusinessItem) = GrowthSurvey("survey", "问卷", "", "", "", "", "", listOf(q), mapOf("text" to "保留答案"))
            override fun payload(survey: GrowthSurvey, values: Map<String, String>, draft: Boolean) = JsonArray(emptyList())
            override suspend fun save(survey: GrowthSurvey, values: Map<String, String>, draft: Boolean) { error("不应保存") }
        }
        val vm = GrowthSurveyViewModel(api, item)
        until { !vm.busy }
        vm.upload(q, "large.pdf") { throw IllegalArgumentException("文件过大") }
        until { !vm.busy }
        assertFalse(vm.uncertain); assertEquals("保留答案", vm.values["text"])
    }

    private fun exam(query: () -> Unit = {}, submits: AtomicInteger = AtomicInteger()): GrowthExamApi {
        val site = unusedSite()
        val backend = SessionBackend(AccessMode.NORMAL, PersistentCookieJar("growth-vm-${UUID.randomUUID()}"), SiteSnapshots(MemoryStore()), webVpnInterceptor = Interceptor { chain ->
            val body = when {
                chain.request().url.encodedPath.endsWith("queryPaperAllQuestionList.do") -> {
                    query()
                    """{"code":"0","data":{"kssj":"start","pager":{"WJDM":"paper","CSSC":1},"allQuestions":[{"TMDM":"q","TMLX":1,"xxArray":[{"XXDM":"a","XXMC":"A","XXNR":"甲"},{"XXDM":"b","XXMC":"B","XXNR":"乙"}]}]}}"""
                }
                chain.request().url.encodedPath.endsWith("submitAnswer.do") -> { submits.incrementAndGet(); """{"code":"0","data":{"isPass":false,"score":0,"passScore":60,"todayRemain":0}}""" }
                else -> """{"code":"0","data":{}}"""
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(body.toResponseBody()).build()
        })
        // bind 是 shared:data 的模块内 API；测试不为注入替身扩大生产可见性。
        SiteSession::class.java.declaredMethods.single { it.name.startsWith("bind") && it.parameterTypes.contentEquals(arrayOf(SessionBackend::class.java)) }
            .apply { isAccessible = true }.invoke(site, backend)
        return GrowthExamApi(GrowthBusinessApi(site, GrowthBusinessType.EXAM))
    }

    @Test fun latePaperAfterConfirmedLeaveNeverStartsAutomaticSubmission() {
        val entered = CountDownLatch(1); val release = CountDownLatch(1); val submits = AtomicInteger()
        val vm = GrowthExamViewModel(exam({ entered.countDown(); check(release.await(5, TimeUnit.SECONDS)) }, submits), "paper")
        vm.start(); until { entered.count == 0L }
        vm.abandon(); release.countDown(); until { !vm.busy }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(2))
        assertNull(vm.paper); assertEquals(0, submits.get())
    }

    @Test fun countdownDoesNotSubmitEarlyAndLateEditsAreIgnored() {
        val submits = AtomicInteger(); val vm = GrowthExamViewModel(exam(submits = submits), "paper")
        vm.start(); until { vm.paper != null && !vm.busy }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(59_300))
        assertEquals(0, submits.get())
        val q = vm.paper!!.questions.single(); vm.answer(q, "a")
        ShadowSystemClock.advanceBy(Duration.ofMillis(1_000))
        vm.answer(q, "b"); assertEquals("a", vm.answers[q.id])
        vm.abandon()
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
