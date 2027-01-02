package com.xjtu.toolbox.harmony

import androidx.compose.runtime.*
import androidx.compose.ui.graphics.ImageBitmap
import com.xjtu.toolbox.core.net.toolboxEngine
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.nav.appRouteOf
import com.xjtu.toolbox.platform.SystemZipCodec
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.platform.openSkikoDialer
import com.xjtu.toolbox.platform.secureKeyValueStore
import com.xjtu.toolbox.platform.shareSkikoLink
import com.xjtu.toolbox.platform.showBriefMessage
import com.xjtu.toolbox.plugin.*
import com.xjtu.toolbox.util.toHex
import io.github.dzhz.ui.platform.decodeImage
import io.github.dzhz.ui.platform.decodeImageSize
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.utils.io.readRemaining
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.io.Buffer
import kotlinx.io.readByteArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.concurrent.Volatile
import kotlin.time.Clock
import kotlin.time.Instant

private fun archive(bytes: ByteArray) = PluginArchive(bytes, SystemZipCodec, supportedApi = 0)

private val pluginEnvironment = HarmonyPluginPolicy.hostEnvironment(PHONE_CODE, APPGALLERY_CHANNEL)

private fun unsupportedManifest(manifest: PluginManifest): String? =
    HarmonyPluginPolicy.unsupportedManifestReason(pluginEnvironment, manifest)

private val store by lazy {
    PluginArchiveStore(PrivatePluginFiles, PHONE_CODE, { archive(it).inspected }, ::unsupportedManifest)
}
private val consentStore by lazy {
    HarmonyPluginConsentStore(keyValueStore(HarmonyPluginPolicy.CONSENT_STORE_NAME))
}
private val reminderSlots by lazy {
    HarmonyPluginReminderSlots(keyValueStore(HarmonyPluginPolicy.REMINDER_SLOTS_STORE_NAME))
}
private val market by lazy {
    KtorPluginCatalog(
        campusPublicClient.engine,
        { PrivatePluginFiles.read("catalog.json", MAX_PACKAGE_BYTES.toInt())?.decodeToString() },
        { PrivatePluginFiles.replace("catalog.json", it.encodeToByteArray()) },
        checkDestination = { checkedHarmonyPluginUrl(it) },
    )
}
private val pluginWork = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

internal val pluginBindings = PluginHostBindings(
    read = PrivatePluginFiles::read,
    replace = PrivatePluginFiles::replace,
    remove = PrivatePluginFiles::remove,
    reminder = { id, next, completed, dismiss ->
        Host.post("pluginReminderSync", id.toString(), buildJsonObject {
            if (dismiss) put("dismiss", true)
            next?.let { put("next", it.payload()) }
            completed?.let { put("completed", it.payload()) }
        }.toString())
    },
)

private fun PluginHostReminder.payload() = buildJsonObject {
    put("deadlineMs", deadlineMs)
    put("title", title)
    put("text", text)
}

@Volatile private var activeHarmonyPluginHost: OhosPluginHost? = null

internal fun obtainHarmonyPluginHost(
    navigate: (AppRoute) -> Unit,
    onSitesInvalidated: suspend (String) -> Unit,
): OhosPluginHost {
    val current = activeHarmonyPluginHost
    if (current != null && !current.isDisposed) {
        current.updateCallbacks(navigate, onSitesInvalidated)
        return current
    }
    return OhosPluginHost(navigate, onSitesInvalidated).also {
        activeHarmonyPluginHost = it
    }
}

internal fun retireHarmonyJsPlugins() {
    val current = activeHarmonyPluginHost
    activeHarmonyPluginHost = null
    current?.dispose()
}

internal fun retireHarmonyJsPluginsForAccountSwitch() {
    activeHarmonyPluginHost?.onAccountChanged()
}

