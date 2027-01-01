package com.xjtu.toolbox.archive.sync

import com.xjtu.toolbox.profile.reloadPersonalSettings
import com.xjtu.toolbox.archive.ArchiveImportTarget
import com.xjtu.toolbox.archive.ArchiveRedLines
import com.xjtu.toolbox.archive.ArchiveRowFamilies
import com.xjtu.toolbox.archive.ArchiveScoreReport
import com.xjtu.toolbox.settings.l10n.SettingsStrings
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
    val pending: Boolean = false,
    /** 记录行族时目标所在的账号分区；撤销时与目标当前分区不一致就拒绝（null = 旧记录 / 端不分区，不校验）。 */
    val rowAccountId: String? = null,
    /** 和哪份云端同步时写下的，对应基线的键；空的是旧记录，按现在这份算。 */
    val destinations: List<String> = emptyList(),
)

/**
 * 撤销 [entry] 之前调：它写过的内容当作从没同步过。
 *
 * 撤销只管本机。基线还记着的话，撤掉的新增会被当成用户删的，下次同步就从云端删掉，其他设备也跟着删。
 * 忘掉之后，撤掉的新增下次重新取回，恢复的删除留在本机并补回云端，改过的以较新的为准。
 */
internal fun SyncBaseline.forgetting(entry: RollbackEntry, target: ArchiveImportTarget): SyncBaseline {
    val fileKeys = entry.files.mapTo(mutableSetOf()) {
        // 本机的成绩缓存可能换了文件名，基线记的是统一的那个
        SyncValueCodec.fileKey(it.suffix, if (ArchiveScoreReport.isFamily(it.relPath)) ArchiveScoreReport.CANONICAL_REL else it.relPath)
    }
    val rowFiles = entry.rows.mapTo(mutableSetOf()) { it.relPath }
    val sameRows = entry.rows.flatMapTo(mutableSetOf()) { SyncRowMerger.sameRows(it.relPath, target.readFile("", it.relPath), it.beforeJson) }
    return copy(
        keys = keys - entry.keys.mapTo(mutableSetOf()) { SyncValueCodec.entryKey(it.rawName, it.key) },
        profileKeys = profileKeys - entry.keys.filter { it.rawName == "app_settings" }.mapTo(mutableSetOf()) { it.key },
        files = files - fileKeys,
        binaryHashes = binaryHashes - entry.binaries.mapTo(mutableSetOf()) { SyncValueCodec.fileKey(it.suffix, it.relPath) },
        rowHashes = rowHashes.filterKeys { key -> SyncValueCodec.splitEntryKey(key)?.first !in rowFiles || key in sameRows },
        // 和云端对不上了，下次要完整合并一遍，不能走没有变化的捷径
        sharedSha256 = "",
        profileSha256 = "",
    )
}

/** 保留最近 3 次自动同步写回前的快照，支持一键撤销。 */
class SyncRollbackStore(private val storage: SyncRollbackStorage) {

    fun record(entry: RollbackEntry) {
        // 别的账号分区遗留的待提交记录不能与本次合并（快照会被贴错分区标签）：
        // 把它原样转为已完成历史（保留原恢复记录，撤销时仍按它自己的分区校验），本次另起记录。
        val existing = loadEntries().map { item ->
            if (entry.pending && item.pending && isForeignPartition(item, entry)) item.copy(pending = false) else item
        }
        val updated = if (entry.pending) {
            val pendingIdx = existing.indexOfFirst { it.pending }
            if (pendingIdx >= 0) {
                val merged = mergePending(existing[pendingIdx], entry)
                existing.mapIndexed { i, item -> if (i == pendingIdx) merged else item }
            } else {
                listOf(entry) + existing
            }
        } else {
            listOf(entry) + existing
        }
        storage.saveAll(AppJson.encodeToString(trimPreservingPending(updated)))
    }

    private fun isForeignPartition(a: RollbackEntry, b: RollbackEntry): Boolean {
        val x = a.rowAccountId
        val y = b.rowAccountId
        return x != null && y != null && x != y
    }

    /** 标记待恢复记录已完成（本地应用及基线保存成功后调用）。 */
    fun commitPending() {
        val entries = loadEntries()
        if (entries.none { it.pending }) return
        // 提交后才真正落入历史上限，此时再淘汰最旧的已完成记录。
        storage.saveAll(AppJson.encodeToString(trimPreservingPending(entries.map { if (it.pending) it.copy(pending = false) else it })))
    }

    fun hasPending(): Boolean = loadEntries().any { it.pending }

    /** 丢弃尚未提交的待应用记录（远端发布未发生时回滚日志）。 */
    fun discardPending() {
        val entries = loadEntries()
        if (entries.none { it.pending }) return
        storage.saveAll(AppJson.encodeToString(entries.filterNot { it.pending }))
    }

    fun canUndo(): Boolean = loadEntries().isNotEmpty()

    fun peekLatest(): RollbackEntry? = loadEntries().firstOrNull()

