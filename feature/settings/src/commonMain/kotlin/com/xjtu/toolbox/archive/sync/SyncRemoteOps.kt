package com.xjtu.toolbox.archive.sync

import com.xjtu.toolbox.archive.ArchiveRegistry.DeviceFormFactor
import com.xjtu.toolbox.core.net.webdav.WebDavConfig
import com.xjtu.toolbox.core.net.webdav.WebDavNotFoundException
import com.xjtu.toolbox.core.net.webdav.WebDavPreconditionFailedException
import com.xjtu.toolbox.util.AppJson
import com.xjtu.toolbox.util.Sha256
import io.ktor.http.ContentType
import kotlinx.coroutines.CancellationException

internal sealed interface SyncStepResult<out T> {
    data class Ok<T>(val value: T) : SyncStepResult<T>
    data class Err(val outcome: SyncOutcome) : SyncStepResult<Nothing>
}

internal data class RemoteHead(
    val state: SyncState?,
    val etag: String?,
    val legacyBytes: ByteArray?,
    val migratedLegacy: Boolean,
)

internal sealed interface PushResult {
    data class Ok(
        val etag: String?,
        val sharedSha256: String,
        val profileSha256: String,
        val blobsUploaded: Int,
        val toDelete: List<String>,
    ) : PushResult

    data object Conflict : PushResult
    data class Error(val outcome: SyncOutcome) : PushResult
}

/** 远端读写、Blob 去重上传、乐观锁提交与旧快照裁剪。 */
internal object SyncRemoteOps {

    suspend fun fetchRemoteHead(
        transport: SyncTransport,
        config: WebDavConfig,
        onFail: (String, Throwable?) -> SyncOutcome,
    ): SyncStepResult<RemoteHead> {
        val stateRes = transport.getObject(config, SyncPaths.STATE_FILE)
        stateRes.onSuccess { obj ->
            val state = SyncLegacyMigration.decodeState(obj.bytes)
                ?: return SyncStepResult.Err(onFail("远端 state.json 格式无效", null))
            return SyncStepResult.Ok(RemoteHead(state, obj.etag, null, migratedLegacy = false))
        }
        val err = stateRes.exceptionOrNull()!!
        if (err is CancellationException) throw err
        if (err !is WebDavNotFoundException) return SyncStepResult.Err(classifyFailure(err, onFail))
        val legacyRes = transport.getObject(config, SyncPaths.LEGACY_ARCHIVE_FILE)
        legacyRes.onSuccess { obj ->
            return SyncStepResult.Ok(RemoteHead(null, null, obj.bytes, migratedLegacy = true))
        }
        val legacyErr = legacyRes.exceptionOrNull()!!
        if (legacyErr is CancellationException) throw legacyErr
        if (legacyErr is WebDavNotFoundException) {
            return SyncStepResult.Ok(RemoteHead(null, null, null, migratedLegacy = false))
        }
        return SyncStepResult.Err(classifyFailure(legacyErr, onFail))
    }

    suspend fun fetchProfile(
        transport: SyncTransport,
        config: WebDavConfig,
        slotId: String,
        ref: SyncProfileRef,
    ): Result<SyncProfilePayload> = runCatching {
        val obj = if (ref.path.isNotBlank()) {
            transport.getObject(config, ref.path).getOrThrow()
        } else if (ref.sha256.isNotBlank()) {
            transport.getObject(config, SyncPaths.profilePath(slotId, ref.sha256)).getOrElse { err ->
                if (err is CancellationException) throw err
                if (err is WebDavNotFoundException) {
                    transport.getObject(config, SyncPaths.profilePath(slotId)).getOrThrow()
                } else {
                    throw err
                }
            }
        } else {
            transport.getObject(config, SyncPaths.profilePath(slotId)).getOrThrow()
        }
        if (ref.sha256.isNotBlank() && Sha256.hex(obj.bytes) != ref.sha256) {
            error("远端布局配置校验失败")
        }
        val payload = SyncLegacyMigration.decodeProfile(obj.bytes)
            ?: error("远端布局配置格式无效")
        SyncLegacyMigration.decodeProfilePayload(payload)
        payload
    }.onFailure { if (it is CancellationException) throw it }