internal class OhosPluginHost(
    initialNavigate: (AppRoute) -> Unit,
    initialOnSitesInvalidated: suspend (String) -> Unit = {},
) : DocumentPluginHost() {
    @Volatile private var navigate: (AppRoute) -> Unit = initialNavigate
    @Volatile private var onSitesInvalidated: suspend (String) -> Unit = initialOnSitesInvalidated
    private val lifecycle = HarmonyPluginLifecycle()
    private val lifecycleMutation = kotlinx.coroutines.sync.Mutex()
    private val refreshLock = kotlinx.coroutines.sync.Mutex()
    private val avatars = mutableStateMapOf<PluginRecord, ImageBitmap>()
    private val screenLeaseOwner = "plugin-screen-ux"

    @Volatile private var disposed: Boolean = false
    internal val isDisposed: Boolean get() = disposed

    fun updateCallbacks(
        navigate: (AppRoute) -> Unit,
        onSitesInvalidated: suspend (String) -> Unit,
    ) {
        this.navigate = navigate
        this.onSitesInvalidated = onSitesInvalidated
    }
    @Volatile private var isDarkThemeNow: Boolean = false
    @Volatile private var primaryColorNow: Int = 0
    @Volatile private var activeKeepScreenOn: Boolean = false
    @Volatile private var activeBrightness: Float? = null
    @Volatile private var activeSensitive: Boolean = false

    // Isolated no-cookie HTTP client shared only with plugin HTTPS requests.
    private val pluginHttpClient: HttpClient by lazy {
        HttpClient(toolboxEngine()) {
            expectSuccess = false
            followRedirects = false
            install(HttpTimeout) {
                connectTimeoutMillis = 10_000
                requestTimeoutMillis = 30_000
            }
        }
    }

    override val jsRuntime: PluginJsRuntime by lazy {
        PluginJsRuntime(
            engine = HarmonyJsvmPluginJsEngine(),
            policy = HarmonyPluginPolicy.channelPolicy(APPGALLERY_CHANNEL),
            hostVersionCode = PHONE_CODE,
            platform = "harmonyos",
            isDarkTheme = isDarkThemeNow,
            primaryColor = primaryColorNow,
        )
    }

    val screenUxLeases: PluginScreenUxLeases = PluginScreenUxLeases { applyScreenState() }

    private fun applyScreenState() {
        val state = screenUxLeases.currentState()
        if (state.keepScreenOn != activeKeepScreenOn) {
            activeKeepScreenOn = state.keepScreenOn
            Host.post(if (state.keepScreenOn) "deviceAwakeOn" else "deviceAwakeOff", screenLeaseOwner)
        }
        val wantBright = state.brightness?.coerceIn(0f, 1f)
        if (wantBright != activeBrightness) {
            activeBrightness = wantBright
            if (wantBright != null) {
                Host.post("deviceBrightnessOn", "$screenLeaseOwner|$wantBright")
            } else {
                Host.post("deviceBrightnessOff", screenLeaseOwner)
            }
        }
        if (state.sensitiveContent != activeSensitive) {
            activeSensitive = state.sensitiveContent
            Host.post(if (state.sensitiveContent) "devicePrivacyOn" else "devicePrivacyOff", screenLeaseOwner)
        }
    }

    private fun releaseAllScreenLeases() {
        if (activeKeepScreenOn) {
            activeKeepScreenOn = false
            Host.post("deviceAwakeOff", screenLeaseOwner)
        }
        if (activeBrightness != null) {
            activeBrightness = null
            Host.post("deviceBrightnessOff", screenLeaseOwner)
        }
        if (activeSensitive) {
            activeSensitive = false
            Host.post("devicePrivacyOff", screenLeaseOwner)
        }
    }

    private val screenUxDelegate = object : PluginScreenUxDelegate {
        override fun update(
            pluginId: String,
            sessionId: String,
            keepScreenOn: Boolean?,
            brightness: Float?,
            sensitiveContent: Boolean?,
        ): String {
            val effectiveSession = sessionId.ifBlank { "default" }
            val next = screenUxLeases.acquireOrUpdate(
                pluginId = pluginId,
                sessionId = effectiveSession,
                keepScreenOn = keepScreenOn,
                brightness = brightness,
                sensitiveContent = sensitiveContent,
            )
            return buildJsonObject {
                put("ok", true)
                put("keepScreenOn", next.keepScreenOn)
                next.brightness?.let { put("brightness", it) }
                put("sensitiveContent", next.sensitiveContent)
            }.toString()
        }

        override fun releaseSession(pluginId: String, sessionId: String) {
            screenUxLeases.releaseSession(pluginId, sessionId.ifBlank { "default" })
        }

        override fun releasePlugin(pluginId: String) {
            screenUxLeases.releasePlugin(pluginId)
        }
    }

    private val feedbackDelegate = object : PluginFeedbackDelegate {
        private val fallback = DefaultPluginFeedbackDelegate()
        override fun toast(message: String) = fallback.toast(message)
        override fun failure(message: String) = fallback.failure(message)
        override fun log(level: String, tag: String, message: String) = fallback.log(level, tag, message)
        override fun haptic(style: String): Boolean {
            Host.post("deviceHaptic", normalizeHapticStyle(style))
            return true
        }
    }

    val capabilityHost: PluginSharedCapabilityHost by lazy {
        PluginSharedCapabilityHost(
            delegates = PluginPlatformDelegates(
                platform = PluginPlatform.HARMONYOS,
                hostVersion = PHONE_CODE,
                isDarkTheme = { isDarkThemeNow },
                primaryColor = { primaryColorNow },
                readPackageFile = ::readPackageFile,
                httpTransport = ::executePluginHttp,
                feedback = feedbackDelegate,
                screenUx = screenUxDelegate,
                share = { title, text, _ ->
                    val content = text.ifBlank { title }
                    if (content.isBlank()) false
                    else {
                        shareSkikoLink(title, content) == com.xjtu.toolbox.platform.ShareResult.HANDED_OFF
                    }
                },
                externalLink = { url ->
                    pluginWork.launch { openExternalBrowser(url) }
                    true
                },
                reminderSync = ::syncPluginReminder,
                focusQuietSet = { pluginId, untilMs ->
                    PluginQuietRequests.setFocusUntilMs(pluginId, untilMs)
                    true
                },
                secureStoreFactory = { name -> secureKeyValueStore(name) },
                keyValueFactory = { name -> keyValueStore(name) },
                openRoute = { routeId ->
                    val route = appRouteOf(routeId) ?: return@PluginPlatformDelegates false
                    navigate(route)
                    true
                },
                openPluginPage = { pluginId, page ->
                    navigate(AppRoute.Plugin(pluginId, page))
                    true
                },
                openCampusBrowser = { url ->
                    navigate(AppRoute.Browser(url, external = true))
                    true
                },
                haptic = { style ->
                    Host.post("deviceHaptic", normalizeHapticStyle(style))
                    true
                },
                networkStatus = {
                    val online = defaultNetworkOnline() ?: true
                    buildJsonObject {
                        put("ok", true)
                        put("online", online)
                        put("transport", "unknown")
                    }.toString()
                },
                dialer = { phone ->
                    pluginWork.launch { openSkikoDialer(phone) }
                    true
                },
                zipCodec = SystemZipCodec,
                supportedCapabilitiesOverride = pluginEnvironment.supportedCapabilities,
            ),
        )
    }

    val jsBridge: PluginJsBridge = object : PluginJsBridge {
        override val runtime: PluginJsRuntime get() = jsRuntime
        override val screenUxLeases: PluginScreenUxLeases get() = this@OhosPluginHost.screenUxLeases
        override val records: List<PluginRecord> get() = this@OhosPluginHost.records
        override suspend fun refresh() = this@OhosPluginHost.refresh()
        override suspend fun ensureLoaded(record: PluginRecord, forceReload: Boolean) =
            this@OhosPluginHost.ensureJsLoaded(record, forceReload)
        override fun updateTheme(dark: Boolean, primaryColor: Int) =
            this@OhosPluginHost.updateTheme(dark, primaryColor)
        override fun releasePluginScreenUx(pluginId: String) {
            this@OhosPluginHost.screenUxLeases.releasePlugin(pluginId)
        }
    }

    override fun supportsHomeEntry(manifest: PluginManifest) =
        !manifest.isWebUi && unsupportedManifest(manifest) == null

    override fun supportedCapabilityIds(): Set<String> = pluginEnvironment.supportedCapabilities

    override val work get() = pluginWork
    override val hostVersion get() = PHONE_CODE
    override var records by mutableStateOf(emptyList<PluginRecord>())
        private set
    override var brokenIds by mutableStateOf(emptySet<String>())
        private set

    override val supportsToolToggles: Boolean get() = true

    override suspend fun setToolsEnabled(id: String, enabled: Boolean) {
        withContext(Dispatchers.Default) { store.setToolsEnabled(id, enabled) }
        refresh()
    }

    override suspend fun setToolEnabled(id: String, tool: String, enabled: Boolean) {
        withContext(Dispatchers.Default) { store.setToolEnabled(id, tool, enabled) }
        refresh()
    }

    fun updateTheme(dark: Boolean, primaryColor: Int) {
        isDarkThemeNow = dark
        primaryColorNow = primaryColor
    }

    internal suspend fun reconcileInactiveAfterLoad() {
        withContext(Dispatchers.Default) { store.refresh() }
        reconcileInactive()
    }

    // Retain active bindings as well as authorized enabled JS plugin owners and slots across refresh/restart.
    fun reconcileInactive() {
        var retainedSlots: Set<Int> = pluginBindings.activeSlots
        try {
            val (owners, slots) = HarmonyPluginPolicy.retainedOwnersAndSlots(
                env = pluginEnvironment,
                bindingIds = pluginBindings.activeIds,
                bindingSlots = pluginBindings.activeSlots,
                installedRecords = store.records.value,
                reminderSlots = reminderSlots,
                consentRaw = consentStore::readRaw,
            )
            retainedSlots = slots
            PluginQuietRequests.retainOwners(owners)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            showBriefMessage("无法清理停用插件的静默状态")
        } finally {
            Host.post("pluginReminderPrune", retainedSlots.joinToString(","))
        }
    }

    internal suspend fun readSportsRunUi(): VerifiedWebUiScript? = withContext(Dispatchers.Default) {
        store.readVerifiedWebUi(WEB_UI_SPORTS_RUN) { bytes, path ->
            val buf = Buffer()
            archive(bytes).copyVerified(path) { data, n -> buf.write(data, 0, n) }
            buf.readByteArray()
        }
    }

    override fun cached(url: String) = market.catalog.cached(url)
    override suspend fun load(force: Boolean) = withContext(Dispatchers.Default) {
        market.catalog.load(PluginCatalogSettings.url, force)
    }
    override val hostEnvironment: PluginHostEnvironment get() = pluginEnvironment
    override fun open(route: AppRoute) = navigate(route)
    override fun formatCount(value: Long) = value.toString().reversed().chunked(3).joinToString(",").reversed()
    override fun formatDate(value: Long) = Instant.fromEpochMilliseconds(value)
        .toLocalDateTime(TimeZone.currentSystemDefault()).toString().replace('T', ' ').take(16)
    override fun avatar(record: PluginRecord, path: String) = avatars[record]
    override suspend fun installedSize(record: PluginRecord) = withContext(Dispatchers.Default) {
        attemptUnlessCancelled { store.bytes(record).size.toLong() }.getOrNull()
    }

    // Import staging is deleted in pickArchiveBytes and downloads stay in memory.
    override fun clearTemporaryPackages() = clearAbandonedImports()
    override suspend fun pickPackage() = pickArchiveBytes(MAX_PLUGIN_DOWNLOAD_BYTES.toInt())
    override suspend fun inspectLocal(bytes: ByteArray) = withContext(Dispatchers.Default) {
        overlayReview(store.prepare(bytes))
    }
    override suspend fun inspectMarket(entry: MarketEntry): PluginInstallReview = inspectMarketForEnv(entry)
    override suspend fun inspectMarketForEnv(entry: MarketEntry): PluginInstallReview =
        inspectMarketForEnv(entry, usesPlaceholderId = false)

    override suspend fun inspectMarketForEnv(entry: MarketEntry, usesPlaceholderId: Boolean): PluginInstallReview =
        withContext(Dispatchers.Default) {
            val artifact = when (val selection = MarketArtifactSelector.select(entry, pluginEnvironment)) {
                is ArtifactSelectionResult.Incompatible -> throw IllegalArgumentException(selection.message)
                is ArtifactSelectionResult.Selected -> selection.artifact
            }
            val normalizedType = if (artifact.runtime == SUPPORTED_JS_RUNTIME) "js" else artifact.runtime
            val selected = entry.copy(
                isWeb = artifact.runtime == "web",
                isWebUi = artifact.runtime == "web-ui",
                rawType = normalizedType,
                download = artifact.download,
                mirrors = artifact.mirrors,
                sha256 = artifact.sha256,
                size = artifact.size,
                minAppVersionCode = artifact.minHostVersionCode,
                requiredCapabilities = artifact.requiredCapabilities,
                optionalCapabilities = artifact.optionalCapabilities,
            )
            overlayReview(store.prepare(market.download(selected), selected, usesPlaceholderId))
        }

    private class OverlaidReview(
        val raw: PluginArchiveStore.Review,
        override val previousRecord: PluginRecord?,
    ) : PluginInstallReview {
        override val manifest: PluginManifest get() = raw.manifest
    }

    private fun overlayReview(review: PluginArchiveStore.Review): PluginInstallReview =
        OverlaidReview(review, review.previousRecord?.let(::applyConsent))

    private fun applyConsent(record: PluginRecord): PluginRecord =
        HarmonyPluginPolicy.applyConsent(
            pluginEnvironment,
            record,
            consentStore.readRaw(record.id, record.versionCode),
        )

    override suspend fun commitWithCapabilities(
        pending: PluginInstallReview,
        granted: List<String>,
        denied: List<String>,
        updateSource: String,
    ) = lifecycleMutation.withLock {
        val overlaid = pending as? OverlaidReview
        val review = overlaid?.raw ?: pending as PluginArchiveStore.Review
        val previous = review.previousRecord
        val id = review.manifest.id
        withContext(Dispatchers.Default) {
            HarmonyPluginPolicy.commitWithConsent(
                env = pluginEnvironment,
                review = review,
                installed = store.records.value,
                granted = granted,
                denied = denied,
                updateSource = updateSource,
                writeDurably = consentStore::writeDurably,
                commitArchive = { store.commit(review) },
            )
        }
        lifecycle.invalidate(id)
        if (previous != null) {
            jsRuntime.retirePlugin(previous.id, uninstall = false)
            capabilityHost.revokePlugin(previous.id, uninstall = false)
            consentStore.revokePlugin(previous.id, previous.versionCode)
        }
        if (review.startsEnabled) lifecycle.enable(id)
        attemptUnlessCancelled { onSitesInvalidated(id) }
        refresh()
    }

    override suspend fun commit(pending: PluginInstallReview) {
        commitWithCapabilities(pending, emptyList(), emptyList(), "")
    }

    override fun cancel(pending: PluginInstallReview) {
        val review = (pending as? OverlaidReview)?.raw ?: pending as PluginArchiveStore.Review
        review.archive.fill(0)
    }

    override suspend fun refresh() = refreshLock.withLock {
        try {
            val bad = mutableSetOf<String>()
            val images = mutableMapOf<PluginRecord, ImageBitmap>()
            val list = withContext(Dispatchers.Default) {
                store.refresh()
                store.records.value.map(::applyConsent).also { items ->
                    for (item in items) {
                        ensureActive()
                        try {
                            val checked = archive(store.bytes(item))
                            check(checked.inspected.runtime == item.manifest && checked.inspected.signerSha256 == item.signerSha256)
                            val path = item.manifest.authorAvatar
                            if (path.isNotEmpty() && path in checked.inspected.files) {
                                val buffer = Buffer()
                                checked.copyVerified(path) { data, n -> buffer.write(data, 0, n) }
                                val bytes = buffer.readByteArray()
                                decodeImageSize(bytes)?.let { decodeImage(bytes, it, 256) }?.let { images[item] = it }
                            }
                        } catch (cancel: CancellationException) { throw cancel }
                        catch (_: Exception) { bad += item.id }
                    }
                }
            }
            for (record in list) {
                if (record.manifest.type == "dex" && unsupportedManifest(record.manifest) != null) {
                    try { pluginBindings.retire(record.id, uninstall = false) }
                    catch (cancel: CancellationException) { throw cancel }
                    catch (_: Exception) { showBriefMessage("无法清理停用插件的提醒状态") }
                }
            }
            // The last uninstall may have removed its row before the OS accepted cancellation.
            reconcileInactive()
            avatars.clear()
            avatars.putAll(images)
            brokenIds = bad
            records = list
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { showBriefMessage("无法读取插件清单") }
    }

    override suspend fun setEnabled(id: String, enabled: Boolean) = lifecycleMutation.withLock {
        if (enabled) {
            withContext(Dispatchers.Default) {
                store.refresh()
                val raw = store.records.value.singleOrNull { it.id == id }
                    ?: error("插件不存在")
                val overlaid = applyConsent(raw)
                HarmonyPluginPolicy.requireConsent(
                    overlaid.manifest,
                    overlaid.grantedCapabilities,
                    overlaid.deniedCapabilities,
                )
            }
        }
        withContext(Dispatchers.Default) { store.setEnabled(id, enabled) }
        if (enabled) {
            lifecycle.enable(id)
        } else {
            lifecycle.invalidate(id)
            jsRuntime.retirePlugin(id, uninstall = false)
            capabilityHost.revokePlugin(id, uninstall = false)
            screenUxLeases.releasePlugin(id)
            syncPluginReminder(id, nextJson = null, completedJson = null, dismiss = true).let { }
            try {
                attemptUnlessCancelled { onSitesInvalidated(id) }
            } finally {
                try {
                    pluginBindings.retire(id, uninstall = false)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    showBriefMessage("无法清理停用插件的提醒状态")
                }
            }
        }
        refresh()
    }

    override suspend fun setVpnEnabled(id: String, enabled: Boolean) {
        withContext(Dispatchers.Default) { store.update(id) { if (it.webVpnLocked()) it else it.copy(vpnOverride = enabled) } }
        refresh()
    }

    override suspend fun uninstall(id: String) = lifecycleMutation.withLock {
        withContext(NonCancellable) {
            val previous = store.records.value.firstOrNull { it.id == id }
            withContext(Dispatchers.Default) { store.update(id) { null } }
            lifecycle.invalidate(id)
            jsRuntime.retirePlugin(id, uninstall = true)
            capabilityHost.revokePlugin(id, uninstall = true)
            screenUxLeases.releasePlugin(id)
            consentStore.revokePlugin(id)
            syncPluginReminder(id, nextJson = null, completedJson = null, dismiss = true).let { }
            // Keep the plugin-to-slot mapping so any in-flight reminder write's deferred cleanup
            // can still post a final dismissal for this slot; reconcileInactive() omits uninstalled IDs.
            try {
                attemptUnlessCancelled { onSitesInvalidated(id) }
            } finally {
                if (previous?.manifest?.type == "dex") {
                    try { pluginBindings.retire(id, uninstall = true) }
                    finally { reconcileInactive() }
                }
            }
        }
        refresh()
    }

    suspend fun ensureJsLoaded(record: PluginRecord, forceReload: Boolean = false) = withContext(Dispatchers.Default) {
        check(!disposed) { "插件宿主已退出" }
        HarmonyPluginPolicy.requireConsent(record.manifest, record.grantedCapabilities, record.deniedCapabilities)
        check(record.enabled && lifecycle.activeEpoch(record.id) != null) { "插件已停用，请先启用" }
        check(record.manifest.isJs && record.manifest.jsRuntime == SUPPORTED_JS_RUNTIME) {
            "当前平台不支持该 JS 插件运行时"
        }
        check(jsRuntime.isJsAllowed()) { "当前分发渠道不支持 JS 插件" }
        if (!forceReload && jsRuntime.activeGeneration(record.id) != null) return@withContext

        jsRuntime.ensurePluginLoaded(record.id, forceReload = forceReload) {
            val startEpoch = lifecycle.activeEpoch(record.id) ?: error("插件已停用")
            val (scriptSource, actualSha) = verifyAndReadJsSource(record)
            try {
                val generation = jsRuntime.loadPlugin(record, scriptSource, actualSha) { gen ->
                    buildAuthorizedJsBridge(record, gen, startEpoch)
                }
                if (lifecycle.activeEpoch(record.id) != startEpoch) {
                    jsRuntime.retirePlugin(record.id, uninstall = false)
                    capabilityHost.revokePlugin(record.id, uninstall = false)
                    error("插件状态已变化")
                }
                withContext(Dispatchers.Main) { brokenIds = brokenIds - record.id }
                generation
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Throwable) {
                capabilityHost.revokePlugin(record.id, uninstall = false)
                if (lifecycle.activeEpoch(record.id) == startEpoch) {
                    withContext(Dispatchers.Main) { brokenIds = brokenIds + record.id }
                }
                throw failure
            }
        }
    }

    private fun verifyAndReadJsSource(record: PluginRecord): Pair<String, String> {
        val checked = archive(store.bytes(record))
        check(checked.inspected.runtime == record.manifest && checked.inspected.signerSha256 == record.signerSha256)
        unsupportedManifest(checked.inspected.runtime)?.let { error(it) }
        val entryPath = checked.inspected.runtime.jsEntry.ifBlank { "plugin.mjs" }
        val entryFile = checked.inspected.files[entryPath]
            ?: error("插件包缺少入口脚本：$entryPath")
        require(entryFile.size in 1..MAX_JS_BUNDLE_BYTES) { "入口脚本大小超出限制" }
        val buf = Buffer()
        checked.copyVerified(entryPath) { data, n ->
            require(buf.size + n <= MAX_JS_BUNDLE_BYTES) { "入口脚本大小超出限制" }
            buf.write(data, 0, n)
        }
        val scriptBytes = buf.readByteArray()
        val actualSha = PluginCryptoOps.sha256(scriptBytes).toHex()
        check(actualSha == entryFile.sha256) { "入口脚本校验失败" }
        return scriptBytes.decodeToString(throwOnInvalidSequence = true) to actualSha
    }

    private fun buildAuthorizedJsBridge(
        record: PluginRecord,
        gen: Long,
        startEpoch: Long,
    ): PluginJsHostBridge {
        val grant = PluginCapabilityGrant(
            pluginId = record.id,
            versionCode = record.versionCode,
            generation = gen,
            requiredCapabilities = record.manifest.requiredCapabilities.toSet(),
            optionalCapabilities = record.manifest.optionalCapabilities.toSet(),
            grantedCapabilities = record.grantedCapabilities.toSet(),
            deniedCapabilities = record.deniedCapabilities.toSet(),
            httpDomains = record.manifest.httpDomains.toSet(),
            casSiteIds = record.manifest.casSites.map { it.id }.toSet(),
            active = true,
        )
        val registered = lifecycle.registerIfCurrent(record.id, startEpoch) {
            capabilityHost.registerPlugin(grant)
        }
        check(registered) { "插件状态已变化" }
        return object : PluginJsHostBridge {
            override fun hasCapability(capId: String): Boolean =
                capabilityHost.hasCapability(record.id, capId)

            override suspend fun invoke(
                capId: String,
                method: String,
                argsJson: String,
                inUserGesture: Boolean,
            ): String = capabilityHost.invoke(
                call = PluginCapabilityCall(
                    pluginId = record.id,
                    versionCode = record.versionCode,
                    generation = gen,
                    inUserGesture = inUserGesture,
                ),
                capId = capId,
                method = method,
                argsJson = argsJson,
            )

            override fun onInvalidate(sessionId: String, appliedSeq: Long) = Unit
        }
    }

    fun onAccountChanged() {
        lifecycle.resetForAccountChange()
        retireAllSandboxes()
    }

    fun dispose() {
        if (disposed) return
        disposed = true
        lifecycle.dispose()
        retireAllSandboxes()
        if (activeHarmonyPluginHost === this) activeHarmonyPluginHost = null
        runCatching { pluginHttpClient.close() }
    }

    private fun retireAllSandboxes() {
        for (record in store.records.value) {
            runCatching { jsRuntime.retirePlugin(record.id, uninstall = false) }
            runCatching { capabilityHost.revokePlugin(record.id, uninstall = false) }
        }
        releaseAllScreenLeases()
    }

    private fun readPackageFile(pluginId: String, path: String): ByteArray? {
        val record = store.records.value.firstOrNull { it.id == pluginId } ?: return null
        if (!isSafePluginPath(path)) return null
        return runCatching {
            val checked = archive(store.bytes(record))
            if (path !in checked.inspected.files) return@runCatching null
            val buf = Buffer()
            checked.copyVerified(path) { data, n -> buf.write(data, 0, n) }
            buf.readByteArray()
        }.getOrNull()
    }

    private suspend fun executePluginHttp(request: PluginHttpRequest): PluginHttpResponse =
        pluginHttpClient.prepareRequest(checkedHarmonyPluginUrl(request.url)) {
            method = HttpMethod.parse(request.method)
            request.headers.forEach { (key, value) -> header(key, value) }
            request.body?.let { setBody(it) }
        }.execute { response ->
            val maxBytes = request.maxResponseBytes.coerceAtLeast(1)
            val bytes = response.bodyAsChannel().readRemaining(maxBytes.toLong() + 1L).readByteArray()
            val responseHeaders = response.headers.entries().associate { (k, values) ->
                k to values.joinToString(", ")
            }
            PluginHttpResponse(
                status = response.status.value,
                headers = responseHeaders,
                bodyBytes = bytes,
                mimeType = response.contentType()?.toString().orEmpty().substringBefore(';').trim(),
            )
        }

    private fun syncPluginReminder(
        pluginId: String,
        nextJson: String?,
        completedJson: String?,
        dismiss: Boolean,
    ): Boolean {
        if (!PLUGIN_ID_PATTERN.matches(pluginId)) return false
        val nowMs = Clock.System.now().toEpochMilliseconds()
        val next = nextJson?.let { HarmonyPluginPolicy.parseReminderPayload(it, nowMs, requireFuture = true) }
        val completed = completedJson?.let { HarmonyPluginPolicy.parseReminderPayload(it, nowMs, requireFuture = false) }
        val needsSlot = next != null || completed != null
        val slot = if (needsSlot) reminderSlots.allocate(pluginId) else (reminderSlots.slotOf(pluginId) ?: return true)
        Host.post("pluginReminderSync", slot.toString(), buildJsonObject {
            if (dismiss) put("dismiss", true)
            next?.let { put("next", PluginHostReminder(it.deadlineMs, it.title, it.text).payload()) }
            completed?.let { put("completed", PluginHostReminder(it.deadlineMs, it.title, it.text).payload()) }
        }.toString())
        return true
    }

    private fun normalizeHapticStyle(style: String): String = when (style.trim().lowercase()) {
        "heavy", "strong" -> "STRONG"
        "medium" -> "MEDIUM"
        "success", "warning", "error" -> "LIGHT"
        else -> "LIGHT"
    }
}

internal suspend fun webRecord(id: String) = withContext(Dispatchers.Default) { store.openWeb(id) }
