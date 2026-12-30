package com.xjtu.toolbox.plugin.sdk

import com.xjtu.toolbox.platform.synchronizedBlock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Pure-Kotlin cross-platform plugin author SDK (no platform UI/framework imports). */
interface CrossPlatformPluginEntry {
    fun create(context: CrossPlatformPluginContext): CrossPlatformPlugin
}

interface CrossPlatformPlugin {
    fun pages(): List<CrossPlatformPluginPage>
    fun tools(): List<CrossPlatformPluginTool> = emptyList()
    fun onReminderElapsed(endsAtMs: Long) {}
}

abstract class CrossPlatformPluginPage {
    abstract fun id(): String

    open fun title(): String = ""

    /** Returns a serialized v3 UiNode JSON tree. */
    abstract fun render(): String

    open fun onAction(actionId: String, value: String?) {}

    open fun onBack(): Boolean = false

    open fun onStart() {}

    open fun onResume() {}

    open fun onPause() {}

    open fun onStop() {}

    open fun onDestroy() {}

    private var invalidator: (() -> Unit)? = null

    fun attachInvalidator(fn: (() -> Unit)?) {
        invalidator = fn
    }

    protected fun invalidate() {
        invalidator?.invoke()
    }
}

interface CrossPlatformPluginTool {
    fun name(): String
    fun execute(argsJson: String): String
}

interface CrossPlatformPluginContext {
    val pluginId: String
    val hostVersionCode: Int
    val platform: String
    val isDarkTheme: Boolean
    val primaryColor: Int

    fun hasCapability(capId: String): Boolean

    suspend fun invokeCapability(
        capId: String,
        method: String,
        argsJson: String = "{}",
        inUserGesture: Boolean = false,
    ): String

    suspend fun readStorage(key: String): String?

    suspend fun writeStorage(key: String, value: String): Boolean

    suspend fun syncReminder(
        nextJson: String?,
        completedJson: String? = null,
        dismiss: Boolean = false,
    ): Boolean

    suspend fun setFocusUntilMs(untilMs: Long?): Boolean

    suspend fun schoolTool(name: String, argsJson: String = "{}"): String

    suspend fun currentUserProfile(): String

    suspend fun siteRequest(
        siteId: String,
        method: String,
        url: String,
        headersJson: String = "{}",
        body: String? = null,
    ): String

    suspend fun openPackageFile(path: String): ByteArray?

    fun toast(message: String)

    fun log(message: String)

    suspend fun openHostPage(routeId: String): String = invokeCapability(
        capId = "cap.nav_page",
        method = "open",
        argsJson = buildJsonObject {
            put("route", routeId)
            put("routeId", routeId)
        }.toString(),
        inUserGesture = true,
    )

    suspend fun openCampusBrowser(url: String): String = invokeCapability(
        capId = "cap.campus_browser",
        method = "open",
        argsJson = buildJsonObject { put("url", url) }.toString(),
        inUserGesture = true,
    )

    suspend fun convertWebVpnUrl(url: String, decode: Boolean = false): String = invokeCapability(
        capId = "cap.webvpn_url",
        method = if (decode) "decode" else "encode",
        argsJson = buildJsonObject { put("url", url) }.toString(),
    )

    suspend fun pinyinFilter(query: String, candidatesJson: String): String = invokeCapability(
        capId = "cap.pinyin_search",
        method = "searchRanked",
        argsJson = buildJsonObject {
            put("query", query)
            val parsed = runCatching { Json.parseToJsonElement(candidatesJson) }.getOrNull()
            if (parsed is JsonArray) {
                put("items", parsed)
            } else {
                put("itemsJson", candidatesJson)
            }
        }.toString(),
    )

    suspend fun parseHtmlText(html: String): String = invokeCapability(
        capId = "cap.html_parse",
        method = "extractText",
        argsJson = buildJsonObject { put("html", html) }.toString(),
    )

    suspend fun campusWalkingRoute(from: String, to: String): String = invokeCapability(
        capId = "cap.campus_map",
        method = "route",
        argsJson = buildJsonObject {
            put("from", from)
            put("to", to)
        }.toString(),
    )

    suspend fun campusTimeInfo(): String = invokeCapability(
        capId = "core.campus_time",
        method = "now",
        argsJson = "{}",
    )

    suspend fun handoffToAgent(prompt: String): String = invokeCapability(
        capId = "cap.agent_handoff",
        method = "open",
        argsJson = buildJsonObject { put("prompt", prompt) }.toString(),
        inUserGesture = true,
    )

    suspend fun readBundledGuide(query: String = ""): String = invokeCapability(
        capId = "cap.bundled_guide",
        method = if (query.isBlank()) "read" else "search",
        argsJson = if (query.isBlank()) "{}" else buildJsonObject { put("query", query) }.toString(),
    )

