@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package com.xjtu.toolbox.plugin

import com.xjtu.toolbox.platform.synchronizedBlock
import kotlin.concurrent.Volatile
import kotlin.time.Clock
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.StableRef
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.allocArrayOf
import kotlinx.cinterop.asStableRef
import kotlinx.cinterop.autoreleasepool
import kotlinx.cinterop.cstr
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.set
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.value
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import platform.posix.size_t
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import platform.JavaScriptCore.JSClassCreate
import platform.JavaScriptCore.JSClassDefinition
import platform.JavaScriptCore.JSClassRef
import platform.JavaScriptCore.JSClassRelease
import platform.JavaScriptCore.JSContext
import platform.JavaScriptCore.JSContextGetGlobalObject
import platform.JavaScriptCore.JSContextRef
import platform.JavaScriptCore.JSEvaluateScript
import platform.JavaScriptCore.JSGlobalContextCreate
import platform.JavaScriptCore.JSGlobalContextRef
import platform.JavaScriptCore.JSGlobalContextRelease
import platform.JavaScriptCore.JSObjectCallAsFunction
import platform.JavaScriptCore.JSObjectGetPrivate
import platform.JavaScriptCore.JSObjectGetProperty
import platform.JavaScriptCore.JSObjectMake
import platform.JavaScriptCore.JSObjectMakeError
import platform.JavaScriptCore.JSObjectRef
import platform.JavaScriptCore.JSObjectSetProperty
import platform.JavaScriptCore.JSPropertyAttributes
import platform.JavaScriptCore.JSStringCreateWithUTF8CString
import platform.JavaScriptCore.JSStringGetMaximumUTF8CStringSize
import platform.JavaScriptCore.JSStringGetUTF8CString
import platform.JavaScriptCore.JSStringRef
import platform.JavaScriptCore.JSStringRelease
import platform.JavaScriptCore.JSValue
import platform.JavaScriptCore.JSValueIsNull
import platform.JavaScriptCore.JSValueIsUndefined
import platform.JavaScriptCore.JSValueMakeBoolean
import platform.JavaScriptCore.JSValueMakeFromJSONString
import platform.JavaScriptCore.JSValueMakeNumber
import platform.JavaScriptCore.JSValueMakeString
import platform.JavaScriptCore.JSValueMakeUndefined
import platform.JavaScriptCore.JSValueProtect
import platform.JavaScriptCore.JSValueRef
import platform.JavaScriptCore.JSValueRefVar
import platform.JavaScriptCore.JSValueToBoolean
import platform.JavaScriptCore.JSValueToNumber
import platform.JavaScriptCore.JSValueToObject
import platform.JavaScriptCore.JSValueToStringCopy
import platform.JavaScriptCore.JSValueUnprotect
import platform.JavaScriptCore.JSVirtualMachine
import platform.JavaScriptCore.kJSClassAttributeNoAutomaticPrototype
import platform.JavaScriptCore.kJSPropertyAttributeDontDelete
import platform.JavaScriptCore.kJSPropertyAttributeReadOnly
import platform.darwin.dispatch_async
import platform.darwin.dispatch_queue_create
import platform.darwin.dispatch_sync

/**
 * iOS `JavaScriptCore` implementation of [PluginJsEngine].
 *
 * Each plugin instance gets an isolated `JSGlobalContextRef` (unique context group / [JSVirtualMachine])
 * wrapped with [JSContext] for exception trapping, driven on a dedicated serial GCD queue with
 * non-blocking Promise callbacks so `suspend` host bridge calls never deadlock the JS queue.
 * No DOM, `fetch`, `require`, `process`, or `window` globals are injected.
 *
 * Note: Apple's public iOS `JavaScriptCore` API has no preemptive interruption hook (unlike V8
 * `TerminateExecution`). Host callbacks check the active deadline to abort looping plugins that touch
 * the host bridge, while pure-CPU loops are fenced by [PluginJsRuntime]'s coroutine timeout.
 */
class IosJscPluginJsEngine : PluginJsEngine {
    override val name: String = "ios-jsc"
    override val version: String = "jsc-1"

    override fun createInstance(
        meta: PluginJsMeta,
        limits: PluginJsLimits,
        bridge: PluginJsHostBridge,
    ): PluginJsSandboxInstance = IosJscSandboxInstance(meta, limits, bridge)
}

