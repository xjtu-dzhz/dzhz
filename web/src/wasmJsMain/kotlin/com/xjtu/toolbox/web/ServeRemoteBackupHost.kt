package com.xjtu.toolbox.web

import com.xjtu.toolbox.archive.*
import com.xjtu.toolbox.archive.ArchiveRegistry.DeviceFormFactor
import com.xjtu.toolbox.archive.remote.*
import com.xjtu.toolbox.archive.sync.*
import com.xjtu.toolbox.core.net.*
import com.xjtu.toolbox.core.net.webdav.RemoteBackupMeta
import com.xjtu.toolbox.util.*
import io.ktor.client.HttpClient
import io.ktor.http.HttpMethod
import kotlinx.coroutines.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

internal const val SERVE_SYNC_NOTICE =
    "通过本地 serve 服务端安全代理 WebDAV 同步，不受浏览器 CORS 限制，凭据仅保存在 serve 本机加密存储。"

@Serializable
internal data class ServeSyncAutoState(
    val enabled: Boolean = false, val intervalMinutes: Int = 120,
    val syncSessions: Boolean = true, val syncMedia: Boolean = true, val syncProfile: Boolean = true,
    val pausedAuth: Boolean = false, val lastAtMs: Long = 0L, val lastRev: Long = 0L,
    val lastStatus: String = "", val pendingConfirmReason: String = "",
    val tested: Boolean = false, val canUndo: Boolean = false,
)

@Serializable
internal data class ServeSyncConfig(
    val serverUrl: String = "", val remoteDir: String = "dzhz-backup", val username: String = "",
    val hasPassword: Boolean = false, val lastUploadAtMs: Long = 0L, val lastUploadSizeBytes: Long = 0L,
    val lastDownloadAtMs: Long = 0L, val lastEtag: String = "",
    val autoSync: ServeSyncAutoState = ServeSyncAutoState(),
)

/** serve 模式下代理 `/api/sync/` 接口的远端备份宿主，密码绝不写入 `localStorage`。 */
internal fun createServeRemoteBackupHost(
    client: HttpClient, baseUrl: String = API_BASE, scope: CoroutineScope? = null,
): ServeRemoteBackupHost = ServeRemoteBackupHost(client, baseUrl, scope)