    suspend fun listTodos(): String = invokeCapability(
        capId = "cap.self_todo",
        method = "list",
        argsJson = "{}",
    )

    suspend fun buildCalendarIcs(
        title: String,
        startMs: Long,
        endMs: Long,
        location: String = "",
        notes: String = "",
    ): String = invokeCapability(
        capId = "cap.calendar_draft",
        method = "buildIcs",
        argsJson = buildJsonObject {
            put("title", title)
            put("startMs", startMs)
            put("endMs", endMs)
            put("location", location)
            put("notes", notes)
        }.toString(),
    )
}

/**
 * Adapts a [CrossPlatformPluginEntry] to the `js-v1` host wire protocol
 * (`openPage`, `renderJson`, `onAction`, `onBack`, `onLifecycle`, `executeTool`, `onReminderElapsed`, `close`).
 */
class CrossPlatformJsHarness(
    private val entry: CrossPlatformPluginEntry,
    private val context: CrossPlatformPluginContext,
    private val onInvalidate: (sessionId: String, appliedSeq: Long) -> Unit = { _, _ -> },
) {
    private data class SessionEntry(
        val page: CrossPlatformPluginPage,
        var lastSeq: Long = 0L,
    )

    private val lock = Any()
    private var pluginInstance: CrossPlatformPlugin? = null
    private val sessions = mutableMapOf<String, SessionEntry>()
    private var closed = false

    private fun plugin(): CrossPlatformPlugin = synchronizedBlock(lock) {
        check(!closed) { "harness_closed" }
        pluginInstance ?: entry.create(context).also { pluginInstance = it }
    }

    private fun requireSession(sessionId: String): SessionEntry = synchronizedBlock(lock) {
        check(!closed) { "harness_closed" }
        sessions[sessionId] ?: throw IllegalStateException("unknown_session:$sessionId")
    }

    fun openPage(pageId: String, sessionId: String) {
        val page = plugin().pages().firstOrNull { it.id() == pageId }
            ?: throw IllegalArgumentException("unknown_page:$pageId")
        val session = SessionEntry(page)
        val previous = synchronizedBlock(lock) {
            check(!closed) { "harness_closed" }
            sessions.put(sessionId, session)
        }
        previous?.page?.apply {
            attachInvalidator(null)
            onDestroy()
        }
        page.attachInvalidator {
            val seq = synchronizedBlock(lock) {
                if (closed || sessions[sessionId] !== session) return@synchronizedBlock null
                session.lastSeq
            } ?: return@attachInvalidator
            onInvalidate(sessionId, seq)
        }
    }

    fun renderJson(sessionId: String): String = requireSession(sessionId).page.render()

    fun onAction(sessionId: String, seq: Long, actionId: String, value: String? = null): String {
        val (page, shouldDispatch) = synchronizedBlock(lock) {
            check(!closed) { "harness_closed" }
            val session = sessions[sessionId] ?: throw IllegalStateException("unknown_session:$sessionId")
            if (seq < session.lastSeq) {
                session.page to false
            } else {
                session.lastSeq = seq
                session.page to true
            }
        }
        if (shouldDispatch) {
            page.onAction(actionId, value)
        }
        return page.render()
    }

    fun onBack(sessionId: String): Boolean = requireSession(sessionId).page.onBack()

    fun onLifecycle(sessionId: String, event: String) {
        if (event == "destroy") {
            val removed = synchronizedBlock(lock) { sessions.remove(sessionId) } ?: return
            removed.page.attachInvalidator(null)
            removed.page.onDestroy()
            return
        }
        val page = requireSession(sessionId).page
        when (event) {
            "start" -> page.onStart()
            "resume" -> page.onResume()
            "pause" -> page.onPause()
            "stop" -> page.onStop()
            else -> throw IllegalArgumentException("unknown_lifecycle_event:$event")
        }
    }

    fun executeTool(name: String, argsJson: String): String {
        val tool = plugin().tools().firstOrNull { it.name() == name }
            ?: return """{"ok":false,"error":"unknown_tool"}"""
        return tool.execute(argsJson)
    }

    fun onReminderElapsed(endsAtMs: Long) {
        plugin().onReminderElapsed(endsAtMs)
    }

    fun close() {
        val toDestroy = synchronizedBlock(lock) {
            if (closed) return@synchronizedBlock emptyList()
            closed = true
            sessions.values.map { it.page }.also { sessions.clear() }
        }
        for (page in toDestroy) {
            runCatching {
                page.attachInvalidator(null)
                page.onDestroy()
            }
        }
    }
}
