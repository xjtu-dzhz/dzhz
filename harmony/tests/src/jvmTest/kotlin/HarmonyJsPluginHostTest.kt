package com.xjtu.toolbox.harmony

import com.xjtu.toolbox.platform.KeyValueStore
import com.xjtu.toolbox.plugin.PluginCapabilityCall
import com.xjtu.toolbox.plugin.PluginCapabilityGrant
import com.xjtu.toolbox.plugin.PluginEntryReader
import com.xjtu.toolbox.plugin.PluginJsEngine
import com.xjtu.toolbox.plugin.PluginJsFaultException
import com.xjtu.toolbox.plugin.PluginJsHostBridge
import com.xjtu.toolbox.plugin.PluginJsLimits
import com.xjtu.toolbox.plugin.PluginJsMeta
import com.xjtu.toolbox.plugin.PluginJsRuntime
import com.xjtu.toolbox.plugin.PluginJsSandboxInstance
import com.xjtu.toolbox.plugin.PluginJsTimeoutException
import com.xjtu.toolbox.plugin.PluginJsTranspiler
import com.xjtu.toolbox.plugin.PluginManifest
import com.xjtu.toolbox.plugin.PluginPageManifest
import com.xjtu.toolbox.plugin.PluginPlatform
import com.xjtu.toolbox.plugin.PluginPlatformDelegates
import com.xjtu.toolbox.plugin.PluginRecord
import com.xjtu.toolbox.plugin.PluginSharedCapabilityHost
import com.xjtu.toolbox.plugin.SUPPORTED_JS_RUNTIME
import com.xjtu.toolbox.plugin.UiNodeWireCodec
import com.xjtu.toolbox.plugin.inspectPluginPackage
import com.xjtu.toolbox.util.toHex
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HarmonyJsPluginHostTest {
    private class MemoryKeyValueStore : KeyValueStore {
        private val data = linkedMapOf<String, Any>()
        override fun getString(key: String): String? = data[key] as? String
        override fun putString(key: String, value: String?) {
            if (value == null) data.remove(key) else data[key] = value
        }
        override fun putStringDurably(key: String, value: String?) = putString(key, value)
        override fun getBoolean(key: String, default: Boolean): Boolean = data[key] as? Boolean ?: default
        override fun putBoolean(key: String, value: Boolean) {
            data[key] = value
        }
        override fun getInt(key: String, default: Int): Int = data[key] as? Int ?: default
        override fun putInt(key: String, value: Int) {
            data[key] = value
        }
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String): Set<String>? = (data[key] as? Set<String>)?.toSet()
        override fun putStringSet(key: String, value: Set<String>) {
            data[key] = value.toSet()
        }
        override fun contains(key: String): Boolean = key in data
        override fun remove(key: String) {
            data.remove(key)
        }
        override fun keys(): Set<String> = data.keys.toSet()
        override fun clear() = data.clear()
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

    private fun signPackage(manifestJson: String, extraEntries: Map<String, ByteArray>): Map<String, ByteArray> {
        val kp = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
        val pubB64 = Base64.getEncoder().encodeToString(kp.public.encoded)
        val rawManifest = manifestJson.replace("__PUBKEY__", pubB64).encodeToByteArray()
        val sig = Signature.getInstance("SHA256withECDSA").run {
            initSign(kp.private)
            update(rawManifest)
            sign()
        }
        val sigB64 = Base64.getEncoder().encodeToString(sig).encodeToByteArray()
        return buildMap {
            put("dzhz.plugin.json", rawManifest)
            put("dzhz.plugin.sig", sigB64)
            putAll(extraEntries)
        }
    }

    private fun jsRecord(
        id: String = "io.example.jsdemo",
        versionCode: Int = 1,
        enabled: Boolean = true,
        requiredCaps: List<String> = emptyList(),
        optionalCaps: List<String> = emptyList(),
        grantedCaps: List<String> = emptyList(),
        deniedCaps: List<String> = emptyList(),
    ): PluginRecord = PluginRecord(
        id = id,
        versionCode = versionCode,
        versionName = "1.0.0",
        root = "$id/$versionCode",
        apk = "",
        signerSha256 = "a".repeat(64),
        enabled = enabled,
        toolsEnabled = false,
        installedAt = 1L,
        manifest = PluginManifest(
            id = id,
            name = "演示插件",
            type = "js",
            version = "1.0.0",
            versionCode = versionCode,
            jsEntry = "plugin.mjs",
            jsRuntime = SUPPORTED_JS_RUNTIME,
            pages = listOf(PluginPageManifest(id = "home", title = "主页")),
            requiredCapabilities = requiredCaps,
            optionalCapabilities = optionalCaps,
        ),
        grantedCapabilities = grantedCaps,
        deniedCapabilities = deniedCaps,
    )

    private fun readerOf(entries: Map<String, ByteArray>) = PluginEntryReader { name, consume ->
        val bytes = entries.getValue(name)
        consume(bytes, bytes.size)
    }

    @Test
    fun unauthorizedCapabilityCallIsDeniedFailClosed() = runTest {
        val env = HarmonyPluginPolicy.hostEnvironment(hostVersionCode = 200, appGalleryChannel = false)
        assertTrue(env.jsEnabledByChannel)
        assertTrue(SUPPORTED_JS_RUNTIME in env.supportedRuntimes)
        assertFalse("cap.clipboard" in env.supportedCapabilities)

        val backing = MemoryKeyValueStore()
        val host = PluginSharedCapabilityHost(
            delegates = PluginPlatformDelegates(
                platform = PluginPlatform.HARMONYOS,
                hostVersion = 200,
                keyValueFactory = { backing },
                secureStoreFactory = { MemoryKeyValueStore() },
                supportedCapabilitiesOverride = env.supportedCapabilities,
            ),
        )
        host.registerPlugin(
            PluginCapabilityGrant(
                pluginId = "io.example.jsdemo",
                versionCode = 1,
                generation = 1L,
                requiredCapabilities = setOf("cap.storage"),
                optionalCapabilities = setOf("cap.focus_quiet"),
                grantedCapabilities = setOf("cap.storage"),
                deniedCapabilities = setOf("cap.focus_quiet"),
                active = true,
            ),
        )

        // Denied optional capability fails closed.
        assertFalse(host.hasCapability("io.example.jsdemo", "cap.focus_quiet"))
        val deniedJson = host.invoke(
            call = PluginCapabilityCall("io.example.jsdemo", versionCode = 1, generation = 1L),
            capId = "cap.focus_quiet",
            method = "set",
            argsJson = """{"untilMs":9999999999999}""",
        )
        assertTrue(""""ok":false""" in deniedJson, deniedJson)

        // Undeclared host-reserved capability fails closed.
        val reservedJson = host.invoke(
            call = PluginCapabilityCall("io.example.jsdemo", versionCode = 1, generation = 1L),
            capId = "host.credentials",
            method = "get",
            argsJson = "{}",
        )
        assertTrue(""""ok":false""" in reservedJson, reservedJson)
        assertTrue("capability_reserved" in reservedJson, reservedJson)

        // Unimplemented Harmony capability fails closed.
        val unimplJson = host.invoke(
            call = PluginCapabilityCall("io.example.jsdemo", versionCode = 1, generation = 1L),
            capId = "cap.clipboard",
            method = "write",
            argsJson = """{"text":"hi"}""",
        )
        assertTrue(""""ok":false""" in unimplJson, unimplJson)

        // Declared and granted capability works.
        assertTrue(host.hasCapability("io.example.jsdemo", "cap.storage"))
        val writeJson = host.invoke(
            call = PluginCapabilityCall("io.example.jsdemo", versionCode = 1, generation = 1L),
            capId = "cap.storage",
            method = "set",
            argsJson = """{"key":"greeting","value":"hello"}""",
        )
        assertTrue(""""ok":true""" in writeJson, writeJson)
    }

    @Test
    fun consentPersistenceGrantAndRevokeSurviveNewInstances() {
        val backing = MemoryKeyValueStore()
        val env = HarmonyPluginPolicy.hostEnvironment(hostVersionCode = 200, appGalleryChannel = false)
        val manifest = jsRecord(
            requiredCaps = listOf("cap.reminder"),
            optionalCaps = listOf("cap.focus_quiet"),
        ).manifest

        val writer = HarmonyPluginConsentStore(backing)
        assertFailsWith<IllegalArgumentException> {
            // Missing required user-consent capability must fail.
            writer.saveGrant(env, manifest, granted = emptyList(), denied = emptyList())
        }
        writer.saveGrant(
            env = env,
            manifest = manifest,
            granted = listOf("cap.reminder", "cap.focus_quiet"),
            denied = emptyList(),
            updateSource = "market",
        )

        val reader = HarmonyPluginConsentStore(backing)
        val restored = HarmonyPluginPolicy.applyConsent(
            env,
            jsRecord(requiredCaps = listOf("cap.reminder"), optionalCaps = listOf("cap.focus_quiet")),
            reader.readRaw(manifest.id, manifest.versionCode),
        )
        assertTrue(restored.enabled)
        assertEquals(listOf("cap.reminder", "cap.focus_quiet"), restored.grantedCapabilities)
        assertEquals("market", restored.updateSource)

        // Revoking removes persisted consent and disables the record when required consent is absent.
        reader.revokePlugin(manifest.id)
        assertNull(HarmonyPluginConsentStore(backing).readRaw(manifest.id, manifest.versionCode))
        val afterRevoke = HarmonyPluginPolicy.applyConsent(
            env,
            jsRecord(requiredCaps = listOf("cap.reminder"), optionalCaps = listOf("cap.focus_quiet")),
            HarmonyPluginConsentStore(backing).readRaw(manifest.id, manifest.versionCode),
        )
        assertFalse(afterRevoke.enabled)
        assertTrue(afterRevoke.grantedCapabilities.isEmpty())
    }

    @Test
    fun channelPolicyDisablesJsOnAppGallery() {
        val sideloadEnv = HarmonyPluginPolicy.hostEnvironment(hostVersionCode = 200, appGalleryChannel = false)
        val storeEnv = HarmonyPluginPolicy.hostEnvironment(hostVersionCode = 200, appGalleryChannel = true)
        val manifest = jsRecord().manifest

        assertNull(HarmonyPluginPolicy.unsupportedManifestReason(sideloadEnv, manifest))
        assertTrue(HarmonyPluginPolicy.channelPolicy(appGalleryChannel = false).allowJsPlugins)

        assertNotNull(HarmonyPluginPolicy.unsupportedManifestReason(storeEnv, manifest))
        assertFalse(HarmonyPluginPolicy.channelPolicy(appGalleryChannel = true).allowJsPlugins)
    }

    @Test
    fun cooperativeBudgetTimeoutTerminatesAndTripsCircuitBreaker() = runTest {
        var closedCount = 0
        val engine = object : PluginJsEngine {
            override val name = "fake-jsvm"
            override val version = "1"
            override fun createInstance(
                meta: PluginJsMeta,
                limits: PluginJsLimits,
                bridge: PluginJsHostBridge,
            ): PluginJsSandboxInstance = object : PluginJsSandboxInstance {
                override suspend fun evaluateModule(source: String, entryName: String, cachedBytecode: ByteArray?): ByteArray? = null
                override suspend fun openPage(pageId: String, sessionId: String) = Unit
                override suspend fun render(sessionId: String): String {
                    delay(500L)
                    return """{"type":"Text","text":"late"}"""
                }
                override suspend fun onAction(sessionId: String, seq: Long, actionId: String, value: String?, userGesture: Boolean): String? = null
                override suspend fun onBack(sessionId: String): Boolean = false
                override suspend fun onLifecycle(sessionId: String, event: String) = Unit
                override suspend fun executeTool(name: String, argsJson: String): String = ""
                override suspend fun onReminderElapsed(endsAtMs: Long) = Unit
                override fun memoryUsageBytes(): Long = 1024L
                override fun close() {
                    closedCount++
                }
            }
        }
        val runtime = PluginJsRuntime(
            engine = engine,
            limits = PluginJsLimits(uiTimeoutMs = 40L, maxConsecutiveTimeouts = 2),
            policy = HarmonyPluginPolicy.channelPolicy(appGalleryChannel = false),
        )
        val record = jsRecord()
        val bridge = object : PluginJsHostBridge {
            override fun hasCapability(capId: String): Boolean = false
            override suspend fun invoke(capId: String, method: String, argsJson: String, inUserGesture: Boolean): String = ""
            override fun onInvalidate(sessionId: String, appliedSeq: Long) = Unit
        }
        runtime.loadPlugin(record, "export function render() { return '{}'; }", "a".repeat(64)) { bridge }
        assertNotNull(runtime.activeGeneration(record.id))

        val session = runtime.openPageSession(record.id, "home", onTreeJson = {})
        assertFailsWith<PluginJsTimeoutException> { session.start() }
        assertNotNull(runtime.activeGeneration(record.id))

        val session2 = runtime.openPageSession(record.id, "home", onTreeJson = {})
        assertFailsWith<PluginJsTimeoutException> { session2.start() }
        // Circuit breaker trips and closes the sandbox instance.
        assertNull(runtime.activeGeneration(record.id))
        assertEquals(1, closedCount)
    }

    @Test
    fun lockdownPolicyAndTranspilerBlockDynamicCodeAndInjectBudgetTicks() {
        val lockdown = HarmonyJsvmPolicy.LOCKDOWN_BOOTSTRAP_JS
        for (symbol in HarmonyJsvmPolicy.LOCKED_GLOBALS) {
            assertTrue("'$symbol'" in lockdown, "Missing lockdown for $symbol")
        }
        val transpiled = PluginJsTranspiler.moduleScript("export function run() { try { while (true) {} } catch (e) {} }")
        assertTrue(PluginJsTranspiler.TICK_FN in transpiled)
        assertTrue(PluginJsTranspiler.IS_FATAL_FN in transpiled)
        assertFailsWith<PluginJsFaultException> {
            PluginJsTranspiler.moduleScript("export function bad() { return eval('1+1'); }")
        }
    }

    @Test
    fun disableUninstallAndDetachDisposeSandboxAndInvalidateLifecycle() = runTest {
        val closedIds = mutableListOf<String>()
        val engine = object : PluginJsEngine {
            override val name = "fake-jsvm"
            override val version = "1"
            override fun createInstance(
                meta: PluginJsMeta,
                limits: PluginJsLimits,
                bridge: PluginJsHostBridge,
            ): PluginJsSandboxInstance = object : PluginJsSandboxInstance {
                override suspend fun evaluateModule(source: String, entryName: String, cachedBytecode: ByteArray?): ByteArray? = null
                override suspend fun openPage(pageId: String, sessionId: String) = Unit
                override suspend fun render(sessionId: String): String = """{"type":"Text","text":"ok"}"""
                override suspend fun onAction(sessionId: String, seq: Long, actionId: String, value: String?, userGesture: Boolean): String? = null
                override suspend fun onBack(sessionId: String): Boolean = false
                override suspend fun onLifecycle(sessionId: String, event: String) = Unit
                override suspend fun executeTool(name: String, argsJson: String): String = ""
                override suspend fun onReminderElapsed(endsAtMs: Long) = Unit
                override fun memoryUsageBytes(): Long = 512L
                override fun close() {
                    closedIds += meta.pluginId
                }
            }
        }
        val runtime = PluginJsRuntime(engine = engine, policy = HarmonyPluginPolicy.channelPolicy(false))
        val lifecycle = HarmonyPluginLifecycle()
        val store = MemoryKeyValueStore()
        val capHost = PluginSharedCapabilityHost(
            PluginPlatformDelegates(
                platform = PluginPlatform.HARMONYOS,
                hostVersion = 200,
                keyValueFactory = { store },
                secureStoreFactory = { MemoryKeyValueStore() },
            ),
        )
        val record = jsRecord(requiredCaps = listOf("cap.storage"), grantedCaps = listOf("cap.storage"))
        val startEpoch = requireNotNull(lifecycle.activeEpoch(record.id))
        val gen = runtime.loadPlugin(record, "export function render() { return '{}'; }", "b".repeat(64)) {
            object : PluginJsHostBridge {
                override fun hasCapability(capId: String): Boolean = false
                override suspend fun invoke(capId: String, method: String, argsJson: String, inUserGesture: Boolean): String = ""
                override fun onInvalidate(sessionId: String, appliedSeq: Long) = Unit
            }
        }
        assertTrue(lifecycle.registerIfCurrent(record.id, startEpoch) {
            capHost.registerPlugin(
                PluginCapabilityGrant(
                    pluginId = record.id,
                    versionCode = 1,
                    generation = gen,
                    requiredCapabilities = setOf("cap.storage"),
                    optionalCapabilities = emptySet(),
                    grantedCapabilities = setOf("cap.storage"),
                    deniedCapabilities = emptySet(),
                    active = true,
                ),
            )
        })
        capHost.invoke(
            PluginCapabilityCall(record.id, versionCode = 1, generation = gen),
            "cap.storage",
            "set",
            """{"key":"k","value":"v"}""",
        )

        // Disable retires sandbox, invalidates epoch, and preserves storage.
        lifecycle.invalidate(record.id)
        runtime.retirePlugin(record.id, uninstall = false)
        capHost.revokePlugin(record.id, uninstall = false)
        assertNull(runtime.activeGeneration(record.id))
        assertNull(lifecycle.activeEpoch(record.id))
        assertEquals(listOf(record.id), closedIds)
        assertFalse(lifecycle.registerIfCurrent(record.id, startEpoch) {})
        assertTrue(store.keys().isNotEmpty())

        // Uninstall clears plugin storage.
        capHost.revokePlugin(record.id, uninstall = true)
        assertTrue(store.keys().isEmpty())

        // Account switch bumps epoch but preserves disabled fence until explicitly re-validated.
        val acctLifecycle = HarmonyPluginLifecycle()
        acctLifecycle.invalidate("io.example.jsdemo")
        assertNull(acctLifecycle.activeEpoch("io.example.jsdemo"))
        acctLifecycle.resetForAccountChange()
        assertNull(acctLifecycle.activeEpoch("io.example.jsdemo"))

        // Detach permanently prevents further registrations.
        lifecycle.dispose()
        lifecycle.enable(record.id)
        assertNull(lifecycle.activeEpoch(record.id))
    }

    @Test
    fun supportedApiZeroAcceptsJsPackagesAndRejectsDexPackages() {
        val script = "export function render() { return JSON.stringify({type:'Text',text:'hi'}); }".encodeToByteArray()
        val jsFiles = signPackage(
            manifestJson = """
                {
                  "manifestVersion": 1,
                  "id": "io.example.jsdemo",
                  "name": "JS 演示",
                  "version": "1.0.0",
                  "versionCode": 1,
                  "type": "js",
                  "pubkey": "__PUBKEY__",
                  "js": {
                    "runtime": "js-v1",
                    "entry": "plugin.mjs",
                    "pages": [{"id": "home", "title": "主页"}]
                  },
                  "files": [{"path": "plugin.mjs", "sha256": "${sha256Hex(script)}", "size": ${script.size}}]
                }
            """.trimIndent(),
            extraEntries = mapOf("plugin.mjs" to script),
        )
        val inspectedJs = inspectPluginPackage(jsFiles.keys.toList(), supportedApi = 0, readerOf(jsFiles))
        assertEquals("js", inspectedJs.runtime.type)
        assertEquals(SUPPORTED_JS_RUNTIME, inspectedJs.runtime.jsRuntime)

        val apk = byteArrayOf(1, 2, 3, 4)
        val dexFiles = signPackage(
            manifestJson = """
                {
                  "manifestVersion": 1,
                  "id": "io.example.dexdemo",
                  "name": "DEX 演示",
                  "version": "1.0.0",
                  "versionCode": 1,
                  "type": "dex",
                  "apiVersion": 3,
                  "pubkey": "__PUBKEY__",
                  "dex": {
                    "apk": "plugin.apk",
                    "entryClass": "io.example.Entry",
                    "pages": [{"id": "home", "title": "主页"}]
                  },
                  "files": [{"path": "plugin.apk", "sha256": "${sha256Hex(apk)}", "size": ${apk.size}}]
                }
            """.trimIndent(),
            extraEntries = mapOf("plugin.apk" to apk),
        )
        assertFailsWith<IllegalArgumentException> {
            inspectPluginPackage(dexFiles.keys.toList(), supportedApi = 0, readerOf(dexFiles))
        }
    }

    @Test
    fun uiNodeWireCodecCompilesAndDecodesInHarmonyTests() {
        val node = UiNodeWireCodec.decodeFromString(
            """{"type":"Text","text":"Harmony JS UI"}""",
            strict = false,
        )
        assertNotNull(node)
    }

    @Test
    fun reconcileInactiveRetainsAuthorizedEnabledJsOwnersAndSlots() {
        val env = HarmonyPluginPolicy.hostEnvironment(hostVersionCode = 200, appGalleryChannel = false)
        val slotStore = MemoryKeyValueStore()
        val slots = HarmonyPluginReminderSlots(slotStore)
        val consentBacking = MemoryKeyValueStore()
        val consents = HarmonyPluginConsentStore(consentBacking)

        val enabledJs = jsRecord(
            id = "io.example.jsenabled",
            versionCode = 1,
            enabled = true,
            requiredCaps = listOf("cap.reminder"),
            grantedCaps = listOf("cap.reminder"),
        )
        consents.saveGrant(env, enabledJs.manifest, granted = listOf("cap.reminder"), denied = emptyList())
        val enabledSlot = slots.allocate(enabledJs.id)

        val missingConsentJs = jsRecord(
            id = "io.example.jsnoconsent",
            versionCode = 1,
            enabled = true,
            requiredCaps = listOf("cap.reminder"),
        )
        val missingConsentSlot = slots.allocate(missingConsentJs.id)

        val disabledJs = jsRecord(
            id = "io.example.jsdisabled",
            versionCode = 1,
            enabled = false,
        )
        slots.allocate(disabledJs.id)

        val (retainedIds, retainedSlots) = HarmonyPluginPolicy.retainedOwnersAndSlots(
            env = env,
            bindingIds = setOf("io.example.binding"),
            bindingSlots = setOf(0x500001),
            installedRecords = listOf(enabledJs, missingConsentJs, disabledJs),
            reminderSlots = slots,
            consentRaw = consents::readRaw,
        )
        assertEquals(setOf("io.example.binding", enabledJs.id), retainedIds)
        assertEquals(setOf(0x500001, enabledSlot), retainedSlots)
        assertFalse(missingConsentJs.id in retainedIds)
        assertFalse(missingConsentSlot in retainedSlots)
        assertFalse(disabledJs.id in retainedIds)
    }

    @Test
    fun reminderSlotsAvoidHashCollisionsAndPersistAcrossInstances() {
        val backing = MemoryKeyValueStore()
        val slots = HarmonyPluginReminderSlots(backing)
        val firstId = "io.example.p10000"
        val secondId = "io.example.p24641"
        val firstSlot = slots.allocate(firstId)
        val secondSlot = slots.allocate(secondId)
        assertTrue(firstSlot in 0x500000..0x5fffff)
        assertTrue(secondSlot in 0x500000..0x5fffff)
        assertTrue(firstSlot != secondSlot, "Colliding plugin IDs must get unique reminder slots")

        val reloaded = HarmonyPluginReminderSlots(backing)
        assertEquals(firstSlot, reloaded.slotOf(firstId))
        assertEquals(secondSlot, reloaded.slotOf(secondId))

        reloaded.release(firstId)
        assertNull(reloaded.slotOf(firstId))
        assertEquals(secondSlot, reloaded.slotOf(secondId))
    }

    @Test
    fun reminderParserEnforcesFutureDeadlineOnlyForNext() {
        val nowMs = 1_000_000L
        val elapsedJson = """{"deadlineMs":900000,"title":"Done","text":"Elapsed"}"""
        val futureJson = """{"deadlineMs":1200000,"title":"Soon","text":"Upcoming"}"""

        assertNull(HarmonyPluginPolicy.parseReminderPayload(elapsedJson, nowMs, requireFuture = true))
        val next = assertNotNull(HarmonyPluginPolicy.parseReminderPayload(futureJson, nowMs, requireFuture = true))
        assertEquals(1_200_000L, next.deadlineMs)

        val completed = assertNotNull(HarmonyPluginPolicy.parseReminderPayload(elapsedJson, nowMs, requireFuture = false))
        assertEquals(900_000L, completed.deadlineMs)
        assertEquals("Done", completed.title)
        assertEquals("Elapsed", completed.text)
    }

    @Test
    fun ownerTrackerRetiresOnRecoveryToDifferentOwnerOnly() {
        var retireCalls = 0
        val tracker = HarmonyPluginOwnerTracker { retireCalls++ }

        tracker.onOwnerObserved("acct-1", isUnavailable = false)
        assertEquals(0, retireCalls)

        // Vault unavailable snapshot must not disturb tracking.
        tracker.onOwnerObserved(null, isUnavailable = true)
        assertEquals(0, retireCalls)

        // Same-owner recovery is non-destructive.
        tracker.onOwnerObserved("acct-1", isUnavailable = false)
        assertEquals(0, retireCalls)

        // Recovery to a different owner (e.g. removed account -> null) must retire plugins.
        tracker.onOwnerObserved(null, isUnavailable = false)
        assertEquals(1, retireCalls)

        // Explicit owner change records new owner and retires immediately.
        tracker.onExplicitOwnerChanged("acct-2")
        assertEquals(2, retireCalls)
        tracker.onOwnerObserved("acct-2", isUnavailable = false)
        assertEquals(2, retireCalls)
    }

    @Test
    fun activeEpochRecordsFirstTimeIdSoAccountSwitchFencesInFlightLoad() {
        val lifecycle = HarmonyPluginLifecycle()
        val captured = assertNotNull(lifecycle.activeEpoch("io.example.firstload"))
        lifecycle.resetForAccountChange()
        assertFalse(lifecycle.registerIfCurrent("io.example.firstload", captured) {})
    }
}
