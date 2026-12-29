package com.xjtu.toolbox.plugin

import com.xjtu.toolbox.archive.ArchivePaths
import com.xjtu.toolbox.auth.webVpnAesCfb128
import com.xjtu.toolbox.campusmap.CampusMaps
import com.xjtu.toolbox.campusmap.CampusRoads
import com.xjtu.toolbox.campusmap.PlaceKind
import com.xjtu.toolbox.home.SolarTerms
import com.xjtu.toolbox.html.dom.HtmlDom
import com.xjtu.toolbox.html.dom.HtmlElement
import com.xjtu.toolbox.l10n.AppLocale
import com.xjtu.toolbox.nav.appRouteOf
import com.xjtu.toolbox.platform.BoundedZip
import com.xjtu.toolbox.platform.KeyValueStore
import com.xjtu.toolbox.platform.Log
import com.xjtu.toolbox.platform.base64UrlDecode
import com.xjtu.toolbox.platform.base64UrlEncode
import com.xjtu.toolbox.platform.code128Modules
import com.xjtu.toolbox.platform.deflateBytes
import com.xjtu.toolbox.platform.inflateBytes
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.platform.qrCodeModules
import com.xjtu.toolbox.platform.qrDecodeArgb
import com.xjtu.toolbox.platform.readBundledText
import com.xjtu.toolbox.platform.secureKeyValueStore
import com.xjtu.toolbox.platform.showBriefMessage
import com.xjtu.toolbox.platform.showFailure
import com.xjtu.toolbox.platform.synchronizedBlock
import com.xjtu.toolbox.platform.wipeSecureStore
import com.xjtu.toolbox.platform.withFreshSnapshot
import com.xjtu.toolbox.schedule.XjtuTime
import com.xjtu.toolbox.tips.Tips
import com.xjtu.toolbox.util.CAMPUS_TIME_ZONE_ID
import com.xjtu.toolbox.util.TermYears
import com.xjtu.toolbox.util.campusClockText
import com.xjtu.toolbox.util.campusDateTimeOf
import com.xjtu.toolbox.util.formatByteSize
import com.xjtu.toolbox.util.formatFixed
import com.xjtu.toolbox.util.formatTwoDigits
import com.xjtu.toolbox.util.isDeviceOnCampusTime
import com.xjtu.toolbox.util.minuteOfDayText
import com.xjtu.toolbox.util.nowOnCampus
import com.xjtu.toolbox.util.toDialableTel
import com.xjtu.toolbox.util.toHex
import com.xjtu.toolbox.weather.CampusWeatherStore
import com.xjtu.toolbox.weather.isRain
import com.xjtu.toolbox.weather.weatherDescription
import com.xjtu.toolbox.webvpn.CampusWebVpnCodec
import com.xjtu.toolbox.webvpn.WebVpnUrl
import io.github.xjtudzhz.pinyin.Pinyin
import io.github.xjtudzhz.pinyin.PinyinSearch
import kotlin.io.encoding.Base64
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Snapshot of declared, granted, and denied capabilities for an active plugin version. */
data class PluginCapabilityGrant(
    val pluginId: String,
    val versionCode: Int,
    val generation: Long,
    val requiredCapabilities: Set<String>,
    val optionalCapabilities: Set<String>,
    val grantedCapabilities: Set<String>,
    val deniedCapabilities: Set<String>,
    val httpDomains: Set<String> = emptySet(),
    val casSiteIds: Set<String> = emptySet(),
    val active: Boolean = true,
)

/** Per-invocation caller identity verified against the currently registered plugin grant. */
data class PluginCapabilityCall(
    val pluginId: String,
    val versionCode: Int,
    val generation: Long,
    val sessionId: String = "",
    val inUserGesture: Boolean = false,
)

/** Host UI feedback delegate backing `cap.feedback`. */
interface PluginFeedbackDelegate {
    fun toast(message: String)
    fun failure(message: String) = toast(message)
    fun log(level: String, tag: String, message: String)
    fun haptic(style: String): Boolean = false
}

/** Default cross-platform feedback delegate using shared `BriefMessages` and `Log`. */
class DefaultPluginFeedbackDelegate : PluginFeedbackDelegate {
    override fun toast(message: String) = showBriefMessage(message)
    override fun failure(message: String) = showFailure(message)
    override fun haptic(style: String): Boolean = false

    override fun log(level: String, tag: String, message: String) {
        when (level.trim().lowercase()) {
            "error" -> Log.e(tag, message)
            "warn", "warning" -> Log.w(tag, message)
            "info" -> Log.i(tag, message)
            else -> Log.d(tag, message)
        }
    }
}

/** Host delegate bridging `cap.screen_ux` to `PluginScreenUxLeases` or platform window flags. */
interface PluginScreenUxDelegate {
    fun update(
        pluginId: String,
        sessionId: String,
        keepScreenOn: Boolean?,
        brightness: Float?,
        sensitiveContent: Boolean?,
    ): String

    fun releaseSession(pluginId: String, sessionId: String)
    fun releasePlugin(pluginId: String)
}

/** Host delegate backing `cap.wifi_info` and `cap.http_wifi_bind`. */
interface PluginWifiDelegate {
    fun info(): String?
    suspend fun requestWifiBound(request: PluginHttpRequest): PluginHttpResponse
}

private val DEFAULT_SECURE_STORE_FACTORY: (String) -> KeyValueStore = { name ->
    secureKeyValueStore(name)
}

/** Pluggable platform capability implementations injected by each host shell. */
data class PluginPlatformDelegates(
    val platform: PluginPlatform,
    val hostVersion: Int,
    val isDarkTheme: () -> Boolean = { false },
    val primaryColor: () -> Int = { 0 },
    val readPackageFile: (pluginId: String, path: String) -> ByteArray? = { _, _ -> null },
    val httpTransport: (suspend (PluginHttpRequest) -> PluginHttpResponse)? = null,
    val wifi: PluginWifiDelegate? = null,
    val siteRequest: (suspend (pluginId: String, siteId: String, method: String, url: String, headersJson: String, body: String?) -> String)? = null,
    val feedback: PluginFeedbackDelegate = DefaultPluginFeedbackDelegate(),
    val screenUx: PluginScreenUxDelegate? = null,
    val filePick: (suspend (mimeTypes: List<String>, multiple: Boolean) -> List<BlobStat>)? = null,
    val fileExport: (suspend (name: String, mime: String, data: ByteArray) -> Boolean)? = null,
    val pdfRead: (suspend (pluginId: String, blobId: String?, pageIndex: Int?) -> String)? = null,
    val clipboardWrite: ((String) -> Boolean)? = null,
    val share: (suspend (title: String, text: String, blobId: String?) -> Boolean)? = null,
    val externalLink: ((url: String) -> Boolean)? = null,
    val reminderSync: ((pluginId: String, nextJson: String?, completedJson: String?, dismiss: Boolean) -> Boolean)? = null,
    val focusQuietSet: ((pluginId: String, untilMs: Long?) -> Boolean)? = null,
    val calendarDraft: (suspend (title: String, startMs: Long, endMs: Long, location: String, notes: String) -> Boolean)? = null,
    val offlineOcr: (suspend (pluginId: String, blobId: String) -> String)? = null,
    val offlineSpeech: (suspend (pluginId: String, blobId: String?) -> String)? = null,
    val schoolTool: (suspend (pluginId: String, toolName: String, argsJson: String) -> String)? = null,
    val userProfile: (() -> String)? = null,
    val readerExtension: ((pluginId: String) -> String)? = null,
    val secureStoreFactory: ((storeName: String) -> KeyValueStore)? = DEFAULT_SECURE_STORE_FACTORY,
    val keyValueFactory: (storeName: String) -> KeyValueStore = { name -> keyValueStore(name) },
    val agentTool: ((pluginId: String, method: String, argsJson: String) -> String)? = null,
    val themeSkin: (() -> String)? = null,
    val openRoute: ((routeId: String) -> Boolean)? = null,
    val openPluginPage: ((pluginId: String, page: String) -> Boolean)? = null,
    val openCampusBrowser: ((url: String) -> Boolean)? = null,
    val homeShortcut: ((pluginId: String, method: String, argsJson: String) -> String)? = null,
    val haptic: ((style: String) -> Boolean)? = null,
    val dialogSheet: (suspend (pluginId: String, method: String, argsJson: String) -> String)? = null,
    val networkStatus: (() -> String)? = null,
    val imageOps: (suspend (pluginId: String, method: String, argsJson: String) -> String)? = null,
    val dialer: ((phone: String) -> Boolean)? = null,
    val selfTodo: (suspend (pluginId: String, method: String, argsJson: String) -> String)? = null,
    val customScheduleDraft: (suspend (pluginId: String, method: String, argsJson: String) -> String)? = null,
    val judgeRead: (suspend (pluginId: String, method: String, argsJson: String) -> String)? = null,
    val campusActivity: (suspend (pluginId: String, method: String, argsJson: String) -> String)? = null,
    val communityRead: (suspend (pluginId: String, method: String, argsJson: String) -> String)? = null,
    val bulletinRead: (suspend (pluginId: String, method: String, argsJson: String) -> String)? = null,
    val agentHandoff: (suspend (pluginId: String, prompt: String, contextJson: String) -> Boolean)? = null,
    val qrScanPick: (suspend (pluginId: String) -> String?)? = null,
    val readerPageGrant: (suspend (pluginId: String, method: String, argsJson: String) -> String)? = null,
    val bundledGuide: (suspend (method: String, argsJson: String) -> String)? = null,
    val campusWeather: (suspend (argsJson: String) -> String)? = null,
    val campusMap: (suspend (method: String, argsJson: String) -> String)? = null,
    val zipCodec: BoundedZip.Codec? = null,
)

/**
 * Shared cross-platform capability router and policy gate (#1431).
 *
 * Enforces session generation checks, host-reserved denylist, reserved `cap.screen_guard`,
 * manifest declaration, explicit consent for sensitive/optional capabilities, user gestures,
 * clipboard write-only policy, external link scheme allowlist, read-only school tool allowlist,
 * CAS site allowlist, HTTP domain allowlist, and disable vs. uninstall storage lifecycle.
 */
