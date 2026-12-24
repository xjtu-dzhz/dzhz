package com.xjtu.toolbox.archive.sync

import com.xjtu.toolbox.archive.ArchiveRegistry
import com.xjtu.toolbox.archive.ArchiveRegistry.DeviceFormFactor
import com.xjtu.toolbox.archive.ArchiveRegistry.SyncClass
import com.xjtu.toolbox.core.net.webdav.WebDavConfig
import com.xjtu.toolbox.core.net.webdav.WebDavNotFoundException
import kotlinx.coroutines.CancellationException

/** 远端预览重组与跨槽位布局复制操作。 */
internal object SyncPreviewOps {

    suspend fun downloadForPreview(
        config: WebDavConfig,
        formFactor: DeviceFormFactor,
        transport: SyncTransport,
        zipCodec: SyncZipCodec,
        provider: SyncSnapshotProvider,
        nowMs: Long,
    ): Result<ByteArray> = runCatching {
        require(config.serverUrl.isNotBlank()) { "未配置 WebDAV 服务器" }
        val stateObj = transport.getObject(config, SyncPaths.STATE_FILE).getOrElse { err ->
            if (err is CancellationException) throw err
            if (err is WebDavNotFoundException) {
                return@runCatching transport.getObject(config, SyncPaths.LEGACY_ARCHIVE_FILE).getOrThrow().bytes
            }
            throw err
        }
        val state = SyncLegacyMigration.decodeState(stateObj.bytes) ?: error("远端 state.json 格式无效")
        val sharedEntries = if (state.sharedPath.isNotBlank()) {
            zipCodec.decode(transport.getObject(config, state.sharedPath).getOrThrow().bytes)
        } else emptyMap()
        val profile = state.profiles[formFactor.slotId]?.let {
            transport.getObject(config, SyncPaths.profilePath(formFactor.slotId)).getOrNull()
                ?.bytes?.let(SyncLegacyMigration::decodeProfile)
        }
        val shas = linkedSetOf<String>().apply {
            addAll(SyncLegacyMigration.extractBlobShasFromEntries(sharedEntries))
            state.blobs.values.filter { it.kind == SyncValueCodec.KIND_BINARY_FILE }.forEach { add(it.sha256) }
        }
        val blobs = linkedMapOf<String, ByteArray>()
        shas.forEach { sha ->
            transport.getObject(config, SyncPaths.blobPath(sha)).getOrNull()?.let { blobs[sha] = it.bytes }
        }
        zipCodec.encode(
            SyncLegacyMigration.reassembleArchiveEntries(
                sharedEntries, profile, state, blobs, provider.createdBy, provider.appVersion, nowMs,
            )
        )
    }.onFailure { if (it is CancellationException) throw it }

    suspend fun copyProfileLayoutFrom(
        config: WebDavConfig,
        slot: DeviceFormFactor,
        transport: SyncTransport,
        provider: SyncSnapshotProvider,
        rollbackStore: SyncRollbackStore,
        nowMs: Long,
    ): Result<String> = runCatching {
        val stateObj = transport.getObject(config, SyncPaths.STATE_FILE).getOrThrow()
        val state = SyncLegacyMigration.decodeState(stateObj.bytes) ?: error("远端 state.json 格式无效")
        if (slot.slotId !in state.profiles) error("远端尚无 ${slot.slotId} 的布局配置")
        val payloadBytes = transport.getObject(config, SyncPaths.profilePath(slot.slotId)).getOrThrow().bytes
        val payload = SyncLegacyMigration.decodeProfile(payloadBytes) ?: error("布局配置格式无效")
        val mutations = SyncLegacyMigration.decodeProfilePayload(payload)
            .map { (k, pair) -> KeyMutation("app_settings", k, pair.first, pair.second) }
        val target = provider.importTarget()
        if (mutations.isNotEmpty()) {
            rollbackStore.record(
                rollbackStore.captureBeforeApply(
                    id = "profile-$nowMs", createdAtMs = nowMs, rev = state.rev, target = target,
                    keyMutations = mutations, fileMutations = emptyList(),
                    binaryMutations = emptyList(), rowMutations = emptyList(),
                )
            )
            mutations.forEach { m ->
                if (m.value != null && ArchiveRegistry.syncClassForKey("app_settings", m.key) == SyncClass.PROFILE_SLOT) {
                    target.putKey(m.rawName, m.key, m.value, m.at)
                }
            }
        }
        "已从 ${slot.slotId} 复制 ${mutations.size} 项布局设置"
    }.onFailure { if (it is CancellationException) throw it }
}
