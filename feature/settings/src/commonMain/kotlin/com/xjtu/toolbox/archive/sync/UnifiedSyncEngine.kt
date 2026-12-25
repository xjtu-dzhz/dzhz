package com.xjtu.toolbox.archive.sync

import com.xjtu.toolbox.archive.ArchiveRegistry.DeviceFormFactor
import com.xjtu.toolbox.core.net.webdav.RemoteBackupMeta
import com.xjtu.toolbox.core.net.webdav.WebDavClient
import com.xjtu.toolbox.core.net.webdav.WebDavConfig
import kotlin.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 统一 WebDAV 多端同步引擎：单目录、Pull-Before-Push、乐观锁 `If-Match`/`412` 重试、
 * 媒体 Blob 去重、分槽位布局、旧版 `dzhz-archive.zip` 平滑迁移、熔断退避与可撤销回滚。
 */
class UnifiedSyncEngine(
    val formFactor: DeviceFormFactor,
    val deviceId: String,
    val transport: SyncTransport,
    val loadConfig: () -> WebDavConfig,
    val loadOptions: () -> SyncOptions,
    val provider: SyncSnapshotProvider,
    val zipCodec: SyncZipCodec,
    val baselineStorage: SyncBaselineStorage,
    val rollbackStorage: SyncRollbackStorage,
    val nowMs: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    val onOutcome: (SyncOutcome) -> Unit = {},
) {
    constructor(
        formFactor: DeviceFormFactor,
        deviceId: String,
        client: WebDavClient,
        loadConfig: () -> WebDavConfig,
        loadOptions: () -> SyncOptions,
        provider: SyncSnapshotProvider,
        zipCodec: SyncZipCodec,
        baselineStorage: SyncBaselineStorage,
        rollbackStorage: SyncRollbackStorage,
        nowMs: () -> Long = { Clock.System.now().toEpochMilliseconds() },
        onOutcome: (SyncOutcome) -> Unit = {},
    ) : this(
        formFactor = formFactor,
        deviceId = deviceId,
        transport = WebDavSyncTransport(client),
        loadConfig = loadConfig,
        loadOptions = loadOptions,
        provider = provider,
        zipCodec = zipCodec,
        baselineStorage = baselineStorage,
        rollbackStorage = rollbackStorage,
        nowMs = nowMs,
        onOutcome = onOutcome,
    )

    private val mutex = Mutex()
    private val rollbackStore = SyncRollbackStore(rollbackStorage)
    private val deviceShort = SyncValueCodec.sanitizeDeviceShort(deviceId)
    private var consecutiveFailures = 0
    private var nextRetryAtMs = 0L

    suspend fun syncNow(trigger: SyncTrigger, force: Boolean = false): SyncOutcome = mutex.withLock {
        val config = loadConfig()
        if (config.serverUrl.isBlank()) return@withLock emit(SyncOutcome.Skipped("未配置 WebDAV 服务器"))
        val options = loadOptions()
        checkAutoGate(trigger, options)?.let { return@withLock emit(it) }
        val outcome = runSyncLoop(config, options, destinationKey(config), force)
        if (outcome is SyncOutcome.Synced || outcome is SyncOutcome.UpToDate) {
            consecutiveFailures = 0
            nextRetryAtMs = 0L
        }
        emit(outcome)
    }

    suspend fun uploadManualSnapshot(): Result<RemoteBackupMeta> = when (val outcome = syncNow(SyncTrigger.MANUAL_UPLOAD)) {
        is SyncOutcome.Synced -> Result.success(
            RemoteBackupMeta(exists = true, fileName = SyncPaths.STATE_FILE, lastModified = outcome.summary)
        )
        is SyncOutcome.UpToDate -> Result.success(RemoteBackupMeta(exists = true, fileName = SyncPaths.STATE_FILE))
        is SyncOutcome.PausedAuthError -> Result.failure(IllegalStateException(outcome.message))
        is SyncOutcome.NeedsConfirmation -> Result.failure(IllegalStateException(outcome.reason))
        is SyncOutcome.Skipped -> Result.failure(IllegalStateException(outcome.reason))
        is SyncOutcome.Failed -> Result.failure(outcome.cause ?: IllegalStateException(outcome.message))
    }

    suspend fun downloadForPreview(): Result<ByteArray> =
        SyncPreviewOps.downloadForPreview(loadConfig(), formFactor, transport, zipCodec, provider, nowMs())

    suspend fun listRemoteProfiles(): Result<Map<String, SyncProfileRef>> = runCatching {
        val stateObj = transport.getObject(loadConfig(), SyncPaths.STATE_FILE).getOrThrow()
        SyncLegacyMigration.decodeState(stateObj.bytes)?.profiles.orEmpty()
    }.onFailure { if (it is CancellationException) throw it }

    suspend fun copyProfileLayoutFrom(slot: DeviceFormFactor): Result<String> = mutex.withLock {
        SyncPreviewOps.copyProfileLayoutFrom(loadConfig(), slot, transport, provider, rollbackStore, nowMs())
    }

    fun canUndoLastSync(): Boolean = rollbackStore.canUndo()

    suspend fun undoLastAutoSync(): Result<String> = mutex.withLock {
        // 保留上次同步基线：撤回的新增键 / 还原的旧值在下一次同步中会被识别为本地修改或删除，不会静默被远端覆盖回来。
        rollbackStore.popLatest(provider.importTarget())
    }

    private suspend fun runSyncLoop(config: WebDavConfig, options: SyncOptions, destKey: String, force: Boolean): SyncOutcome {
        repeat(MAX_LOCK_RETRIES + 1) { attempt ->
            val fetched = when (val res = SyncRemoteOps.fetchRemoteHead(transport, config, ::failWithBackoff)) {
                is SyncStepResult.Err -> return res.outcome
                is SyncStepResult.Ok -> res.value
            }
            val target = provider.importTarget()
            val supportsRowFamily = target::supportsRowFamily
            val baseline = baselineStorage.load(destKey)
            val local = runCatching { SyncBundleBuilder.buildLocalBundle(provider, options) }
                .getOrElse {
                    if (it is CancellationException) throw it
                    return failWithBackoff(it.message ?: "读取本地同步快照失败", it)
                }
            val fastUpToDate = runCatching {
                fetched.state != null && SyncBundleBuilder.isFastUpToDate(
                    baseline,
                    fetched.state,
                    local,
                    options,
                    formFactor,
                    supportsBinaryFiles = provider.supportsBinaryFiles,
                    supportsSessions = provider.supportsSessions,
                    supportsRowFamily = supportsRowFamily,
                )
            }.getOrElse {
                if (it is CancellationException) throw it
                return failWithBackoff(it.message ?: "校验本地同步快照失败", it)
            }
            if (fastUpToDate) {
                return SyncOutcome.UpToDate(fetched.state!!.rev)
            }
            val localDigest = SyncBundleBuilder.bundleDigest(local)
            val remote = when (
                val res = SyncRemoteOps.loadRemoteBundle(
                    transport, config, fetched, options, formFactor, zipCodec, local.blobBytes, ::failWithBackoff,
                    supportsBinaryFiles = provider.supportsBinaryFiles,
                )
            ) {
                is SyncStepResult.Err -> return res.outcome
                is SyncStepResult.Ok -> res.value
            }
            val merge = runCatching {
                ThreeWayMerger.merge(
                    base = if (fetched.migratedLegacy) null else baseline,
                    local = local,
                    remote = remote,
                    config = MergeConfig(
                        formFactor = formFactor,
                        syncSessions = options.syncSessions,
                        syncMedia = options.syncMedia,
                        syncProfile = options.syncProfile,
                        force = force,
                        supportsBinaryFiles = provider.supportsBinaryFiles,
                        supportsSessions = provider.supportsSessions,
                        supportsRowFamily = supportsRowFamily,
                    ),
                )
            }.getOrElse {
                if (it is CancellationException) throw it
                return failWithBackoff(it.message ?: "合并同步数据失败", it)
            }
            if (merge is MergeOutcome.NeedsConfirmation) {
                return SyncOutcome.NeedsConfirmation(
                    merge.reason, merge.deletedKeysCount, merge.localTotalKeys, merge.localAccounts, merge.remoteAccounts,
                )
            }
            val ok = merge as MergeOutcome.Ok
            val shouldPush = ok.remoteChanged || fetched.state == null || fetched.migratedLegacy
            val nextRev = if (shouldPush) (fetched.state?.rev ?: 0L) + 1L else fetched.state!!.rev
            val ts = nowMs()
            if (!shouldPush) {
                val currentDigest = runCatching {
                    SyncBundleBuilder.bundleDigest(SyncBundleBuilder.buildLocalBundle(provider, options))
                }.getOrElse {
                    if (it is CancellationException) throw it
                    return failWithBackoff(it.message ?: "重新校验本地数据失败", it)
                }
                if (currentDigest != localDigest) {
                    if (attempt >= MAX_LOCK_RETRIES) return failWithBackoff("同步期间本地数据发生变化，请重试")
                    return@repeat
                }
                SyncLocalApply.applyLocalChanges(rollbackStore, provider, ok, nextRev, ts).onFailure { err ->
                    if (err is CancellationException) throw err
                    return failWithBackoff(err.message ?: "本地应用同步变更失败", err)
                }
                baselineStorage.save(destKey, ok.nextBaseline.copy(
                    rev = fetched.state!!.rev,
                    remoteEtag = fetched.etag,
                    sharedSha256 = fetched.state.sharedSha256,
                    profileSha256 = fetched.state.profiles[formFactor.slotId]?.sha256.orEmpty(),
                ))
                return buildSynced(nextRev, uploaded = false, ok, blobsUploaded = 0, migrated = false)
            }
            val prePushDigest = runCatching {
                SyncBundleBuilder.bundleDigest(SyncBundleBuilder.buildLocalBundle(provider, options))
            }.getOrElse {
                if (it is CancellationException) throw it
                return failWithBackoff(it.message ?: "重新校验本地数据失败", it)
            }
            if (prePushDigest != localDigest) {
                if (attempt >= MAX_LOCK_RETRIES) return failWithBackoff("同步期间本地数据发生变化，请重试")
                return@repeat
            }
            when (
                val pushed = SyncRemoteOps.pushState(
                    transport, config, fetched, ok, options, nextRev,
                    formFactor, deviceId, deviceShort, provider, zipCodec, ts, ::failWithBackoff,
                )
            ) {
                is PushResult.Conflict -> {
                    if (attempt >= MAX_LOCK_RETRIES) return failWithBackoff("远端同步冲突重试已用尽")
                    return@repeat
                }
                is PushResult.Error -> return pushed.outcome
                is PushResult.Ok -> {
                    val postPushDigest = runCatching {
                        SyncBundleBuilder.bundleDigest(SyncBundleBuilder.buildLocalBundle(provider, options))
                    }.getOrElse {
                        if (it is CancellationException) throw it
                        return failWithBackoff(it.message ?: "重新校验本地数据失败", it)
                    }
                    if (postPushDigest != localDigest) {
                        if (attempt >= MAX_LOCK_RETRIES) return failWithBackoff("同步期间本地数据发生变化，请重试")
                        return@repeat
                    }
                    SyncLocalApply.applyLocalChanges(rollbackStore, provider, ok, nextRev, ts).onFailure { err ->
                        if (err is CancellationException) throw err
                        return failWithBackoff(err.message ?: "本地应用同步变更失败", err)
                    }
                    baselineStorage.save(destKey, ok.nextBaseline.copy(
                        rev = nextRev,
                        remoteEtag = pushed.etag,
                        sharedSha256 = pushed.sharedSha256,
                        profileSha256 = pushed.profileSha256,
                    ))
                    SyncRemoteOps.pruneOldSnapshots(transport, config, pushed.toDelete)
                    return buildSynced(nextRev, uploaded = true, ok, pushed.blobsUploaded, fetched.migratedLegacy)
                }
            }
        }
        return failWithBackoff("远端同步冲突重试已用尽")
    }

    private fun checkAutoGate(trigger: SyncTrigger, options: SyncOptions): SyncOutcome? {
        if (trigger == SyncTrigger.MANUAL_SYNC || trigger == SyncTrigger.MANUAL_UPLOAD) return null
        if (!options.enabled) return SyncOutcome.Skipped("自动同步未开启")
        if (options.wifiOnly && !provider.isNetworkAllowed(true)) return SyncOutcome.Skipped("当前非 Wi-Fi 网络")
        if (nowMs() < nextRetryAtMs) return SyncOutcome.Skipped("退避冷却中")
        return null
    }

    private fun failWithBackoff(message: String, cause: Throwable? = null): SyncOutcome.Failed {
        val delay = BACKOFF_MS[consecutiveFailures.coerceAtMost(BACKOFF_MS.lastIndex)]
        consecutiveFailures++
        nextRetryAtMs = nowMs() + delay
        return SyncOutcome.Failed(message, retryAfterMs = delay, cause = cause)
    }

    private fun buildSynced(rev: Long, uploaded: Boolean, ok: MergeOutcome.Ok, blobsUploaded: Int, migrated: Boolean): SyncOutcome.Synced {
        val appliedKeys = ok.localKeyMutations.count { it.value != null }
        val deletedKeys = ok.deletedKeysCount
        val appliedFiles = ok.localFileMutations.size + ok.localBinaryMutations.size + ok.localRowMutations.size
        val summary = "rev $rev · 更新 $appliedKeys 项 · 删除 $deletedKeys 项 · 文件 $appliedFiles 项"
        return SyncOutcome.Synced(rev, uploaded, appliedKeys, deletedKeys, appliedFiles, blobsUploaded, migrated, summary)
    }

    private fun destinationKey(config: WebDavConfig): String =
        "${config.serverUrl.trimEnd('/')}|${config.remoteDir.trim('/')}|${config.username}"

    private fun emit(outcome: SyncOutcome): SyncOutcome {
        onOutcome(outcome)
        return outcome
    }

    companion object {
        private const val MAX_LOCK_RETRIES = 2
        private val BACKOFF_MS = listOf(60_000L, 5 * 60_000L, 15 * 60_000L, 60 * 60_000L)
    }
}
