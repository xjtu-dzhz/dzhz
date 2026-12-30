package com.xjtu.toolbox.plugin

import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.plugin.sdk.CrossPlatformJsHarness
import com.xjtu.toolbox.plugin.sdk.CrossPlatformPlugin
import com.xjtu.toolbox.plugin.sdk.CrossPlatformPluginContext
import com.xjtu.toolbox.plugin.sdk.CrossPlatformPluginEntry
import com.xjtu.toolbox.plugin.sdk.CrossPlatformPluginPage
import com.xjtu.toolbox.plugin.sdk.CrossPlatformPluginTool
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class PluginJsSessionTest {
    private fun jsRecord(
        id: String = "top.dzhz.demo",
        versionCode: Int = 1,
        enabled: Boolean = true,
        runtime: String = "js-v1",
        pages: List<PluginPageManifest> = listOf(PluginPageManifest("main", "Demo")),
    ): PluginRecord = PluginRecord(
        id = id,
        versionCode = versionCode,
        versionName = "$versionCode.0.0",
        enabled = enabled,
        manifest = PluginManifest(
            id = id,
            name = "Demo",
            type = "js",
            version = "$versionCode.0.0",
            versionCode = versionCode,
            pages = pages,
            jsEntry = "plugin.mjs",
            jsRuntime = runtime,
        ),
    )

    private class FakeCodeCache : PluginJsCodeCache {
        val store = mutableMapOf<PluginJsCodeCacheKey, ByteArray>()
        val evicted = mutableListOf<String>()

        override fun read(key: PluginJsCodeCacheKey): ByteArray? = store[key]?.copyOf()

        override fun write(key: PluginJsCodeCacheKey, bytes: ByteArray) {
            store[key] = bytes.copyOf()
        }

        override fun evictPlugin(pluginId: String) {
            evicted += pluginId
            store.keys.removeAll { it.pluginId == pluginId }
        }
    }

    private class ScriptableSandbox(
        val meta: PluginJsMeta,
        val bridge: PluginJsHostBridge,
        val onActionHandler: suspend (sessionId: String, seq: Long, actionId: String, value: String?) -> String? = { _, _, _, _ -> "{}" },
        val onRenderHandler: suspend (sessionId: String) -> String = { """{"type":"text","text":"ok"}""" },
        val onToolHandler: suspend (name: String, argsJson: String) -> String = { _, _ -> "{}" },
        val onReminderHandler: suspend (Long) -> Unit = {},
        val memoryBytes: () -> Long = { 1024L },
        val bytecodeOut: ByteArray? = byteArrayOf(1, 2, 3),
    ) : PluginJsSandboxInstance {
        var closed = false
        var cachedBytecodeReceived: ByteArray? = null
        var renderCalls = 0
        val lifecycles = mutableListOf<String>()

        override suspend fun evaluateModule(
            source: String,
            entryName: String,
            cachedBytecode: ByteArray?,
        ): ByteArray? {
            cachedBytecodeReceived = cachedBytecode
            return bytecodeOut
        }

        override suspend fun openPage(pageId: String, sessionId: String) = Unit

        override suspend fun render(sessionId: String): String {
            renderCalls++
            return onRenderHandler(sessionId)
        }

        override suspend fun onAction(
            sessionId: String,
            seq: Long,
            actionId: String,
            value: String?,
            userGesture: Boolean,
        ): String? = onActionHandler(sessionId, seq, actionId, value)

        override suspend fun onBack(sessionId: String): Boolean = true

        override suspend fun onLifecycle(sessionId: String, event: String) {
            lifecycles += event
        }

        override suspend fun executeTool(name: String, argsJson: String): String = onToolHandler(name, argsJson)

        override suspend fun onReminderElapsed(endsAtMs: Long) = onReminderHandler(endsAtMs)

        override fun memoryUsageBytes(): Long = memoryBytes()

        override fun close() {
            closed = true
        }
    }

    @Test
    fun templateSearchDiscardsOutOfOrderLateChineseResult() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val rendered = mutableListOf<String>()
        val engine = object : PluginJsEngine {
            override val name = "fake"
            override val version = "1.0"
            override fun createInstance(
                meta: PluginJsMeta,
                limits: PluginJsLimits,
                bridge: PluginJsHostBridge,
            ): PluginJsSandboxInstance = ScriptableSandbox(
                meta = meta,
                bridge = bridge,
                onActionHandler = { _, seq, _, value ->
                    if (seq == 1L) delay(150L) else delay(10L)
                    """{"type":"text","text":"$value"}"""
                },
            )
        }
        val runtime = PluginJsRuntime(engine = engine, dispatcher = dispatcher)
        runtime.loadPlugin(jsRecord("top.dzhz.search"), "export {}", "sha1") {
            object : PluginJsHostBridge {
                override fun hasCapability(capId: String) = false
                override suspend fun invoke(capId: String, method: String, argsJson: String, inUserGesture: Boolean) =
                    """{"ok":false,"error":"denied"}"""
                override fun onInvalidate(sessionId: String, appliedSeq: Long) = Unit
            }
        }
        val session = runtime.openPageSession("top.dzhz.search", "main", onTreeJson = { rendered += it })
        session.start()

        val first = launch { session.dispatchAction("search", "高等数学") }
        val second = launch { session.dispatchAction("search", "线性代数") }
        first.join()
        second.join()

        assertTrue(rendered.last().contains("线性代数"))
        assertFalse(rendered.any { it.contains("高等数学") })

        // Oversized tree is dropped.
        assertFalse(session.applyRender(2L, "x".repeat(runtime.limits.maxTreeJsonBytes + 1)))
    }

    @Test
    fun pomodoroPersistsAcrossReloadHandlesOptionalPermissionsAndRevokesOnDisable() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val storage = mutableMapOf<String, String>()
        var reminderDeadline: Long? = null
        var focusUntil: Long? = null
        var allowOptionalCaps = false
        val cache = FakeCodeCache()
        lateinit var latestBridge: PluginJsHostBridge

        val engine = object : PluginJsEngine {
            override val name = "fake"
            override val version = "1.0"
            override fun createInstance(
                meta: PluginJsMeta,
                limits: PluginJsLimits,
                bridge: PluginJsHostBridge,
            ): PluginJsSandboxInstance {
                latestBridge = bridge
                var state = "idle"
                return ScriptableSandbox(
                    meta = meta,
                    bridge = bridge,
                    onActionHandler = { _, _, actionId, _ ->
                        when (actionId) {
                            "start" -> {
                                state = "running:1500"
                                bridge.invoke("cap.storage", "write", state, false)
                                if (bridge.hasCapability("cap.reminder")) {
                                    bridge.invoke("cap.reminder", "sync", "1500000", false)
                                }
                                if (bridge.hasCapability("cap.focus_quiet")) {
                                    bridge.invoke("cap.focus_quiet", "set", "1500000", false)
                                }
                            }
                            "recover" -> {
                                state = bridge.invoke("cap.storage", "read", "{}", false)
                            }
                            "pause" -> {
                                state = "paused"
                                bridge.invoke("cap.storage", "write", state, false)
                                if (bridge.hasCapability("cap.reminder")) {
                                    bridge.invoke("cap.reminder", "sync", "1800000", false)
                                }
                                if (bridge.hasCapability("cap.focus_quiet")) {
                                    bridge.invoke("cap.focus_quiet", "set", "1800000", false)
                                }
                            }
                        }
                        """{"type":"text","text":"$state"}"""
                    },
                    onRenderHandler = { """{"type":"text","text":"$state"}""" },
                )
            }
        }

        val runtime = PluginJsRuntime(engine = engine, codeCache = cache, dispatcher = dispatcher)
        val bridgeFactory: (Long) -> PluginJsHostBridge = {
            object : PluginJsHostBridge {
                override fun hasCapability(capId: String): Boolean = when (capId) {
                    "cap.storage" -> true
                    "cap.reminder", "cap.focus_quiet" -> allowOptionalCaps
                    else -> false
                }

                override suspend fun invoke(
                    capId: String,
                    method: String,
                    argsJson: String,
                    inUserGesture: Boolean,
                ): String = when (capId) {
                    "cap.storage" -> {
                        if (method == "write") {
                            storage["state"] = argsJson
                            "ok"
                        } else {
                            storage["state"].orEmpty()
                        }
                    }
                    "cap.reminder" -> {
                        if (!allowOptionalCaps) return """{"ok":false,"error":"capability_denied"}"""
                        reminderDeadline = argsJson.toLongOrNull()
                        "ok"
                    }
                    "cap.focus_quiet" -> {
                        if (!allowOptionalCaps) return """{"ok":false,"error":"capability_denied"}"""
                        focusUntil = argsJson.toLongOrNull()
                        "ok"
                    }
                    else -> """{"ok":false,"error":"unknown_capability"}"""
                }

                override fun onInvalidate(sessionId: String, appliedSeq: Long) = Unit
            }
        }

        val rec = jsRecord("top.dzhz.pomodoro", versionCode = 1)
        val rendered1 = mutableListOf<String>()
        runtime.loadPlugin(rec, "export {}", "sha-pomo", bridgeFactory)
        val session1 = runtime.openPageSession(rec.id, "main", onTreeJson = { rendered1 += it })
        session1.start()
        session1.dispatchAction("start", null)

        // With optional permissions denied, timer still runs and persists.
        assertEquals("running:1500", storage["state"])
        assertNull(reminderDeadline)
        assertNull(focusUntil)
        assertTrue(rendered1.last().contains("running:1500"))

        // Reload (simulating app restart) with optional permissions granted.
        allowOptionalCaps = true
        val gen1 = runtime.activeGeneration(rec.id)!!
        val gen2 = runtime.loadPlugin(rec.copy(versionCode = 2), "export {}", "sha-pomo", bridgeFactory)
        assertNotEquals(gen1, gen2)
        // Old session rejects updates after version update.
        assertFalse(session1.applyRender(99L, """{"type":"text","text":"stale"}"""))

        val rendered2 = mutableListOf<String>()
        val session2 = runtime.openPageSession(rec.id, "main", onTreeJson = { rendered2 += it })
        session2.start()
        session2.dispatchAction("recover", null)
        assertTrue(rendered2.last().contains("running:1500"))

        session2.dispatchAction("pause", null)
        assertEquals("paused", storage["state"])
        assertEquals(1800000L, reminderDeadline)
        assertEquals(1800000L, focusUntil)

        // Disable plugin: retire active session, revoke reminder/focus, ignore late callback, keep storage.
        val staleBridge = latestBridge
        runtime.retirePlugin(rec.id, uninstall = false)
        reminderDeadline = null
        focusUntil = null
        assertNull(runtime.activeGeneration(rec.id))
        assertEquals("paused", storage["state"])
        assertFalse(session2.applyRender(10L, """{"type":"text","text":"after-disable"}"""))
        staleBridge.onInvalidate(session2.sessionId, 10L)
        advanceUntilIdle()
        assertFalse(rendered2.any { it.contains("after-disable") })
        assertTrue(cache.evicted.isEmpty())

        // Uninstall evicts bytecode cache.
        runtime.retirePlugin(rec.id, uninstall = true)
        assertEquals(listOf(rec.id), cache.evicted)
    }

    @Test
    fun circuitBreakerTripsOnConsecutiveTimeoutsAndHeapLimit() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var shouldTimeout = true
        var heap = 1024L
        val faults = mutableListOf<String>()

        val engine = object : PluginJsEngine {
            override val name = "fake"
            override val version = "1.0"
            override fun createInstance(
                meta: PluginJsMeta,
                limits: PluginJsLimits,
                bridge: PluginJsHostBridge,
            ): PluginJsSandboxInstance = ScriptableSandbox(
                meta = meta,
                bridge = bridge,
                onActionHandler = { _, _, _, _ ->
                    if (shouldTimeout) delay(300L)
                    """{"type":"text","text":"ok"}"""
                },
                memoryBytes = { heap },
            )
        }
        val runtime = PluginJsRuntime(
            engine = engine,
            limits = PluginJsLimits(uiTimeoutMs = 200L, maxHeapBytes = 4096L, maxConsecutiveTimeouts = 3),
            dispatcher = dispatcher,
        )
        val noopBridge: (Long) -> PluginJsHostBridge = {
            object : PluginJsHostBridge {
                override fun hasCapability(capId: String) = false
                override suspend fun invoke(capId: String, method: String, argsJson: String, inUserGesture: Boolean) = "{}"
                override fun onInvalidate(sessionId: String, appliedSeq: Long) = Unit
            }
        }
        val rec = jsRecord("top.dzhz.slow")
        runtime.loadPlugin(rec, "export {}", "sha-slow", noopBridge)
        val session = runtime.openPageSession(rec.id, "main", onTreeJson = {}, onFault = { faults += it })
        session.start()

        // Two timeouts followed by a success resets counter.
        assertFailsWith<PluginJsTimeoutException> { session.dispatchAction("tick", null) }
        assertFailsWith<PluginJsTimeoutException> { session.dispatchAction("tick", null) }
        shouldTimeout = false
        session.dispatchAction("tick", null)
        assertTrue(faults.isEmpty())

        // Three consecutive timeouts trip circuit breaker.
        shouldTimeout = true
        assertFailsWith<PluginJsTimeoutException> { session.dispatchAction("tick", null) }
        assertFailsWith<PluginJsTimeoutException> { session.dispatchAction("tick", null) }
        assertFailsWith<PluginJsTimeoutException> { session.dispatchAction("tick", null) }
        assertEquals(1, faults.size)
        assertTrue(faults.single().startsWith("consecutive_timeouts"))
        assertNull(runtime.activeGeneration(rec.id))

        // Heap limit violation trips immediately.
        faults.clear()
        shouldTimeout = false
        runtime.loadPlugin(rec, "export {}", "sha-slow", noopBridge)
        val session2 = runtime.openPageSession(rec.id, "main", onTreeJson = {}, onFault = { faults += it })
        session2.start()
        heap = 8192L
        assertFailsWith<PluginJsFaultException> { session2.dispatchAction("alloc", null) }
        assertEquals(listOf("memory_limit_exceeded"), faults)
        assertNull(runtime.activeGeneration(rec.id))
    }

    @Test
    fun channelPolicyAndInvalidateCoalescingAndPageCloseWork() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        lateinit var sandbox: ScriptableSandbox
        val engine = object : PluginJsEngine {
            override val name = "fake"
            override val version = "1.0"
            override fun createInstance(
                meta: PluginJsMeta,
                limits: PluginJsLimits,
                bridge: PluginJsHostBridge,
            ): PluginJsSandboxInstance = ScriptableSandbox(meta = meta, bridge = bridge).also { sandbox = it }
        }
        val strictRuntime = PluginJsRuntime(
            engine = engine,
            policy = PluginJsChannelPolicy(DistributionChannel.APP_STORE_STRICT),
            dispatcher = dispatcher,
        )
        assertFalse(strictRuntime.isJsAllowed())
        assertFailsWith<IllegalStateException> {
            strictRuntime.loadPlugin(jsRecord("top.dzhz.blocked"), "export {}", "sha") {
                object : PluginJsHostBridge {
                    override fun hasCapability(capId: String) = false
                    override suspend fun invoke(capId: String, method: String, argsJson: String, inUserGesture: Boolean) = "{}"
                    override fun onInvalidate(sessionId: String, appliedSeq: Long) = Unit
                }
            }
        }

        val runtime = PluginJsRuntime(
            engine = engine,
            limits = PluginJsLimits(invalidateCoalesceMs = 16L),
            dispatcher = dispatcher,
        )
        runtime.loadPlugin(jsRecord("top.dzhz.burst"), "export {}", "sha") {
            object : PluginJsHostBridge {
                override fun hasCapability(capId: String) = false
                override suspend fun invoke(capId: String, method: String, argsJson: String, inUserGesture: Boolean) = "{}"
                override fun onInvalidate(sessionId: String, appliedSeq: Long) = Unit
            }
        }
        val trees = mutableListOf<String>()
        val session = runtime.openPageSession("top.dzhz.burst", "main", onTreeJson = { trees += it })
        session.start()
        assertEquals(1, sandbox.renderCalls)

        // Five burst invalidates within 16ms coalesce into a single render.
        repeat(5) { sandbox.bridge.onInvalidate(session.sessionId, 0L) }
        advanceTimeBy(10L)
        runCurrent()
        assertEquals(1, sandbox.renderCalls)
        advanceTimeBy(10L)
        runCurrent()
        assertEquals(2, sandbox.renderCalls)

        session.close()
        assertFalse(session.applyRender(1L, """{"type":"text","text":"closed"}"""))
        sandbox.bridge.onInvalidate(session.sessionId, 1L)
        advanceTimeBy(32L)
        runCurrent()
        assertEquals(2, sandbox.renderCalls)
    }

    @Test
    fun seamAndHomeServicesAndCrossPlatformHarnessWork() {
        val assistant = PluginReaderAssistant(actionLabel = "伴读")
        val js = jsRecord("top.dzhz.jsreader", pages = listOf(PluginPageManifest("open", shortcut = true), PluginPageManifest("hidden", shortcut = false)))
            .let {
                it.copy(
                    manifest = it.manifest.copy(
                        apiVersion = 0,
                        readerAssistant = assistant,
                    ),
                )
            }
        val declarative = PluginRecord(
            id = "top.dzhz.decl",
            versionCode = 1,
            versionName = "1.0.0",
            manifest = PluginManifest(
                id = "top.dzhz.decl",
                name = "Decl",
                type = "declarative",
                versionCode = 1,
                apiVersion = 0,
                readerAssistant = assistant,
            ),
        )
        assertEquals(
            "top.dzhz.decl",
            PluginReaderExtensionSeam.resolveReaderAssistant(listOf(declarative), hostVersion = 120, supportedApi = 2)?.pluginId,
        )
        assertEquals(
            "top.dzhz.jsreader",
            PluginReaderExtensionSeam.resolveReaderAssistant(listOf(js), hostVersion = 120, supportedApi = 2)?.pluginId,
        )
        assertEquals(
            listOf(AppRoute.Plugin("top.dzhz.jsreader", "open")),
            pluginServices(listOf(js, declarative)).map { it.route },
        )

        val invalidated = mutableListOf<Pair<String, Long>>()
        val events = mutableListOf<String>()
        var reminded = 0L
        val entry = object : CrossPlatformPluginEntry {
            override fun create(context: CrossPlatformPluginContext): CrossPlatformPlugin = object : CrossPlatformPlugin {
                override fun pages(): List<CrossPlatformPluginPage> = listOf(
                    object : CrossPlatformPluginPage() {
                        private var count = 0
                        override fun id() = "main"
                        override fun render() = """{"count":$count}"""
                        override fun onAction(actionId: String, value: String?) {
                            if (actionId == "inc") {
                                count++
                                invalidate()
                            }
                        }
                        override fun onBack() = true
                        override fun onStart() { events += "start" }
                        override fun onResume() { events += "resume" }
                        override fun onPause() { events += "pause" }
                        override fun onStop() { events += "stop" }
                        override fun onDestroy() { events += "destroy" }
                    },
                )

                override fun tools(): List<CrossPlatformPluginTool> = listOf(
                    object : CrossPlatformPluginTool {
                        override fun name() = "echo"
                        override fun execute(argsJson: String) = "echo:$argsJson"
                    },
                )

                override fun onReminderElapsed(endsAtMs: Long) {
                    reminded = endsAtMs
                }
            }
        }
        val ctx = object : CrossPlatformPluginContext {
            override val pluginId = "top.dzhz.sdk"
            override val hostVersionCode = 120
            override val platform = "kmp"
            override val isDarkTheme = false
            override val primaryColor = 0
            override fun hasCapability(capId: String) = false
            override suspend fun invokeCapability(capId: String, method: String, argsJson: String, inUserGesture: Boolean) = "{}"
            override suspend fun readStorage(key: String): String? = null
            override suspend fun writeStorage(key: String, value: String) = true
            override suspend fun syncReminder(nextJson: String?, completedJson: String?, dismiss: Boolean) = true
            override suspend fun setFocusUntilMs(untilMs: Long?) = true
            override suspend fun schoolTool(name: String, argsJson: String) = "{}"
            override suspend fun currentUserProfile() = "{}"
            override suspend fun siteRequest(siteId: String, method: String, url: String, headersJson: String, body: String?) = "{}"
            override suspend fun openPackageFile(path: String): ByteArray? = null
            override fun toast(message: String) = Unit
            override fun log(message: String) = Unit
        }
        val harness = CrossPlatformJsHarness(entry, ctx) { s, seq -> invalidated += s to seq }
        harness.openPage("main", "s1")
        harness.onLifecycle("s1", "start")
        harness.onLifecycle("s1", "resume")
        assertEquals("""{"count":0}""", harness.renderJson("s1"))
        assertEquals("""{"count":1}""", harness.onAction("s1", 1L, "inc", null))
        assertEquals(listOf("s1" to 1L), invalidated)
        assertTrue(harness.onBack("s1"))
        assertEquals("echo:{}", harness.executeTool("echo", "{}"))
        harness.onReminderElapsed(42L)
        assertEquals(42L, reminded)
        harness.onLifecycle("s1", "pause")
        harness.onLifecycle("s1", "stop")
        harness.close()
        assertEquals(listOf("start", "resume", "pause", "stop", "destroy"), events)
    }
}