    suspend fun loadRemoteBundle(
        transport: SyncTransport,
        config: WebDavConfig,
        head: RemoteHead,
        options: SyncOptions,
        formFactor: DeviceFormFactor,
        zipCodec: SyncZipCodec,
        localBlobBytes: Map<String, ByteArray>,
        onFail: (String, Throwable?) -> SyncOutcome,
        supportsBinaryFiles: Boolean = true,
    ): SyncStepResult<SyncBundle> {
        val includeBinaryFiles = options.syncMedia && supportsBinaryFiles
        if (head.legacyBytes != null) {
            val entries = runCatching { zipCodec.decode(head.legacyBytes) }
                .getOrElse {
                    if (it is CancellationException) throw it
                    return SyncStepResult.Err(onFail("旧版备份解包失败", it))
                }
            return runCatching {
                SyncLegacyMigration.bundleFromArchiveEntries(
                    entries, null, null, emptyMap(), options.syncMedia, includeBinaryFiles,
                )
            }.fold(
                onSuccess = { SyncStepResult.Ok(it) },
                onFailure = {
                    if (it is CancellationException) throw it
                    SyncStepResult.Err(onFail(it.message ?: "旧版备份解码失败", it))
                },
            )
        }
        val state = head.state ?: return SyncStepResult.Ok(SyncBundle())
        val sharedEntries = if (state.sharedPath.isNotBlank()) {
            val bytes = transport.getObject(config, state.sharedPath).getOrElse {
                if (it is CancellationException) throw it
                return SyncStepResult.Err(classifyFailure(it, onFail))
            }.bytes
            if (state.sharedSha256.isNotBlank() && Sha256.hex(bytes) != state.sharedSha256) {
                return SyncStepResult.Err(onFail("远端快照校验失败", null))
            }
            runCatching { zipCodec.decode(bytes) }
                .getOrElse {
                    if (it is CancellationException) throw it
                    return SyncStepResult.Err(onFail("远端快照解包失败", it))
                }
        } else emptyMap()
        val profile = if (options.syncProfile && formFactor.slotId in state.profiles) {
            fetchProfile(transport, config, formFactor.slotId, state.profiles.getValue(formFactor.slotId))
                .getOrElse {
                    if (it is CancellationException) throw it
                    return SyncStepResult.Err(classifyFailure(it, onFail))
                }
        } else null
        val blobs = linkedMapOf<String, ByteArray>()
        if (options.syncMedia) {
            val settingsMediaShas = runCatching {
                SyncLegacyMigration.extractBlobShasFromEntries(sharedEntries)
            }.getOrElse {
                if (it is CancellationException) throw it
                return SyncStepResult.Err(onFail(it.message ?: "远端快照解码失败", it))
            }
            val shas = linkedSetOf<String>().apply {
                addAll(settingsMediaShas)
                if (includeBinaryFiles) {
                    state.blobs.values.filter { it.kind == SyncValueCodec.KIND_BINARY_FILE }.forEach { add(it.sha256) }
                }
            }
            for (sha in shas) {
                val localHit = localBlobBytes[sha]
                if (localHit != null) {
                    blobs[sha] = localHit
                    continue
                }
                val bytes = transport.getObject(config, SyncPaths.blobPath(sha)).getOrElse {
                    if (it is CancellationException) throw it
                    return SyncStepResult.Err(classifyFailure(it, onFail))
                }.bytes
                if (Sha256.hex(bytes) != sha) {
                    return SyncStepResult.Err(onFail("远端媒体校验失败：$sha", null))
                }
                blobs[sha] = bytes
            }
        }
        return runCatching {
            SyncLegacyMigration.bundleFromArchiveEntries(
                sharedEntries, profile, state, blobs, options.syncMedia, includeBinaryFiles,
            )
        }.fold(
            onSuccess = { SyncStepResult.Ok(it) },
            onFailure = {
                if (it is CancellationException) throw it
                SyncStepResult.Err(onFail(it.message ?: "远端快照解码失败", it))
            },
        )
    }