private class HostFnBox(
    val invoke: (
        ctx: JSContextRef,
        argc: Int,
        argv: CPointer<JSValueRefVar>?,
        exc: CPointer<JSValueRefVar>?,
    ) -> JSValueRef?,
)

private val hostFnCallCallback = staticCFunction {
    ctx: JSContextRef?,
    function: JSObjectRef?,
    _: JSObjectRef?,
    argumentCount: size_t,
    arguments: CPointer<JSValueRefVar>?,
    exception: CPointer<JSValueRefVar>?,
    ->
    if (ctx == null || function == null) return@staticCFunction null
    val raw = JSObjectGetPrivate(function) ?: return@staticCFunction JSValueMakeUndefined(ctx)
    raw.asStableRef<HostFnBox>().get().invoke(ctx, argumentCount.toInt(), arguments, exception)
}

private val hostFnFinalizeCallback = staticCFunction { obj: JSObjectRef? ->
    if (obj == null) return@staticCFunction
    val raw = JSObjectGetPrivate(obj) ?: return@staticCFunction
    raw.asStableRef<HostFnBox>().dispose()
}

private data class JsCallOutcome(
    val ok: Boolean,
    val payload: String,
    val kind: String,
)

private class IosJscSandboxInstance(
    meta: PluginJsMeta,
    private val limits: PluginJsLimits,
    private val bridge: PluginJsHostBridge,
) : PluginJsSandboxInstance {
    private val jsQueue = dispatch_queue_create("com.xjtu.toolbox.plugin.js", null)
    private val bridgeScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val stateLock = Any()
    private val pendingCalls = mutableMapOf<Long, CompletableDeferred<JsCallOutcome>>()
    private var nextCallId = 1L

    @Volatile private var closed = false
    @Volatile private var released = false
    @Volatile private var activeDeadlineMs = Long.MAX_VALUE
    @Volatile private var inUserGestureDepth = 0
    @Volatile private var lastUncaughtException: String? = null

    private var globalCtx: JSGlobalContextRef? = null
    private var jsContext: JSContext? = null
    private var virtualMachine: JSVirtualMachine? = null
    private var awaitCallFn: JSObjectRef? = null
    private var resolveInvokeFn: JSObjectRef? = null

    init {
        var initError: Throwable? = null
        val metaJson = buildJsonObject {
            put("pluginId", meta.pluginId)
            put("versionCode", meta.versionCode)
            put("hostVersionCode", meta.hostVersionCode)
            put("platform", meta.platform)
            put("isDarkTheme", meta.isDarkTheme)
            put("primaryColor", meta.primaryColor)
        }.toString()

        dispatch_sync(jsQueue) {
            autoreleasepool {
                try {
                    initializeOnQueue(meta, metaJson)
                } catch (e: Throwable) {
                    cleanupOnQueue()
                    initError = e
                }
            }
        }
        initError?.let {
            bridgeScope.cancel()
            throw it
        }
    }

    private fun initializeOnQueue(meta: PluginJsMeta, metaJson: String) {
        val ctx = JSGlobalContextCreate(null)
            ?: throw PluginJsFaultException("jsc_context_create_failed")
        globalCtx = ctx

        val objcContext = JSContext.contextWithJSGlobalContextRef(ctx)
        objcContext?.name = "dzhz-plugin:${meta.pluginId}"
        objcContext?.exceptionHandler = { _: JSContext?, exception: JSValue? ->
            lastUncaughtException = exception?.toString() ?: "js_exception"
        }
        jsContext = objcContext
        virtualMachine = objcContext?.virtualMachine

        val globalObj = JSContextGetGlobalObject(ctx)
            ?: throw PluginJsFaultException("jsc_global_object_unavailable")

        val fnClass = createHostFnClass()
        try {
            val propAttrs: JSPropertyAttributes =
                kJSPropertyAttributeReadOnly.toUInt() or kJSPropertyAttributeDontDelete.toUInt()

            val hasCapObj = makeHostFn(ctx, fnClass) { c, argc, argv, exc ->
                if (!checkAliveAndDeadline(c, exc)) return@makeHostFn JSValueMakeUndefined(c)
                val capId = if (argc > 0) jsValueToKotlinString(c, argv?.get(0)) else ""
                JSValueMakeBoolean(c, bridge.hasCapability(capId))
            }
            setProperty(ctx, globalObj, "__host_has_capability", hasCapObj, propAttrs)

            val invalidateObj = makeHostFn(ctx, fnClass) { c, argc, argv, exc ->
                if (!checkAliveAndDeadline(c, exc)) return@makeHostFn JSValueMakeUndefined(c)
                val sessionId = if (argc > 0) jsValueToKotlinString(c, argv?.get(0)) else ""
                val seq = if (argc > 1) JSValueToNumber(c, argv?.get(1), null).toLong() else 0L
                bridge.onInvalidate(sessionId, seq)
                JSValueMakeUndefined(c)
            }
            setProperty(ctx, globalObj, "__host_invalidate", invalidateObj, propAttrs)

            val invokeAsyncObj = makeHostFn(ctx, fnClass) { c, argc, argv, exc ->
                if (!checkAliveAndDeadline(c, exc)) return@makeHostFn JSValueMakeUndefined(c)
                val reqId = if (argc > 0) JSValueToNumber(c, argv?.get(0), null).toLong() else 0L
                val capId = if (argc > 1) jsValueToKotlinString(c, argv?.get(1)) else ""
                val method = if (argc > 2) jsValueToKotlinString(c, argv?.get(2)) else ""
                val argsJson = if (argc > 3) jsValueToKotlinString(c, argv?.get(3)) else "{}"
                val gesture = inUserGestureDepth > 0
                launchHostInvoke(reqId, capId, method, argsJson, gesture)
                JSValueMakeUndefined(c)
            }

            val callDoneObj = makeHostFn(ctx, fnClass) { c, argc, argv, _ ->
                val callId = if (argc > 0) JSValueToNumber(c, argv?.get(0), null).toLong() else 0L
                val ok = argc > 1 && JSValueToBoolean(c, argv?.get(1))
                val payload = if (argc > 2) jsValueToKotlinString(c, argv?.get(2)) else ""
                val kind = if (argc > 3) jsValueToKotlinString(c, argv?.get(3)) else "value"
                completeCall(callId, JsCallOutcome(ok = ok, payload = payload, kind = kind))
                JSValueMakeUndefined(c)
            }

            val metaValue = withJsString(metaJson) { JSValueMakeFromJSONString(ctx, it) }
                ?: throw PluginJsFaultException("jsc_meta_parse_failed")

            val factoryVal = evaluateRaw(ctx, BOOTSTRAP_FACTORY_JS, "bootstrap.js")
            val factoryObj = toObjectOrThrow(ctx, factoryVal, "jsc_bootstrap_not_object")
            val handlesVal = callObject(
                ctx = ctx,
                fnObj = factoryObj,
                args = arrayOf(invokeAsyncObj, callDoneObj, metaValue),
                label = "jsc_bootstrap_failed",
            )
            val handlesObj = toObjectOrThrow(ctx, handlesVal, "jsc_bootstrap_handles_invalid")

            val awaitFn = toObjectOrThrow(
                ctx,
                getProperty(ctx, handlesObj, "awaitCall"),
                "jsc_missing_await_call",
            )
            val resolveFn = toObjectOrThrow(
                ctx,
                getProperty(ctx, handlesObj, "resolveInvoke"),
                "jsc_missing_resolve_invoke",
            )
            JSValueProtect(ctx, awaitFn)
            JSValueProtect(ctx, resolveFn)
            awaitCallFn = awaitFn
            resolveInvokeFn = resolveFn
        } finally {
            JSClassRelease(fnClass)
        }
    }

    private fun launchHostInvoke(
        reqId: Long,
        capId: String,
        method: String,
        argsJson: String,
        inUserGesture: Boolean,
    ) {
        if (closed) return
        bridgeScope.launch {
            val (ok, payload) = try {
                true to bridge.invoke(capId, method, argsJson, inUserGesture)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                false to (e.message ?: "invoke_failed")
            }
            if (closed) return@launch
            dispatch_async(jsQueue) {
                autoreleasepool {
                    if (closed || released) return@autoreleasepool
                    val ctx = globalCtx ?: return@autoreleasepool
                    val resolveFn = resolveInvokeFn ?: return@autoreleasepool
                    runCatching {
                        callObject(
                            ctx = ctx,
                            fnObj = resolveFn,
                            args = arrayOf(
                                JSValueMakeNumber(ctx, reqId.toDouble()),
                                JSValueMakeBoolean(ctx, ok),
                                kotlinStringToJsValue(ctx, payload),
                            ),
                            label = "jsc_resolve_invoke",
                        )
                    }
                }
            }
        }
    }

    private fun checkAliveAndDeadline(ctx: JSContextRef, exc: CPointer<JSValueRefVar>?): Boolean {
        val reason = when {
            closed -> "plugin_closed"
            nowMs() > activeDeadlineMs -> "timeout"
            else -> return true
        }
        if (exc != null) {
            memScoped {
                val errMsg = kotlinStringToJsValue(ctx, reason)
                val errArgs = allocArray<JSValueRefVar>(1).also { it[0] = errMsg }
                exc.value = JSObjectMakeError(ctx, 1uL, errArgs, null)
            }
        }
        return false
    }

    private fun createHostFnClass(): JSClassRef = memScoped {
        val def = alloc<JSClassDefinition>()
        def.version = 0
        def.attributes = kJSClassAttributeNoAutomaticPrototype.toUInt()
        def.className = "DzhzHostFn".cstr.ptr
        def.callAsFunction = hostFnCallCallback
        def.finalize = hostFnFinalizeCallback
        JSClassCreate(def.ptr) ?: throw PluginJsFaultException("jsc_class_create_failed")
    }

    private fun makeHostFn(
        ctx: JSContextRef,
        jsClass: JSClassRef,
        invoke: (
            ctx: JSContextRef,
            argc: Int,
            argv: CPointer<JSValueRefVar>?,
            exc: CPointer<JSValueRefVar>?,
        ) -> JSValueRef?,
    ): JSObjectRef {
        val ref = StableRef.create(HostFnBox(invoke))
        val obj = JSObjectMake(ctx, jsClass, ref.asCPointer())
        if (obj == null) {
            ref.dispose()
            throw PluginJsFaultException("jsc_function_create_failed")
        }
        return obj
    }

    private fun completeCall(callId: Long, outcome: JsCallOutcome) {
        val deferred = synchronizedBlock(stateLock) { pendingCalls.remove(callId) }
        deferred?.complete(outcome)
    }

    private fun failAllPending(reason: String) {
        val snapshot = synchronizedBlock(stateLock) {
            pendingCalls.values.toList().also { pendingCalls.clear() }
        }
        val err = PluginJsFaultException(reason)
        for (deferred in snapshot) {
            deferred.completeExceptionally(err)
        }
    }

    private suspend fun invokeExport(
        fnName: String,
        argsJson: String,
        timeoutMs: Long,
        userGesture: Boolean = false,
    ): JsCallOutcome {
        if (closed) throw PluginJsFaultException("plugin_closed")
        val deferred = CompletableDeferred<JsCallOutcome>()
        val callId = synchronizedBlock(stateLock) {
            nextCallId++.also { pendingCalls[it] = deferred }
        }
        activeDeadlineMs = nowMs() + timeoutMs
        if (userGesture) inUserGestureDepth++

        deferred.invokeOnCompletion { cause ->
            synchronizedBlock(stateLock) { pendingCalls.remove(callId) }
            if (cause != null) {
                activeDeadlineMs = 0L
            }
        }

        dispatch_async(jsQueue) {
            autoreleasepool {
                if (closed || released) {
                    completeCall(callId, JsCallOutcome(ok = false, payload = "plugin_closed", kind = "error"))
                    return@autoreleasepool
                }
                val ctx = globalCtx
                val awaitFn = awaitCallFn
                if (ctx == null || awaitFn == null) {
                    completeCall(callId, JsCallOutcome(ok = false, payload = "jsc_closed", kind = "error"))
                    return@autoreleasepool
                }
                lastUncaughtException = null
                try {
                    callObject(
                        ctx = ctx,
                        fnObj = awaitFn,
                        args = arrayOf(
                            JSValueMakeNumber(ctx, callId.toDouble()),
                            kotlinStringToJsValue(ctx, fnName),
                            kotlinStringToJsValue(ctx, argsJson),
                        ),
                        label = fnName,
                    )
                    lastUncaughtException?.let { err ->
                        lastUncaughtException = null
                        completeCall(callId, JsCallOutcome(ok = false, payload = err, kind = "error"))
                    }
                } catch (e: Throwable) {
                    completeCall(callId, JsCallOutcome(ok = false, payload = e.message ?: "js_error", kind = "error"))
                }
            }
        }

        val outcome = try {
            deferred.await()
        } finally {
            if (userGesture) {
                inUserGestureDepth = (inUserGestureDepth - 1).coerceAtLeast(0)
            }
            activeDeadlineMs = Long.MAX_VALUE
        }
        if (!outcome.ok) {
            if (outcome.payload == "timeout") {
                throw PluginJsTimeoutException("js_timeout:$fnName")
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
        if (closed) throw PluginJsFaultException("plugin_closed")
        val transpiled = transpileEsModule(source)
        val deferred = CompletableDeferred<Unit>()
        activeDeadlineMs = nowMs() + limits.asyncTimeoutMs
        deferred.invokeOnCompletion { cause ->
            if (cause != null) activeDeadlineMs = 0L
        }

        dispatch_async(jsQueue) {
            autoreleasepool {
                if (closed || released) {
                    deferred.completeExceptionally(PluginJsFaultException("plugin_closed"))
                    return@autoreleasepool
                }
                val ctx = globalCtx
                if (ctx == null) {
                    deferred.completeExceptionally(PluginJsFaultException("jsc_closed"))
                    return@autoreleasepool
                }
                lastUncaughtException = null
                try {
                    evaluateRaw(ctx, transpiled, entryName)
                    val uncaught = lastUncaughtException
                    if (uncaught != null) {
                        lastUncaughtException = null
                        deferred.completeExceptionally(PluginJsFaultException(uncaught))
                    } else {
                        deferred.complete(Unit)
                    }
                } catch (e: Throwable) {
                    deferred.completeExceptionally(
                        e as? PluginJsFaultException ?: PluginJsFaultException(e.message ?: "js_eval_failed"),
                    )
                }
            }
        }

        try {
            deferred.await()
        } finally {
            activeDeadlineMs = Long.MAX_VALUE
        }
        // Apple's public JavaScriptCore API does not expose serializable bytecode caches.
        return null
    }

    override suspend fun openPage(pageId: String, sessionId: String) {
        val argsJson = buildJsonArray {
            add(JsonPrimitive(pageId))
            add(JsonPrimitive(sessionId))
        }.toString()
        invokeExport("openPage", argsJson, limits.uiTimeoutMs)
    }

    override suspend fun render(sessionId: String): String {
        val argsJson = buildJsonArray {
            add(JsonPrimitive(sessionId))
        }.toString()
        return invokeExport("render", argsJson, limits.uiTimeoutMs).payload
    }

    override suspend fun onAction(
        sessionId: String,
        seq: Long,
        actionId: String,
        value: String?,
    ): String? {
        val argsJson = buildJsonArray {
            add(JsonPrimitive(sessionId))
            add(JsonPrimitive(seq))
            add(JsonPrimitive(actionId))
            if (value == null) add(JsonNull) else add(JsonPrimitive(value))
        }.toString()
        val outcome = invokeExport("onAction", argsJson, limits.uiTimeoutMs, userGesture = true)
        return if (outcome.kind == "undefined" || outcome.kind == "null") null else outcome.payload
    }

    override suspend fun onBack(sessionId: String): Boolean {
        val argsJson = buildJsonArray {
            add(JsonPrimitive(sessionId))
        }.toString()
        return invokeExport("onBack", argsJson, limits.uiTimeoutMs).payload == "true"
    }

    override suspend fun onLifecycle(sessionId: String, event: String) {
        val argsJson = buildJsonArray {
            add(JsonPrimitive(sessionId))
            add(JsonPrimitive(event))
        }.toString()
        invokeExport("onLifecycle", argsJson, limits.uiTimeoutMs)
    }

    override suspend fun executeTool(name: String, argsJson: String): String {
        val packed = buildJsonArray {
            add(JsonPrimitive(name))
            add(JsonPrimitive(argsJson))
        }.toString()
        return invokeExport("executeTool", packed, limits.asyncTimeoutMs).payload
    }

    override suspend fun onReminderElapsed(endsAtMs: Long) {
        val argsJson = buildJsonArray {
            add(JsonPrimitive(endsAtMs))
        }.toString()
        invokeExport("onReminderElapsed", argsJson, limits.asyncTimeoutMs)
    }

    // Apple's public JavaScriptCore API does not expose per-JSContext heap usage.
    override fun memoryUsageBytes(): Long = 0L

    override fun close() {
        if (closed) return
        closed = true
        activeDeadlineMs = 0L
        bridgeScope.cancel()
        failAllPending("plugin_closed")
        dispatch_async(jsQueue) {
            autoreleasepool {
                cleanupOnQueue()
            }
        }
    }

    private fun cleanupOnQueue() {
        if (released) return
        released = true
        val ctx = globalCtx
        if (ctx != null) {
            awaitCallFn?.let { JSValueUnprotect(ctx, it) }
            resolveInvokeFn?.let { JSValueUnprotect(ctx, it) }
        }
        awaitCallFn = null
        resolveInvokeFn = null
        jsContext?.exceptionHandler = null
        jsContext = null
        virtualMachine = null
        globalCtx = null
        if (ctx != null) {
            JSGlobalContextRelease(ctx)
        }
    }

    private companion object {
        private val BOOTSTRAP_PART_1 = """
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
                if (ok) entry.resolve(payload);
                else entry.reject(new Error(payload));
              }
        """.trimIndent()

        private val BOOTSTRAP_PART_2 = """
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

        val BOOTSTRAP_FACTORY_JS: String = BOOTSTRAP_PART_1 + "\n" + BOOTSTRAP_PART_2

        val EXPORT_FN_REGEX = Regex("""^\s*export\s+(async\s+)?function\s+([A-Za-z0-9_${'$'}]+)""", RegexOption.MULTILINE)
        val EXPORT_VAR_REGEX = Regex("""^\s*export\s+(const|let|var)\s+([A-Za-z0-9_${'$'}]+)\s*=""", RegexOption.MULTILINE)
        val EXPORT_LIST_REGEX = Regex("""^\s*export\s*\{([^}]+)\}\s*;?""", RegexOption.MULTILINE)
        val EXPORT_DEFAULT_REGEX = Regex("""^\s*export\s+default\s+""", RegexOption.MULTILINE)

        fun transpileEsModule(source: String): String {
            val exports = mutableListOf<Pair<String, String>>()
            var out = EXPORT_FN_REGEX.replace(source) { m ->
                val asyncKw = m.groupValues[1]
                val name = m.groupValues[2]
                exports += name to name
                "${asyncKw}function $name"
            }
            out = EXPORT_VAR_REGEX.replace(out) { m ->
                val kw = m.groupValues[1]
                val name = m.groupValues[2]
                exports += name to name
                "$kw $name ="
            }
            out = EXPORT_LIST_REGEX.replace(out) { m ->
                m.groupValues[1].split(',').forEach { part ->
                    val token = part.trim()
                    if (token.isNotEmpty()) {
                        val pieces = token.split(Regex("""\s+as\s+"""), limit = 2)
                        val local = pieces[0].trim()
                        val exported = pieces.getOrElse(1) { local }.trim()
                        if (local.isNotEmpty() && exported.isNotEmpty()) {
                            exports += exported to local
                        }
                    }
                }
                ""
            }
            out = EXPORT_DEFAULT_REGEX.replace(out, "globalThis.__dzhzExports.default = ")
            if (exports.isNotEmpty()) {
                out += "\n" + exports.joinToString("\n") { (exported, local) ->
                    val escaped = exported.replace("\\", "\\\\").replace("\"", "\\\"")
                    "globalThis.__dzhzExports[\"$escaped\"] = $local;"
                }
            }
            return out
        }

        fun nowMs(): Long = Clock.System.now().toEpochMilliseconds()

        inline fun <R> withJsString(text: String, block: (JSStringRef) -> R): R {
            val jsStr = JSStringCreateWithUTF8CString(text)
                ?: throw PluginJsFaultException("jsc_string_alloc_failed")
            try {
                return block(jsStr)
            } finally {
                JSStringRelease(jsStr)
            }
        }

        fun kotlinStringToJsValue(ctx: JSContextRef, text: String): JSValueRef? =
            withJsString(text) { JSValueMakeString(ctx, it) }

        fun jsValueToKotlinString(ctx: JSContextRef?, value: JSValueRef?): String {
            if (ctx == null || value == null || JSValueIsUndefined(ctx, value) || JSValueIsNull(ctx, value)) {
                return ""
            }
            val jsStr = JSValueToStringCopy(ctx, value, null) ?: return ""
            try {
                val maxSize = JSStringGetMaximumUTF8CStringSize(jsStr)
                if (maxSize <= 1uL) return ""
                return memScoped {
                    val buf = allocArray<ByteVar>(maxSize.toInt())
                    val written = JSStringGetUTF8CString(jsStr, buf, maxSize)
                    if (written <= 1uL) "" else buf.readBytes((written - 1uL).toInt()).decodeToString()
                }
            } finally {
                JSStringRelease(jsStr)
            }
        }

        fun setProperty(
            ctx: JSContextRef,
            target: JSObjectRef,
            name: String,
            value: JSValueRef?,
            attributes: JSPropertyAttributes,
        ) = memScoped {
            val exc = alloc<JSValueRefVar>()
            exc.value = null
            withJsString(name) { prop ->
                JSObjectSetProperty(ctx, target, prop, value, attributes, exc.ptr)
            }
            exc.value?.takeUnless { JSValueIsUndefined(ctx, it) }?.let {
                throw PluginJsFaultException(jsValueToKotlinString(ctx, it))
            }
        }

        fun getProperty(ctx: JSContextRef, target: JSObjectRef, name: String): JSValueRef? = memScoped {
            val exc = alloc<JSValueRefVar>()
            exc.value = null
            val result = withJsString(name) { prop ->
                JSObjectGetProperty(ctx, target, prop, exc.ptr)
            }
            exc.value?.takeUnless { JSValueIsUndefined(ctx, it) }?.let {
                throw PluginJsFaultException(jsValueToKotlinString(ctx, it))
            }
            result
        }

        fun toObjectOrThrow(ctx: JSContextRef, value: JSValueRef?, error: String): JSObjectRef = memScoped {
            if (value == null || JSValueIsUndefined(ctx, value) || JSValueIsNull(ctx, value)) {
                throw PluginJsFaultException(error)
            }
            val exc = alloc<JSValueRefVar>()
            exc.value = null
            val obj = JSValueToObject(ctx, value, exc.ptr)
            exc.value?.takeUnless { JSValueIsUndefined(ctx, it) }?.let {
                throw PluginJsFaultException(jsValueToKotlinString(ctx, it))
            }
            obj ?: throw PluginJsFaultException(error)
        }

        fun evaluateRaw(ctx: JSContextRef, script: String, sourceUrl: String): JSValueRef? = memScoped {
            val exc = alloc<JSValueRefVar>()
            exc.value = null
            val result = withJsString(script) { scriptRef ->
                withJsString(sourceUrl) { urlRef ->
                    JSEvaluateScript(ctx, scriptRef, null, urlRef, 1, exc.ptr)
                }
            }
            exc.value?.takeUnless { JSValueIsUndefined(ctx, it) }?.let {
                throw PluginJsFaultException(jsValueToKotlinString(ctx, it))
            }
            result
        }

        fun callObject(
            ctx: JSContextRef,
            fnObj: JSObjectRef,
            args: Array<JSValueRef?>,
            label: String,
        ): JSValueRef? = memScoped {
            val exc = alloc<JSValueRefVar>()
            exc.value = null
            val argPtr = if (args.isEmpty()) null else {
                allocArray<JSValueRefVar>(args.size).also { arr ->
                    for (i in args.indices) arr[i] = args[i]
                }
            }
            val result = JSObjectCallAsFunction(
                ctx,
                fnObj,
                null,
                args.size.toULong(),
                argPtr,
                exc.ptr,
            )
            exc.value?.takeUnless { JSValueIsUndefined(ctx, it) }?.let {
                val msg = jsValueToKotlinString(ctx, it)
                if (msg == "timeout") throw PluginJsTimeoutException("js_timeout:$label")
                throw PluginJsFaultException(msg)
            }
            result
        }
    }
}
