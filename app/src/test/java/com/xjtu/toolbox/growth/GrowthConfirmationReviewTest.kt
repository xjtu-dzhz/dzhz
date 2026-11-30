package com.xjtu.toolbox.growth

import android.app.Application
import android.os.Looper
import com.xjtu.toolbox.auth.*
import com.xjtu.toolbox.network.PersistentCookieJar
import com.xjtu.toolbox.platform.KeyValueStore
import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
class GrowthConfirmationReviewTest {
    private fun until(check: () -> Boolean) {
        repeat(1000) { shadowOf(Looper.getMainLooper()).idle(); if (check()) return; Thread.sleep(5) }
        assertTrue("异步操作没有完成", check())
    }
    private fun vm(setting: () -> String, writes: AtomicInteger): GrowthViewModel {
        val site = GrowthSession(GrowthService.HOLIDAY)
        val backend = SessionBackend(AccessMode.NORMAL, PersistentCookieJar("confirmation-${UUID.randomUUID()}"), SiteSnapshots(MemoryStore()),
            webVpnInterceptor = Interceptor { chain ->
                val body = when {
                    chain.request().url.encodedPath.endsWith("getStuIndexPage.do") -> """{"code":"0","data":{"PAGE":"WDJ","SZOBJ":{}}}"""
                    chain.request().url.encodedPath.endsWith("register.do") -> """{"models":[{"name":"xsdjjjrbddz","controls":[{"name":"JJRQXLX"},{"name":"BZ"}]}]}"""
                    chain.request().url.encodedPath.endsWith("getStuPhone.do") -> """{"code":"0","data":{"JJRQXLX":"1"}}"""
                    chain.request().url.encodedPath.endsWith("getCommitmentSetting.do") -> setting()
                    else -> { writes.incrementAndGet(); """{"code":"0","data":{}}""" }
                }
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(body.toResponseBody()).build()
            })
        SiteSession::class.java.declaredMethods.single { it.name.startsWith("bind") && it.parameterTypes.contentEquals(arrayOf(SessionBackend::class.java)) }
            .apply { isAccessible = true }.invoke(site, backend)
        return GrowthViewModel(site, GrowthService.HOLIDAY).also { until { !it.loading } }
    }

    @Test fun changedValuesCannotReuseConfirmationWhileSettingsLoad() {
        val entered = CountDownLatch(1); val release = CountDownLatch(1); val writes = AtomicInteger()
        val vm = vm({
            entered.countDown(); check(release.await(5, TimeUnit.SECONDS))
            """{"code":"0","data":{"SFKQLXCN":"1","LXCN":"离校承诺","SFKQZXCN":"0","CURTIME":"read-id"}}"""
        }, writes)
        vm.prepare(false); until { entered.count == 0L }
        // 防御公开状态表被其他输入来源修改，以及配置请求期间草稿变化。
        vm.values["JJRQXLX"] = "2"; vm.values["BZ"] = "留校"
        release.countDown(); until { !vm.busy }
        assertNotNull(vm.confirmation)
        vm.submit()
        assertNull(vm.confirmation); assertEquals(0, writes.get()); assertFalse(vm.uncertain)
        assertTrue(vm.editing); assertEquals("留校", vm.values["BZ"])
    }

    @Test fun unreadableSettingsKeepEditableDraftWithoutOpeningConfirmation() {
        val writes = AtomicInteger()
        val vm = vm({ """{"code":"0","data":{}}""" }, writes)
        vm.values["BZ"] = "保留草稿"
        vm.prepare(false); until { !vm.busy }
        assertNull(vm.confirmation); assertEquals(0, writes.get()); assertFalse(vm.uncertain)
        assertTrue(vm.editing); assertEquals("保留草稿", vm.values["BZ"])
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
