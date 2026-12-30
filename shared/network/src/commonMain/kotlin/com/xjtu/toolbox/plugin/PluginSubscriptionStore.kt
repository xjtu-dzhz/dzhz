package com.xjtu.toolbox.plugin

import com.xjtu.toolbox.core.net.createToolboxClient
import com.xjtu.toolbox.network.l10n.NetworkStrings
import com.xjtu.toolbox.platform.KeyValueStore
import com.xjtu.toolbox.platform.keyValueStore
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.io.IOException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.time.Clock

@Serializable
sealed interface PluginUpdateSource {
    @Serializable
    @SerialName("market")
    data object Market : PluginUpdateSource

    @Serializable
    @SerialName("repo")
    data class RepoSubscription(
        val subscriptionId: String,
        val canonicalUrl: String,
    ) : PluginUpdateSource
}

@Serializable
data class PluginRepoSubscription(
    val id: String,
    val target: RepoSubscriptionTarget,
    val trackBeta: Boolean = false,
    val cachedEntry: MarketEntry? = null,
    val releaseTag: String = "",
    val availableReleaseNotes: String = "",
    val releaseUrl: String = "",
    val lastCheckedAtMs: Long = 0L,
    val lastError: String? = null,
)

data class SubscriptionPreview(
    val target: RepoSubscriptionTarget,
    val trackBeta: Boolean,
    val entry: MarketEntry,
    val releaseTag: String,
    val releaseNotes: String,
    val releaseUrl: String,
    val selection: ArtifactSelectionResult,
)

sealed interface UpdateResolution {
    data object UpToDate : UpdateResolution

    data class UpdateAvailable(
        val source: PluginUpdateSource,
        val entry: MarketEntry,
        val artifact: MarketArtifact,
        val notes: String,
        val degradedOptionalCapabilities: List<String>,
    ) : UpdateResolution

    data class Blocked(
        val source: PluginUpdateSource,
        val reasonCode: String,
        val message: String,
    ) : UpdateResolution
}

/**
 * 仓库直连订阅与插件更新源固定表（纯 KMP，基于 KeyValueStore 持久化）。
 *
 * 注意：取消订阅只移除订阅记录及指向它的更新源绑定，不触碰已安装插件及其本地数据。
 * 签名公钥（TOFU）校验在下载 ZIP 后针对 `dzhz.plugin.sig` 执行，候选阶段仅检查版本、校验值与兼容性。
 */
