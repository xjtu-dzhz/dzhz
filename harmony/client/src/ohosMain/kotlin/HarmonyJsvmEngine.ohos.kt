@file:OptIn(
    kotlinx.cinterop.ExperimentalForeignApi::class,
    kotlinx.coroutines.DelicateCoroutinesApi::class,
    kotlinx.coroutines.ExperimentalCoroutinesApi::class,
    kotlin.concurrent.atomics.ExperimentalAtomicApi::class,
)

package com.xjtu.toolbox.harmony

import com.xjtu.toolbox.harmony.jsvm.*
import com.xjtu.toolbox.platform.synchronizedBlock
import com.xjtu.toolbox.plugin.PluginJsEngine
import com.xjtu.toolbox.plugin.PluginJsFaultException
import com.xjtu.toolbox.plugin.PluginJsHostBridge
import com.xjtu.toolbox.plugin.PluginJsLimits
import com.xjtu.toolbox.plugin.PluginJsMeta
import com.xjtu.toolbox.plugin.PluginJsSandboxInstance
import com.xjtu.toolbox.plugin.PluginJsTimeoutException
import com.xjtu.toolbox.plugin.PluginJsTranspiler
import kotlinx.cinterop.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CloseableCoroutineDispatcher
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.newSingleThreadContext
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import platform.posix.size_tVar
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.time.Clock
import kotlin.time.TimeSource

/**
 * Result of running a single script evaluation inside [HarmonyJsvmEngine].
 */
internal data class HarmonyJsvmResult(
    val verdict: HarmonyJsvmPolicy.EvalVerdict,
    val value: String = "",
    val statusCode: Int = 0,
    val heap: HarmonyJsvmPolicy.HeapSnapshot? = null,
)

/**
 * Optional future native termination hook.
 *
 * DevEco SDK 6.1.1.125 (API 24) does not declare `OH_JSVM_TerminateExecution` in
 * `ark_runtime/jsvm.h` or export it from `libjsvm.so`. Callers may inject a hook
 * when targeting a future runtime that exposes hard preemption.
 */
internal fun interface HarmonyJsvmTerminator {
    fun requestTermination()
}

/**
 * Official HarmonyOS JSVM implementation of [PluginJsEngine].
 *
 * Each plugin instance gets an isolated `JSVM_VM` + `JSVM_Env` confined to a dedicated OS thread
 * (`newSingleThreadContext`), immediately executes [HarmonyJsvmPolicy.LOCKDOWN_BOOTSTRAP_JS] to
 * disable `eval`/`Function`/`WebAssembly`, registers non-writable/non-configurable host bridge
 * callbacks (`__host_has_capability`, `__host_invalidate`, `__dzhz_tick`, `__dzhz_is_fatal`),
 * executes async host calls off-thread returning Promises flushed via microtask checkpoints, and
 * deterministically frees all `JSVM_Ref`s, env/vm handles, C callback slots, and `StableRef`s on
 * [close].
 */
internal class HarmonyJsvmPluginJsEngine(
    private val terminator: HarmonyJsvmTerminator? = null,
) : PluginJsEngine {
    override val name: String = "harmony-jsvm"
    override val version: String = "jsvm-1"

    override fun createInstance(
        meta: PluginJsMeta,
        limits: PluginJsLimits,
        bridge: PluginJsHostBridge,
    ): PluginJsSandboxInstance = HarmonyJsvmSandboxInstance(meta, limits, bridge, terminator)
}

private class HarmonyJsvmHostFnBox(
    val invoke: (env: COpaquePointer, cbInfo: COpaquePointer) -> COpaquePointer?,
)

private val jsvmHostCallback = staticCFunction {
    env: COpaquePointer?,
    cbInfo: COpaquePointer?,
    userData: COpaquePointer?,
    ->
    try {
        if (env == null || cbInfo == null || userData == null) null
        else userData.asStableRef<HarmonyJsvmHostFnBox>().get().invoke(env, cbInfo)
    } catch (_: Throwable) {
        // Never allow a Kotlin exception to cross a C ABI boundary.
        null
    }
}

private data class HarmonyJsCallOutcome(
    val ok: Boolean,
    val payload: String,
    val kind: String,
)