class PluginSharedCapabilityHost(
    val delegates: PluginPlatformDelegates,
    val blobCache: PluginBlobCache = PluginBlobCache(),
) {
    private val lock = Any()
    private val grants = mutableMapOf<String, PluginCapabilityGrant>()
    private val storageStores = mutableMapOf<String, PluginStorageQuotaStore>()
    private val secureStores = mutableMapOf<String, KeyValueStore>()
    private val webVpnCodec = CampusWebVpnCodec { key, input, decrypt ->
        webVpnAesCfb128(key, input, decrypt)
    }

    fun registerPlugin(grant: PluginCapabilityGrant) {
        require(PLUGIN_ID_PATTERN.matches(grant.pluginId)) { "Invalid pluginId: ${grant.pluginId}" }
        require(grant.versionCode > 0) { "versionCode must be positive" }
        require(grant.generation >= 0L) { "generation must be non-negative" }
        val canonical = grant.copy(
            requiredCapabilities = canonicalSet(grant.requiredCapabilities),
            optionalCapabilities = canonicalSet(grant.optionalCapabilities),
            grantedCapabilities = canonicalSet(grant.grantedCapabilities),
            deniedCapabilities = canonicalSet(grant.deniedCapabilities),
        )
        val previous = synchronizedBlock(lock) {
            grants.put(canonical.pluginId, canonical)
        }
        if (previous != null && (previous.versionCode != canonical.versionCode || previous.generation != canonical.generation)) {
            runCatching { delegates.screenUx?.releasePlugin(canonical.pluginId) }
        }
    }

    /**
     * Revokes an active plugin grant.
     *
     * Disabling (`uninstall = false`) releases foreground leases, focus quiet requests, and
     * reminders while preserving `cap.storage`, `cap.secure_storage`, and cached blobs.
     * Uninstalling (`uninstall = true`) also clears plugin storage, secure storage, and blobs.
     */
    fun revokePlugin(pluginId: String, uninstall: Boolean = false) {
        require(PLUGIN_ID_PATTERN.matches(pluginId)) { "Invalid pluginId: $pluginId" }
        synchronizedBlock(lock) {
            grants.remove(pluginId)
        }
        try {
            runCatching { delegates.screenUx?.releasePlugin(pluginId) }
        } finally {
            try {
                runCatching { delegates.focusQuietSet?.invoke(pluginId, null) }
            } finally {
                try {
                    runCatching { delegates.reminderSync?.invoke(pluginId, null, null, true) }
                } finally {
                    if (uninstall) {
                        clearPluginData(pluginId)
                    }
                }
            }
        }
    }

    /** Returns true iff [pluginId] is currently active and permitted to invoke [capId]. */
    fun hasCapability(pluginId: String, capId: String): Boolean {
        if (!PLUGIN_ID_PATTERN.matches(pluginId)) return false
        val grant = synchronizedBlock(lock) { grants[pluginId] } ?: return false
        if (!grant.active) return false
        val canonical = PluginCapabilityMatrix.canonicalId(capId.trim())
        if (canonical in PluginCapabilityMatrix.HOST_RESERVED_CAPABILITIES) return false
        if (canonical == PluginCapabilityMatrix.CAP_SCREEN_GUARD) return false
        val spec = PluginCapabilityMatrix.specOf(canonical) ?: return false
        if (!isSupportedOnHost(spec)) return false
        return authorizationError(grant, spec, canonical) == null
    }

    suspend fun invoke(
        call: PluginCapabilityCall,
        capId: String,
        method: String,
        argsJson: String,
    ): String {
        if (!PLUGIN_ID_PATTERN.matches(call.pluginId)) return err("session_expired")
        val grant = synchronizedBlock(lock) { grants[call.pluginId] } ?: return err("session_expired")
        if (!grant.active || grant.versionCode != call.versionCode || grant.generation != call.generation) {
            return err("session_expired")
        }

        val canonical = PluginCapabilityMatrix.canonicalId(capId.trim())
        if (canonical in PluginCapabilityMatrix.HOST_RESERVED_CAPABILITIES) {
            return err("capability_reserved")
        }
        if (canonical == PluginCapabilityMatrix.CAP_SCREEN_GUARD) {
            return err("capability_unsupported")
        }
        val spec = PluginCapabilityMatrix.specOf(canonical) ?: return err("capability_not_declared")
        authorizationError(grant, spec, canonical)?.let { return err(it) }
        if (!isSupportedOnHost(spec)) return err("capability_unsupported")

        val methodTrimmed = method.trim()
        val methodLower = methodTrimmed.lowercase()

        // Enforce clipboard write-only policy before gesture check so read attempts always report write_only_capability.
        if (canonical == "cap.clipboard" && methodLower in CLIPBOARD_READ_METHODS) {
            return err("write_only_capability")
        }
        if (canonical in USER_GESTURE_CAPABILITIES && !call.inUserGesture) {
            return err("user_gesture_required")
        }

        val args = parseArgs(argsJson) ?: return err("invalid_arguments")

        return try {
            dispatch(grant, call, canonical, methodTrimmed, methodLower, args, argsJson)
        } catch (e: CancellationException) {
            throw e
        } catch (_: IllegalArgumentException) {
            err("invalid_arguments")
        } catch (_: Exception) {
            err("internal_error")
        }
    }

    private suspend fun dispatch(
        grant: PluginCapabilityGrant,
        call: PluginCapabilityCall,
        capId: String,
        method: String,
        methodLower: String,
        args: JsonObject,
        rawArgsJson: String,
    ): String = when (capId) {
        // Group 1 — Core & Host (6)
        "core.ui" -> handleCoreUi(methodLower)
        "core.meta" -> handleCoreMeta(grant)
        "core.pkg_file" -> handlePkgFile(call.pluginId, methodLower, args)
        "core.i18n" -> handleCoreI18n(methodLower, args)
        "core.campus_time" -> handleCoreCampusTime(methodLower, args)
        "core.theme_skin" -> handleCoreThemeSkin()
        // Group 2 — Navigation & Shared Content Pages (6)
        "cap.nav_page" -> handleNavPage(call, methodLower, args)
        "cap.nav_plugin" -> handleNavPlugin(call, args)
        "cap.campus_browser" -> handleCampusBrowser(grant, args)
        "cap.webvpn_url" -> handleWebVpnUrl(methodLower, args)
        "cap.bundled_guide" -> handleBundledGuide(method, methodLower, args, rawArgsJson)
        "cap.home_shortcut" -> handleHomeShortcut(call, method, methodLower, args, rawArgsJson)
        // Group 3 — Window, Feedback & Dialogs (4)
        "cap.feedback" -> handleFeedback(call.pluginId, methodLower, args)
        "cap.haptic" -> handleHaptic(args)
        "cap.screen_ux" -> handleScreenUx(call, methodLower, args)
        "cap.dialog_sheet" -> handleDialogSheet(call.pluginId, method, args, rawArgsJson)
        // Group 4 — Storage, Blob Cache & Backup (4)
        "cap.storage" -> handleStorage(call.pluginId, methodLower, args)
        "cap.secure_storage" -> handleSecureStorage(call.pluginId, methodLower, args)
        "cap.blob_cache" -> handleBlobCache(call.pluginId, methodLower, args)
        "cap.state_backup" -> handleStateBackup(call.pluginId, methodLower, args)
        // Group 5 — Codec, Barcode, Crypto, Pinyin, HTML & Markdown (6)
        "cap.codec" -> handleCodec(methodLower, args)
        "cap.barcode" -> handleBarcode(methodLower, args) ?: err("unsupported_method")
        "cap.crypto" -> handleCrypto(methodLower, args)
        "cap.pinyin_search" -> handlePinyinSearch(methodLower, args)
        "cap.html_parse" -> handleHtmlParse(methodLower, args)
        "cap.markdown" -> handleMarkdown(methodLower, args)
        // Group 6 — Network, CAS & Campus Wi-Fi (6)
        "cap.http" -> handleHttp(call.pluginId, grant.httpDomains, args, forceBlob = false)
        "cap.bg_download" -> handleHttp(call.pluginId, grant.httpDomains, args, forceBlob = true)
        "cap.cas_site" -> handleCasSite(grant, args)
        "cap.network_status" -> handleNetworkStatus()
        "cap.http_wifi_bind" -> handleWifiHttp(call.pluginId, grant.httpDomains, args)
        "cap.wifi_info" -> handleWifiInfo()
        // Group 7 — Files, PDF, Images & Archives (5)
        "cap.file_pick" -> handleFilePick(args)
        "cap.file_export" -> handleFileExport(call.pluginId, args)
        "cap.pdf_read" -> handlePdfRead(call.pluginId, args)
        "cap.image_ops" -> handleImageOps(call, method, methodLower, args, rawArgsJson)
        "cap.archive_read" -> handleArchiveRead(call.pluginId, methodLower, args)
        // Group 8 — System Handoffs (4)
        "cap.clipboard" -> handleClipboard(methodLower, args)
        "cap.share" -> handleShare(call.pluginId, args)
        "cap.external_link" -> handleExternalLink(args)
        "cap.dialer" -> handleDialer(args)
        // Group 9 — Reminders, Quiet, Calendar, Todo & Schedule Draft (5)
        "cap.reminder" -> handleReminder(call.pluginId, args)
        "cap.focus_quiet" -> handleFocusQuiet(call.pluginId, args)
        "cap.calendar_draft" -> handleCalendarDraft(call, methodLower, args)
        "cap.self_todo" -> handleSelfTodo(call.pluginId, method, rawArgsJson)
        "cap.custom_schedule_draft" -> handleCustomScheduleDraft(call.pluginId, method, rawArgsJson)
        // Group 10 — Academic Data (9)
        "cap.school_tool" -> handleSchoolTool(call.pluginId, method, args, rawArgsJson)
        "cap.user_profile" -> handleUserProfile()
        // Group 11 — Learning, LMS, Zyxf, Textbooks & Judge (6)
        "cap.reader_extension" -> handleReaderExtension(call.pluginId)
        "cap.reader_page_grant" -> handleReaderPageGrant(call.pluginId, method, args, rawArgsJson)
        "cap.judge_read" -> handleJudgeRead(call.pluginId, method, rawArgsJson)
        // Group 12 — Campus Life, Map, Weather & Directory (12)
        "cap.campus_map" -> handleCampusMap(method, methodLower, args, rawArgsJson)
        "cap.campus_weather" -> handleCampusWeather(method, methodLower, args, rawArgsJson)
        "cap.campus_activity" -> handleCampusActivity(call.pluginId, method, rawArgsJson)
        // Group 13 — Community, Bulletins, Pidai & QR Scan (5)
        "cap.community_read" -> handleCommunityRead(call.pluginId, method, rawArgsJson)
        "cap.bulletin_read" -> handleBulletinRead(call.pluginId, method, rawArgsJson)
        "cap.agent_tool" -> handleAgentTool(call.pluginId, method, rawArgsJson)
        "cap.agent_handoff" -> handleAgentHandoff(call.pluginId, args)
        "cap.qr_scan_pick" -> handleQrScanPick(call.pluginId)
        // Group 14 — Offline Recognition (2)
        "cap.offline_ocr" -> handleOfflineOcr(call.pluginId, args)
        "cap.offline_speech" -> handleOfflineSpeech(call.pluginId, args)
        // Remaining 19 granular read-only school-tool capabilities (campus_map/campus_weather handled above)
        else -> {
            val allowed = PluginCapabilityMatrix.GRANULAR_SCHOOL_TOOL_CAPABILITIES[capId]
                ?: return err("capability_not_declared")
            handleGranularSchoolTool(call.pluginId, allowed, method, methodLower, args, rawArgsJson)
        }
    }

    private fun handleCoreUi(methodLower: String): String = when (methodLower) {
        "theme", "gettheme", "get" -> buildJsonObject {
            put("ok", true)
            put("isDark", delegates.isDarkTheme())
            put("primaryColor", delegates.primaryColor())
        }.toString()
        "back", "registerback", "unregisterback", "handleback" -> buildJsonObject {
            put("ok", true)
            put("handled", true)
        }.toString()
        else -> err("unsupported_method")
    }

    private fun handleCoreMeta(grant: PluginCapabilityGrant): String = buildJsonObject {
        put("ok", true)
        put("pluginId", grant.pluginId)
        put("versionCode", grant.versionCode)
        put("generation", grant.generation)
        put("platform", delegates.platform.name.lowercase())
        put("hostVersion", delegates.hostVersion)
        put("capabilities", buildJsonArray {
            PluginCapabilityMatrix.ALL_CAPABILITY_IDS
                .filter { hasCapability(grant.pluginId, it) }
                .sorted()
                .forEach { add(JsonPrimitive(it)) }
        })
    }.toString()

    private fun handlePkgFile(pluginId: String, methodLower: String, args: JsonObject): String {
        if (methodLower != "read" && methodLower != "open" && methodLower != "get") {
            return err("unsupported_method")
        }
        val path = args["path"].pluginStringValue ?: return err("invalid_arguments")
        if (!isSafePluginPath(path)) return err("bad_path")
        val bytes = delegates.readPackageFile(pluginId, path) ?: return err("file_not_found")
        return buildJsonObject {
            put("ok", true)
            put("path", path)
            put("size", bytes.size)
            put("base64", Base64.encode(bytes))
        }.toString()
    }

    private fun handleFeedback(pluginId: String, methodLower: String, args: JsonObject): String =
        when (methodLower) {
            "toast", "message", "brief" -> {
                val msg = args["message"].pluginStringValue ?: return err("invalid_arguments")
                delegates.feedback.toast(msg)
                okEmpty()
            }
            "failure", "error" -> {
                val msg = args["message"].pluginStringValue ?: return err("invalid_arguments")
                delegates.feedback.failure(msg)
                okEmpty()
            }
            "log" -> {
                val msg = args["message"].pluginStringValue ?: return err("invalid_arguments")
                val level = args["level"].pluginStringValue ?: "debug"
                delegates.feedback.log(level, "Plugin/$pluginId", msg)
                okEmpty()
            }
            "haptic" -> {
                val style = args["style"].pluginStringValue ?: "light"
                buildJsonObject {
                    put("ok", true)
                    put("supported", delegates.feedback.haptic(style))
                }.toString()
            }
            else -> err("unsupported_method")
        }

    private fun handleScreenUx(
        call: PluginCapabilityCall,
        methodLower: String,
        args: JsonObject,
    ): String {
        val ux = delegates.screenUx ?: return err("capability_unsupported")
        return when (methodLower) {
            "update", "acquire", "set" -> {
                val keepScreenOn = args["keepScreenOn"].pluginBoolValue
                val brightness = args["brightness"].strictDoubleOrNull()?.toFloat()
                val sensitiveContent = args["sensitiveContent"].pluginBoolValue
                ux.update(call.pluginId, call.sessionId, keepScreenOn, brightness, sensitiveContent)
            }
            "release", "clear" -> {
                ux.releaseSession(call.pluginId, call.sessionId)
                okEmpty()
            }
            else -> err("unsupported_method")
        }
    }

    private fun handleStorage(pluginId: String, methodLower: String, args: JsonObject): String {
        val store = storageStoreFor(pluginId)
        return when (methodLower) {
            "read", "get" -> {
                val key = args["key"].pluginStringValue ?: return err("invalid_arguments")
                val value = store.read(key)
                buildJsonObject {
                    put("ok", true)
                    if (value == null) put("value", JsonNull) else put("value", value)
                }.toString()
            }
            "write", "set", "put" -> {
                val key = args["key"].pluginStringValue ?: return err("invalid_arguments")
                val value = args["value"].pluginStringValue ?: return err("invalid_arguments")
                try {
                    store.write(key, value)
                } catch (_: IllegalArgumentException) {
                    return err("quota_exceeded")
                }
                buildJsonObject {
                    put("ok", true)
                    put("usedBytes", store.usedBytes())
                }.toString()
            }
            "remove", "delete" -> {
                val key = args["key"].pluginStringValue ?: return err("invalid_arguments")
                store.remove(key)
                okEmpty()
            }
            "keys", "list" -> buildJsonObject {
                put("ok", true)
                put("keys", buildJsonArray { store.keys().forEach { add(JsonPrimitive(it)) } })
            }.toString()
            "stat", "usage" -> buildJsonObject {
                put("ok", true)
                put("usedBytes", store.usedBytes())
                put("maxBytes", store.maxTotalBytes)
            }.toString()
            else -> err("unsupported_method")
        }
    }

    private fun handleSecureStorage(pluginId: String, methodLower: String, args: JsonObject): String {
        val store = secureStoreFor(pluginId) ?: return err("capability_unsupported")
        return when (methodLower) {
            "read", "get" -> {
                val key = args["key"].pluginStringValue ?: return err("invalid_arguments")
                validateSecureKey(key) ?: return err("invalid_arguments")
                val value = store.withFreshSnapshot { store.getString(key) }
                buildJsonObject {
                    put("ok", true)
                    if (value == null) put("value", JsonNull) else put("value", value)
                }.toString()
            }
            "write", "set", "put" -> {
                val key = args["key"].pluginStringValue ?: return err("invalid_arguments")
                val value = args["value"].pluginStringValue ?: return err("invalid_arguments")
                validateSecureKey(key) ?: return err("invalid_arguments")
                if (value.encodeToByteArray().size > MAX_SECURE_VALUE_BYTES) return err("quota_exceeded")
                store.withFreshSnapshot { store.putStringDurably(key, value) }
                okEmpty()
            }
            "remove", "delete" -> {
                val key = args["key"].pluginStringValue ?: return err("invalid_arguments")
                validateSecureKey(key) ?: return err("invalid_arguments")
                store.withFreshSnapshot { store.remove(key) }
                okEmpty()
            }
            "keys", "list" -> buildJsonObject {
                put("ok", true)
                put("keys", buildJsonArray {
                    store.withFreshSnapshot {
                        store.keys()
                            .filterNot { it.endsWith(RESERVED_WRITTEN_AT_SUFFIX) }
                            .sorted()
                            .forEach { add(JsonPrimitive(it)) }
                    }
                })
            }.toString()
            else -> err("unsupported_method")
        }
    }

    private fun handleCodec(methodLower: String, args: JsonObject): String = when (methodLower) {
        "base64encode" -> {
            val bytes = readBytesArg(args) ?: return err("invalid_arguments")
            buildJsonObject {
                put("ok", true)
                put("result", Base64.encode(bytes))
            }.toString()
        }
        "base64decode" -> {
            val encoded = args["data"].pluginStringValue ?: return err("invalid_arguments")
            val decoded = runCatching { Base64.decode(encoded) }.getOrNull() ?: return err("decode_failed")
            buildJsonObject {
                put("ok", true)
                put("base64", Base64.encode(decoded))
                put("size", decoded.size)
            }.toString()
        }
        "base64urlencode" -> {
            val bytes = readBytesArg(args) ?: return err("invalid_arguments")
            buildJsonObject {
                put("ok", true)
                put("result", base64UrlEncode(bytes))
            }.toString()
        }
        "base64urldecode" -> {
            val encoded = args["data"].pluginStringValue ?: return err("invalid_arguments")
            val decoded = base64UrlDecode(encoded) ?: return err("decode_failed")
            buildJsonObject {
                put("ok", true)
                put("base64", Base64.encode(decoded))
                put("size", decoded.size)
            }.toString()
        }
        "deflate" -> {
            val bytes = readBytesArg(args) ?: return err("invalid_arguments")
            val compressed = deflateBytes(bytes) ?: return err("encode_failed")
            buildJsonObject {
                put("ok", true)
                put("base64", Base64.encode(compressed))
                put("size", compressed.size)
            }.toString()
        }
        "inflate" -> {
            val b64 = args["dataBase64"].pluginStringValue ?: return err("invalid_arguments")
            val maxBytes = (args["maxBytes"].strictLongOrNull() ?: DEFAULT_INFLATE_MAX_BYTES.toLong())
                .coerceIn(1L, MAX_INFLATE_BYTES.toLong())
                .toInt()
            val compressed = runCatching { Base64.decode(b64) }.getOrNull() ?: return err("decode_failed")
            val raw = inflateBytes(compressed, maxBytes) ?: return err("decode_failed")
            buildJsonObject {
                put("ok", true)
                put("base64", Base64.encode(raw))
                put("size", raw.size)
            }.toString()
        }
        else -> handleBarcode(methodLower, args) ?: err("unsupported_method")
    }

    private fun handleBarcode(methodLower: String, args: JsonObject): String? = when (methodLower) {
        "qrencode" -> {
            val text = args["text"].pluginStringValue ?: return err("invalid_arguments")
            val matrix = qrCodeModules(text) ?: return err("encode_failed")
            buildJsonObject {
                put("ok", true)
                put("width", matrix.width)
                put("height", matrix.height)
                put("rows", buildJsonArray {
                    for (y in 0 until matrix.height) {
                        val row = CharArray(matrix.width) { x -> if (matrix[x, y]) '1' else '0' }.concatToString()
                        add(JsonPrimitive(row))
                    }
                })
            }.toString()
        }
        "code128encode" -> {
            val text = args["text"].pluginStringValue ?: return err("invalid_arguments")
            val matrix = code128Modules(text) ?: return err("encode_failed")
            val bits = CharArray(matrix.width) { x -> if (matrix[x, 0]) '1' else '0' }.concatToString()
            buildJsonObject {
                put("ok", true)
                put("width", matrix.width)
                put("height", matrix.height)
                put("bits", bits)
            }.toString()
        }
        "qrdecode" -> {
            val width = args["width"].strictIntOrNull() ?: return err("invalid_arguments")
            val height = args["height"].strictIntOrNull() ?: return err("invalid_arguments")
            if (width <= 0 || height <= 0 || width.toLong() * height.toLong() > MAX_QR_PIXELS) {
                return err("invalid_arguments")
            }
            val arr = args["pixels"] as? JsonArray ?: return err("invalid_arguments")
            if (arr.size != width * height) return err("invalid_arguments")
            val pixels = IntArray(arr.size)
            for (i in arr.indices) {
                pixels[i] = arr[i].strictIntOrNull() ?: return err("invalid_arguments")
            }
            val text = qrDecodeArgb(pixels, width, height)
            buildJsonObject {
                put("ok", true)
                if (text == null) put("text", JsonNull) else put("text", text)
            }.toString()
        }
        else -> null
    }

    private fun handleCrypto(methodLower: String, args: JsonObject): String = when (methodLower) {
        "sha1" -> digestJson(PluginCryptoOps.sha1(readBytesArg(args) ?: return err("invalid_arguments")))
        "sha256" -> digestJson(PluginCryptoOps.sha256(readBytesArg(args) ?: return err("invalid_arguments")))
        "md5" -> digestJson(PluginCryptoOps.md5(readBytesArg(args) ?: return err("invalid_arguments")))
        "hmacmd5" -> {
            val key = readBytesArg(args, base64Key = "keyBase64", textKey = "key") ?: return err("invalid_arguments")
            val data = readBytesArg(args, base64Key = "dataBase64", textKey = "data") ?: return err("invalid_arguments")
            digestJson(PluginCryptoOps.hmacMd5(key, data))
        }
        "hmacsha256" -> {
            val key = readBytesArg(args, base64Key = "keyBase64", textKey = "key") ?: return err("invalid_arguments")
            val data = readBytesArg(args, base64Key = "dataBase64", textKey = "data") ?: return err("invalid_arguments")
            digestJson(PluginCryptoOps.hmacSha256(key, data))
        }
        "aescbc128encrypt" -> {
            val key = decodeBase64Arg(args, "keyBase64") ?: return err("invalid_arguments")
            val iv = decodeBase64Arg(args, "ivBase64") ?: return err("invalid_arguments")
            val data = decodeBase64Arg(args, "dataBase64") ?: return err("invalid_arguments")
            bytesJson(PluginCryptoOps.aesCbc128Encrypt(key, iv, data))
        }
        "aescbc128decrypt" -> {
            val key = decodeBase64Arg(args, "keyBase64") ?: return err("invalid_arguments")
            val iv = decodeBase64Arg(args, "ivBase64") ?: return err("invalid_arguments")
            val data = decodeBase64Arg(args, "dataBase64") ?: return err("invalid_arguments")
            bytesJson(PluginCryptoOps.aesCbc128Decrypt(key, iv, data))
        }
        "aesgcmencrypt" -> {
            val key = decodeBase64Arg(args, "keyBase64") ?: return err("invalid_arguments")
            val iv = decodeBase64Arg(args, "ivBase64") ?: return err("invalid_arguments")
            val aad = args["aadBase64"].pluginStringValue?.let {
                runCatching { Base64.decode(it) }.getOrNull() ?: return err("invalid_arguments")
            } ?: ByteArray(0)
            val data = decodeBase64Arg(args, "dataBase64") ?: return err("invalid_arguments")
            bytesJson(PluginCryptoOps.aesGcmEncrypt(key, iv, aad, data))
        }
        "aesgcmdecrypt" -> {
            val key = decodeBase64Arg(args, "keyBase64") ?: return err("invalid_arguments")
            val iv = decodeBase64Arg(args, "ivBase64") ?: return err("invalid_arguments")
            val aad = args["aadBase64"].pluginStringValue?.let {
                runCatching { Base64.decode(it) }.getOrNull() ?: return err("invalid_arguments")
            } ?: ByteArray(0)
            val data = decodeBase64Arg(args, "dataBase64") ?: return err("invalid_arguments")
            bytesJson(PluginCryptoOps.aesGcmDecrypt(key, iv, aad, data))
        }
        "randombytes" -> {
            val length = args["length"].strictIntOrNull() ?: return err("invalid_arguments")
            val bytes = PluginCryptoOps.randomBytes(length)
            buildJsonObject {
                put("ok", true)
                put("base64", Base64.encode(bytes))
                put("hex", bytes.toHex())
            }.toString()
        }
        else -> err("unsupported_method")
    }

    private suspend fun handleHttp(
        pluginId: String,
        allowedDomains: Set<String>,
        args: JsonObject,
        forceBlob: Boolean,
    ): String {
        val transport = delegates.httpTransport ?: return err("capability_unsupported")
        return executeHttpWithTransport(pluginId, allowedDomains, args, forceBlob, transport)
    }

    private suspend fun handleWifiHttp(
        pluginId: String,
        allowedDomains: Set<String>,
        args: JsonObject,
    ): String {
        val wifi = delegates.wifi ?: return err("capability_unsupported")
        return executeHttpWithTransport(pluginId, allowedDomains, args, forceBlob = false, wifi::requestWifiBound)
    }

    private suspend fun executeHttpWithTransport(
        pluginId: String,
        allowedDomains: Set<String>,
        args: JsonObject,
        forceBlob: Boolean,
        transport: suspend (PluginHttpRequest) -> PluginHttpResponse,
    ): String {
        val url = args["url"].pluginStringValue ?: return err("bad_url")
        val method = args["method"].pluginStringValue ?: "GET"
        val headersObj = args["headers"]
        val headers = if (headersObj == null || headersObj is JsonNull) {
            emptyMap()
        } else if (headersObj is JsonObject) {
            val map = LinkedHashMap<String, String>(headersObj.size)
            for ((k, v) in headersObj) {
                map[k] = v.pluginStringValue ?: return err("bad_headers")
            }
            map
        } else {
            return err("bad_headers")
        }
        val body = args["body"]?.takeUnless { it is JsonNull }?.let {
            it.pluginStringValue ?: return err("invalid_arguments")
        }
        val responseToBlob = forceBlob || (args["responseToBlob"].pluginBoolValue == true)
        val fileName = args["fileName"].pluginStringValue.orEmpty()
        return PluginHttpCapability.execute(
            pluginId = pluginId,
            allowedDomains = allowedDomains,
            method = method,
            url = url,
            headers = headers,
            body = body,
            responseToBlob = responseToBlob,
            fileName = fileName,
            blobCache = blobCache,
            transport = transport,
        )
    }

    private suspend fun handleCasSite(grant: PluginCapabilityGrant, args: JsonObject): String {
        val siteId = args["siteId"].pluginStringValue?.trim() ?: return err("unknown_site")
        if (siteId !in grant.casSiteIds) return err("unknown_site")
        val method = args["method"].pluginStringValue ?: "GET"
        val url = args["url"].pluginStringValue ?: return err("bad_url")
        if (PluginHttpCapability.parseHttpsUrl(url) == null) return err("bad_url")
        val headersJson = args["headers"]?.toString() ?: "{}"
        val body = args["body"]?.takeUnless { it is JsonNull }?.pluginStringValue
        val siteFn = delegates.siteRequest ?: return err("capability_unsupported")
        return siteFn(grant.pluginId, siteId, method, url, headersJson, body)
    }

    private fun handleWifiInfo(): String {
        val wifi = delegates.wifi ?: return err("capability_unsupported")
        val info = wifi.info() ?: return err("capability_unsupported")
        return buildJsonObject {
            put("ok", true)
            put("info", runCatching { Json.parseToJsonElement(info) }.getOrElse { JsonPrimitive(info) })
        }.toString()
    }

    private suspend fun handleFilePick(args: JsonObject): String {
        val picker = delegates.filePick ?: return err("capability_unsupported")
        val mimeTypes = (args["mimeTypes"] as? JsonArray)?.mapNotNull { it.pluginStringValue }.orEmpty()
        val multiple = args["multiple"].pluginBoolValue ?: false
        val files = picker(mimeTypes, multiple)
        return buildJsonObject {
            put("ok", true)
            put("files", buildJsonArray {
                files.forEach { stat -> add(stat.toJson()) }
            })
        }.toString()
    }

    private suspend fun handleFileExport(pluginId: String, args: JsonObject): String {
        val exporter = delegates.fileExport ?: return err("capability_unsupported")
        val name = args["name"].pluginStringValue?.takeIf { it.isNotBlank() } ?: return err("invalid_arguments")
        val mime = args["mimeType"].pluginStringValue.orEmpty().ifBlank { "application/octet-stream" }
        val blobId = args["blobId"].pluginStringValue
        val data = if (blobId != null) {
            val stat = blobCache.stat(pluginId, blobId) ?: return err("blob_not_found")
            readFullOwnedBlob(pluginId, blobId, stat.size) ?: return err("blob_not_found")
        } else {
            val decoded = decodeBase64Arg(args, "dataBase64") ?: return err("invalid_arguments")
            if (decoded.size > PluginHttpCapability.MAX_BLOB_RESPONSE_BYTES) return err("response_too_large")
            decoded
        }
        val exported = exporter(name, mime, data)
        return buildJsonObject {
            put("ok", true)
            put("exported", exported)
        }.toString()
    }

    private suspend fun handlePdfRead(pluginId: String, args: JsonObject): String {
        val reader = delegates.pdfRead ?: return err("capability_unsupported")
        val blobId = args["blobId"].pluginStringValue
        if (blobId != null && blobCache.stat(pluginId, blobId) == null) return err("blob_not_found")
        val pageIndex = args["pageIndex"]?.takeUnless { it is JsonNull }?.strictIntOrNull()
        return reader(pluginId, blobId, pageIndex)
    }

    private fun handleBlobCache(pluginId: String, methodLower: String, args: JsonObject): String =
        when (methodLower) {
            "put" -> {
                val data = decodeBase64Arg(args, "dataBase64") ?: return err("invalid_arguments")
                val mime = args["mimeType"].pluginStringValue.orEmpty()
                val name = args["name"].pluginStringValue.orEmpty()
                val stat = try {
                    blobCache.put(pluginId, data, mime, name)
                } catch (_: IllegalArgumentException) {
                    return err("quota_exceeded")
                }
                buildJsonObject {
                    put("ok", true)
                    put("blob", stat.toJson())
                }.toString()
            }
            "append" -> {
                val blobId = args["blobId"].pluginStringValue ?: return err("invalid_arguments")
                val chunk = decodeBase64Arg(args, "dataBase64") ?: return err("invalid_arguments")
                val stat = try {
                    blobCache.append(pluginId, blobId, chunk) ?: return err("blob_not_found")
                } catch (_: IllegalArgumentException) {
                    return err("quota_exceeded")
                }
                buildJsonObject {
                    put("ok", true)
                    put("blob", stat.toJson())
                }.toString()
            }
            "stat" -> {
                val blobId = args["blobId"].pluginStringValue ?: return err("invalid_arguments")
                val stat = blobCache.stat(pluginId, blobId) ?: return err("blob_not_found")
                buildJsonObject {
                    put("ok", true)
                    put("blob", stat.toJson())
                }.toString()
            }
            "readrange", "read" -> {
                val blobId = args["blobId"].pluginStringValue ?: return err("invalid_arguments")
                val offset = args["offset"].strictLongOrNull() ?: 0L
                val length = args["length"].strictIntOrNull() ?: return err("invalid_arguments")
                val chunk = blobCache.readRange(pluginId, blobId, offset, length) ?: return err("blob_not_found")
                buildJsonObject {
                    put("ok", true)
                    put("offset", offset)
                    put("size", chunk.size)
                    put("base64", Base64.encode(chunk))
                }.toString()
            }
            "release", "delete", "remove" -> {
                val blobId = args["blobId"].pluginStringValue ?: return err("invalid_arguments")
                if (!blobCache.release(pluginId, blobId)) return err("blob_not_found")
                buildJsonObject {
                    put("ok", true)
                    put("released", true)
                }.toString()
            }
            "usage", "quota" -> buildJsonObject {
                put("ok", true)
                put("usedBytes", blobCache.usedBytes(pluginId))
                put("maxBytes", blobCache.maxBytesPerPlugin)
            }.toString()
            else -> err("unsupported_method")
        }

    private fun handleClipboard(methodLower: String, args: JsonObject): String {
        if (methodLower !in CLIPBOARD_WRITE_METHODS) return err("unsupported_method")
        val text = args["text"].pluginStringValue ?: return err("invalid_arguments")
        val writer = delegates.clipboardWrite ?: return err("capability_unsupported")
        return buildJsonObject {
            put("ok", true)
            put("written", writer(text))
        }.toString()
    }

    private suspend fun handleShare(pluginId: String, args: JsonObject): String {
        val shareFn = delegates.share ?: return err("capability_unsupported")
        val title = args["title"].pluginStringValue.orEmpty()
        val text = args["text"].pluginStringValue.orEmpty()
        val blobId = args["blobId"].pluginStringValue
        if (blobId != null && blobCache.stat(pluginId, blobId) == null) return err("blob_not_found")
        return buildJsonObject {
            put("ok", true)
            put("shared", shareFn(title, text, blobId))
        }.toString()
    }

    private fun handleExternalLink(args: JsonObject): String {
        val url = args["url"].pluginStringValue?.trim() ?: return err("invalid_arguments")
        if (!isAllowedExternalLink(url)) return err("scheme_not_allowed")
        val opener = delegates.externalLink ?: return err("capability_unsupported")
        return buildJsonObject {
            put("ok", true)
            put("opened", opener(url))
        }.toString()
    }

    private fun handleReminder(pluginId: String, args: JsonObject): String {
        val syncFn = delegates.reminderSync ?: return err("capability_unsupported")
        val nextJson = args["next"]?.takeUnless { it is JsonNull }?.toString()
        val completedJson = args["completed"]?.takeUnless { it is JsonNull }?.toString()
        val dismiss = args["dismiss"].pluginBoolValue ?: false
        return buildJsonObject {
            put("ok", true)
            put("synced", syncFn(pluginId, nextJson, completedJson, dismiss))
        }.toString()
    }

    private fun handleFocusQuiet(pluginId: String, args: JsonObject): String {
        val setter = delegates.focusQuietSet ?: return err("capability_unsupported")
        val untilEl = args["untilMs"]
        val untilMs = if (untilEl == null || untilEl is JsonNull) null else untilEl.strictLongOrNull() ?: return err("invalid_arguments")
        return buildJsonObject {
            put("ok", true)
            put("updated", setter(pluginId, untilMs))
        }.toString()
    }

    private suspend fun handleCalendarDraft(
        call: PluginCapabilityCall,
        methodLower: String,
        args: JsonObject,
    ): String {
        val title = args["title"].pluginStringValue?.takeIf { it.isNotBlank() } ?: return err("invalid_arguments")
        val startMs = args["startMs"].strictLongOrNull() ?: return err("invalid_arguments")
        val endMs = args["endMs"].strictLongOrNull() ?: return err("invalid_arguments")
        if (endMs < startMs) return err("invalid_arguments")
        val location = args["location"].pluginStringValue.orEmpty()
        val notes = args["notes"].pluginStringValue.orEmpty()
        return when (methodLower) {
            "buildics", "ics" -> {
                val allDay = args["allDay"].pluginBoolValue ?: false
                val uid = args["uid"].pluginStringValue?.takeIf { it.isNotBlank() }
                    ?: "${call.pluginId}-${startMs}@xjtu-toolbox"
                val ics = buildCalendarIcs(
                    uid = uid,
                    title = title,
                    startMs = startMs,
                    endMs = endMs,
                    location = location,
                    notes = notes,
                    allDay = allDay,
                )
                buildJsonObject {
                    put("ok", true)
                    put("ics", ics)
                    put("fileName", "event.ics")
                    put("mimeType", "text/calendar")
                }.toString()
            }
            "create", "open", "opendraft", "draft" -> {
                if (!call.inUserGesture) return err("user_gesture_required")
                val draftFn = delegates.calendarDraft ?: return err("capability_unsupported")
                buildJsonObject {
                    put("ok", true)
                    put("opened", draftFn(title, startMs, endMs, location, notes))
                }.toString()
            }
            else -> err("unsupported_method")
        }
    }

    private suspend fun handleOfflineOcr(pluginId: String, args: JsonObject): String {
        val ocr = delegates.offlineOcr ?: return err("capability_unsupported")
        val blobId = args["blobId"].pluginStringValue ?: return err("invalid_arguments")
        if (blobCache.stat(pluginId, blobId) == null) return err("blob_not_found")
        return ocr(pluginId, blobId)
    }

    private suspend fun handleOfflineSpeech(pluginId: String, args: JsonObject): String {
        val speech = delegates.offlineSpeech ?: return err("capability_unsupported")
        val blobId = args["blobId"].pluginStringValue
        if (blobId != null && blobCache.stat(pluginId, blobId) == null) return err("blob_not_found")
        return speech(pluginId, blobId)
    }

    private suspend fun handleSchoolTool(
        pluginId: String,
        method: String,
        args: JsonObject,
        rawArgsJson: String,
    ): String {
        val explicitTool = args["tool"].pluginStringValue ?: args["name"].pluginStringValue
        val toolName = (explicitTool ?: method.takeUnless { it.lowercase() in GENERIC_CALL_METHODS }).orEmpty().trim()
        if (toolName !in PluginCapabilityMatrix.READ_ONLY_SCHOOL_TOOLS) {
            return err("tool_not_allowed")
        }
        val toolFn = delegates.schoolTool ?: return err("capability_unsupported")
        val toolArgsJson = args["args"]?.toString() ?: rawArgsJson.ifBlank { "{}" }
        return toolFn(pluginId, toolName, toolArgsJson)
    }

    private fun handleUserProfile(): String {
        val profileFn = delegates.userProfile ?: return err("capability_unsupported")
        return profileFn()
    }

    private fun handleAgentTool(pluginId: String, method: String, rawArgsJson: String): String {
        val agentFn = delegates.agentTool ?: return err("capability_unsupported")
        return agentFn(pluginId, method, rawArgsJson)
    }

    private fun handleReaderExtension(pluginId: String): String {
        val readerFn = delegates.readerExtension ?: return err("capability_unsupported")
        return readerFn(pluginId)
    }

    private fun handleCoreI18n(methodLower: String, args: JsonObject): String = when (methodLower) {
        "locale", "get", "info" -> buildJsonObject {
            put("ok", true)
            put("locale", AppLocale.current.tag)
            put("preference", AppLocale.preference.storageKey)
        }.toString()
        "formatbytesize", "bytesize" -> {
            val bytes = args["bytes"].strictLongOrNull() ?: return err("invalid_arguments")
            if (bytes < 0L) return err("invalid_arguments")
            buildJsonObject {
                put("ok", true)
                put("bytes", bytes)
                put("formatted", formatByteSize(bytes))
            }.toString()
        }
        "formatnumber", "number" -> {
            val value = args["value"].strictDoubleOrNull() ?: return err("invalid_arguments")
            val digits = (args["digits"].strictIntOrNull() ?: 2).coerceIn(0, 8)
            buildJsonObject {
                put("ok", true)
                put("formatted", formatFixed(value, digits))
            }.toString()
        }
        else -> err("unsupported_method")
    }

    private fun handleCoreCampusTime(methodLower: String, args: JsonObject): String = when (methodLower) {
        "now", "get", "info" -> {
            val epochMs = args["epochMs"]?.takeUnless { it is JsonNull }?.let {
                it.strictLongOrNull() ?: return err("invalid_arguments")
            } ?: Clock.System.now().toEpochMilliseconds()
            val dt = campusDateTimeOf(epochMs)
            val date = dt.date
            val month = date.month.ordinal + 1
            val minuteOfDay = dt.hour * 60 + dt.minute
            val termCode = XjtuTime.expectedTermCode(date)
            buildJsonObject {
                put("ok", true)
                put("timeZoneId", CAMPUS_TIME_ZONE_ID)
                put("epochMs", epochMs)
                put("isoDate", date.toString())
                put("isoTime", "${formatTwoDigits(dt.hour)}:${formatTwoDigits(dt.minute)}:${formatTwoDigits(dt.second)}")
                put("isoDateTime", "$date" + "T${formatTwoDigits(dt.hour)}:${formatTwoDigits(dt.minute)}:${formatTwoDigits(dt.second)}+08:00")
                put("clockText", campusClockText(epochMs))
                put("minuteOfDay", minuteOfDay)
                put("minuteOfDayText", minuteOfDayText(minuteOfDay))
                put("weekdayIso", date.dayOfWeek.ordinal + 1)
                put("year", date.year)
                put("month", month)
                put("day", date.day)
                put("hour", dt.hour)
                put("minute", dt.minute)
                put("second", dt.second)
                put("isSummerTime", XjtuTime.isSummerTime(month))
                put("academicYear", XjtuTime.currentAcademicYear(date))
                if (termCode == null) put("expectedTermCode", JsonNull) else put("expectedTermCode", termCode)
                val solarTerm = SolarTerms.of(date)
                if (solarTerm == null) put("solarTerm", JsonNull) else put("solarTerm", solarTerm)
                put("isDeviceOnCampusTime", isDeviceOnCampusTime())
            }.toString()
        }
        "periods", "schedule", "classtimes" -> {
            val summer = args["summer"].pluginBoolValue ?: XjtuTime.isSummerTime()
            buildJsonObject {
                put("ok", true)
                put("isSummerTime", summer)
                put("periods", buildJsonArray {
                    for ((section, t) in XjtuTime.getAllTimes(summer)) {
                        add(buildJsonObject {
                            put("section", section)
                            put("start", t.start.toString())
                            put("end", t.end.toString())
                            put("attendanceStart", t.attendanceStart.toString())
                            put("attendanceEnd", t.attendanceEnd.toString())
                        })
                    }
                })
            }.toString()
        }
        "term", "academicterm" -> {
            val label = args["label"].pluginStringValue
            if (label != null) {
                val startYear = TermYears.academicStartYear(label)
                return buildJsonObject {
                    put("ok", true)
                    put("label", label)
                    if (startYear == null) put("academicYear", JsonNull) else put("academicYear", startYear)
                    put("displayTerm", XjtuTime.displayTerm(label))
                }.toString()
            }
            val date = parseOptionalLocalDate(args["date"]) ?: return err("invalid_arguments")
            val termCode = XjtuTime.expectedTermCode(date)
            buildJsonObject {
                put("ok", true)
                put("date", date.toString())
                put("academicYear", XjtuTime.currentAcademicYear(date))
                if (termCode == null) {
                    put("expectedTermCode", JsonNull)
                    put("displayTerm", JsonNull)
                } else {
                    put("expectedTermCode", termCode)
                    put("displayTerm", XjtuTime.displayTerm(termCode))
                }
            }.toString()
        }
        "solarterm" -> {
            val date = parseOptionalLocalDate(args["date"]) ?: return err("invalid_arguments")
            val term = SolarTerms.of(date)
            buildJsonObject {
                put("ok", true)
                put("date", date.toString())
                if (term == null) put("solarTerm", JsonNull) else put("solarTerm", term)
            }.toString()
        }
        "sectionscale" -> {
            val minuteOfDay = args["minuteOfDay"].strictIntOrNull() ?: return err("invalid_arguments")
            val summer = args["summer"].pluginBoolValue ?: XjtuTime.isSummerTime()
            buildJsonObject {
                put("ok", true)
                put("minuteOfDay", minuteOfDay)
                put("isSummerTime", summer)
                put("scale", XjtuTime.sectionScaleOf(minuteOfDay, summer).toDouble())
            }.toString()
        }
        else -> err("unsupported_method")
    }

    private fun handleCoreThemeSkin(): String {
        delegates.themeSkin?.let { return it() }
        val isDark = delegates.isDarkTheme()
        val primary = delegates.primaryColor()
        val primaryHex = formatArgbHex(primary)
        return buildJsonObject {
            put("ok", true)
            put("skinId", "default")
            put("isDark", isDark)
            put("primaryColor", primary)
            put("primaryHex", primaryHex)
            put("backgroundHex", if (isDark) "#FF121212" else "#FFFFFFFF")
            put("surfaceHex", if (isDark) "#FF1E1E1E" else "#FFF7F7F7")
            put("onSurfaceHex", if (isDark) "#FFEAEAEA" else "#FF1C1C1C")
        }.toString()
    }

    private fun handleNavPage(call: PluginCapabilityCall, methodLower: String, args: JsonObject): String {
        if (methodLower == "listopenablepages" || methodLower == "list" || methodLower == "listpages") {
            return buildJsonObject {
                put("ok", true)
                put("routes", buildJsonArray {
                    PluginCapabilityMatrix.SAFE_OPENABLE_ROUTE_IDS.sorted().forEach { add(JsonPrimitive(it)) }
                })
            }.toString()
        }
        if (!call.inUserGesture) return err("user_gesture_required")
        if (methodLower != "open" && methodLower != "navigate" && methodLower != "go") {
            return err("unsupported_method")
        }
        val route = args["route"].pluginStringValue?.trim()
            ?: args["page"].pluginStringValue?.trim()
            ?: args["id"].pluginStringValue?.trim()
            ?: return err("invalid_arguments")
        if (!isSafeOpenableRoute(route)) return err("route_not_allowed")
        val parsed = appRouteOf(route) ?: return err("route_not_allowed")
        if (!isSafeOpenableRoute(parsed.id)) return err("route_not_allowed")
        val opener = delegates.openRoute ?: return err("capability_unsupported")
        return buildJsonObject {
            put("ok", true)
            put("opened", opener(parsed.id))
            put("route", parsed.id)
        }.toString()
    }

    private fun handleNavPlugin(call: PluginCapabilityCall, args: JsonObject): String {
        val targetPluginId = args["pluginId"].pluginStringValue?.trim() ?: call.pluginId
        if (!PLUGIN_ID_PATTERN.matches(targetPluginId)) return err("invalid_arguments")
        val page = args["page"].pluginStringValue?.trim().orEmpty()
        if (page.isNotEmpty() && !isSafePluginPath(page)) return err("bad_path")
        val opener = delegates.openPluginPage ?: return err("capability_unsupported")
        return buildJsonObject {
            put("ok", true)
            put("opened", opener(targetPluginId, page))
            put("pluginId", targetPluginId)
            put("page", page)
        }.toString()
    }

    private fun handleCampusBrowser(grant: PluginCapabilityGrant, args: JsonObject): String {
        val url = args["url"].pluginStringValue?.trim() ?: return err("bad_url")
        val parsed = PluginHttpCapability.parseHttpsUrl(url) ?: return err("bad_url")
        val allowedHosts = LinkedHashSet<String>()
        allowedHosts.add("xjtu.edu.cn")
        allowedHosts.add("*.xjtu.edu.cn")
        allowedHosts.addAll(grant.httpDomains)
        if (!PluginHttpCapability.isHostAllowed(parsed.host, allowedHosts)) {
            return err("domain_not_allowed")
        }
        val opener = delegates.openCampusBrowser ?: return err("capability_unsupported")
        return buildJsonObject {
            put("ok", true)
            put("opened", opener(parsed.normalizedUrl))
            put("url", parsed.normalizedUrl)
        }.toString()
    }

    private fun handleWebVpnUrl(methodLower: String, args: JsonObject): String {
        val url = args["url"].pluginStringValue?.trim() ?: return err("invalid_arguments")
        if (url.isEmpty() || url.any { it.isISOControl() || it.isWhitespace() || it == '\\' }) {
            return err("bad_url")
        }
        return when (methodLower) {
            "encode", "tovpnurl", "tovpn" -> {
                if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
                    return err("bad_url")
                }
                val converted = webVpnCodec.toVpnUrl(url)
                buildJsonObject {
                    put("ok", true)
                    put("url", converted)
                    put("isWebVpn", WebVpnUrl.isWebVpnUrl(converted))
                }.toString()
            }
            "decode", "fromvpnurl", "fromvpn" -> {
                val decoded = webVpnCodec.fromVpnUrl(url)?.let(::stripLoneRootSlash) ?: return err("decode_failed")
                buildJsonObject {
                    put("ok", true)
                    put("url", decoded)
                }.toString()
            }
            "iswebvpnurl", "check" -> buildJsonObject {
                put("ok", true)
                put("isWebVpn", WebVpnUrl.isWebVpnUrl(url))
            }.toString()
            else -> err("unsupported_method")
        }
    }

    private suspend fun handleBundledGuide(
        method: String,
        methodLower: String,
        args: JsonObject,
        rawArgsJson: String,
    ): String {
        delegates.bundledGuide?.let { return it(method, rawArgsJson) }
        return when (methodLower) {
            "tips", "listtips" -> {
                val query = args["query"].pluginStringValue?.trim().orEmpty()
                val safeOnly = args["safeOnly"].pluginBoolValue ?: true
                val tips = Tips.all.filter { tip ->
                    val routeOk = !safeOnly || tip.route?.id?.let(::isSafeOpenableRoute) != false
                    val queryOk = query.isEmpty() || PinyinSearch.bestMatch(listOf(tip.title, tip.body), query) != null
                    routeOk && queryOk
                }
                buildJsonObject {
                    put("ok", true)
                    put("tips", buildJsonArray {
                        tips.forEach { tip ->
                            add(buildJsonObject {
                                put("id", tip.id)
                                put("kind", tip.kind.name.lowercase())
                                put("title", tip.title)
                                put("body", tip.body)
                                val routeId = tip.route?.id?.takeIf { !safeOnly || isSafeOpenableRoute(it) }
                                if (routeId == null) put("route", JsonNull) else put("route", routeId)
                            })
                        }
                    })
                }.toString()
            }
            "read", "get" -> {
                val name = args["name"].pluginStringValue?.trim()?.ifEmpty { "campus-guide.md" } ?: "campus-guide.md"
                if (name !in ALLOWED_BUNDLED_GUIDES) return err("file_not_found")
                val text = runCatching { readBundledText(name) }.getOrNull() ?: return err("guide_unavailable")
                buildJsonObject {
                    put("ok", true)
                    put("name", name)
                    put("size", text.encodeToByteArray().size)
                    put("text", text)
                }.toString()
            }
            "search" -> {
                val query = args["query"].pluginStringValue?.trim()?.takeIf { it.isNotEmpty() }
                    ?: return err("invalid_arguments")
                val matchedTips = Tips.all.mapNotNull { tip ->
                    PinyinSearch.bestMatch(listOf(tip.title, tip.body), query)?.let { kind -> Triple(tip, kind, tip.route?.id) }
                }.sortedBy { it.second }.take(20)
                val guideText = runCatching { readBundledText("campus-guide.md") }.getOrNull()
                val sections = if (guideText != null) {
                    guideText.split("\n#").mapNotNull { block ->
                        val trimmed = block.trim()
                        if (trimmed.isEmpty()) return@mapNotNull null
                        if (trimmed.contains(query, ignoreCase = true) ||
                            PinyinSearch.match(trimmed.lineSequence().firstOrNull().orEmpty(), query) != null
                        ) {
                            trimmed.take(500)
                        } else {
                            null
                        }
                    }.take(10)
                } else {
                    emptyList()
                }
                buildJsonObject {
                    put("ok", true)
                    put("tips", buildJsonArray {
                        matchedTips.forEach { (tip, kind, routeId) ->
                            add(buildJsonObject {
                                put("id", tip.id)
                                put("title", tip.title)
                                put("body", tip.body)
                                put("kind", kind.name.lowercase())
                                val safeRoute = routeId?.takeIf { isSafeOpenableRoute(it) }
                                if (safeRoute == null) put("route", JsonNull) else put("route", safeRoute)
                            })
                        }
                    })
                    put("guideSections", buildJsonArray {
                        sections.forEach { add(JsonPrimitive(it)) }
                    })
                }.toString()
            }
            else -> err("unsupported_method")
        }
    }

    private fun handleHomeShortcut(
        call: PluginCapabilityCall,
        method: String,
        methodLower: String,
        args: JsonObject,
        rawArgsJson: String,
    ): String {
        val isPin = methodLower in HOME_SHORTCUT_PIN_METHODS
        if (isPin && !call.inUserGesture) return err("user_gesture_required")
        if (isPin) {
            args["route"].pluginStringValue?.trim()?.takeIf { it.isNotEmpty() }?.let { route ->
                if (!isSafeOpenableRoute(route) || appRouteOf(route) == null) return err("route_not_allowed")
            }
        }
        val delegate = delegates.homeShortcut ?: return err("capability_unsupported")
        return delegate(call.pluginId, method, rawArgsJson)
    }

    private fun handleHaptic(args: JsonObject): String {
        val style = args["style"].pluginStringValue ?: "light"
        val supported = delegates.haptic?.invoke(style) ?: delegates.feedback.haptic(style)
        return buildJsonObject {
            put("ok", true)
            put("style", style)
            put("supported", supported)
        }.toString()
    }

    private suspend fun handleDialogSheet(
        pluginId: String,
        method: String,
        args: JsonObject,
        rawArgsJson: String,
    ): String {
        val title = args["title"].pluginStringValue
        val message = args["message"].pluginStringValue
        if (title.isNullOrBlank() && message.isNullOrBlank()) return err("invalid_arguments")
        val delegate = delegates.dialogSheet ?: return err("capability_unsupported")
        return delegate(pluginId, method, rawArgsJson)
    }

    private fun handleStateBackup(pluginId: String, methodLower: String, args: JsonObject): String {
        val store = storageStoreFor(pluginId)
        return when (methodLower) {
            "exportsnapshot", "export", "backup" -> {
                val keys = store.keys().sorted()
                val snapshotJson = buildJsonObject {
                    put("formatVersion", STATE_BACKUP_VERSION)
                    put("pluginId", pluginId)
                    put("entries", buildJsonObject {
                        for (key in keys) {
                            store.read(key)?.let { put(key, it) }
                        }
                    })
                }.toString()
                val bytes = snapshotJson.encodeToByteArray()
                if (bytes.size.toLong() > blobCache.maxBytesPerPlugin) return err("quota_exceeded")
                val stat = try {
                    blobCache.put(pluginId, bytes, "application/json", "state-backup.json")
                } catch (_: IllegalArgumentException) {
                    return err("quota_exceeded")
                }
                buildJsonObject {
                    put("ok", true)
                    put("formatVersion", STATE_BACKUP_VERSION)
                    put("entryCount", keys.size)
                    put("sizeBytes", bytes.size)
                    put("blob", stat.toJson())
                    put("json", snapshotJson)
                }.toString()
            }
            "importsnapshot", "import", "restore" -> {
                val rawJson = args["blobId"].pluginStringValue?.let { blobId ->
                    val stat = blobCache.stat(pluginId, blobId) ?: return err("blob_not_found")
                    val bytes = readFullOwnedBlob(pluginId, blobId, stat.size) ?: return err("blob_not_found")
                    runCatching { bytes.decodeToString(throwOnInvalidSequence = true) }.getOrNull()
                        ?: return err("decode_failed")
                } ?: args["json"].pluginStringValue ?: return err("invalid_arguments")
                if (rawJson.encodeToByteArray().size > MAX_STATE_BACKUP_BYTES) return err("quota_exceeded")
                val root = runCatching { Json.parseToJsonElement(rawJson) as? JsonObject }.getOrNull()
                    ?: return err("invalid_arguments")
                val version = root["formatVersion"].strictIntOrNull() ?: return err("invalid_arguments")
                if (version != STATE_BACKUP_VERSION) return err("invalid_arguments")
                val sourcePluginId = root["pluginId"].pluginStringValue
                if (sourcePluginId != null && sourcePluginId != pluginId) return err("plugin_mismatch")
                val entriesObj = root["entries"] as? JsonObject ?: return err("invalid_arguments")
                val incoming = LinkedHashMap<String, String>(entriesObj.size)
                for ((k, v) in entriesObj) {
                    if (validateSecureKey(k) == null) return err("invalid_arguments")
                    val str = v.pluginStringValue ?: return err("invalid_arguments")
                    incoming[k] = str
                }
                val replace = args["replace"].pluginBoolValue ?: true
                val projected = LinkedHashMap<String, String>()
                if (!replace) {
                    for (existingKey in store.keys()) {
                        store.read(existingKey)?.let { projected[existingKey] = it }
                    }
                }
                projected.putAll(incoming)
                var totalBytes = 0L
                for ((k, v) in projected) {
                    totalBytes += k.encodeToByteArray().size.toLong() + v.encodeToByteArray().size.toLong()
                    if (totalBytes > store.maxTotalBytes.toLong()) return err("quota_exceeded")
                }
                if (replace) store.clear()
                for ((k, v) in incoming) {
                    store.write(k, v)
                }
                buildJsonObject {
                    put("ok", true)
                    put("importedCount", incoming.size)
                    put("usedBytes", store.usedBytes())
                }.toString()
            }
            else -> err("unsupported_method")
        }
    }

    private fun handlePinyinSearch(methodLower: String, args: JsonObject): String = when (methodLower) {
        "match", "matches" -> {
            val text = args["text"].pluginStringValue ?: return err("invalid_arguments")
            val query = args["query"].pluginStringValue ?: return err("invalid_arguments")
            val fuzzy = args["fuzzy"].pluginBoolValue ?: true
            val kind = PinyinSearch.match(text, query, fuzzy)
            buildJsonObject {
                put("ok", true)
                put("matched", kind != null)
                if (kind == null) put("kind", JsonNull) else put("kind", kind.name.lowercase())
            }.toString()
        }
        "search", "rank", "searchranked" -> {
            val query = args["query"].pluginStringValue ?: return err("invalid_arguments")
            val items = args["items"] as? JsonArray ?: return err("invalid_arguments")
            val fuzzy = args["fuzzy"].pluginBoolValue ?: true
            if (query.isBlank()) {
                return buildJsonObject {
                    put("ok", true)
                    put("results", buildJsonArray {})
                }.toString()
            }
            val ranked = items.mapIndexedNotNull { idx, elem ->
                val fields = when (elem) {
                    is JsonPrimitive -> if (elem.isString) listOf(elem.content) else return err("invalid_arguments")
                    is JsonObject -> {
                        val list = mutableListOf<String>()
                        (elem["fields"] as? JsonArray)?.forEach { f -> f.pluginStringValue?.let(list::add) }
                        elem["text"].pluginStringValue?.let(list::add)
                        elem["title"].pluginStringValue?.let(list::add)
                        elem["name"].pluginStringValue?.let(list::add)
                        list
                    }
                    else -> return err("invalid_arguments")
                }
                val kind = PinyinSearch.bestMatch(fields, query, fuzzy) ?: return@mapIndexedNotNull null
                Triple(idx, kind, elem)
            }.sortedBy { it.second }
            buildJsonObject {
                put("ok", true)
                put("results", buildJsonArray {
                    for ((idx, kind, elem) in ranked) {
                        add(buildJsonObject {
                            put("index", idx)
                            put("kind", kind.name.lowercase())
                            put("item", elem)
                        })
                    }
                })
            }.toString()
        }
        "readings" -> {
            val text = args["text"].pluginStringValue ?: args["char"].pluginStringValue ?: return err("invalid_arguments")
            if (text.length > MAX_PINYIN_TEXT_CHARS) return err("invalid_arguments")
            buildJsonObject {
                put("ok", true)
                put("readings", buildJsonArray {
                    for (ch in text) {
                        add(buildJsonObject {
                            put("char", ch.toString())
                            put("isHan", Pinyin.isHan(ch))
                            put("readings", buildJsonArray {
                                Pinyin.readingsOf(ch).forEach { add(JsonPrimitive(it)) }
                            })
                        })
                    }
                })
            }.toString()
        }
        else -> err("unsupported_method")
    }

    private fun handleHtmlParse(methodLower: String, args: JsonObject): String {
        val html = args["html"].pluginStringValue ?: return err("invalid_arguments")
        if (html.length > MAX_HTML_CHARS) return err("input_too_large")
        return when (methodLower) {
            "extracttext", "text" -> {
                val body = HtmlDom.parseBody(html)
                buildJsonObject {
                    put("ok", true)
                    put("text", body.text())
                    put("wholeText", body.wholeText())
                }.toString()
            }
            "links" -> {
                val limit = (args["limit"].strictIntOrNull() ?: 200).coerceIn(1, MAX_PARSE_ITEMS)
                val body = HtmlDom.parseBody(html)
                val links = body.elements().filter { it.tag == "a" && it.hasAttr("href") }.take(limit).toList()
                buildJsonObject {
                    put("ok", true)
                    put("links", buildJsonArray {
                        links.forEach { a ->
                            add(buildJsonObject {
                                put("href", a.attr("href"))
                                put("text", a.text())
                            })
                        }
                    })
                }.toString()
            }
            "query", "select" -> {
                val selector = args["selector"].pluginStringValue?.trim()?.takeIf { it.isNotEmpty() }
                    ?: return err("invalid_arguments")
                val limit = (args["limit"].strictIntOrNull() ?: 100).coerceIn(1, MAX_PARSE_ITEMS)
                val parsedSelector = parseSimpleSelector(selector) ?: return err("invalid_arguments")
                val root = if (parsedSelector.tag in HEAD_SELECTOR_TAGS) {
                    HtmlDom.parseDocument(html)
                } else {
                    HtmlDom.parseBody(html)
                }
                val matched = root.elements().filter { matchesSimpleSelector(it, parsedSelector) }.take(limit).toList()
                buildJsonObject {
                    put("ok", true)
                    put("elements", buildJsonArray {
                        matched.forEach { el ->
                            add(buildJsonObject {
                                put("tag", el.tag)
                                put("text", el.text())
                                put("attrs", buildJsonObject {
                                    for (attrName in SAFE_HTML_ATTRS) {
                                        if (el.hasAttr(attrName)) put(attrName, el.attr(attrName))
                                    }
                                })
                            })
                        }
                    })
                }.toString()
            }
            else -> err("unsupported_method")
        }
    }

    private fun handleMarkdown(methodLower: String, args: JsonObject): String {
        val markdown = args["markdown"].pluginStringValue ?: args["text"].pluginStringValue
            ?: return err("invalid_arguments")
        if (markdown.length > MAX_MARKDOWN_CHARS) return err("input_too_large")
        val maxLength = args["maxLength"]?.takeUnless { it is JsonNull }?.let {
            (it.strictIntOrNull() ?: return err("invalid_arguments")).coerceIn(1, MAX_MARKDOWN_CHARS)
        }
        return when (methodLower) {
            "plaintext", "strip", "summary" -> {
                val plain = markdownToPlainText(markdown).let { if (maxLength != null && it.length > maxLength) it.take(maxLength) else it }
                buildJsonObject {
                    put("ok", true)
                    put("text", plain)
                }.toString()
            }
            "headings" -> buildJsonObject {
                put("ok", true)
                put("headings", buildMarkdownHeadingsJson(markdown))
            }.toString()
            "links" -> buildJsonObject {
                put("ok", true)
                put("links", buildMarkdownLinksJson(markdown))
            }.toString()
            "analyze", "parse" -> {
                val plain = markdownToPlainText(markdown).let { if (maxLength != null && it.length > maxLength) it.take(maxLength) else it }
                buildJsonObject {
                    put("ok", true)
                    put("text", plain)
                    put("headings", buildMarkdownHeadingsJson(markdown))
                    put("links", buildMarkdownLinksJson(markdown))
                }.toString()
            }
            else -> err("unsupported_method")
        }
    }

    private fun handleNetworkStatus(): String {
        val statusFn = delegates.networkStatus ?: return err("capability_unsupported")
        return statusFn()
    }

    private suspend fun handleImageOps(
        call: PluginCapabilityCall,
        method: String,
        methodLower: String,
        args: JsonObject,
        rawArgsJson: String,
    ): String {
        if (methodLower in IMAGE_SAVE_METHODS && !call.inUserGesture) return err("user_gesture_required")
        val blobId = args["blobId"].pluginStringValue
        if (blobId != null && blobCache.stat(call.pluginId, blobId) == null) return err("blob_not_found")
        val delegate = delegates.imageOps ?: return err("capability_unsupported")
        return delegate(call.pluginId, method, rawArgsJson)
    }

    private fun handleArchiveRead(pluginId: String, methodLower: String, args: JsonObject): String {
        if (methodLower != "list" && methodLower != "entries" && methodLower != "readentry" && methodLower != "read") {
            return err("unsupported_method")
        }
        val requestedName = if (methodLower == "readentry" || methodLower == "read") {
            val name = args["path"].pluginStringValue ?: args["name"].pluginStringValue ?: return err("invalid_arguments")
            if (!ArchivePaths.isSafeRelativePath(name)) return err("bad_path")
            name
        } else {
            null
        }
        val zipBytes = args["blobId"].pluginStringValue?.let { blobId ->
            val stat = blobCache.stat(pluginId, blobId) ?: return err("blob_not_found")
            readFullOwnedBlob(pluginId, blobId, stat.size) ?: return err("blob_not_found")
        } ?: decodeBase64Arg(args, "dataBase64")?.also {
            if (it.size > PluginHttpCapability.MAX_BLOB_RESPONSE_BYTES) return err("response_too_large")
        } ?: return err("invalid_arguments")

        val codec = delegates.zipCodec ?: DEFAULT_ZIP_CODEC
        val zip = try {
            BoundedZip(zipBytes, MAX_ZIP_ENTRIES, MAX_ZIP_ENTRY_BYTES, codec)
        } catch (_: IllegalArgumentException) {
            return err("archive_invalid")
        }
        var totalUncompressed = 0L
        for (entryName in zip.names) {
            if (!ArchivePaths.isSafeRelativePath(entryName.removeSuffix("/"))) return err("bad_path")
            totalUncompressed += zip.size(entryName).toLong()
            if (totalUncompressed > MAX_ZIP_TOTAL_BYTES) return err("archive_too_large")
        }
        if (requestedName == null) {
            return buildJsonObject {
                put("ok", true)
                put("entries", buildJsonArray {
                    for (entryName in zip.names) {
                        add(buildJsonObject {
                            put("name", entryName)
                            put("size", zip.size(entryName))
                            put("isDirectory", entryName.endsWith('/'))
                        })
                    }
                })
            }.toString()
        }
        if (requestedName !in zip.names) return err("file_not_found")
        val entrySize = zip.size(requestedName)
        val asBlob = args["asBlob"].pluginBoolValue ?: false
        val asBase64 = args["asBase64"].pluginBoolValue ?: false
        if (!asBlob && !asBase64 && entrySize > MAX_ARCHIVE_TEXT_BYTES) return err("response_too_large")
        val out = ByteArray(entrySize)
        var offset = 0
        try {
            zip.read(requestedName) { chunk, count ->
                chunk.copyInto(out, destinationOffset = offset, startIndex = 0, endIndex = count)
                offset += count
            }
        } catch (_: IllegalArgumentException) {
            return err("archive_invalid")
        }
        return when {
            asBlob -> {
                val stat = try {
                    blobCache.put(pluginId, out, args["mimeType"].pluginStringValue.orEmpty(), requestedName.substringAfterLast('/'))
                } catch (_: IllegalArgumentException) {
                    return err("quota_exceeded")
                }
                buildJsonObject {
                    put("ok", true)
                    put("name", requestedName)
                    put("size", out.size)
                    put("blob", stat.toJson())
                }.toString()
            }
            asBase64 -> buildJsonObject {
                put("ok", true)
                put("name", requestedName)
                put("size", out.size)
                put("base64", Base64.encode(out))
            }.toString()
            else -> {
                val text = runCatching { out.decodeToString(throwOnInvalidSequence = true) }.getOrNull()
                    ?: return err("decode_failed")
                buildJsonObject {
                    put("ok", true)
                    put("name", requestedName)
                    put("size", out.size)
                    put("text", text)
                }.toString()
            }
        }
    }

    private fun handleDialer(args: JsonObject): String {
        val raw = args["phone"].pluginStringValue
            ?: args["number"].pluginStringValue
            ?: args["tel"].pluginStringValue
            ?: return err("invalid_arguments")
        val normalized = raw.toDialableTel()
        if (normalized.isEmpty()) return err("invalid_arguments")
        val dialerFn = delegates.dialer ?: return err("capability_unsupported")
        return buildJsonObject {
            put("ok", true)
            put("opened", dialerFn(normalized))
            put("phone", normalized)
        }.toString()
    }

    private suspend fun handleSelfTodo(pluginId: String, method: String, rawArgsJson: String): String {
        val delegate = delegates.selfTodo ?: return err("capability_unsupported")
        return delegate(pluginId, method, rawArgsJson)
    }

    private suspend fun handleCustomScheduleDraft(pluginId: String, method: String, rawArgsJson: String): String {
        val delegate = delegates.customScheduleDraft ?: return err("capability_unsupported")
        return delegate(pluginId, method, rawArgsJson)
    }

    private suspend fun handleJudgeRead(pluginId: String, method: String, rawArgsJson: String): String {
        val delegate = delegates.judgeRead ?: return err("capability_unsupported")
        return delegate(pluginId, method, rawArgsJson)
    }

    private suspend fun handleCampusActivity(pluginId: String, method: String, rawArgsJson: String): String {
        val delegate = delegates.campusActivity ?: return err("capability_unsupported")
        return delegate(pluginId, method, rawArgsJson)
    }

    private suspend fun handleCommunityRead(pluginId: String, method: String, rawArgsJson: String): String {
        val delegate = delegates.communityRead ?: return err("capability_unsupported")
        return delegate(pluginId, method, rawArgsJson)
    }

    private suspend fun handleBulletinRead(pluginId: String, method: String, rawArgsJson: String): String {
        val delegate = delegates.bulletinRead ?: return err("capability_unsupported")
        return delegate(pluginId, method, rawArgsJson)
    }

    private suspend fun handleAgentHandoff(pluginId: String, args: JsonObject): String {
        val prompt = args["prompt"].pluginStringValue?.takeIf { it.isNotBlank() }
            ?: args["message"].pluginStringValue?.takeIf { it.isNotBlank() }
            ?: return err("invalid_arguments")
        val contextJson = args["context"]?.takeUnless { it is JsonNull }?.toString() ?: "{}"
        val delegate = delegates.agentHandoff ?: return err("capability_unsupported")
        return buildJsonObject {
            put("ok", true)
            put("handedOff", delegate(pluginId, prompt, contextJson))
        }.toString()
    }

    private suspend fun handleQrScanPick(pluginId: String): String {
        val delegate = delegates.qrScanPick ?: return err("capability_unsupported")
        val text = delegate(pluginId)
        return buildJsonObject {
            put("ok", true)
            if (text == null) put("text", JsonNull) else put("text", text)
        }.toString()
    }

    private suspend fun handleReaderPageGrant(
        pluginId: String,
        method: String,
        args: JsonObject,
        rawArgsJson: String,
    ): String {
        val blobId = args["blobId"].pluginStringValue
        if (blobId != null && blobCache.stat(pluginId, blobId) == null) return err("blob_not_found")
        val delegate = delegates.readerPageGrant ?: return err("capability_unsupported")
        return delegate(pluginId, method, rawArgsJson)
    }

    private suspend fun handleGranularSchoolTool(
        pluginId: String,
        allowedTools: Set<String>,
        method: String,
        methodLower: String,
        args: JsonObject,
        rawArgsJson: String,
    ): String {
        val explicitTool = args["tool"].pluginStringValue ?: args["name"].pluginStringValue
        val resolved = when {
            explicitTool != null -> explicitTool.trim()
            methodLower !in GENERIC_CALL_METHODS -> {
                if (method in allowedTools) method
                else if (allowedTools.size == 1 && methodLower in DEFAULT_TOOL_QUERY_METHODS) allowedTools.first()
                else method
            }
            allowedTools.size == 1 -> allowedTools.first()
            else -> ""
        }
        if (resolved !in allowedTools) return err("tool_not_allowed")
        val toolFn = delegates.schoolTool ?: return err("capability_unsupported")
        val toolArgsJson = args["args"]?.toString() ?: rawArgsJson.ifBlank { "{}" }
        return toolFn(pluginId, resolved, toolArgsJson)
    }

    private suspend fun handleCampusMap(
        method: String,
        methodLower: String,
        args: JsonObject,
        rawArgsJson: String,
    ): String {
        val explicitTool = args["tool"].pluginStringValue?.trim() ?: args["name"].pluginStringValue?.trim()
        if (explicitTool != null && explicitTool != "campus_map") return err("tool_not_allowed")
        delegates.campusMap?.let { return it(method, rawArgsJson) }
        val effectiveArgs = (args["args"] as? JsonObject) ?: args
        return when (methodLower) {
            "campuses", "listcampuses", "list" -> buildJsonObject {
                put("ok", true)
                put("attribution", CampusMaps.ATTRIBUTION)
                put("campuses", buildJsonArray {
                    CampusMaps.all.forEach { m ->
                        add(buildJsonObject {
                            put("campus", m.campus)
                            put("placeCount", m.places.size)
                            put("minLat", m.minLat)
                            put("minLon", m.minLon)
                            put("maxLat", m.maxLat)
                            put("maxLon", m.maxLon)
                        })
                    }
                })
            }.toString()
            "find", "lookup" -> {
                val query = effectiveArgs["query"].pluginStringValue?.trim()?.takeIf { it.isNotEmpty() }
                    ?: effectiveArgs["place"].pluginStringValue?.trim()?.takeIf { it.isNotEmpty() }
                    ?: effectiveArgs["from"].pluginStringValue?.trim()?.takeIf { it.isNotEmpty() }
                    ?: return err("invalid_arguments")
                val campus = effectiveArgs["campus"].pluginStringValue?.trim()?.takeIf { it.isNotEmpty() }
                val hit = CampusMaps.find(query, campus)
                buildJsonObject {
                    put("ok", true)
                    put("attribution", CampusMaps.ATTRIBUTION)
                    put("found", hit != null)
                    if (hit != null) {
                        val (map, place) = hit
                        put("place", buildJsonObject {
                            put("campus", map.campus)
                            put("name", place.name)
                            put("kind", place.kind.name.lowercase())
                            put("label", place.kind.label)
                            put("lat", place.lat)
                            put("lon", place.lon)
                        })
                    } else {
                        put("place", JsonNull)
                    }
                }.toString()
            }
            "route", "walk" -> computeCampusRouteJson(effectiveArgs)
            "nearest", "near" -> computeCampusNearestJson(effectiveArgs)
            "call", "execute", "invoke", "campus_map" -> when {
                effectiveArgs["to"].pluginStringValue?.isNotBlank() == true -> computeCampusRouteJson(effectiveArgs)
                effectiveArgs["near"].pluginStringValue?.isNotBlank() == true ||
                    effectiveArgs["kind"].pluginStringValue?.isNotBlank() == true -> computeCampusNearestJson(effectiveArgs)
                else -> {
                    val query = effectiveArgs["from"].pluginStringValue?.trim()
                        ?: effectiveArgs["query"].pluginStringValue?.trim()
                        ?: effectiveArgs["place"].pluginStringValue?.trim()
                        ?: return err("invalid_arguments")
                    val campus = effectiveArgs["campus"].pluginStringValue?.trim()?.takeIf { it.isNotEmpty() }
                    val hit = CampusMaps.find(query, campus) ?: return err("place_not_found")
                    buildJsonObject {
                        put("ok", true)
                        put("attribution", CampusMaps.ATTRIBUTION)
                        put("campus", hit.first.campus)
                        put("name", hit.second.name)
                        put("kind", hit.second.kind.name.lowercase())
                        put("lat", hit.second.lat)
                        put("lon", hit.second.lon)
                    }.toString()
                }
            }
            else -> err("unsupported_method")
        }
    }

    private fun computeCampusRouteJson(args: JsonObject): String {
        val fromQ = args["from"].pluginStringValue?.trim()?.takeIf { it.isNotEmpty() } ?: return err("invalid_arguments")
        val toQ = args["to"].pluginStringValue?.trim()?.takeIf { it.isNotEmpty() } ?: return err("invalid_arguments")
        val campus = args["campus"].pluginStringValue?.trim()?.takeIf { it.isNotEmpty() }
        val (map, from) = CampusMaps.find(fromQ, campus) ?: return err("place_not_found")
        val to = CampusMaps.find(toQ, map.campus)?.second ?: return err("place_not_found")
        val roadRoute = CampusRoads.route(map, from, to)
        val distanceMeters = roadRoute?.meters ?: CampusMaps.distanceMeters(from, to).toInt()
        val walkMinutes = roadRoute?.minutes ?: CampusMaps.walkMinutes(from, to)
        return buildJsonObject {
            put("ok", true)
            put("attribution", CampusMaps.ATTRIBUTION)
            put("campus", map.campus)
            put("from", from.name)
            put("to", to.name)
            put("distanceMeters", distanceMeters)
            put("walkMinutes", walkMinutes)
            put("bearing", CampusMaps.bearing(from, to))
            put("onRoad", roadRoute != null)
            put("points", buildJsonArray {
                roadRoute?.points?.forEach { (lat, lon) ->
                    add(buildJsonArray {
                        add(JsonPrimitive(lat))
                        add(JsonPrimitive(lon))
                    })
                }
            })
        }.toString()
    }

    private fun computeCampusNearestJson(args: JsonObject): String {
        val fromQ = args["from"].pluginStringValue?.trim()?.takeIf { it.isNotEmpty() } ?: return err("invalid_arguments")
        val kindKey = (args["near"].pluginStringValue ?: args["kind"].pluginStringValue)?.trim()?.lowercase()
            ?: return err("invalid_arguments")
        val kind = CAMPUS_PLACE_KINDS[kindKey] ?: return err("invalid_arguments")
        val campus = args["campus"].pluginStringValue?.trim()?.takeIf { it.isNotEmpty() }
        val count = (args["count"].strictIntOrNull() ?: 3).coerceIn(1, 20)
        val (map, from) = CampusMaps.find(fromQ, campus) ?: return err("place_not_found")
        val nearest = CampusMaps.nearest(from, map, kind, count)
        return buildJsonObject {
            put("ok", true)
            put("attribution", CampusMaps.ATTRIBUTION)
            put("campus", map.campus)
            put("from", from.name)
            put("kind", kindKey)
            put("results", buildJsonArray {
                nearest.forEach { (place, minutes) ->
                    add(buildJsonObject {
                        put("name", place.name)
                        put("kind", place.kind.name.lowercase())
                        put("lat", place.lat)
                        put("lon", place.lon)
                        put("walkMinutes", minutes)
                        put("bearing", CampusMaps.bearing(from, place))
                    })
                }
            })
        }.toString()
    }

    private suspend fun handleCampusWeather(
        method: String,
        methodLower: String,
        args: JsonObject,
        rawArgsJson: String,
    ): String {
        val explicitTool = args["tool"].pluginStringValue?.trim() ?: args["name"].pluginStringValue?.trim()
        if (explicitTool != null && explicitTool != "get_campus_weather") return err("tool_not_allowed")
        if (methodLower !in DEFAULT_TOOL_QUERY_METHODS && methodLower !in GENERIC_CALL_METHODS && methodLower != "get_campus_weather") {
            return err("unsupported_method")
        }
        delegates.campusWeather?.let { return it(rawArgsJson) }
        val cached = CampusWeatherStore.cached()
        return buildJsonObject {
            put("ok", true)
            put("available", cached != null)
            if (cached == null) {
                put("weather", JsonNull)
            } else {
                put("weather", buildJsonObject {
                    put("fetchedAt", cached.fetchedAt)
                    put("hasSnowCover", cached.hasSnowCover ?: false)
                    put("current", buildJsonObject {
                        put("time", cached.current.time)
                        put("code", cached.current.code)
                        put("temperature", cached.current.temperature)
                        put("isRain", cached.current.isRain)
                        val desc = weatherDescription(cached.current.code)
                        if (desc == null) put("description", JsonNull) else put("description", desc)
                    })
                    put("hourlyCount", cached.hourly.size)
                })
            }
        }.toString()
    }

    private fun authorizationError(
        grant: PluginCapabilityGrant,
        spec: PluginCapabilitySpec,
        canonical: String,
    ): String? {
        if (spec.auth == CapabilityAuthPolicy.IMPLICIT_CORE) return null
        val declared = canonical in grant.requiredCapabilities || canonical in grant.optionalCapabilities
        if (!declared) return "capability_not_declared"
        if (canonical in grant.deniedCapabilities) return "permission_denied"
        val requiresExplicitGrant =
            spec.sensitive ||
                spec.auth == CapabilityAuthPolicy.USER_CONSENT ||
                canonical in grant.optionalCapabilities
        if (requiresExplicitGrant && canonical !in grant.grantedCapabilities) {
            return "permission_denied"
        }
        return null
    }

    private fun isSupportedOnHost(spec: PluginCapabilitySpec): Boolean {
        val support = spec.platforms[delegates.platform] ?: return false
        return (support.status == CapabilitySupport.SUPPORTED || support.status == CapabilitySupport.DEGRADED) &&
            delegates.hostVersion >= support.minHostVersion
    }

    private fun storageStoreFor(pluginId: String): PluginStorageQuotaStore = synchronizedBlock(lock) {
        storageStores.getOrPut(pluginId) {
            PluginStorageQuotaStore(pluginId = pluginId, storeFactory = delegates.keyValueFactory)
        }
    }

    private fun secureStoreFor(pluginId: String): KeyValueStore? {
        val factory = delegates.secureStoreFactory ?: return null
        val storeName = secureStoreNameFor(pluginId)
        return synchronizedBlock(lock) {
            secureStores.getOrPut(pluginId) { factory(storeName) }
        }
    }

    private fun clearPluginData(pluginId: String) {
        val storage = synchronizedBlock(lock) { storageStores.remove(pluginId) }
            ?: PluginStorageQuotaStore(pluginId = pluginId, storeFactory = delegates.keyValueFactory)
        runCatching { storage.clear() }

        val secureFactory = delegates.secureStoreFactory
        val secure = synchronizedBlock(lock) { secureStores.remove(pluginId) }
        if (secureFactory != null) {
            val storeName = secureStoreNameFor(pluginId)
            val target = secure ?: runCatching { secureFactory(storeName) }.getOrNull()
            runCatching { target?.clear() }
            if (secureFactory === DEFAULT_SECURE_STORE_FACTORY) {
                runCatching { wipeSecureStore(storeName) }
            }
        }
        blobCache.clearPlugin(pluginId)
    }

    private fun readFullOwnedBlob(pluginId: String, blobId: String, size: Long): ByteArray? {
        if (size > PluginHttpCapability.MAX_BLOB_RESPONSE_BYTES.toLong()) return null
        val total = size.toInt()
        val out = ByteArray(total)
        var offset = 0
        while (offset < total) {
            val want = minOf(PluginBlobCache.MAX_RANGE_BYTES, total - offset)
            val chunk = blobCache.readRange(pluginId, blobId, offset.toLong(), want) ?: return null
            if (chunk.isEmpty()) break
            chunk.copyInto(out, destinationOffset = offset)
            offset += chunk.size
        }
        return out
    }

    private fun isAllowedExternalLink(url: String): Boolean {
        if (url.any { it.isISOControl() || it == '\\' }) return false
        return if (url.startsWith("tel:", ignoreCase = true)) {
            val number = url.substring(4)
            number.isNotBlank() && TEL_LINK_PATTERN.matches(number)
        } else {
            PluginHttpCapability.parseHttpsUrl(url) != null
        }
    }

    private fun canonicalSet(ids: Set<String>): Set<String> =
        ids.mapTo(linkedSetOf()) { PluginCapabilityMatrix.canonicalId(it.trim()) }

    private fun validateSecureKey(key: String): String? =
        key.takeIf { it.isNotEmpty() && !it.endsWith(RESERVED_WRITTEN_AT_SUFFIX) && it.none { c -> c.isISOControl() } }

    private fun parseArgs(argsJson: String): JsonObject? {
        if (argsJson.isBlank()) return JsonObject(emptyMap())
        return runCatching { Json.parseToJsonElement(argsJson) as? JsonObject }.getOrNull()
    }

    private fun readBytesArg(
        args: JsonObject,
        base64Key: String = "dataBase64",
        textKey: String = "text",
    ): ByteArray? {
        args[base64Key].pluginStringValue?.let { b64 ->
            return runCatching { Base64.decode(b64) }.getOrNull()
        }
        args[textKey].pluginStringValue?.let { text ->
            return text.encodeToByteArray()
        }
        return null
    }

    private fun decodeBase64Arg(args: JsonObject, key: String): ByteArray? {
        val b64 = args[key].pluginStringValue ?: return null
        return runCatching { Base64.decode(b64) }.getOrNull()
    }

    private fun digestJson(bytes: ByteArray): String = buildJsonObject {
        put("ok", true)
        put("hex", bytes.toHex())
        put("base64", Base64.encode(bytes))
    }.toString()

    private fun bytesJson(bytes: ByteArray): String = buildJsonObject {
        put("ok", true)
        put("base64", Base64.encode(bytes))
    }.toString()

    private fun BlobStat.toJson(): JsonObject = buildJsonObject {
        put("blobId", blobId)
        put("size", size)
        put("mimeType", mimeType)
        put("name", name)
        put("createdAtMs", createdAtMs)
    }

    private fun JsonElement?.strictLongOrNull(): Long? {
        val primitive = (this as? JsonPrimitive)?.takeUnless { it is JsonNull || it.isString } ?: return null
        return primitive.content.toLongOrNull()
    }

    private fun JsonElement?.strictIntOrNull(): Int? {
        val value = strictLongOrNull() ?: return null
        return if (value in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()) value.toInt() else null
    }

    private fun JsonElement?.strictDoubleOrNull(): Double? {
        val primitive = (this as? JsonPrimitive)?.takeUnless { it is JsonNull || it.isString } ?: return null
        return primitive.content.toDoubleOrNull()
    }

    private fun okEmpty(): String = """{"ok":true}"""

    private fun err(reason: String): String = buildJsonObject {
        put("ok", false)
        put("error", reason)
    }.toString()

    private fun isSafeOpenableRoute(route: String): Boolean {
        if (route.isEmpty() || route.any { it.isISOControl() || it == '\\' }) return false
        val baseId = route.substringBefore('?').substringBefore('/')
        return baseId in PluginCapabilityMatrix.SAFE_OPENABLE_ROUTE_IDS
    }

    private fun stripLoneRootSlash(url: String): String {
        val schemeIdx = url.indexOf("://")
        if (schemeIdx < 0) return url
        val pathStart = url.indexOf('/', schemeIdx + 3)
        return if (pathStart == url.lastIndex) url.dropLast(1) else url
    }

    private fun parseOptionalLocalDate(element: JsonElement?): LocalDate? {
        if (element == null || element is JsonNull) return nowOnCampus().date
        val raw = element.pluginStringValue?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return runCatching { LocalDate.parse(raw) }.getOrNull()
    }

    private fun formatArgbHex(argb: Int): String =
        "#" + argb.toUInt().toString(16).uppercase().padStart(8, '0')

    private data class SimpleHtmlSelector(
        val tag: String?,
        val id: String?,
        val classes: List<String>,
    )

    private fun parseSimpleSelector(raw: String): SimpleHtmlSelector? {
        val s = raw.trim()
        if (s.isEmpty() || s.any { it.isWhitespace() || it in ",>+~[]" }) return null
        var tag: String? = null
        var id: String? = null
        val classes = mutableListOf<String>()
        var i = 0
        while (i < s.length) {
            when (s[i]) {
                '#' -> {
                    val start = ++i
                    while (i < s.length && s[i] != '#' && s[i] != '.') i++
                    val part = s.substring(start, i)
                    if (part.isEmpty() || id != null) return null
                    id = part
                }
                '.' -> {
                    val start = ++i
                    while (i < s.length && s[i] != '#' && s[i] != '.') i++
                    val part = s.substring(start, i)
                    if (part.isEmpty()) return null
                    classes += part
                }
                else -> {
                    if (tag != null || id != null || classes.isNotEmpty()) return null
                    val start = i
                    while (i < s.length && s[i] != '#' && s[i] != '.') i++
                    val part = s.substring(start, i).lowercase()
                    if (part.isEmpty()) return null
                    tag = part
                }
            }
        }
        return if (tag == null && id == null && classes.isEmpty()) null else SimpleHtmlSelector(tag, id, classes)
    }

    private fun matchesSimpleSelector(el: HtmlElement, selector: SimpleHtmlSelector): Boolean {
        if (selector.tag != null && selector.tag != "*" && el.tag != selector.tag) return false
        if (selector.id != null && el.attr("id") != selector.id) return false
        return selector.classes.all { el.hasClass(it) }
    }

    private fun isFenceLine(trimmed: String): Boolean =
        trimmed.startsWith("```") || trimmed.startsWith("~~~")

    private fun parseAtxHeading(trimmed: String): Pair<Int, String>? {
        var level = 0
        while (level < trimmed.length && trimmed[level] == '#') level++
        if (level !in 1..6) return null
        if (level < trimmed.length && trimmed[level] != ' ' && trimmed[level] != '\t') return null
        val text = trimmed.substring(level).trim().trimEnd('#').trim()
        return level to text
    }

    private fun extractInlineLinksFromLine(line: String): List<Triple<String, String, Boolean>> {
        val out = mutableListOf<Triple<String, String, Boolean>>()
        var i = 0
        while (i < line.length && out.size < MAX_PARSE_ITEMS) {
            val isImage = line[i] == '!' && i + 1 < line.length && line[i + 1] == '['
            if (!isImage && line[i] != '[') {
                i++
                continue
            }
            val labelStart = if (isImage) i + 2 else i + 1
            val labelEnd = line.indexOf(']', labelStart)
            if (labelEnd < 0 || labelEnd + 1 >= line.length || line[labelEnd + 1] != '(') {
                i++
                continue
            }
            val urlEnd = line.indexOf(')', labelEnd + 2)
            if (urlEnd < 0) {
                i++
                continue
            }
            val label = line.substring(labelStart, labelEnd).trim()
            val url = line.substring(labelEnd + 2, urlEnd).trim().substringBefore(' ')
            if (url.isNotEmpty()) {
                out += Triple(label, url, isImage)
            }
            i = urlEnd + 1
        }
        return out
    }

    private fun stripInlineMarkdown(line: String): String {
        val sb = StringBuilder(line.length)
        var i = 0
        while (i < line.length) {
            val isImage = line[i] == '!' && i + 1 < line.length && line[i + 1] == '['
            if (isImage || line[i] == '[') {
                val labelStart = if (isImage) i + 2 else i + 1
                val labelEnd = line.indexOf(']', labelStart)
                if (labelEnd >= 0 && labelEnd + 1 < line.length && line[labelEnd + 1] == '(') {
                    val urlEnd = line.indexOf(')', labelEnd + 2)
                    if (urlEnd >= 0) {
                        sb.append(stripInlineMarkdown(line.substring(labelStart, labelEnd)))
                        i = urlEnd + 1
                        continue
                    }
                }
            }
            when {
                line.startsWith("**", i) || line.startsWith("__", i) || line.startsWith("~~", i) -> i += 2
                line[i] == '`' || line[i] == '*' -> i++
                line[i] == '_' && (i == 0 || line[i - 1].isWhitespace() || i == line.lastIndex || line[i + 1].isWhitespace()) -> i++
                else -> {
                    sb.append(line[i])
                    i++
                }
            }
        }
        return sb.toString()
    }

    private fun markdownToPlainText(markdown: String): String {
        val out = mutableListOf<String>()
        var inFence = false
        for (rawLine in markdown.replace("\r\n", "\n").replace('\r', '\n').split('\n')) {
            val trimmed = rawLine.trim()
            if (isFenceLine(trimmed)) {
                inFence = !inFence
                continue
            }
            if (inFence) {
                out += rawLine
                continue
            }
            if (trimmed.isEmpty()) {
                if (out.isNotEmpty() && out.last().isNotEmpty()) out += ""
                continue
            }
            if (HORIZONTAL_RULE_PATTERN.matches(trimmed)) continue
            val heading = parseAtxHeading(trimmed)
            val content = when {
                heading != null -> heading.second
                trimmed.startsWith(">") -> trimmed.removePrefix(">").trimStart()
                UNORDERED_LIST_PATTERN.containsMatchIn(trimmed) -> trimmed.replaceFirst(UNORDERED_LIST_PATTERN, "")
                ORDERED_LIST_PATTERN.containsMatchIn(trimmed) -> trimmed.replaceFirst(ORDERED_LIST_PATTERN, "")
                else -> trimmed
            }
            val stripped = stripInlineMarkdown(content).trim()
            if (stripped.isNotEmpty()) out += stripped
        }
        while (out.isNotEmpty() && out.last().isEmpty()) out.removeAt(out.lastIndex)
        return out.joinToString("\n")
    }

    private fun buildMarkdownHeadingsJson(markdown: String): JsonArray = buildJsonArray {
        var inFence = false
        var count = 0
        val lines = markdown.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        for ((index, rawLine) in lines.withIndex()) {
            val trimmed = rawLine.trim()
            if (isFenceLine(trimmed)) {
                inFence = !inFence
                continue
            }
            if (inFence) continue
            val heading = parseAtxHeading(trimmed) ?: continue
            add(buildJsonObject {
                put("level", heading.first)
                put("text", stripInlineMarkdown(heading.second))
                put("line", index + 1)
            })
            count++
            if (count >= MAX_PARSE_ITEMS) break
        }
    }

    private fun buildMarkdownLinksJson(markdown: String): JsonArray = buildJsonArray {
        var inFence = false
        var count = 0
        for (rawLine in markdown.replace("\r\n", "\n").replace('\r', '\n').split('\n')) {
            val trimmed = rawLine.trim()
            if (isFenceLine(trimmed)) {
                inFence = !inFence
                continue
            }
            if (inFence) continue
            for ((text, url, isImage) in extractInlineLinksFromLine(rawLine)) {
                add(buildJsonObject {
                    put("text", text)
                    put("url", url)
                    put("isImage", isImage)
                })
                count++
                if (count >= MAX_PARSE_ITEMS) return@buildJsonArray
            }
        }
    }

    private fun buildCalendarIcs(
        uid: String,
        title: String,
        startMs: Long,
        endMs: Long,
        location: String,
        notes: String,
        allDay: Boolean,
    ): String {
        val lines = mutableListOf(
            "BEGIN:VCALENDAR",
            "VERSION:2.0",
            "PRODID:-//XJTU Toolbox//Plugin Capability Host//EN",
            "CALSCALE:GREGORIAN",
            "BEGIN:VEVENT",
            "UID:${escapeIcsText(uid)}",
            "DTSTAMP:${formatIcsUtc(Clock.System.now().toEpochMilliseconds())}",
        )
        if (allDay) {
            val startDate = campusDateTimeOf(startMs).date
            val rawEndDate = campusDateTimeOf(endMs).date
            val endDate = if (rawEndDate > startDate) rawEndDate else startDate.plus(1, DateTimeUnit.DAY)
            lines += "DTSTART;VALUE=DATE:${formatIcsDate(startDate)}"
            lines += "DTEND;VALUE=DATE:${formatIcsDate(endDate)}"
        } else {
            lines += "DTSTART:${formatIcsUtc(startMs)}"
            lines += "DTEND:${formatIcsUtc(endMs)}"
        }
        lines += "SUMMARY:${escapeIcsText(title)}"
        if (location.isNotEmpty()) lines += "LOCATION:${escapeIcsText(location)}"
        if (notes.isNotEmpty()) lines += "DESCRIPTION:${escapeIcsText(notes)}"
        lines += "END:VEVENT"
        lines += "END:VCALENDAR"
        return lines.joinToString("\r\n", postfix = "\r\n") { foldIcsLine(it) }
    }

    private fun formatIcsUtc(epochMs: Long): String {
        val dt = Instant.fromEpochMilliseconds(epochMs).toLocalDateTime(TimeZone.UTC)
        return dt.year.toString().padStart(4, '0') +
            formatTwoDigits(dt.month.ordinal + 1) +
            formatTwoDigits(dt.day) +
            "T" +
            formatTwoDigits(dt.hour) +
            formatTwoDigits(dt.minute) +
            formatTwoDigits(dt.second) +
            "Z"
    }

    private fun formatIcsDate(date: LocalDate): String =
        date.year.toString().padStart(4, '0') +
            formatTwoDigits(date.month.ordinal + 1) +
            formatTwoDigits(date.day)

    private fun escapeIcsText(value: String): String = buildString(value.length) {
        val normalized = value.replace("\r\n", "\n").replace('\r', '\n')
        for (ch in normalized) {
            when (ch) {
                '\\' -> append("\\\\")
                ';' -> append("\\;")
                ',' -> append("\\,")
                '\n' -> append("\\n")
                else -> append(ch)
            }
        }
    }

    private fun foldIcsLine(line: String): String {
        if (line.encodeToByteArray().size <= 75) return line
        val out = StringBuilder()
        var currentBytes = 0
        for (ch in line) {
            val chBytes = ch.toString().encodeToByteArray().size
            val limit = if (out.isEmpty()) 75 else 74
            if (currentBytes + chBytes > limit && currentBytes > 0) {
                out.append("\r\n ")
                currentBytes = 0
            }
            out.append(ch)
            currentBytes += chBytes
        }
        return out.toString()
    }

    companion object {
        const val SECURE_STORE_PREFIX: String = "plugin_sec_"
        const val MAX_SECURE_VALUE_BYTES: Int = 64 * 1024
        private const val RESERVED_WRITTEN_AT_SUFFIX: String = "#written_at"
        private const val DEFAULT_INFLATE_MAX_BYTES: Int = 1024 * 1024
        private const val MAX_INFLATE_BYTES: Int = 8 * 1024 * 1024
        private const val MAX_QR_PIXELS: Long = 4_096L * 4_096L
        private const val STATE_BACKUP_VERSION: Int = 1
        private const val MAX_STATE_BACKUP_BYTES: Int = 2 * 1024 * 1024
        private const val MAX_PINYIN_TEXT_CHARS: Int = 256
        private const val MAX_HTML_CHARS: Int = 1024 * 1024
        private const val MAX_MARKDOWN_CHARS: Int = 512 * 1024
        private const val MAX_PARSE_ITEMS: Int = 500
        private const val MAX_ZIP_ENTRIES: Int = 2_000
        private const val MAX_ZIP_ENTRY_BYTES: Long = 16L * 1024 * 1024
        private const val MAX_ZIP_TOTAL_BYTES: Long = 32L * 1024 * 1024
        private const val MAX_ARCHIVE_TEXT_BYTES: Int = 2 * 1024 * 1024

        private val USER_GESTURE_CAPABILITIES = setOf(
            "cap.clipboard",
            "cap.share",
            "cap.external_link",
            "cap.file_pick",
            "cap.file_export",
            "cap.nav_plugin",
            "cap.campus_browser",
            "cap.haptic",
            "cap.dialog_sheet",
            "cap.dialer",
            "cap.agent_handoff",
            "cap.qr_scan_pick",
            "cap.custom_schedule_draft",
        )
        private val HOME_SHORTCUT_PIN_METHODS = setOf("pinpage", "pin", "add", "create")
        private val IMAGE_SAVE_METHODS = setOf("save", "savetoalbum", "exporttoalbum")
        private val CLIPBOARD_READ_METHODS = setOf("read", "get", "paste", "readtext", "gettext")
        private val CLIPBOARD_WRITE_METHODS = setOf("write", "set", "copy", "writetext")
        private val GENERIC_CALL_METHODS = setOf("call", "execute", "invoke")
        private val DEFAULT_TOOL_QUERY_METHODS = setOf("get", "query", "list", "read", "fetch", "search")
        private val ALLOWED_BUNDLED_GUIDES = setOf("campus-guide.md", "changelog.json", "library-plans.json")
        private val HEAD_SELECTOR_TAGS = setOf("head", "title", "meta", "link")
        private val SAFE_HTML_ATTRS = listOf("id", "class", "href", "src", "alt", "title", "name", "content", "type", "value", "role", "data-id")
        private val CAMPUS_PLACE_KINDS = mapOf(
            "building" to PlaceKind.BUILDING,
            "canteen" to PlaceKind.CANTEEN,
            "library" to PlaceKind.LIBRARY,
            "dorm" to PlaceKind.DORM,
            "gate" to PlaceKind.GATE,
            "sport" to PlaceKind.SPORT,
            "shop" to PlaceKind.SHOP,
            "landmark" to PlaceKind.LANDMARK,
            "other" to PlaceKind.OTHER,
        )
        private val HORIZONTAL_RULE_PATTERN = Regex("^([-*_])(\\s*\\1){2,}$")
        private val UNORDERED_LIST_PATTERN = Regex("^[-*+]\\s+")
        private val ORDERED_LIST_PATTERN = Regex("^\\d+\\.\\s+")
        private val TEL_LINK_PATTERN = Regex("^[0-9+*#().,;\\- ]+$")

        private val DEFAULT_ZIP_CODEC: BoundedZip.Codec = object : BoundedZip.Codec {
            override fun inflateRaw(input: ByteArray, offset: Int, length: Int, emit: (ByteArray, Int) -> Unit) {
                if (length <= 0) return
                val wrapped = ByteArray(length + 2)
                wrapped[0] = 0x78.toByte()
                wrapped[1] = 0x9C.toByte()
                input.copyInto(wrapped, destinationOffset = 2, startIndex = offset, endIndex = offset + length)
                val inflated = inflateBytes(wrapped, MAX_ZIP_ENTRY_BYTES.toInt())
                    ?: throw IllegalArgumentException("Failed to inflate archive entry")
                if (inflated.isNotEmpty()) {
                    emit(inflated, inflated.size)
                }
            }

            override fun crc32(previous: UInt, chunk: ByteArray, count: Int): UInt {
                var crc = previous.inv()
                for (i in 0 until count) {
                    crc = crc xor (chunk[i].toInt() and 0xFF).toUInt()
                    repeat(8) {
                        val mask = if ((crc and 1u) != 0u) 0xEDB88320u else 0u
                        crc = (crc shr 1) xor mask
                    }
                }
                return crc.inv()
            }
        }

        private val HOST_STORE_NAMES = setOf(
            "webdav_credentials",
            "webdav_sync",
            "data_cache_meta",
            "serve",
            "serve_schedule",
            "agent_config_fallback",
            "archive_written_at",
            "xjtu_credentials",
            "xjtu_accounts",
            "xjtu_cookies",
            "github_community",
        )

        fun secureStoreNameFor(pluginId: String): String {
            require(PLUGIN_ID_PATTERN.matches(pluginId)) { "Invalid pluginId: $pluginId" }
            val name = "$SECURE_STORE_PREFIX$pluginId"
            require(name !in HOST_STORE_NAMES) { "Plugin secure store collides with host store" }
            return name
        }
    }
}
