package com.xjtu.toolbox.growth

import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import kotlin.test.*

class GrowthProfileCacheJvmTest {
    private fun document(title: String) = GrowthRecordDocument(title, emptyList(), emptyList(), false, false)

    @Test fun 切换复用首次加载且手动刷新替换成功缓存() = runBlocking<Unit> {
        var requests = 0
        val cache = GrowthProfileCache { document("revision-${++requests}") }
        val first = cache.load(GrowthProfilePart.BASE)
        cache.load(GrowthProfilePart.FAMILY)
        assertSame(first, cache.load(GrowthProfilePart.BASE)); assertEquals(2, requests)
        val refreshed = cache.load(GrowthProfilePart.BASE, refresh = true)
        assertEquals("revision-3", refreshed.title); assertSame(refreshed, cache.peek(GrowthProfilePart.BASE))
    }

    @Test fun 刷新期间保留旧资料且失败不会清空() = runBlocking<Unit> {
        val started = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        var requests = 0
        val cache = GrowthProfileCache {
            if (++requests > 1) { started.complete(Unit); release.await(); error("offline") }
            document("cached")
        }
        val first = cache.load(GrowthProfilePart.BASE)
        val refresh = async { runCatching { cache.load(GrowthProfilePart.BASE, true) } }
        started.await(); assertSame(first, cache.peek(GrowthProfilePart.BASE))
        release.complete(Unit); assertTrue(refresh.await().isFailure)
        assertSame(first, cache.load(GrowthProfilePart.BASE))
    }

    @Test fun 预加载与用户打开同栏合并请求且不同栏目互不阻塞() = runBlocking<Unit> {
        val started = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        var requests = 0
        val cache = GrowthProfileCache { part ->
            requests++
            if (part == GrowthProfilePart.BASE) { started.complete(Unit); release.await() }
            document(part.title)
        }
        val preload = async { cache.load(GrowthProfilePart.BASE) }
        started.await()
        val opened = async { cache.load(GrowthProfilePart.BASE) }
        assertEquals("家庭成员", withTimeout(2000) { cache.load(GrowthProfilePart.FAMILY) }.title)
        release.complete(Unit); assertSame(preload.await(), opened.await()); assertEquals(2, requests)
    }

    @Test fun 写入清除缓存后在途旧响应不能重新污染缓存且账号独立() = runBlocking<Unit> {
        val started = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        val cache = GrowthProfileCache { started.complete(Unit); release.await(); document("old") }
        val request = async { cache.load(GrowthProfilePart.BASE) }
        started.await(); cache.clear(); release.complete(Unit); request.await()
        assertNull(cache.peek(GrowthProfilePart.BASE))
        val another = GrowthProfileCache { document("another-account") }
        another.load(GrowthProfilePart.BASE)
        assertNull(cache.peek(GrowthProfilePart.BASE)); assertNotNull(another.peek(GrowthProfilePart.BASE))
    }

    @Test fun 个人资料尊重学校分组并过滤隐藏字段和分离附件() {
        fun field(name: String, group: String = "", kind: String = "text", hidden: Boolean = false) = GrowthField(buildJsonObject {
            put("name", name); put("groupName", group); put("xtype", kind); put("hidden", hidden)
        })
        val grouped = growthProfileGroups(listOf(field("XM", "个人基本信息"), field("XH", "个人基本信息"), field("SJH", "联系信息"), field("WID", hidden = true), field("FJ", kind = "cache-upload")))
        assertEquals(listOf("个人基本信息", "联系信息", "附件材料"), grouped.keys.toList())
        assertEquals(listOf("XM", "XH"), grouped.getValue("个人基本信息").map { it.name })
        assertFalse(grouped.values.flatten().any { it.name == "WID" })
    }

    @Test fun 已发金额直接累加已返记录且缺失不抵消已发款项() {
        fun fund(id: String, paid: String?) = growthFund(buildJsonObject { put("WID", id); put("YFJE", "9999"); put("PDXN", "2026"); paid?.let { put("SFJE", it) } })
        val funds = listOf(fund("a", "1200.10"), fund("b", "617.40"), fund("c", null), fund("d", ""))
        assertEquals(181750L, growthFundPaidTotal(funds))
        assertEquals(181750L, growthFundYears(funds).single().paid)
        assertEquals(0L, growthFundPaidTotal(listOf(fund("a", null))))
    }
}
