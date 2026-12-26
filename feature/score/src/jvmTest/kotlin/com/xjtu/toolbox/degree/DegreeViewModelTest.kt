package com.xjtu.toolbox.degree

import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.cache.DemoData
import com.xjtu.toolbox.cache.SavedPages
import com.xjtu.toolbox.platform.keyValueStoreRootOverride
import com.xjtu.toolbox.schedule.ScheduleCacheStore
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@OptIn(ExperimentalCoroutinesApi::class)
class DegreeViewModelTest {
    private val previousOwner = AccountContext.activeAccountId
    private val previousRoot = keyValueStoreRootOverride
    private val root = Files.createTempDirectory("degree").toFile()
    private val dispatcher = UnconfinedTestDispatcher()
    private val first = DegreePlanSummary("A", "方案甲", "学院", "2024")
    private val second = DegreePlanSummary("B", "方案乙", "学院", "2023")
    private val source = Source()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        keyValueStoreRootOverride = root
        AccountContext.activeAccountId = "test-a"
    }

    @AfterTest
    fun tearDown() {
        AccountContext.activeAccountId = previousOwner
        keyValueStoreRootOverride = previousRoot
        Dispatchers.resetMain()
        root.deleteRecursively()
    }

    @Test
    fun 临时浏览不改默认且可显式替换恢复() {
        val vm = DegreeViewModel(source)
        vm.browse(first)
        assertTrue(vm.canSaveDefault)
        assertFalse(DegreeViewModel(source).browsing)
        vm.saveAsDefault()
        assertTrue(vm.isDefaultPlan)
        assertFalse(vm.canSaveDefault)
        vm.browse(second)
        assertEquals(first, vm.defaultPlan)
        vm.saveAsDefault()
        source.calls.clear()
        val next = DegreeViewModel(source)
        assertEquals(listOf("B"), source.calls)
        assertEquals(second.grade, next.defaultGrade)
        assertTrue(next.isDefaultPlan)
        next.backToMine()
        assertEquals("mine", next.progress?.planCode)
        assertEquals(second, next.defaultPlan)
        next.openDefault()
        assertEquals("B", next.progress?.planCode)
        next.clearDefault()
        assertFalse(next.browsing)
        assertNull(DegreeViewModel(source).defaultPlan)
    }

    @Test
    fun 复用同一模型重进页面恢复默认且首次进入不重复请求() {
        val vm = DegreeViewModel(source)
        vm.onPageEntered()
        assertEquals(listOf("mine"), source.calls)
        vm.browse(second)
        vm.onPageEntered()
        assertEquals("mine", vm.progress?.planCode)

        vm.browse(first)
        vm.saveAsDefault()
        vm.browse(second)
        vm.onPageEntered()
        assertEquals(first.code, vm.progress?.planCode)
        vm.backToMine()
        assertFalse(vm.browsing)
        vm.onPageEntered()
        assertTrue(vm.isDefaultPlan)
        assertEquals(first.code, vm.progress?.planCode)

        source.calls.clear()
        val restored = DegreeViewModel(source)
        restored.onPageEntered()
        assertEquals(listOf(first.code), source.calls)
    }

    @Test
    fun 换号与演示互不继承且旧页面不能跨账号保存() {
        val old = DegreeViewModel(source)
        old.browse(first)
        old.saveAsDefault()
        old.browse(second)
        val key = degreeViewModelKey(source)
        AccountContext.activeAccountId = "test_a" // 与 test-a 的旧存储后缀相同
        assertNotEquals(key, degreeViewModelKey(source))
        old.saveAsDefault()
        old.clearDefault()
        assertFalse(old.canPersist)
        val other = DegreeViewModel(source)
        assertNull(other.defaultPlan)
        other.browse(second)
        other.saveAsDefault()
        AccountContext.activeAccountId = null
        val guest = DegreeViewModel(source)
        guest.browse(second)
        guest.saveAsDefault()
        assertFalse(guest.canPersist)
        assertNull(guest.defaultPlan)
        val demo = object : DegreeSource by source, DemoData {}
        val preview = DegreeViewModel(demo)
        preview.browse(second)
        preview.saveAsDefault()
        AccountContext.activeAccountId = "test-a"
        assertEquals(second, DegreeViewModel(demo).defaultPlan)
        assertEquals(first, DegreeViewModel(source).defaultPlan)
        AccountContext.activeAccountId = "test_a"
        assertEquals(second, DegreeViewModel(source).defaultPlan)
    }

    @Test
    fun 自选方案不用个人报告和抵扣且不覆盖离线教务缓存() {
        val cache = Cache()
        val pages = SavedPages(cache, dispatcher = dispatcher)
        DegreeConfirmations.save(mapOf("X" to "G"))
        val vm = DegreeViewModel(source, pages)
        assertEquals(8.0, vm.progress?.officialTaken)
        assertTrue(vm.progress!!.unplaced.isEmpty())
        val stored = assertNotNull(cache.value)
        vm.browse(first)
        vm.undoConfirm("X")
        vm.recalculate()
        assertNull(vm.progress?.officialTaken)
        assertEquals("X", vm.progress?.unplaced?.single()?.code)
        assertEquals(mapOf("X" to "G"), DegreeConfirmations.load())
        vm.saveAsDefault()
        assertEquals(stored, cache.value)
        source.offline = true
        val next = DegreeViewModel(source, pages)
        assertNull(next.progress)
        assertNotNull(next.error)
        assertTrue(next.isDefaultPlan)
        next.backToMine()
        assertEquals("mine", next.progress?.planCode)
        assertNotNull(next.savedAt)
        assertEquals(first, next.defaultPlan)
        source.offline = false
        next.openDefault()
        assertEquals("A", next.progress?.planCode)
        assertEquals(stored, cache.value)
    }

    @Test
    fun 失效选择不会覆盖原默认且仍能重试和退出() {
        val vm = DegreeViewModel(source)
        vm.browse(first)
        vm.saveAsDefault()
        source.response = { source.raw.copy(planCode = it.code, groups = emptyList()) }
        val restored = DegreeViewModel(source)
        assertNotNull(restored.error)
        assertEquals(first, restored.defaultPlan)
        restored.browse(second)
        assertFalse(restored.canSaveDefault)
        restored.saveAsDefault()
        assertEquals(first, restored.defaultPlan)
        source.response = { source.raw.copy(planCode = it.code, gradesMissing = true) }
        restored.load()
        assertTrue(restored.canSaveDefault)
        assertTrue(restored.gradesMissing)
        restored.clearDefault()
        assertNull(restored.defaultPlan)
        assertFalse(restored.browsing)
    }

    @Test
    fun 更新失败保留上一份估算且不会把失败的预览保存为默认() {
        val vm = DegreeViewModel(source)
        vm.browse(first)
        source.offline = true
        vm.load()
        assertNotNull(vm.notice)
        assertEquals(first.code, vm.progress?.planCode)
        assertFalse(vm.canSaveDefault)
        source.offline = false
        vm.load()
        assertNull(vm.notice)
        assertTrue(vm.canSaveDefault)
    }

    @Test
    fun 取消后迟到的回包不会串到新方案或另一个账号() {
        val gate = CompletableDeferred<Unit>()
        source.response = {
            if (it == first) withContext(NonCancellable) { gate.await() }
            source.raw.copy(planCode = it.code)
        }
        val vm = DegreeViewModel(source)
        vm.browse(first)
        assertFalse(vm.canSaveDefault)
        vm.browse(second)
        gate.complete(Unit)
        assertEquals(second.code, vm.progress?.planCode)
        vm.saveAsDefault()
        source.response = {
            AccountContext.activeAccountId = "other"
            source.raw.copy(planCode = it.code)
        }
        val stale = DegreeViewModel(source)
        assertNull(stale.progress)
        assertFalse(stale.canPersist)
        assertNull(DegreeViewModel(source).defaultPlan)
    }

    private class Source : DegreeSource {
        val raw = DegreeRaw(
            "mine", "教务方案", 8.0, "",
            groups = listOf(buildJsonObject { put("KZH", "G") }), courses = emptyList(),
            report = buildJsonObject { put("fanbx", buildJsonObject { put("creditsTaken", 8.0) }) },
            grades = listOf(DegreeGrade("X", "实验", 2.0, "80", true, null, "2025-2026-1")), grade = "2025",
        )
        val calls = mutableListOf<String>()
        var offline = false
        var response: suspend (DegreePlanSummary) -> DegreeRaw = { raw.copy(planCode = it.code, planName = it.name) }

        override suspend fun fetch(): DegreeRaw {
            calls += "mine"
            check(!offline)
            return raw
        }
        override suspend fun fetchPlan(plan: DegreePlanSummary): DegreeRaw {
            calls += plan.code
            check(!offline)
            return response(plan)
        }
        override suspend fun recalculate(): Boolean = error("预览不能请求教务重算")
        override suspend fun searchPlans(keyword: String, grade: String): DegreePlanPage = error("不应自动搜索")
    }

    private class Cache : ScheduleCacheStore {
        var value: String? = null
        override fun readJson(key: String, ttlMs: Long) = value
        override fun readJsonStale(key: String) = value
        override fun writeJson(key: String, json: String) { value = json }
        override fun dropJson(key: String) { value = null }
        override fun ageMsOfJson(key: String) = 1000L
    }
}