    fun popLatest(target: ArchiveImportTarget): Result<String> {
        val entries = loadEntries()
        val latest = entries.firstOrNull()
            ?: return Result.failure(IllegalStateException(SettingsStrings.current.rollbackErrEmpty))
        val restored = restore(latest, target)
        // 中途失败时前面几项可能已经写回去了
        reloadPersonalSettings()
        if (restored.isSuccess) {
            storage.saveAll(AppJson.encodeToString(entries.drop(1)))
        }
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
        pending: Boolean = false,
        destination: String = "",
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
        return RollbackEntry(
            id, createdAtMs, rev, keys, files, binaries, rows, pending = pending,
            rowAccountId = if (rows.isEmpty()) null else target.rowAccountPartition(),
            destinations = listOf(destination).filter { it.isNotEmpty() },
        )
    }

    private fun mergePending(original: RollbackEntry, next: RollbackEntry): RollbackEntry = original.copy(
        rev = next.rev,
        keys = mergeUnique(original.keys, next.keys) { it.rawName to it.key },
        files = mergeUnique(original.files, next.files) { it.suffix to it.relPath },
        binaries = mergeUnique(original.binaries, next.binaries) { it.suffix to it.relPath },
        rows = mergeUnique(original.rows, next.rows) { it.relPath },
        rowAccountId = original.rowAccountId ?: next.rowAccountId,
        destinations = (original.destinations + next.destinations).distinct(),
        pending = true,
    )

    private fun <T, K> mergeUnique(first: List<T>, second: List<T>, keyOf: (T) -> K): List<T> {
        val out = linkedMapOf<K, T>()
        first.forEach { item -> val k = keyOf(item); if (!out.containsKey(k)) out[k] = item }
        second.forEach { item -> val k = keyOf(item); if (!out.containsKey(k)) out[k] = item }
        return out.values.toList()
    }

    private fun trimPreservingPending(entries: List<RollbackEntry>): List<RollbackEntry> {
        // 待提交记录不占已完成历史的名额：发布失败丢弃它时，已完成的撤销记录不会被提前挤掉。
        val completedBudget = MAX_ENTRIES
        var completedKept = 0
        return entries.filter { entry ->
            if (entry.pending) true
            else if (completedKept < completedBudget) {
                completedKept++
                true
            } else false
        }
    }

    private fun restore(entry: RollbackEntry, target: ArchiveImportTarget): Result<String> = runCatching {
        val strings = SettingsStrings.current
        // 先验账号分区再动手：行族不能还原进另一个账号的库（任何写入之前就拒绝，不留半截）
        val journaledAccount = entry.rowAccountId
        if (journaledAccount != null && entry.rows.any { ArchiveRowFamilies.of(it.relPath) != null }) {
            val current = target.rowAccountPartition()
            if (current != null && current != journaledAccount) {
                error(strings.rollbackErrWrongAccount)
            }
        }
        entry.keys.forEach { k ->
            if (SyncValueCodec.isForbiddenStore(k.rawName, k.rawName)) return@forEach
            if (!k.existed) {
                if (!ArchiveRedLines.isProtected(k.rawName)) {
                    val removed = target.removeKey(k.rawName, k.key)
                    if (!removed && target.readStore(k.rawName)?.keys?.containsKey(k.key) == true) {
                        error(strings.rollbackErrRestoreRemoveKey(k.rawName, k.key))
                    }
                }
            } else {
                val decoded = k.encodedValue?.let(SyncValueCodec::decodeValueJson)?.first
                    ?: error(strings.rollbackErrRestoreDecodeKey(k.rawName, k.key))
                target.putKey(k.rawName, k.key, decoded, k.at)
            }
        }
        entry.files.forEach { f ->
            if (!f.existed) {
                val removed = target.removeFile(f.suffix, f.relPath)
                if (!removed && target.readFile(f.suffix, f.relPath) != null) {
                    error(strings.rollbackErrRestoreRemoveFile(f.relPath))
                }
            } else {
                val content = f.content ?: error(strings.rollbackErrRestoreMissingFile(f.relPath))
                target.putFile(f.suffix, f.relPath, content)
            }
        }
        entry.binaries.forEach { b ->
            if (!b.existed) {
                val removed = target.removeFile(b.suffix, b.relPath)
                if (!removed && target.readBinaryFile(b.suffix, b.relPath) != null) {
                    error(strings.rollbackErrRestoreRemoveBinary(b.relPath))
                }
            } else {
                val bytes = b.base64?.let(SyncValueCodec::decodeBase64)
                    ?: error(strings.rollbackErrRestoreDecodeBinary(b.relPath))
                target.putBinaryFile(b.suffix, b.relPath, bytes)
            }
        }
        entry.rows.forEach { r ->
            if (ArchiveRowFamilies.of(r.relPath) != null) {
                val ok = if (r.beforeJson == null) {
                    target.deleteRowFile("", r.relPath) || target.readFile("", r.relPath) == null
                } else {
                    target.applyRowFile("", r.relPath, r.beforeJson)
                }
                if (!ok) error(strings.rollbackErrRestoreRows(r.relPath))
            }
        }
        strings.rollbackDoneSummary(entry.keys.size, entry.files.size + entry.binaries.size, entry.rows.size)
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