private class HarmonyJsvmSandboxInstance(
    meta: PluginJsMeta,
    private val limits: PluginJsLimits,
    private val bridge: PluginJsHostBridge,
    private val terminator: HarmonyJsvmTerminator?,
) : PluginJsSandboxInstance {
    private val instanceId = NEXT_INSTANCE_ID.addAndFetch(1L)
    private val jsDispatcher: CloseableCoroutineDispatcher =
        newSingleThreadContext("dzhz-jsvm-${meta.pluginId}-$instanceId")
    private val jsScope = CoroutineScope(SupervisorJob() + jsDispatcher)
    private val bridgeScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val stateLock = Any()
    private val pendingCalls = mutableMapOf<Long, PendingCall>()
    private var nextCallId: Long = 1L
    private val trackedMemoryBytes = AtomicLong(0L)
    private val lastHeapBytes = AtomicLong(0L)

    private val jsvmLimits = buildJsvmLimits(limits)
    private val lifecycle = HarmonyJsvmPolicy.LifecycleTracker()
    private val hostRefs = mutableListOf<StableRef<HarmonyJsvmHostFnBox>>()
    private val hostSlots = mutableListOf<COpaquePointer>()

    private var vm: COpaquePointer? = null
    private var vmScope: COpaquePointer? = null
    private var env: COpaquePointer? = null
    private var envScope: COpaquePointer? = null
    private var awaitCallRef: COpaquePointer? = null
    private var resolveInvokeRef: COpaquePointer? = null
    private var currentCall: ActiveCallState? = null

    @Volatile private var closed: Boolean = false
    @Volatile private var released: Boolean = false

    private val ready: CompletableDeferred<Unit> = CompletableDeferred()

    private class ActiveCallState(
        val callId: Long?,
        val deadlineMs: Long,
        @Volatile var userGesture: Boolean,
    ) {
        @Volatile var cancelled: Boolean = false
        @Volatile private var succeeded: Boolean = false
        var ticks: Long = 0L

        fun expired(): Boolean = cancelled || nowMs() >= deadlineMs

        fun finish(ok: Boolean) {
            userGesture = false
            if (ok && !expired()) succeeded = true else cancelled = true
        }

        fun canDeliver(): Boolean = !cancelled && (succeeded || !expired())

        fun continuation(timeoutMs: Long): ActiveCallState? = when {
            !canDeliver() -> null
            succeeded -> ActiveCallState(null, nowMs() + timeoutMs, userGesture = false)
            else -> this
        }
    }

    private class PendingCall(
        val state: ActiveCallState,
        val result: CompletableDeferred<HarmonyJsCallOutcome>,
    )

    init {
        val metaJson = buildJsonObject {
            put("pluginId", meta.pluginId)
            put("versionCode", meta.versionCode)
            put("hostVersionCode", meta.hostVersionCode)
            put("platform", meta.platform)
            put("isDarkTheme", meta.isDarkTheme)
            put("primaryColor", meta.primaryColor)
        }.toString()
        val initJob = jsScope.launch {
            if (closed) {
                if (!ready.isCompleted) ready.completeExceptionally(PluginJsFaultException("plugin_closed"))
                return@launch
            }
            try {
                trackBytes(metaJson.encodeToByteArray().size.toLong() + BOOTSTRAP_FACTORY_JS.encodeToByteArray().size.toLong())
                initializeOnThread(metaJson)
                ready.complete(Unit)
            } catch (e: Throwable) {
                cleanupOnThread()
                ready.completeExceptionally(e)
            }
        }
        initJob.invokeOnCompletion { err ->
            if (err != null && !ready.isCompleted) {
                ready.completeExceptionally(err)
            }
        }
    }

    private fun buildJsvmLimits(pluginLimits: PluginJsLimits): HarmonyJsvmPolicy.Limits {
        val maxOld = pluginLimits.maxHeapBytes.coerceIn(
            HarmonyJsvmPolicy.DEFAULT_INIT_OLD_GEN_BYTES,
            HarmonyJsvmPolicy.HARD_MAX_HEAP_BYTES,
        )
        val maxYoung = (maxOld / 8L).coerceIn(
            HarmonyJsvmPolicy.DEFAULT_INIT_YOUNG_GEN_BYTES,
            HarmonyJsvmPolicy.DEFAULT_MAX_YOUNG_GEN_BYTES.coerceAtMost(maxOld),
        )
        val initOld = HarmonyJsvmPolicy.DEFAULT_INIT_OLD_GEN_BYTES.coerceAtMost(maxOld)
        val initYoung = HarmonyJsvmPolicy.DEFAULT_INIT_YOUNG_GEN_BYTES.coerceAtMost(maxYoung)
        val timeout = pluginLimits.asyncTimeoutMs.coerceIn(1L, HarmonyJsvmPolicy.MAX_TIMEOUT_MS)
        return HarmonyJsvmPolicy.Limits(
            maxOldGenerationBytes = maxOld,
            maxYoungGenerationBytes = maxYoung,
            initialOldGenerationBytes = initOld,
            initialYoungGenerationBytes = initYoung,
            timeoutMs = timeout,
        )
    }

    private fun initializeOnThread(metaJson: String) {
        val initStatus = dzhz_jsvm_init_once()
        check(dzhz_jsvm_is_ok(initStatus) != 0) { "OH_JSVM_Init failed ($initStatus)" }

        memScoped {
            val vmOut = alloc<COpaquePointerVar>()
            val createStatus = dzhz_jsvm_create_vm(
                jsvmLimits.maxOldGenerationBytes.toULong(),
                jsvmLimits.maxYoungGenerationBytes.toULong(),
                jsvmLimits.initialOldGenerationBytes.toULong(),
                jsvmLimits.initialYoungGenerationBytes.toULong(),
                vmOut.ptr,
            )
            check(dzhz_jsvm_is_ok(createStatus) != 0 && vmOut.value != null) {
                "OH_JSVM_CreateVM failed ($createStatus)"
            }
            val createdVm = vmOut.value!!
            vm = createdVm

            val vmScopeOut = alloc<COpaquePointerVar>()
            val vmScopeStatus = dzhz_jsvm_open_vm_scope(createdVm, vmScopeOut.ptr)
            check(dzhz_jsvm_is_ok(vmScopeStatus) != 0 && vmScopeOut.value != null) {
                "OH_JSVM_OpenVMScope failed ($vmScopeStatus)"
            }
            vmScope = vmScopeOut.value

            val envOut = alloc<COpaquePointerVar>()
            val envStatus = dzhz_jsvm_create_env(createdVm, envOut.ptr)
            check(dzhz_jsvm_is_ok(envStatus) != 0 && envOut.value != null) {
                "OH_JSVM_CreateEnv failed ($envStatus)"
            }
            val createdEnv = envOut.value!!
            env = createdEnv

            val envScopeOut = alloc<COpaquePointerVar>()
            val envScopeStatus = dzhz_jsvm_open_env_scope(createdEnv, envScopeOut.ptr)
            check(dzhz_jsvm_is_ok(envScopeStatus) != 0 && envScopeOut.value != null) {
                "OH_JSVM_OpenEnvScope failed ($envScopeStatus)"
            }
            envScope = envScopeOut.value

            withHandleScope(createdEnv) {
                // Lock down dynamic code generation before any script or bootstrap runs.
                evalScriptValOrThrow(createdEnv, HarmonyJsvmPolicy.LOCKDOWN_BOOTSTRAP_JS)
                registerGlobalHostFunctions(createdEnv)
                installBootstrapHandles(createdEnv, metaJson)
            }
            flushMicrotasks(createdVm)
        }
    }

    private fun registerGlobalHostFunctions(activeEnv: COpaquePointer) {
        defineReadonlyGlobalFn(activeEnv, "__host_has_capability") { e, cbInfo ->
            if (!checkAliveAndDeadline(e)) return@defineReadonlyGlobalFn null
            val capId = readCallbackString(e, cbInfo, 0)
            jsBool(e, bridge.hasCapability(capId))
        }
        defineReadonlyGlobalFn(activeEnv, "__host_invalidate") { e, cbInfo ->
            if (!checkAliveAndDeadline(e)) return@defineReadonlyGlobalFn null
            val sessionId = readCallbackString(e, cbInfo, 0)
            val appliedSeq = readCallbackDouble(e, cbInfo, 1).toLong()
            bridge.onInvalidate(sessionId, appliedSeq)
            jsUndefined(e)
        }
        defineReadonlyGlobalFn(activeEnv, PluginJsTranspiler.TICK_FN) { e, _ ->
            val call = currentCall
            if (call == null || ++call.ticks > MAX_TICKS_PER_CALL) {
                terminator?.requestTermination()
                throwFatal(e, "timeout")
                // Never call throwing helpers after setting a pending JS exception.
                return@defineReadonlyGlobalFn null
            }
            if ((call.ticks and TICK_DEADLINE_MASK) == 0L || closed || call.cancelled) {
                if (!checkAliveAndDeadline(e)) return@defineReadonlyGlobalFn null
            }
            jsUndefined(e)
        }
        defineReadonlyGlobalFn(activeEnv, PluginJsTranspiler.IS_FATAL_FN) { e, cbInfo ->
            val arg0 = readCallbackArg(e, cbInfo, 0)
            val fatal = arg0 != null && dzhz_jsvm_is_fatal_prop(e, arg0, FATAL_FLAG_PROP) != 0
            jsBool(e, fatal)
        }
    }

    private fun installBootstrapHandles(activeEnv: COpaquePointer, metaJson: String) {
        val invokeAsyncFn = createHostFn(activeEnv, "__dzhz_invoke_async") { e, cbInfo ->
            if (!checkAliveAndDeadline(e)) return@createHostFn null
            val owner = currentCall ?: return@createHostFn jsUndefined(e)
            val reqId = readCallbackDouble(e, cbInfo, 0).toLong()
            val capId = readCallbackString(e, cbInfo, 1)
            val method = readCallbackString(e, cbInfo, 2)
            val argsJson = readCallbackString(e, cbInfo, 3, defaultValue = "{}")
            launchHostInvoke(owner, owner.userGesture, reqId, capId, method, argsJson)
            jsUndefined(e)
        }
        val callDoneFn = createHostFn(activeEnv, "__dzhz_call_done") { e, cbInfo ->
            val callId = readCallbackDouble(e, cbInfo, 0).toLong()
            val ok = readCallbackBool(e, cbInfo, 1)
            val payload = readCallbackString(e, cbInfo, 2)
            val kind = readCallbackString(e, cbInfo, 3, defaultValue = "value")
            completeCall(callId, HarmonyJsCallOutcome(ok = ok, payload = payload, kind = kind))
            jsUndefined(e)
        }
        val metaVal = jsonParseOrThrow(activeEnv, metaJson)
        val factoryVal = evalScriptValOrThrow(activeEnv, BOOTSTRAP_FACTORY_JS)
            ?: throw PluginJsFaultException("jsvm_bootstrap_null")
        val handlesVal = callFnOrThrow(activeEnv, factoryVal, arrayOf(invokeAsyncFn, callDoneFn, metaVal), "bootstrap")
        val awaitFn = getNamedPropOrThrow(activeEnv, handlesVal, "awaitCall")
        val resolveFn = getNamedPropOrThrow(activeEnv, handlesVal, "resolveInvoke")
        awaitCallRef = createRefOrThrow(activeEnv, awaitFn)
        resolveInvokeRef = createRefOrThrow(activeEnv, resolveFn)
    }

    private fun launchHostInvoke(
        owner: ActiveCallState,
        inUserGesture: Boolean,
        reqId: Long,
        capId: String,
        method: String,
        argsJson: String,
    ) {
        if (closed) return
        bridgeScope.launch {
            val (ok, payload) = try {
                if (!owner.canDeliver()) false to "timeout"
                else true to bridge.invoke(capId, method, argsJson, inUserGesture)
            } catch (cancel: CancellationException) {
                if (closed) throw cancel
                false to "invoke_cancelled"
            } catch (t: Throwable) {
                false to (t.message ?: "invoke_failed")
            }
            if (closed) return@launch
            jsScope.launch {
                if (closed || released) return@launch
                val activeEnv = env ?: return@launch
                val activeVm = vm ?: return@launch
                val resolveRef = resolveInvokeRef ?: return@launch
                val continuation = owner.continuation(limits.asyncTimeoutMs)
                val expired = continuation == null
                if (expired) {
                    owner.callId?.let {
                        completeCall(it, HarmonyJsCallOutcome(ok = false, payload = "timeout", kind = "error"))
                    }
                }
                val previous = currentCall
                currentCall = continuation
                try {
                    runCatching {
                        withHandleScope(activeEnv) {
                            val fn = getRefValueOrThrow(activeEnv, resolveRef)
                            val okVal = if (expired) jsUndefined(activeEnv) else jsBool(activeEnv, ok)
                            val payloadVal = jsString(activeEnv, if (expired) "" else payload)
                            callFnOrThrow(
                                activeEnv,
                                fn,
                                arrayOf(jsDouble(activeEnv, reqId.toDouble()), okVal, payloadVal),
                                "resolveInvoke",
                            )
                        }
                        flushMicrotasks(activeVm)
                    }
                } finally {
                    currentCall = previous
                }
            }
        }
    }

    private fun defineReadonlyGlobalFn(
        activeEnv: COpaquePointer,
        name: String,
        invoke: (env: COpaquePointer, cbInfo: COpaquePointer) -> COpaquePointer?,
    ) {
        val fn = createHostFn(activeEnv, name, invoke)
        val status = dzhz_jsvm_define_readonly_global(activeEnv, name, fn)
        check(dzhz_jsvm_is_ok(status) != 0) { "Failed to define global $name ($status)" }
    }

    private fun createHostFn(
        activeEnv: COpaquePointer,
        name: String,
        invoke: (env: COpaquePointer, cbInfo: COpaquePointer) -> COpaquePointer?,
    ): COpaquePointer {
        val ref = StableRef.create(HarmonyJsvmHostFnBox(invoke))
        return memScoped {
            val fnOut = alloc<COpaquePointerVar>()
            val slotOut = alloc<COpaquePointerVar>()
            val status = dzhz_jsvm_create_host_fn(
                activeEnv,
                name,
                jsvmHostCallback,
                ref.asCPointer(),
                fnOut.ptr,
                slotOut.ptr,
            )
            if (dzhz_jsvm_is_ok(status) == 0 || fnOut.value == null || slotOut.value == null) {
                ref.dispose()
                throw PluginJsFaultException("jsvm_create_host_fn_failed:$name:$status")
            }
            hostRefs += ref
            hostSlots += slotOut.value!!
            fnOut.value!!
        }
    }

    private fun checkAliveAndDeadline(activeEnv: COpaquePointer): Boolean {
        val reason = when {
            closed -> "plugin_closed"
            currentCall?.expired() != false -> "timeout"
            else -> return true
        }
        terminator?.requestTermination()
        throwFatal(activeEnv, reason)
        return false
    }

    private fun throwFatal(activeEnv: COpaquePointer, reason: String) {
        val status = dzhz_jsvm_throw_fatal(activeEnv, reason, FATAL_FLAG_PROP)
        if (dzhz_jsvm_is_ok(status) == 0) {
            // Fall through; caller returns undefined and JS stops on next check.
        }
    }

    private fun completeCall(callId: Long, outcome: HarmonyJsCallOutcome) {
        val pending = synchronizedBlock(stateLock) { pendingCalls.remove(callId) } ?: return
        pending.state.finish(outcome.ok)
        pending.result.complete(outcome)
    }

    private fun failAllPending(reason: String) {
        val snapshot = synchronizedBlock(stateLock) {
            pendingCalls.values.toList().also { pendingCalls.clear() }
        }
        val err = PluginJsFaultException(reason)
        for (pending in snapshot) {
            pending.state.finish(false)
            pending.result.completeExceptionally(err)
        }
    }

    private suspend fun awaitReady() {
        if (closed) throw PluginJsFaultException("plugin_closed")
        ready.await()
    }

    private suspend fun invokeExport(
        fnName: String,
        argsJson: String,
        timeoutMs: Long,
        userGesture: Boolean = false,
    ): HarmonyJsCallOutcome {
        awaitReady()
        if (closed) throw PluginJsFaultException("plugin_closed")

        val deferred = CompletableDeferred<HarmonyJsCallOutcome>()
        val (callId, call) = synchronizedBlock(stateLock) {
            val id = nextCallId++
            val state = ActiveCallState(id, nowMs() + timeoutMs, userGesture)
            pendingCalls[id] = PendingCall(state, deferred)
            id to state
        }
        val argBytes = argsJson.encodeToByteArray().size.toLong()
        trackBytes(argBytes)

        jsScope.launch {
            if (closed || released) {
                completeCall(callId, HarmonyJsCallOutcome(ok = false, payload = "plugin_closed", kind = "error"))
                return@launch
            }
            val activeEnv = env
            val activeVm = vm
            val awaitRef = awaitCallRef
            if (activeEnv == null || activeVm == null || awaitRef == null) {
                completeCall(callId, HarmonyJsCallOutcome(ok = false, payload = "jsvm_closed", kind = "error"))
                return@launch
            }
            if (call.expired()) {
                completeCall(callId, HarmonyJsCallOutcome(ok = false, payload = "timeout", kind = "error"))
                return@launch
            }
            val previous = currentCall
            currentCall = call
            try {
                checkMemoryPressure(activeVm, activeEnv)
                withHandleScope(activeEnv) {
                    val fn = getRefValueOrThrow(activeEnv, awaitRef)
                    callFnOrThrow(
                        activeEnv,
                        fn,
                        arrayOf(
                            jsDouble(activeEnv, callId.toDouble()),
                            jsString(activeEnv, fnName),
                            jsString(activeEnv, argsJson),
                        ),
                        fnName,
                    )
                }
                flushMicrotasks(activeVm)
                checkMemoryPressure(activeVm, activeEnv)
            } catch (e: Throwable) {
                completeCall(callId, HarmonyJsCallOutcome(ok = false, payload = e.message ?: "js_error", kind = "error"))
            } finally {
                currentCall = previous
            }
        }

        val outcome = try {
            deferred.await()
        } catch (cancel: CancellationException) {
            call.cancelled = true
            throw cancel
        } finally {
            call.userGesture = false
            trackBytes(-argBytes)
            synchronizedBlock(stateLock) { pendingCalls.remove(callId) }
        }
        if (!outcome.ok) {
            if (outcome.payload == "timeout" || outcome.payload.startsWith("js_timeout:")) {
                throw PluginJsTimeoutException(
                    if (outcome.payload.startsWith("js_timeout:")) outcome.payload else "js_timeout:$fnName",
                )
            }
            throw PluginJsFaultException(outcome.payload)
        }
        return outcome
    }

    override suspend fun evaluateModule(
        source: String,
        entryName: String,
        cachedBytecode: ByteArray?,
    ): ByteArray? {
        awaitReady()
        if (closed) throw PluginJsFaultException("plugin_closed")
        val transpiled = PluginJsTranspiler.moduleScript(source)
        val totalBytes = source.encodeToByteArray().size.toLong() + transpiled.encodeToByteArray().size.toLong()
        trackBytes(totalBytes)
        val done = CompletableDeferred<Unit>()
        val call = ActiveCallState(null, nowMs() + limits.asyncTimeoutMs, userGesture = false)

        jsScope.launch {
            if (closed || released) {
                done.completeExceptionally(PluginJsFaultException("plugin_closed"))
                return@launch
            }
            val activeEnv = env
            val activeVm = vm
            if (activeEnv == null || activeVm == null) {
                done.completeExceptionally(PluginJsFaultException("jsvm_closed"))
                return@launch
            }
            if (call.expired()) {
                done.completeExceptionally(PluginJsTimeoutException("js_timeout:evaluateModule"))
                return@launch
            }
            val previous = currentCall
            currentCall = call
            try {
                checkMemoryPressure(activeVm, activeEnv)
                withHandleScope(activeEnv) {
                    val resultVal = evalScriptValOrThrow(activeEnv, transpiled)
                    if (resultVal == null) Unit
                }
                flushMicrotasks(activeVm)
                checkMemoryPressure(activeVm, activeEnv)
                call.finish(true)
                done.complete(Unit)
            } catch (e: PluginJsTimeoutException) {
                call.finish(false)
                done.completeExceptionally(e)
            } catch (e: PluginJsFaultException) {
                call.finish(false)
                done.completeExceptionally(e)
            } catch (e: Throwable) {
                call.finish(false)
                done.completeExceptionally(PluginJsFaultException(e.message ?: "js_eval_failed"))
            } finally {
                currentCall = previous
            }
        }

        try {
            done.await()
        } catch (cancel: CancellationException) {
            call.cancelled = true
            throw cancel
        }
        return null
    }

    override suspend fun openPage(pageId: String, sessionId: String) {
        val argsJson = buildJsonArray {
            add(JsonPrimitive(pageId))
            add(JsonPrimitive(sessionId))
        }.toString()
        invokeExport("openPage", argsJson, limits.uiTimeoutMs).let { }
    }

    override suspend fun render(sessionId: String): String {
        val argsJson = buildJsonArray { add(JsonPrimitive(sessionId)) }.toString()
        return invokeExport("render", argsJson, limits.uiTimeoutMs).payload
    }

    override suspend fun onAction(
        sessionId: String,
        seq: Long,
        actionId: String,
        value: String?,
        userGesture: Boolean,
    ): String? {
        val argsJson = buildJsonArray {
            add(JsonPrimitive(sessionId))
            add(JsonPrimitive(seq))
            add(JsonPrimitive(actionId))
            if (value == null) add(JsonNull) else add(JsonPrimitive(value))
        }.toString()
        val outcome = invokeExport("onAction", argsJson, limits.uiTimeoutMs, userGesture = userGesture)
        return if (outcome.kind == "undefined" || outcome.kind == "null") null else outcome.payload
    }

    override suspend fun onBack(sessionId: String): Boolean {
        val argsJson = buildJsonArray { add(JsonPrimitive(sessionId)) }.toString()
        return invokeExport("onBack", argsJson, limits.uiTimeoutMs).payload == "true"
    }

    override suspend fun onLifecycle(sessionId: String, event: String) {
        val argsJson = buildJsonArray {
            add(JsonPrimitive(sessionId))
            add(JsonPrimitive(event))
        }.toString()
        invokeExport("onLifecycle", argsJson, limits.uiTimeoutMs).let { }
    }

    override suspend fun executeTool(name: String, argsJson: String): String {
        val packed = buildJsonArray {
            add(JsonPrimitive(name))
            add(JsonPrimitive(argsJson))
        }.toString()
        return invokeExport("executeTool", packed, limits.asyncTimeoutMs).payload
    }

    override suspend fun onReminderElapsed(endsAtMs: Long) {
        val argsJson = buildJsonArray { add(JsonPrimitive(endsAtMs)) }.toString()
        invokeExport("onReminderElapsed", argsJson, limits.asyncTimeoutMs).let { }
    }

    override fun memoryUsageBytes(): Long {
        val heap = lastHeapBytes.load()
        return if (heap > 0L) heap else trackedMemoryBytes.load()
    }

    override fun close() {
        if (closed) return
        closed = true
        currentCall?.cancelled = true
        bridgeScope.cancel()
        failAllPending("plugin_closed")
        if (!ready.isCompleted) {
            ready.completeExceptionally(PluginJsFaultException("plugin_closed"))
        }
        // Run VM teardown on the owning OS thread, then close the single-thread dispatcher externally.
        CoroutineScope(Dispatchers.Default).launch {
            try {
                withContext(jsDispatcher) { cleanupOnThread() }
            } catch (_: Throwable) {
                // Best-effort teardown when the isolate was already winding down.
            } finally {
                jsScope.cancel()
                runCatching { jsDispatcher.close() }
            }
        }
    }

    private fun cleanupOnThread() {
        if (released) return
        released = true
        val activeEnv = env
        val activeEnvScope = envScope
        val activeVmScope = vmScope
        val activeVm = vm
        val awaitRef = awaitCallRef
        val resolveRef = resolveInvokeRef
        awaitCallRef = null
        resolveInvokeRef = null
        envScope = null
        env = null
        vmScope = null
        vm = null

        lifecycle.disposeOnce(
            closeEnvScope = {
                if (activeEnv != null) {
                    if (awaitRef != null) dzhz_jsvm_delete_ref(activeEnv, awaitRef).let { }
                    if (resolveRef != null) dzhz_jsvm_delete_ref(activeEnv, resolveRef).let { }
                    if (activeEnvScope != null) dzhz_jsvm_close_env_scope(activeEnv, activeEnvScope).let { }
                }
            },
            destroyEnv = {
                if (activeEnv != null) dzhz_jsvm_destroy_env(activeEnv).let { }
            },
            closeVmScope = {
                if (activeVm != null && activeVmScope != null) {
                    dzhz_jsvm_close_vm_scope(activeVm, activeVmScope).let { }
                }
            },
            destroyVm = {
                if (activeVm != null) dzhz_jsvm_destroy_vm(activeVm).let { }
            },
        )
        // Free native callback structs and Kotlin StableRefs only after destroyEnv completes.
        for (slot in hostSlots) dzhz_jsvm_free_slot(slot)
        hostSlots.clear()
        for (ref in hostRefs) ref.dispose()
        hostRefs.clear()
        trackedMemoryBytes.store(0L)
        lastHeapBytes.store(0L)
    }

    private fun checkMemoryPressure(activeVm: COpaquePointer, activeEnv: COpaquePointer) {
        val snapshot = readHeapSnapshot(activeVm) ?: return
        lastHeapBytes.store(snapshot.totalAccountedBytes)
        when (HarmonyJsvmPolicy.checkMemory(snapshot, jsvmLimits)) {
            HarmonyJsvmPolicy.MemoryVerdict.LIMIT_EXCEEDED -> {
                dzhz_jsvm_notify_pressure(activeEnv, 1).let { }
                throw PluginJsFaultException("memory_limit_exceeded")
            }
            HarmonyJsvmPolicy.MemoryVerdict.PRESSURE -> {
                dzhz_jsvm_notify_pressure(activeEnv, 0).let { }
            }
            HarmonyJsvmPolicy.MemoryVerdict.OK -> Unit
        }
    }

    private fun readHeapSnapshot(activeVm: COpaquePointer): HarmonyJsvmPolicy.HeapSnapshot? = memScoped {
        val used = alloc<size_tVar>()
        val total = alloc<size_tVar>()
        val limit = alloc<size_tVar>()
        val external = alloc<size_tVar>()
        val status = dzhz_jsvm_get_heap_stats(activeVm, used.ptr, total.ptr, limit.ptr, external.ptr)
        if (dzhz_jsvm_is_ok(status) == 0) return@memScoped null
        HarmonyJsvmPolicy.HeapSnapshot(
            usedHeapBytes = used.value.toLong(),
            totalHeapBytes = total.value.toLong(),
            heapSizeLimitBytes = limit.value.toLong(),
            externalMemoryBytes = external.value.toLong(),
        ).also { lastHeapBytes.store(it.totalAccountedBytes) }
    }

    private fun flushMicrotasks(activeVm: COpaquePointer) {
        dzhz_jsvm_perform_microtask_checkpoint(activeVm).let { }
    }

    private fun trackBytes(delta: Long) {
        if (delta == 0L) return
        while (true) {
            val current = trackedMemoryBytes.load()
            val next = (current + delta).coerceAtLeast(0L)
            if (trackedMemoryBytes.compareAndSet(current, next)) return
        }
    }

    private inline fun <R> withHandleScope(activeEnv: COpaquePointer, block: () -> R): R = memScoped {
        val scopeOut = alloc<COpaquePointerVar>()
        val openStatus = dzhz_jsvm_open_handle_scope(activeEnv, scopeOut.ptr)
        check(dzhz_jsvm_is_ok(openStatus) != 0 && scopeOut.value != null) {
            "OH_JSVM_OpenHandleScope failed ($openStatus)"
        }
        val handleScope = scopeOut.value!!
        try {
            block()
        } finally {
            dzhz_jsvm_close_handle_scope(activeEnv, handleScope).let { }
        }
    }

    private fun jsUndefined(activeEnv: COpaquePointer): COpaquePointer = memScoped {
        val out = alloc<COpaquePointerVar>()
        val status = dzhz_jsvm_val_undefined(activeEnv, out.ptr)
        check(dzhz_jsvm_is_ok(status) != 0 && out.value != null) { "jsUndefined failed ($status)" }
        out.value!!
    }

    private fun jsBool(activeEnv: COpaquePointer, value: Boolean): COpaquePointer = memScoped {
        val out = alloc<COpaquePointerVar>()
        val status = dzhz_jsvm_val_bool(activeEnv, if (value) 1 else 0, out.ptr)
        check(dzhz_jsvm_is_ok(status) != 0 && out.value != null) { "jsBool failed ($status)" }
        out.value!!
    }

    private fun jsDouble(activeEnv: COpaquePointer, value: Double): COpaquePointer = memScoped {
        val out = alloc<COpaquePointerVar>()
        val status = dzhz_jsvm_val_double(activeEnv, value, out.ptr)
        check(dzhz_jsvm_is_ok(status) != 0 && out.value != null) { "jsDouble failed ($status)" }
        out.value!!
    }

    private fun jsString(activeEnv: COpaquePointer, value: String): COpaquePointer = memScoped {
        val bytes = value.encodeToByteArray()
        val out = alloc<COpaquePointerVar>()
        val status = bytes.usePinned { pinned ->
            val ptr = if (bytes.isEmpty()) "".cstr.getPointer(this) else pinned.addressOf(0)
            dzhz_jsvm_val_string_utf8(activeEnv, ptr, bytes.size.toULong(), out.ptr)
        }
        check(dzhz_jsvm_is_ok(status) != 0 && out.value != null) { "jsString failed ($status)" }
        out.value!!
    }

    private fun jsonParseOrThrow(activeEnv: COpaquePointer, json: String): COpaquePointer = memScoped {
        val bytes = json.encodeToByteArray()
        val out = alloc<COpaquePointerVar>()
        val status = bytes.usePinned { pinned ->
            val ptr = if (bytes.isEmpty()) "{}".cstr.getPointer(this) else pinned.addressOf(0)
            dzhz_jsvm_json_parse(activeEnv, ptr, bytes.size.toULong(), out.ptr)
        }
        if (dzhz_jsvm_is_ok(status) == 0 || out.value == null) {
            throw PluginJsFaultException("jsvm_json_parse_failed:$status")
        }
        out.value!!
    }

    private fun getNamedPropOrThrow(activeEnv: COpaquePointer, obj: COpaquePointer, name: String): COpaquePointer =
        memScoped {
            val out = alloc<COpaquePointerVar>()
            val status = dzhz_jsvm_get_named_prop(activeEnv, obj, name, out.ptr)
            if (dzhz_jsvm_is_ok(status) == 0 || out.value == null) {
                throw PluginJsFaultException("jsvm_missing_prop:$name:$status")
            }
            out.value!!
        }

    private fun createRefOrThrow(activeEnv: COpaquePointer, value: COpaquePointer): COpaquePointer = memScoped {
        val out = alloc<COpaquePointerVar>()
        val status = dzhz_jsvm_create_ref(activeEnv, value, out.ptr)
        if (dzhz_jsvm_is_ok(status) == 0 || out.value == null) {
            throw PluginJsFaultException("jsvm_create_ref_failed:$status")
        }
        out.value!!
    }

    private fun getRefValueOrThrow(activeEnv: COpaquePointer, ref: COpaquePointer): COpaquePointer = memScoped {
        val out = alloc<COpaquePointerVar>()
        val status = dzhz_jsvm_get_ref_value(activeEnv, ref, out.ptr)
        if (dzhz_jsvm_is_ok(status) == 0 || out.value == null) {
            throw PluginJsFaultException("jsvm_get_ref_failed:$status")
        }
        out.value!!
    }

    private fun evalScriptValOrThrow(activeEnv: COpaquePointer, source: String): COpaquePointer? = memScoped {
        val srcBytes = source.encodeToByteArray()
        val outVal = alloc<COpaquePointerVar>()
        val isFatal = alloc<IntVar>()
        val errBuf = allocArray<ByteVar>(ERROR_BUFFER_BYTES)
        val errLen = alloc<size_tVar>()
        val status = srcBytes.usePinned { pinned ->
            val ptr = if (srcBytes.isEmpty()) "".cstr.getPointer(this) else pinned.addressOf(0)
            dzhz_jsvm_eval_script_val(
                activeEnv,
                ptr,
                srcBytes.size.toULong(),
                FATAL_FLAG_PROP.cstr.getPointer(this),
                isFatal.ptr,
                outVal.ptr,
                errBuf,
                ERROR_BUFFER_BYTES.toULong(),
                errLen.ptr,
            )
        }
        if (dzhz_jsvm_is_ok(status) == 0) {
            val len = errLen.value.coerceAtMost(ERROR_BUFFER_BYTES.toULong()).toInt()
            val msg = if (len > 0) errBuf.readBytes(len).decodeToString() else "js_eval_failed:$status"
            if (isTimeoutError(isFatal.value != 0, msg)) throw PluginJsTimeoutException("js_timeout:eval")
            throw PluginJsFaultException(msg)
        }
        outVal.value
    }

    private fun callFnOrThrow(
        activeEnv: COpaquePointer,
        fn: COpaquePointer,
        args: Array<COpaquePointer>,
        label: String,
    ): COpaquePointer = memScoped {
        val argPtr = if (args.isEmpty()) null else {
            allocArray<COpaquePointerVar>(args.size).also { arr ->
                for (i in args.indices) arr[i] = args[i]
            }
        }
        val outVal = alloc<COpaquePointerVar>()
        val isFatal = alloc<IntVar>()
        val errBuf = allocArray<ByteVar>(ERROR_BUFFER_BYTES)
        val errLen = alloc<size_tVar>()
        val status = dzhz_jsvm_call_fn(
            activeEnv,
            fn,
            args.size.toULong(),
            argPtr,
            FATAL_FLAG_PROP.cstr.getPointer(this),
            isFatal.ptr,
            outVal.ptr,
            errBuf,
            ERROR_BUFFER_BYTES.toULong(),
            errLen.ptr,
        )
        if (dzhz_jsvm_is_ok(status) == 0) {
            val len = errLen.value.coerceAtMost(ERROR_BUFFER_BYTES.toULong()).toInt()
            val msg = if (len > 0) errBuf.readBytes(len).decodeToString() else "js_call_failed:$label:$status"
            if (isTimeoutError(isFatal.value != 0, msg)) throw PluginJsTimeoutException("js_timeout:$label")
            throw PluginJsFaultException(msg)
        }
        outVal.value ?: jsUndefined(activeEnv)
    }

    private fun isTimeoutError(isFatal: Boolean, msg: String): Boolean =
        msg == "timeout" || (isFatal && (msg == "Error: timeout" || msg.endsWith(": timeout")))

    private fun readCallbackArg(activeEnv: COpaquePointer, cbInfo: COpaquePointer, index: Int): COpaquePointer? =
        memScoped {
            val args = allocArray<COpaquePointerVar>(MAX_CB_ARGS)
            val argc = alloc<size_tVar>()
            val status = dzhz_jsvm_get_cb_args(activeEnv, cbInfo, MAX_CB_ARGS.toULong(), args, argc.ptr, null)
            if (dzhz_jsvm_is_ok(status) == 0 || index >= argc.value.toInt()) null else args[index]
        }

    private fun readCallbackBool(activeEnv: COpaquePointer, cbInfo: COpaquePointer, index: Int): Boolean {
        val arg = readCallbackArg(activeEnv, cbInfo, index) ?: return false
        return memScoped {
            val out = alloc<IntVar>()
            val status = dzhz_jsvm_read_bool(activeEnv, arg, out.ptr)
            dzhz_jsvm_is_ok(status) != 0 && out.value != 0
        }
    }

    private fun readCallbackDouble(activeEnv: COpaquePointer, cbInfo: COpaquePointer, index: Int): Double {
        val arg = readCallbackArg(activeEnv, cbInfo, index) ?: return 0.0
        return memScoped {
            val out = alloc<DoubleVar>()
            val status = dzhz_jsvm_read_double(activeEnv, arg, out.ptr)
            if (dzhz_jsvm_is_ok(status) != 0) out.value else 0.0
        }
    }

    private fun readCallbackString(
        activeEnv: COpaquePointer,
        cbInfo: COpaquePointer,
        index: Int,
        defaultValue: String = "",
    ): String {
        val arg = readCallbackArg(activeEnv, cbInfo, index) ?: return defaultValue
        return memScoped {
            val lenVar = alloc<size_tVar>()
            val lenStatus = dzhz_jsvm_get_string_len(activeEnv, arg, lenVar.ptr)
            if (dzhz_jsvm_is_ok(lenStatus) == 0) return@memScoped defaultValue
            val rawLen = lenVar.value
            if (rawLen == 0uL) return@memScoped ""
            val maxBytes = (MAX_CALLBACK_STRING_BYTES - 1).toULong()
            val bounded = rawLen.coerceAtMost(maxBytes).toInt()
            val cap = bounded + 1
            val buf = allocArray<ByteVar>(cap)
            val copied = alloc<size_tVar>()
            val readStatus = dzhz_jsvm_read_string_utf8(activeEnv, arg, buf, cap.toULong(), copied.ptr)
            if (dzhz_jsvm_is_ok(readStatus) == 0) defaultValue
            else buf.readBytes(copied.value.coerceAtMost((cap - 1).toULong()).toInt()).decodeToString()
        }
    }

    private companion object {
        val NEXT_INSTANCE_ID = AtomicLong(0L)
        const val FATAL_FLAG_PROP = "__dzhzFatal"
        const val MAX_TICKS_PER_CALL = 500_000L
        const val TICK_DEADLINE_MASK = 0x3FFL
        const val MAX_CB_ARGS = 8
        const val ERROR_BUFFER_BYTES = 4096
        const val MAX_CALLBACK_STRING_BYTES = 1024 * 1024

        fun nowMs(): Long = Clock.System.now().toEpochMilliseconds()

        private val BOOTSTRAP_HOST_SETUP_JS: String = """
            (function(invokeAsync, callDone, rawMeta) {
              const pending = new Map();
              let nextId = 1;
              Object.defineProperty(globalThis, "__dzhzExports", {
                value: Object.create(null),
                writable: false,
                enumerable: false,
                configurable: false
              });
              Object.defineProperty(globalThis, "__host_meta", {
                value: Object.freeze(rawMeta),
                writable: false,
                enumerable: false,
                configurable: false
              });
              Object.defineProperty(globalThis, "__host_invoke", {
                value: function(cap, method, argsJson) {
                  return new Promise(function(resolve, reject) {
                    const reqId = nextId++;
                    pending.set(reqId, { resolve: resolve, reject: reject });
                    const payload = argsJson == null
                      ? "{}"
                      : (typeof argsJson === "string" ? argsJson : JSON.stringify(argsJson));
                    invokeAsync(reqId, String(cap), String(method), payload);
                  });
                },
                writable: false,
                enumerable: false,
                configurable: false
              });
              function resolveInvoke(reqId, ok, payload) {
                const entry = pending.get(reqId);
                if (!entry) return;
                pending.delete(reqId);
                if (ok === undefined) return;
                if (ok) entry.resolve(payload);
                else entry.reject(new Error(payload));
              }
        """.trimIndent()

        private val BOOTSTRAP_AWAIT_CALL_JS: String = """
              function awaitCall(callId, fnName, argsJson) {
                const fn = globalThis.__dzhzExports[fnName];
                if (typeof fn !== "function") {
                  callDone(callId, true, fnName === "onBack" ? "false" : "", fnName === "onBack" ? "value" : "undefined");
                  return;
                }
                function finishOk(val) {
                  if (fnName === "onBack") {
                    callDone(callId, true, val ? "true" : "false", "value");
                  } else if (val === undefined) {
                    callDone(callId, true, "", "undefined");
                  } else if (val === null) {
                    callDone(callId, true, "", "null");
                  } else {
                    callDone(callId, true, String(val), "value");
                  }
                }
                function finishErr(err) {
                  const msg = err && err.message ? String(err.message) : String(err);
                  callDone(callId, false, msg, "error");
                }
                try {
                  const args = JSON.parse(argsJson);
                  const out = fn.apply(undefined, args);
                  if (out && typeof out.then === "function") {
                    out.then(finishOk, finishErr);
                  } else {
                    finishOk(out);
                  }
                } catch (err) {
                  finishErr(err);
                }
              }
              return { awaitCall: awaitCall, resolveInvoke: resolveInvoke };
            })
        """.trimIndent()

        val BOOTSTRAP_FACTORY_JS: String = BOOTSTRAP_HOST_SETUP_JS + "\n" + BOOTSTRAP_AWAIT_CALL_JS
    }
}

