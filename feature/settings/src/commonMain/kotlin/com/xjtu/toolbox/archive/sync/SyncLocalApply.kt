package com.xjtu.toolbox.archive.sync

import com.xjtu.toolbox.archive.ArchiveNames
import com.xjtu.toolbox.archive.ArchiveRedLines
import com.xjtu.toolbox.archive.ArchiveRegistry
import com.xjtu.toolbox.archive.ArchiveRegistry.SyncClass
import com.xjtu.toolbox.archive.StoreSnapshot
import com.xjtu.toolbox.archive.StoreValue

internal data class TypedEntry(
    val rawName: String,
    val base: String,
    val suffix: String,
    val key: String,
    val value: StoreValue,
    val at: Long?,
    val hash: String,
)

/** 将合并结果回写到本地，并在应用前录制可撤销快照。 */
internal object SyncLocalApply {

    fun applyLocalChanges(
        rollbackStore: SyncRollbackStore,
        provider: SyncSnapshotProvider,
        ok: MergeOutcome.Ok,
        rev: Long,
        ts: Long,
    ) {
        if (!ok.localChanged) return
        val target = provider.importTarget()
        rollbackStore.record(
            rollbackStore.captureBeforeApply(
                id = "sync-$rev-$ts", createdAtMs = ts, rev = rev, target = target,
                keyMutations = ok.localKeyMutations, fileMutations = ok.localFileMutations,
                binaryMutations = ok.localBinaryMutations, rowMutations = ok.localRowMutations,
            )
        )
        ok.localKeyMutations.forEach { m ->
            if (SyncValueCodec.isForbiddenStore(m.rawName, m.rawName)) return@forEach
            if (m.value == null) {
                if (!ArchiveRedLines.isProtected(m.rawName)) target.removeKey(m.rawName, m.key)
            } else target.putKey(m.rawName, m.key, m.value, m.at)
        }
        ok.localFileMutations.forEach { m ->
            if (m.content == null) target.removeFile(m.suffix, m.relPath) else target.putFile(m.suffix, m.relPath, m.content)
        }
        ok.localBinaryMutations.forEach { m ->
            if (m.bytes == null) target.removeFile(m.suffix, m.relPath) else target.putBinaryFile(m.suffix, m.relPath, m.bytes)
        }
        ok.localRowMutations.forEach { SyncRowMerger.applyMutation(target, it) }
    }

    fun flattenSharedStores(
        stores: List<StoreSnapshot>,
        suffixes: List<String>,
        syncMedia: Boolean,
    ): Map<String, TypedEntry> {
        val ids = ArchiveNames.split(stores.map { it.rawName }, suffixes)
        val out = linkedMapOf<String, TypedEntry>()
        stores.zip(ids).forEach { (snap, id) ->
            if (SyncValueCodec.isForbiddenStore(id.base, snap.rawName)) return@forEach
            snap.keys.forEach { (key, value) ->
                val cls = ArchiveRegistry.syncClassForKey(id.base, key)
                if (cls == SyncClass.CORE_SYNC || (syncMedia && cls == SyncClass.OPTIONAL_HEAVY && id.base == "app_settings")) {
                    out[SyncValueCodec.entryKey(snap.rawName, key)] =
                        TypedEntry(snap.rawName, id.base, id.suffix, key, value, snap.writtenAt[key], SyncValueCodec.hashValue(value))
                }
            }
        }
        return out
    }

    fun registerMediaRef(entry: TypedEntry, allBlobs: Map<String, ByteArray>, refs: MutableMap<String, SyncBlobRef>) {
        if (entry.base != "app_settings" || ArchiveRegistry.syncClassForKey(entry.base, entry.key) != SyncClass.OPTIONAL_HEAVY) return
        val sha = (entry.value as? StoreValue.S)?.let { SyncValueCodec.blobShaOfMarker(it.v) } ?: return
        val bytes = allBlobs[sha] ?: return
        val key = "${entry.base}/${entry.key}"
        refs[SyncValueCodec.blobRefKey(SyncValueCodec.KIND_SETTINGS_MEDIA, key)] =
            SyncBlobRef(SyncValueCodec.KIND_SETTINGS_MEDIA, key, sha, bytes.size.toLong(), SyncValueCodec.sniffMime(bytes))
    }

    fun materializeForLocal(value: StoreValue, allBlobs: Map<String, ByteArray>): StoreValue {
        val sha = (value as? StoreValue.S)?.let { SyncValueCodec.blobShaOfMarker(it.v) } ?: return value
        return allBlobs[sha]?.let { StoreValue.S(SyncValueCodec.encodeBase64(it)) } ?: value
    }

    fun rebuildStores(entries: Map<String, TypedEntry>): List<StoreSnapshot> =
        entries.values.groupBy { it.rawName }.entries.sortedBy { it.key }.map { (rawName, list) ->
            val keys = linkedMapOf<String, StoreValue>()
            val writtenAt = linkedMapOf<String, Long>()
            list.sortedBy { it.key }.forEach { e ->
                keys[e.key] = e.value
                e.at?.let { writtenAt[e.key] = it }
            }
            StoreSnapshot(rawName, keys, writtenAt)
        }
}
