package com.xjtu.toolbox.archive.sync

import com.xjtu.toolbox.archive.ArchiveImportTarget
import com.xjtu.toolbox.archive.ArchiveRedLines
import com.xjtu.toolbox.archive.ArchiveRowFamilies
import com.xjtu.toolbox.util.AppJson
import kotlinx.serialization.Serializable

@Serializable
data class RollbackKeyEntry(
    val rawName: String,
    val key: String,
    val existed: Boolean,
    val encodedValue: String? = null,
    val at: Long? = null,
)

@Serializable
data class RollbackFileEntry(
    val suffix: String,
    val relPath: String,
    val existed: Boolean,
    val content: String? = null,
)

@Serializable
data class RollbackBinaryEntry(
    val suffix: String,
    val relPath: String,
    val existed: Boolean,
    val base64: String? = null,
)

@Serializable
data class RollbackRowEntry(
    val relPath: String,
    val beforeJson: String? = null,
)

@Serializable
data class RollbackEntry(
    val id: String,
    val createdAtMs: Long,
    val rev: Long,
    val keys: List<RollbackKeyEntry> = emptyList(),
    val files: List<RollbackFileEntry> = emptyList(),
    val binaries: List<RollbackBinaryEntry> = emptyList(),
    val rows: List<RollbackRowEntry> = emptyList(),
)

/** 保留最近 3 次自动同步写回前的快照，支持一键撤销。 */
class SyncRollbackStore(private val storage: SyncRollbackStorage) {

    fun record(entry: RollbackEntry) {
        val updated = (listOf(entry) + loadEntries()).take(MAX_ENTRIES)
        storage.saveAll(AppJson.encodeToString(updated))
    }

    fun canUndo(): Boolean = loadEntries().isNotEmpty()

    fun peekLatest(): RollbackEntry? = loadEntries().firstOrNull()

    fun popLatest(target: ArchiveImportTarget): Result<String> {
        val entries = loadEntries()
        val latest = entries.firstOrNull()
            ?: return Result.failure(IllegalStateException("没有可撤销的同步记录"))
        val restored = restore(latest, target)
        storage.saveAll(AppJson.encodeToString(entries.drop(1)))
        return restored
    }

    fun captureBeforeApply(
        id: String,
        createdAtMs: Long,
        rev: Long,
        target: ArchiveImportTarget,
        keyMutations: List<KeyMutation>,
        fileMutations: List<FileMutation>,
        binaryMutations: List<BinaryMutation>,
        rowMutations: List<RowMutation>,
    ): RollbackEntry {
        val keys = keyMutations.map { m ->
            val snap = target.readStore(m.rawName)
            val prev = snap?.keys?.get(m.key)
            RollbackKeyEntry(
                rawName = m.rawName,
                key = m.key,
                existed = prev != null,
                encodedValue = prev?.let { SyncValueCodec.encodeValueJson(it) },
                at = snap?.writtenAt?.get(m.key),
            )
        }
        val files = fileMutations.map { m ->
            val prev = target.readFile(m.suffix, m.relPath)
            RollbackFileEntry(m.suffix, m.relPath, existed = prev != null, content = prev)
        }
        val binaries = binaryMutations.map { m ->
            val prev = target.readBinaryFile(m.suffix, m.relPath)
            RollbackBinaryEntry(m.suffix, m.relPath, existed = prev != null, base64 = prev?.let(SyncValueCodec::encodeBase64))
        }
        val rows = rowMutations.map { m ->
            RollbackRowEntry(m.relPath, target.readFile("", m.relPath))
        }
        return RollbackEntry(id, createdAtMs, rev, keys, files, binaries, rows)
    }

    private fun restore(entry: RollbackEntry, target: ArchiveImportTarget): Result<String> = runCatching {
        entry.keys.forEach { k ->
            if (SyncValueCodec.isForbiddenStore(k.rawName, k.rawName)) return@forEach
            if (!k.existed) {
                if (!ArchiveRedLines.isProtected(k.rawName)) target.removeKey(k.rawName, k.key)
            } else {
                val decoded = k.encodedValue?.let(SyncValueCodec::decodeValueJson)?.first
                if (decoded != null) target.putKey(k.rawName, k.key, decoded, k.at)
            }
        }
        entry.files.forEach { f ->
            if (!f.existed) target.removeFile(f.suffix, f.relPath)
            else if (f.content != null) target.putFile(f.suffix, f.relPath, f.content)
        }
        entry.binaries.forEach { b ->
            if (!b.existed) target.removeFile(b.suffix, b.relPath)
            else b.base64?.let(SyncValueCodec::decodeBase64)?.let { target.putBinaryFile(b.suffix, b.relPath, it) }
        }
        entry.rows.forEach { r ->
            if (ArchiveRowFamilies.of(r.relPath) != null) {
                target.putFile("", r.relPath, r.beforeJson ?: "[]")
            }
        }
        "已撤销同步（还原 ${entry.keys.size} 项设置、${entry.files.size + entry.binaries.size} 个文件、${entry.rows.size} 张表）"
    }

    private fun loadEntries(): List<RollbackEntry> {
        val raw = storage.loadAll() ?: return emptyList()
        if (raw.isBlank()) return emptyList()
        return runCatching { AppJson.decodeFromString<List<RollbackEntry>>(raw) }.getOrDefault(emptyList())
    }

    companion object {
        const val MAX_ENTRIES = 3
    }
}