/**
 * Official HarmonyOS JSVM sandbox engine foundation.
 *
 * Provides the isolated VM/env lifecycle, weak-linked API 12+ heap statistics, API 18+ OOM/fatal
 * handlers, memory-pressure notifications, eval/Function/WebAssembly lockdown bootstrap, and
 * deterministic disposal.
 */
internal class HarmonyJsvmEngine(
    val limits: HarmonyJsvmPolicy.Limits = HarmonyJsvmPolicy.Limits(),
    private val terminator: HarmonyJsvmTerminator? = null,
) {
    private val lock = Any()
    private val lifecycle = HarmonyJsvmPolicy.LifecycleTracker()
    private var vm: COpaquePointer? = null
    private var vmScope: COpaquePointer? = null
    private var env: COpaquePointer? = null
    private var envScope: COpaquePointer? = null
    private var initialized: Boolean = false

    val isDisposed: Boolean get() = lifecycle.disposed
    val hasHeapStatistics: Boolean get() = dzhz_jsvm_has_heap_stats() != 0
    val hasErrorHandlers: Boolean get() = dzhz_jsvm_has_error_handlers() != 0
    val hasMicrotaskCheckpoint: Boolean get() = dzhz_jsvm_has_microtask_checkpoint() != 0
    val oomCount: Int get() = dzhz_jsvm_oom_count()
    val fatalCount: Int get() = dzhz_jsvm_fatal_count()

    private fun ensureOpenLocked() {
        check(!lifecycle.disposed) { "HarmonyJsvmEngine is already disposed" }
        if (initialized) return
        val initStatus = dzhz_jsvm_init_once()
        check(dzhz_jsvm_is_ok(initStatus) != 0) { "OH_JSVM_Init failed ($initStatus)" }

        memScoped {
            val vmOut = alloc<COpaquePointerVar>()
            val createStatus = dzhz_jsvm_create_vm(
                limits.maxOldGenerationBytes.toULong(),
                limits.maxYoungGenerationBytes.toULong(),
                limits.initialOldGenerationBytes.toULong(),
                limits.initialYoungGenerationBytes.toULong(),
                vmOut.ptr,
            )
            check(dzhz_jsvm_is_ok(createStatus) != 0 && vmOut.value != null) {
                "OH_JSVM_CreateVM failed ($createStatus)"
            }
            val createdVm = vmOut.value!!
            vm = createdVm

            val vmScopeOut = alloc<COpaquePointerVar>()
            val vmScopeStatus = dzhz_jsvm_open_vm_scope(createdVm, vmScopeOut.ptr)
            if (dzhz_jsvm_is_ok(vmScopeStatus) == 0 || vmScopeOut.value == null) {
                disposeLocked()
                error("OH_JSVM_OpenVMScope failed ($vmScopeStatus)")
            }
            vmScope = vmScopeOut.value

            val envOut = alloc<COpaquePointerVar>()
            val envStatus = dzhz_jsvm_create_env(createdVm, envOut.ptr)
            if (dzhz_jsvm_is_ok(envStatus) == 0 || envOut.value == null) {
                disposeLocked()
                error("OH_JSVM_CreateEnv failed ($envStatus)")
            }
            val createdEnv = envOut.value!!
            env = createdEnv

            val envScopeOut = alloc<COpaquePointerVar>()
            val envScopeStatus = dzhz_jsvm_open_env_scope(createdEnv, envScopeOut.ptr)
            if (dzhz_jsvm_is_ok(envScopeStatus) == 0 || envScopeOut.value == null) {
                disposeLocked()
                error("OH_JSVM_OpenEnvScope failed ($envScopeStatus)")
            }
            envScope = envScopeOut.value

            val lockdown = evalRawLocked(createdEnv, HarmonyJsvmPolicy.LOCKDOWN_BOOTSTRAP_JS)
            if (lockdown.verdict != HarmonyJsvmPolicy.EvalVerdict.OK) {
                disposeLocked()
                error("JSVM lockdown bootstrap failed (${lockdown.statusCode})")
            }
            initialized = true
        }
    }

    /** Evaluates UTF-8 JavaScript inside the locked-down VM with memory and deadline checks. */
    fun evaluate(source: String): HarmonyJsvmResult =
        synchronizedBlock(lock) {
            val preflight = HarmonyJsvmPolicy.validateScript(source, lifecycle.disposed, limits)
            if (preflight != HarmonyJsvmPolicy.EvalVerdict.OK) {
                return@synchronizedBlock HarmonyJsvmResult(verdict = preflight)
            }
            try {
                ensureOpenLocked()
                val activeEnv = checkNotNull(env)
                val beforeHeap = readHeapLocked()
                if (beforeHeap != null) {
                    when (HarmonyJsvmPolicy.checkMemory(beforeHeap, limits)) {
                        HarmonyJsvmPolicy.MemoryVerdict.LIMIT_EXCEEDED -> {
                            dzhz_jsvm_notify_pressure(activeEnv, 1).let { }
                            return@synchronizedBlock HarmonyJsvmResult(
                                verdict = HarmonyJsvmPolicy.EvalVerdict.HEAP_EXCEEDED,
                                heap = beforeHeap,
                            )
                        }
                        HarmonyJsvmPolicy.MemoryVerdict.PRESSURE -> {
                            dzhz_jsvm_notify_pressure(activeEnv, 0).let { }
                        }
                        HarmonyJsvmPolicy.MemoryVerdict.OK -> Unit
                    }
                }

                val mark = TimeSource.Monotonic.markNow()
                val outcome = evalRawLocked(activeEnv, source)
                val elapsedMs = mark.elapsedNow().inWholeMilliseconds
                val afterHeap = readHeapLocked()

                if (afterHeap != null) {
                    when (HarmonyJsvmPolicy.checkMemory(afterHeap, limits)) {
                        HarmonyJsvmPolicy.MemoryVerdict.LIMIT_EXCEEDED -> {
                            dzhz_jsvm_notify_pressure(activeEnv, 1).let { }
                            return@synchronizedBlock HarmonyJsvmResult(
                                verdict = HarmonyJsvmPolicy.EvalVerdict.HEAP_EXCEEDED,
                                statusCode = outcome.statusCode,
                                heap = afterHeap,
                            )
                        }
                        HarmonyJsvmPolicy.MemoryVerdict.PRESSURE -> {
                            dzhz_jsvm_notify_pressure(activeEnv, 0).let { }
                        }
                        HarmonyJsvmPolicy.MemoryVerdict.OK -> Unit
                    }
                }

                if (HarmonyJsvmPolicy.isTimedOut(0L, elapsedMs, limits.timeoutMs)) {
                    terminator?.requestTermination()
                    return@synchronizedBlock HarmonyJsvmResult(
                        verdict = HarmonyJsvmPolicy.EvalVerdict.DEADLINE_EXCEEDED,
                        statusCode = outcome.statusCode,
                        heap = afterHeap,
                    )
                }

                outcome.copy(heap = afterHeap)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                HarmonyJsvmResult(
                    verdict = HarmonyJsvmPolicy.EvalVerdict.EXECUTION_ERROR,
                    value = t.message.orEmpty(),
                    statusCode = -1,
                )
            }
        }

    /** Returns current heap statistics when API 12+ `OH_JSVM_GetHeapStatistics` is available. */
    fun heapStatistics(): HarmonyJsvmPolicy.HeapSnapshot? =
        synchronizedBlock(lock) {
            if (lifecycle.disposed) return@synchronizedBlock null
            readHeapLocked()
        }

    /** Signals external execution termination hook when present. */
    fun terminateExecution() {
        terminator?.requestTermination()
    }

    /** Deterministically releases envScope -> env -> vmScope -> vm exactly once. */
    fun dispose() = synchronizedBlock(lock) {
        disposeLocked()
    }

    private fun disposeLocked() {
        val currentEnvScope = envScope
        val currentEnv = env
        val currentVmScope = vmScope
        val currentVm = vm
        envScope = null
        env = null
        vmScope = null
        vm = null
        initialized = false

        lifecycle.disposeOnce(
            closeEnvScope = {
                if (currentEnv != null && currentEnvScope != null) {
                    dzhz_jsvm_close_env_scope(currentEnv, currentEnvScope).let { }
                }
            },
            destroyEnv = {
                if (currentEnv != null) {
                    dzhz_jsvm_destroy_env(currentEnv).let { }
                }
            },
            closeVmScope = {
                if (currentVm != null && currentVmScope != null) {
                    dzhz_jsvm_close_vm_scope(currentVm, currentVmScope).let { }
                }
            },
            destroyVm = {
                if (currentVm != null) {
                    dzhz_jsvm_destroy_vm(currentVm).let { }
                }
            },
        )
    }

    private fun readHeapLocked(): HarmonyJsvmPolicy.HeapSnapshot? {
        val activeVm = vm ?: return null
        return memScoped {
            val used = alloc<size_tVar>()
            val total = alloc<size_tVar>()
            val limit = alloc<size_tVar>()
            val external = alloc<size_tVar>()
            val status = dzhz_jsvm_get_heap_stats(activeVm, used.ptr, total.ptr, limit.ptr, external.ptr)
            if (dzhz_jsvm_is_ok(status) == 0) return@memScoped null
            HarmonyJsvmPolicy.HeapSnapshot(
                usedHeapBytes = used.value.toLong(),
                totalHeapBytes = total.value.toLong(),
                heapSizeLimitBytes = limit.value.toLong(),
                externalMemoryBytes = external.value.toLong(),
            )
        }
    }

    private fun evalRawLocked(activeEnv: COpaquePointer, source: String): HarmonyJsvmResult {
        val srcBytes = source.encodeToByteArray()
        return memScoped {
            val outBuf = allocArray<ByteVar>(HarmonyJsvmPolicy.MAX_RESULT_BYTES)
            val outLen = alloc<size_tVar>()
            val status = srcBytes.usePinned { pinned ->
                val ptr = if (srcBytes.isEmpty()) "".cstr.getPointer(this) else pinned.addressOf(0)
                dzhz_jsvm_eval_utf8(
                    activeEnv,
                    ptr,
                    srcBytes.size.toULong(),
                    outBuf,
                    HarmonyJsvmPolicy.MAX_RESULT_BYTES.toULong(),
                    outLen.ptr,
                )
            }
            val length = outLen.value.toInt().coerceIn(0, HarmonyJsvmPolicy.MAX_RESULT_BYTES)
            val text = if (length == 0) "" else outBuf.readBytes(length).decodeToString()
            val verdict = if (dzhz_jsvm_is_ok(status) != 0) {
                HarmonyJsvmPolicy.EvalVerdict.OK
            } else {
                HarmonyJsvmPolicy.EvalVerdict.EXECUTION_ERROR
            }
            HarmonyJsvmResult(verdict = verdict, value = text, statusCode = status)
        }
    }
}