class PluginSubscriptionStore(
    private val store: KeyValueStore = keyValueStore("plugin_subscriptions"),
    private val fetchJson: suspend (url: String, accept: String) -> String = defaultFetchJson(),
    private val clockMs: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    @Serializable
    private data class PersistedState(
        val subscriptions: List<PluginRepoSubscription> = emptyList(),
        val bindings: Map<String, PluginUpdateSource> = emptyMap(),
    )

    private val mutex = Mutex()

    fun subscriptions(): List<PluginRepoSubscription> = readState().subscriptions

    fun sourceBindings(): Map<String, PluginUpdateSource> = readState().bindings

    suspend fun previewRepository(
        rawUrl: String,
        trackBeta: Boolean,
        env: PluginHostEnvironment,
    ): SubscriptionPreview {
        val target = PluginRepoUrlParser.parse(rawUrl)
        val discovered = PluginRepoAdapters.discoverLatest(target, trackBeta, env, fetchJson)
        return SubscriptionPreview(
            target = discovered.target,
            trackBeta = trackBeta,
            entry = discovered.entry,
            releaseTag = discovered.releaseTag,
            releaseNotes = discovered.releaseNotes,
            releaseUrl = discovered.releaseUrl,
            selection = discovered.selection,
        )
    }

    fun subscribe(preview: SubscriptionPreview): PluginRepoSubscription {
        val state = readState()
        val now = clockMs()
        val existingIndex = state.subscriptions.indexOfFirst { matchesTarget(it, preview.target) }
        val updatedSubscriptions = state.subscriptions.toMutableList()
        val subscription = if (existingIndex >= 0) {
            val existing = updatedSubscriptions[existingIndex]
            existing.copy(
                target = preview.target,
                trackBeta = preview.trackBeta,
                cachedEntry = preview.entry,
                releaseTag = preview.releaseTag,
                availableReleaseNotes = preview.releaseNotes,
                releaseUrl = preview.releaseUrl,
                lastCheckedAtMs = now,
                lastError = null,
            ).also { updatedSubscriptions[existingIndex] = it }
        } else {
            PluginRepoSubscription(
                id = subscriptionIdFor(preview.target),
                target = preview.target,
                trackBeta = preview.trackBeta,
                cachedEntry = preview.entry,
                releaseTag = preview.releaseTag,
                availableReleaseNotes = preview.releaseNotes,
                releaseUrl = preview.releaseUrl,
                lastCheckedAtMs = now,
                lastError = null,
            ).also { updatedSubscriptions += it }
        }
        writeState(state.copy(subscriptions = updatedSubscriptions))
        return subscription
    }

    fun unsubscribe(subscriptionId: String) {
        val state = readState()
        val remainingSubs = state.subscriptions.filterNot { it.id == subscriptionId }
        val remainingBindings = state.bindings.filterValues { source ->
            !(source is PluginUpdateSource.RepoSubscription && source.subscriptionId == subscriptionId)
        }
        writeState(PersistedState(remainingSubs, remainingBindings))
    }

    fun setBetaChannel(subscriptionId: String, enabled: Boolean) {
        val state = readState()
        val index = state.subscriptions.indexOfFirst { it.id == subscriptionId }
        if (index < 0) {
            throw IllegalArgumentException(NetworkStrings.current.repoSubscriptionNotFound)
        }
        val updated = state.subscriptions.toMutableList()
        val existing = updated[index]
        val toggled = existing.copy(trackBeta = enabled)
        updated[index] = if (!enabled) toggled.clearBetaCache() else toggled
        writeState(state.copy(subscriptions = updated))
    }

    suspend fun refreshOne(subscriptionId: String, env: PluginHostEnvironment): PluginRepoSubscription {
        val snapshot = mutex.withLock {
            readState().subscriptions.firstOrNull { it.id == subscriptionId }
                ?: throw IllegalArgumentException(NetworkStrings.current.repoSubscriptionNotFound)
        }

        val outcome = try {
            val discovered = PluginRepoAdapters.discoverLatest(
                target = snapshot.target,
                trackBeta = snapshot.trackBeta,
                env = env,
                fetchJson = fetchJson,
            )
            Result.success(discovered)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

        return mutex.withLock {
            val state = readState()
            val index = state.subscriptions.indexOfFirst { it.id == subscriptionId }
            if (index < 0) {
                throw IllegalArgumentException(NetworkStrings.current.repoSubscriptionNotFound)
            }
            val current = state.subscriptions[index]
            val updated = applyRefreshOutcome(state, subscriptionId, current, outcome, clockMs())
            val list = state.subscriptions.toMutableList()
            list[index] = updated
            writeState(state.copy(subscriptions = list))
            updated
        }
    }

    private fun applyRefreshOutcome(
        state: PersistedState,
        subscriptionId: String,
        current: PluginRepoSubscription,
        outcome: Result<DiscoveredRepoRelease>,
        now: Long,
    ): PluginRepoSubscription {
        val base = if (!current.trackBeta) current.clearBetaCache() else current
        val discovered = outcome.getOrNull()
        return if (discovered != null) {
            applyRefreshSuccess(state, subscriptionId, base, discovered, now)
        } else {
            val error = outcome.exceptionOrNull()
            val message = error?.message?.takeIf { it.isNotBlank() } ?: error?.let { it::class.simpleName } ?: "error"
            base.copy(lastCheckedAtMs = now, lastError = message)
        }
    }

    private fun applyRefreshSuccess(
        state: PersistedState,
        subscriptionId: String,
        base: PluginRepoSubscription,
        discovered: DiscoveredRepoRelease,
        now: Long,
    ): PluginRepoSubscription {
        val boundIds = boundPluginIds(state, subscriptionId)
        if (boundIds.isNotEmpty() && discovered.entry.id !in boundIds) {
            return base.copy(
                lastCheckedAtMs = now,
                lastError = "plugin_id_mismatch:${discovered.entry.id}",
            )
        }
        if (!base.trackBeta && discovered.entry.isBetaChannel()) {
            return base.copy(
                lastCheckedAtMs = now,
                lastError = NetworkStrings.current.repoReleaseNoMatchingChannel(NetworkStrings.current.repoChannelStable),
            )
        }
        return base.copy(
            cachedEntry = discovered.entry,
            releaseTag = discovered.releaseTag,
            availableReleaseNotes = discovered.releaseNotes,
            releaseUrl = discovered.releaseUrl,
            lastCheckedAtMs = now,
            lastError = null,
        )
    }

    private fun boundPluginIds(state: PersistedState, subscriptionId: String): Set<String> =
        state.bindings.entries
            .filter { (_, src) -> src is PluginUpdateSource.RepoSubscription && src.subscriptionId == subscriptionId }
            .map { it.key }
            .toSet()

    suspend fun refreshAll(env: PluginHostEnvironment): List<PluginRepoSubscription> {
        val ids = mutex.withLock { readState().subscriptions.map { it.id } }
        for (id in ids) {
            try {
                refreshOne(id, env)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 单源失败已在 refreshOne 内写入 lastError，不阻断其余订阅源刷新
            }
        }
        return mutex.withLock { readState().subscriptions }
    }

    fun bindPluginSource(pluginId: String, source: PluginUpdateSource) {
        val state = readState()
        if (source is PluginUpdateSource.RepoSubscription &&
            state.subscriptions.none { it.id == source.subscriptionId }
        ) {
            throw IllegalArgumentException(NetworkStrings.current.repoSubscriptionNotFound)
        }
        val bindings = state.bindings.toMutableMap()
        bindings[pluginId] = source
        writeState(state.copy(bindings = bindings))
    }

    fun switchPluginSource(pluginId: String, source: PluginUpdateSource) {
        bindPluginSource(pluginId, source)
    }

    fun resolveUpdateCandidate(
        pluginId: String,
        installedVersionCode: Int,
        installedSignerSha256: String,
        marketEntries: List<MarketEntry>,
        env: PluginHostEnvironment,
    ): UpdateResolution {
        val state = readState()
        val source = state.bindings[pluginId] ?: PluginUpdateSource.Market
        val (entry, notes) = when (source) {
            is PluginUpdateSource.RepoSubscription -> {
                val sub = state.subscriptions.firstOrNull { it.id == source.subscriptionId }
                    ?: return UpdateResolution.Blocked(
                        source = source,
                        reasonCode = "subscription_not_found",
                        message = NetworkStrings.current.repoSubscriptionNotFound,
                    )
                val cached = sub.cachedEntry ?: return UpdateResolution.UpToDate
                if (cached.id != pluginId) {
                    return UpdateResolution.Blocked(
                        source = source,
                        reasonCode = "plugin_id_mismatch",
                        message = "plugin_id_mismatch",
                    )
                }
                cached to sub.availableReleaseNotes.ifBlank { cached.notes }
            }
            PluginUpdateSource.Market -> {
                val marketEntry = marketEntries.firstOrNull { it.id == pluginId } ?: return UpdateResolution.UpToDate
                marketEntry to marketEntry.notes
            }
        }

        if (entry.versionCode <= installedVersionCode) {
            return UpdateResolution.UpToDate
        }

        // installedSignerSha256 is reserved for manifest/index signer metadata; ZIP signature TOFU runs at install time.
        if (installedSignerSha256.isEmpty()) {
            // Keep parameter intentionally referenced without inventing a fake signer check before ZIP download.
        }

        return selectUpdateResolution(source, entry, notes, env)
    }

    private fun selectUpdateResolution(
        source: PluginUpdateSource,
        entry: MarketEntry,
        notes: String,
        env: PluginHostEnvironment,
    ): UpdateResolution = when (val selection = MarketArtifactSelector.select(entry, env)) {
        is ArtifactSelectionResult.Incompatible -> UpdateResolution.Blocked(
            source = source,
            reasonCode = selection.reasonCode,
            message = selection.message,
        )
        is ArtifactSelectionResult.Selected -> {
            if (!MarketIndexParser.isValidSha256(selection.artifact.sha256)) {
                UpdateResolution.Blocked(
                    source = source,
                    reasonCode = "missing_sha256",
                    message = NetworkStrings.current.repoUpdateBlockedMissingSha256,
                )
            } else {
                UpdateResolution.UpdateAvailable(
                    source = source,
                    entry = entry,
                    artifact = selection.artifact,
                    notes = notes,
                    degradedOptionalCapabilities = selection.degradedOptionalCapabilities,
                )
            }
        }
    }

    private fun matchesTarget(existing: PluginRepoSubscription, target: RepoSubscriptionTarget): Boolean {
        if (existing.id == subscriptionIdFor(target)) return true
        val ignoreCase = target.forge != RepoForge.DIRECT_MANIFEST && existing.target.forge != RepoForge.DIRECT_MANIFEST
        return existing.target.canonicalUrl.equals(target.canonicalUrl, ignoreCase = ignoreCase)
    }

    private fun MarketEntry?.isBetaChannel(): Boolean =
        this?.channel?.equals("beta", ignoreCase = true) == true

    private fun PluginRepoSubscription.clearBetaCache(): PluginRepoSubscription =
        if (cachedEntry.isBetaChannel()) {
            copy(
                cachedEntry = null,
                releaseTag = "",
                availableReleaseNotes = "",
                releaseUrl = "",
            )
        } else {
            this
        }

    private fun readState(): PersistedState {
        val raw = store.getString(STATE_KEY) ?: return PersistedState()
        return runCatching { stateJson.decodeFromString(PersistedState.serializer(), raw) }
            .getOrDefault(PersistedState())
    }

    private fun writeState(state: PersistedState) {
        store.putString(STATE_KEY, stateJson.encodeToString(PersistedState.serializer(), state))
    }

    private fun subscriptionIdFor(target: RepoSubscriptionTarget): String =
        "${target.host.lowercase()}:${if (target.forge == RepoForge.DIRECT_MANIFEST) target.projectPath else target.projectPath.lowercase()}"

    companion object {
        private const val STATE_KEY = "state_v1"
        private const val MAX_REDIRECTS = 5
        private val stateJson = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        private fun defaultFetchJson(): suspend (url: String, accept: String) -> String {
            val client by lazy {
                createToolboxClient().config {
                    followRedirects = false
                }
            }
            return { url, accept -> fetchWithValidatedRedirects(client, url, accept) }
        }

        private suspend fun fetchWithValidatedRedirects(
            client: io.ktor.client.HttpClient,
            initialUrl: String,
            accept: String,
        ): String {
            var currentUrl = PluginRepoUrlParser.requireSafePublicHttpsUrl(initialUrl)
            for (hop in 0..MAX_REDIRECTS) {
                val response = client.get(currentUrl) {
                    header(HttpHeaders.Accept, accept)
                }
                val code = response.status.value
                if (code in 300..399) {
                    if (hop == MAX_REDIRECTS) {
                        throw IOException(NetworkStrings.current.repoHttpError(code))
                    }
                    val location = response.headers[HttpHeaders.Location]
                        ?: throw IOException(NetworkStrings.current.repoHttpError(code))
                    currentUrl = PluginRepoUrlParser.resolveRedirectHttpsUrl(currentUrl, location)
                    continue
                }
                if (!response.status.isSuccess()) {
                    throw IOException(NetworkStrings.current.repoHttpError(code))
                }
                return response.bodyAsText()
            }
            throw IOException(NetworkStrings.current.repoHttpError(310))
        }
    }
}