    suspend fun pushState(
        transport: SyncTransport,
        config: WebDavConfig,
        head: RemoteHead,
        ok: MergeOutcome.Ok,
        options: SyncOptions,
        nextRev: Long,
        formFactor: DeviceFormFactor,
        deviceId: String,
        deviceShort: String,
        provider: SyncSnapshotProvider,
        zipCodec: SyncZipCodec,
        ts: Long,
        onFail: (String, Throwable?) -> SyncOutcome,
    ): PushResult {
        if (head.state != null && head.etag == null) {
            return PushResult.Error(onFail("远端 state.json 缺少 ETag，无法安全执行条件写入", null))
        }
        var uploadedBlobs = 0
        for ((sha, bytes) in ok.blobsToUpload) {
            val path = SyncPaths.blobPath(sha)
            val blobExists = transport.headObject(config, path)
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull()?.exists == true
            if (blobExists) continue
            transport.putObject(config, path, bytes, ContentType.Application.OctetStream).onFailure {
                if (it is CancellationException) throw it
                return PushResult.Error(classifyFailure(it, onFail))
            }
            uploadedBlobs++
        }
        val sharedBytes = zipCodec.encode(
            SyncLegacyMigration.encodeSharedSnapshotEntries(
                ok.mergedAccounts, provider.createdBy, provider.appVersion, ok.mergedSharedStores, ok.mergedSharedFiles, ts,
            )
        )
        val sharedSha = Sha256.hex(sharedBytes)
        val sharedPath = SyncPaths.sharedSnapshotPath(nextRev, deviceShort, sharedSha)
        transport.putObject(
            config = config,
            relativePath = sharedPath,
            bytes = sharedBytes,
            contentType = ContentType.Application.Zip,
            ifNoneMatch = "*",
        ).onFailure { err ->
            if (err is CancellationException) throw err
            if (err !is WebDavPreconditionFailedException) {
                return PushResult.Error(classifyFailure(err, onFail))
            }
            val existingBytes = transport.getObject(config, sharedPath).getOrElse { getErr ->
                if (getErr is CancellationException) throw getErr
                return PushResult.Error(classifyFailure(getErr, onFail))
            }.bytes
            if (Sha256.hex(existingBytes) != sharedSha) {
                return PushResult.Error(onFail("远端快照路径内容冲突", null))
            }
        }
        val profiles = linkedMapOf<String, SyncProfileRef>().apply { head.state?.profiles?.let(::putAll) }
        var profileSha = profiles[formFactor.slotId]?.sha256.orEmpty()
        if (options.syncProfile) {
            val payloadBytes = AppJson.encodeToString(
                SyncLegacyMigration.encodeProfilePayload(formFactor.slotId, ts, deviceId, ok.mergedProfile)
            ).encodeToByteArray()
            profileSha = Sha256.hex(payloadBytes)
            val profilePath = SyncPaths.profilePath(formFactor.slotId, profileSha)
            val profileExists = transport.headObject(config, profilePath)
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull()?.exists == true
            if (!profileExists) {
                transport.putObject(config, profilePath, payloadBytes, ContentType.Application.Json)
                    .onFailure {
                        if (it is CancellationException) throw it
                        return PushResult.Error(classifyFailure(it, onFail))
                    }
            }
            profiles[formFactor.slotId] = SyncProfileRef(profileSha, ts, deviceId, path = profilePath)
        }
        val history = buildList {
            head.state?.sharedPath?.takeIf { it.isNotBlank() && it != sharedPath }?.let(::add)
            head.state?.previousSharedPaths?.filter { it.isNotBlank() && it != sharedPath }?.let(::addAll)
        }.distinct()
        val nextState = SyncState(
            schemaVersion = 1, rev = nextRev, updatedAt = ts, updatedBy = deviceId,
            sharedPath = sharedPath, sharedSha256 = sharedSha, profiles = profiles,
            blobs = ok.mergedBlobs, accountIds = ok.mergedAccountIds, previousSharedPaths = history.take(1),
        )
        val putState = transport.putObject(
            config = config,
            relativePath = SyncPaths.STATE_FILE,
            bytes = AppJson.encodeToString(nextState).encodeToByteArray(),
            contentType = ContentType.Application.Json,
            ifMatch = head.etag,
            ifNoneMatch = if (head.state == null) "*" else null,
        )
        putState.onFailure { err ->
            if (err is CancellationException) throw err
            return if (err is WebDavPreconditionFailedException) PushResult.Conflict
            else PushResult.Error(classifyFailure(err, onFail))
        }
        return PushResult.Ok(putState.getOrNull()?.etag, sharedSha, profileSha, uploadedBlobs, history.drop(1))
    }

    suspend fun pruneOldSnapshots(transport: SyncTransport, config: WebDavConfig, paths: List<String>) {
        paths.forEach { path ->
            runCatching { transport.deleteObject(config, path) }
                .onFailure { if (it is CancellationException) throw it }
        }
    }

    fun classifyFailure(err: Throwable, onFail: (String, Throwable?) -> SyncOutcome): SyncOutcome {
        val msg = err.message.orEmpty()
        return when {
            "HTTP 401" in msg || ("401" in msg && "鉴权" in msg) ->
                SyncOutcome.PausedAuthError(msg.ifBlank { "WebDAV 鉴权失败（401）" }, 401)
            "HTTP 403" in msg || ("403" in msg && "鉴权" in msg) ->
                SyncOutcome.PausedAuthError(msg.ifBlank { "WebDAV 拒绝访问（403）" }, 403)
            else -> onFail(msg.ifBlank { "WebDAV 同步失败" }, err)
        }
    }
}