internal class ServeRemoteBackupHost(
    private val client: HttpClient,
    private val baseUrl: String = API_BASE,
    private val scope: CoroutineScope? = null,
    private val configMem: InMemoryKeyValueStore = InMemoryKeyValueStore(),
    credentialMem: InMemoryKeyValueStore = InMemoryKeyValueStore(),
) : RemoteBackupHost {
    override val store = WebDavSyncStore(configMem, credentialMem)
    override val platformNotice = SERVE_SYNC_NOTICE
    override val persistCredentialsSupported = true
    override val formFactor = DeviceFormFactor.DESKTOP_WEB
    override val supportsWifiOnlyConstraint = false
    var hasSavedPassword = false
        private set

    override val channel = object : RemoteBackupChannel {
        override val id = "serve-webdav"
        override val displayName = "WebDAV（serve 代理）"
        override suspend fun testConnection() = proxyTestConnection()
        override suspend fun fetchMetadata() = refreshConfig().map { c ->
            RemoteBackupMeta(c.lastUploadAtMs > 0L, "state.json", c.lastUploadSizeBytes.takeIf { it > 0L }, etag = c.lastEtag.ifBlank { null })
        }
        override suspend fun uploadArchive(zipBytes: ByteArray) = withDraftPushed {
            runSync(SyncTrigger.MANUAL_UPLOAD, false).map { o ->
                when (o) {
                    is SyncOutcome.Synced -> RemoteBackupMeta(true, "state.json", lastModified = o.summary)
                    is SyncOutcome.UpToDate -> RemoteBackupMeta(true, "state.json")
                    is SyncOutcome.NeedsConfirmation -> error(o.reason)
                    is SyncOutcome.PausedAuthError -> error(o.message)
                    is SyncOutcome.Skipped -> error(o.reason)
                    is SyncOutcome.Failed -> error(o.message)
                }
            }
        }
        override suspend fun downloadArchive(): Result<ByteArray> =
            Result.failure(UnsupportedOperationException("serve 代理模式请由服务端执行同步"))
    }

    override suspend fun exportArchiveZip() = runGuard { WebArchiveHost.exportArchiveZipBytes() }
    override suspend fun planRemoteZip(zipBytes: ByteArray, mode: ArchiveImportMode) = WebArchiveHost.planZipBytes(zipBytes, mode)
    override suspend fun applyRemotePlan(plan: ArchiveImportPlan) = WebArchiveHost.applyPlan(plan)
    override fun onAutoSyncConfigChanged(options: SyncOptions) { scope?.launch { saveConfig(options = options) } }

    suspend fun refreshConfig() = runGuard {
        applyRemoteConfig(parseServeSyncConfig(client.serveData("读取同步配置", baseUrl, "/api/sync/config")))
    }

    suspend fun saveConfig(
        serverUrl: String? = null, remoteDir: String? = null, username: String? = null,
        password: String? = null, keepPassword: Boolean = password == null, options: SyncOptions? = null,
    ) = runGuard {
        val body = buildJsonObject {
            serverUrl?.let { put("serverUrl", it) }; remoteDir?.let { put("remoteDir", it) }
            username?.let { put("username", it) }; password?.let { put("password", it) }
            put("keepPassword", keepPassword)
            options?.let { put("options", AppJson.encodeToJsonElement(SyncOptions.serializer(), it)) }
        }
        applyRemoteConfig(parseServeSyncConfig(writeSync("/api/sync/config", HttpMethod.Post, body.toString())))
    }

    suspend fun clearConfig() = runGuard {
        val data = writeSync("/api/sync/config", HttpMethod.Delete)
        store.clear(); hasSavedPassword = false
        applyRemoteConfig(parseServeSyncConfig(data))
    }

    suspend fun proxyTestConnection() = withDraftPushed {
        runGuard {
            val d = writeSync("/api/sync/test", HttpMethod.Post)
            RemoteBackupMeta(
                d["exists"].safeBoolean(), d["fileName"].safeString("state.json"),
                d["sizeBytes"].safeLong().takeIf { it > 0L }, d["lastModified"].safeString().ifBlank { null },
                d["etag"].safeString().ifBlank { null }, d["dirExists"].safeBoolean(true),
            )
        }
    }

    suspend fun runSync(trigger: SyncTrigger = SyncTrigger.MANUAL_SYNC, force: Boolean = false) = runGuard {
        val body = buildJsonObject { put("trigger", trigger.name); put("force", force) }.toString()
        parseSyncOutcome(writeSync("/api/sync/run", HttpMethod.Post, body))
    }

    suspend fun undoLastSync() = runGuard {
        writeSync("/api/sync/undo", HttpMethod.Post)["message"].safeString().ifBlank { "已撤销上次自动同步" }
    }

    suspend fun listProfiles(): Result<Map<String, SyncProfileRef>> = runGuard {
        val raw = client.serveData("读取远端布局", baseUrl, "/api/sync/profiles")["profiles"] as? JsonObject ?: return@runGuard emptyMap()
        raw.mapValues { (_, v) -> AppJson.decodeFromJsonElement(SyncProfileRef.serializer(), v) }
    }

    suspend fun copyProfileLayoutFrom(slot: DeviceFormFactor) = runGuard {
        writeSync("/api/sync/copy-profile", HttpMethod.Post, buildJsonObject { put("slotId", slot.slotId) }.toString())["message"].safeString()
    }

    private suspend fun writeSync(path: String, method: HttpMethod, body: String? = null): JsonObject {
        val res = client.serveWrite(baseUrl, path, method, body)
        if (!res.ok) error(res.message)
        return res.data ?: error("服务端返回缺少 data")
    }

    private suspend fun <T> withDraftPushed(block: suspend () -> Result<T>): Result<T> {
        val r = store.load()
        if (r.serverUrl.isNotBlank()) {
            saveConfig(r.serverUrl, r.remoteDir, r.username, r.password.takeIf { it.isNotEmpty() }, r.password.isEmpty())
                .onFailure { return Result.failure(it) }
        }
        return block()
    }

    private fun applyRemoteConfig(cfg: ServeSyncConfig): ServeSyncConfig {
        hasSavedPassword = cfg.hasPassword
        store.saveConfig(cfg.serverUrl, cfg.remoteDir, cfg.username, "")
        if (cfg.lastUploadAtMs > 0L) store.recordUpload(cfg.lastUploadSizeBytes, cfg.lastEtag, cfg.lastUploadAtMs)
        if (cfg.lastDownloadAtMs > 0L) store.recordDownload(cfg.lastDownloadAtMs)
        val a = cfg.autoSync
        store.saveAutoSyncOptions(SyncOptions(a.enabled, a.intervalMinutes, false, a.syncSessions, a.syncMedia, a.syncProfile))
        if (a.tested && cfg.serverUrl.isNotBlank()) store.markConnectionTested(store.toWebDavConfig())
        configMem.putString("auto_sync_paused_auth", a.pausedAuth.toString())
        configMem.putString("auto_sync_last_at_ms", a.lastAtMs.toString())
        configMem.putString("auto_sync_last_rev", a.lastRev.toString())
        configMem.putString("auto_sync_last_status", a.lastStatus)
        configMem.putString("auto_sync_pending_confirm", a.pendingConfirmReason)
        return cfg
    }

    private suspend fun <T> runGuard(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) { throw e } catch (e: Throwable) { Result.failure(e) }
}

internal fun parseServeSyncConfig(data: JsonObject): ServeSyncConfig =
    AppJson.decodeFromJsonElement(ServeSyncConfig.serializer(), data)

private fun parseSyncOutcome(d: JsonObject): SyncOutcome {
    val msg = d["message"].safeString()
    val rev = d["rev"].safeLong()
    return when (d["status"].safeString()) {
        "SYNCED" -> SyncOutcome.Synced(rev, d["uploaded"].safeBoolean(), d["appliedKeys"].safeInt(), d["deletedKeys"].safeInt(),
            d["appliedFiles"].safeInt(), d["blobsUploaded"].safeInt(), d["migratedLegacy"].safeBoolean(), msg)
        "UP_TO_DATE" -> SyncOutcome.UpToDate(rev)
        "NEEDS_CONFIRMATION" -> SyncOutcome.NeedsConfirmation(msg, d["deletedKeys"].safeInt())
        "PAUSED_AUTH_ERROR" -> SyncOutcome.PausedAuthError(msg, d["statusCode"].safeInt(401))
        "SKIPPED" -> SyncOutcome.Skipped(msg)
        else -> SyncOutcome.Failed(msg.ifBlank { "同步未完成" }, d["retryAfterMs"].safeLong())
    }
}
