package com.xjtu.toolbox.archive.sync

import com.xjtu.toolbox.archive.ArchiveFile
import com.xjtu.toolbox.archive.ArchiveImportTarget
import com.xjtu.toolbox.archive.ArchiveRowFamilies
import com.xjtu.toolbox.settings.l10n.SettingsStrings
import com.xjtu.toolbox.util.AppJson
import com.xjtu.toolbox.util.Sha256
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** 可同步行族（自建日程、教材书架）按业务键三方合并与回写。 */
internal object SyncRowMerger {
    private val syncableFamilies = listOf(
        ArchiveRowFamilies.Family.CUSTOM_COURSES,
        ArchiveRowFamilies.Family.JIAOCAI_SHELF,
    )

    fun isAnyRowFamily(relPath: String): Boolean = ArchiveRowFamilies.of(relPath) != null

    data class Output(
        val mergedFiles: List<ArchiveFile>,
        val localMutations: List<RowMutation>,
        val rowHashes: Map<String, String>,
        val remoteChanged: Boolean,
    )

    fun isHashKeyForFamily(hashKey: String, family: ArchiveRowFamilies.Family): Boolean =
        hashKey.startsWith("${family.relPath.length}:${family.relPath}/")

    fun isSupportedHashKey(hashKey: String, supportsRowFamily: (String) -> Boolean): Boolean {
        val family = syncableFamilies.firstOrNull { isHashKeyForFamily(hashKey, it) } ?: return true
        return supportsRowFamily(family.relPath)
    }

    fun merge(
        baseRowHashes: Map<String, String>,
        localFiles: List<ArchiveFile>,
        remoteFiles: List<ArchiveFile>,
        supportsRowFamily: (String) -> Boolean = { true },
    ): Output {
        val localByRel = localFiles.filter { it.suffix.isEmpty() }.associateBy { it.relPath }
        val remoteByRel = remoteFiles.filter { it.suffix.isEmpty() }.associateBy { it.relPath }
        val merged = mutableListOf<ArchiveFile>()
        val mutations = mutableListOf<RowMutation>()
        val hashes = linkedMapOf<String, String>()
        var remoteChanged = false

        for (family in syncableFamilies) {
            if (!supportsRowFamily(family.relPath)) {
                remoteByRel[family.relPath]?.let { merged += it }
                baseRowHashes.forEach { (k, v) -> if (isHashKeyForFamily(k, family)) hashes[k] = v }
                continue
            }
            val lRows = parseRowsByKey(family, localByRel[family.relPath]?.content)
            val rRows = parseRowsByKey(family, remoteByRel[family.relPath]?.content)
            val allKeys = (lRows.keys + rRows.keys).distinct().sorted()
            if (allKeys.isEmpty()) continue

            val finalRows = mutableListOf<JsonObject>()
            val add = mutableListOf<JsonObject>()
            val replace = mutableListOf<JsonObject>()
            val remove = linkedSetOf<String>()
            val previousHashes = mutableMapOf<String, String?>()

            for (bk in allKeys) {
                val hKey = SyncValueCodec.entryKey(family.relPath, bk)
                val lRow = lRows[bk]
                val rRow = rRows[bk]
                val lHash = lRow?.let { rowHash(family, it) }
                val rHash = rRow?.let { rowHash(family, it) }
                // 旧基线的节次键可能对应多个分钟区间。仅把旧哈希认给内容确实相同的那一行。
                val bHash = baseRowHashes[hKey] ?: if (family == ArchiveRowFamilies.Family.CUSTOM_COURSES) {
                    ArchiveRowFamilies.courseSectionKey(lRow ?: checkNotNull(rRow))
                        ?.takeIf { it != bk }
                        ?.let { baseRowHashes[SyncValueCodec.entryKey(family.relPath, it)] }
                        ?.takeIf { it == lHash || it == rHash }
                } else null
                val winner = pickRowWinner(bHash, lRow, lHash, rRow, rHash)
                if (winner == null) {
                    if (lRow != null) {
                        remove += bk
                        previousHashes[hKey] = bHash
                    }
                    if (rRow != null) remoteChanged = true
                } else {
                    finalRows += winner
                    val wHash = rowHash(family, winner)
                    hashes[hKey] = wHash
                    if (lHash != wHash) {
                        if (lRow == null) add += winner else replace += winner
                        previousHashes[hKey] = bHash
                    }
                    if (rRow == null || rHash != wHash) remoteChanged = true
                }
            }
            if (finalRows.isNotEmpty()) {
                merged += ArchiveFile("", family.relPath, ArchiveRowFamilies.sort(family, JsonArray(finalRows)).toString())
            }
            if (add.isNotEmpty() || replace.isNotEmpty() || remove.isNotEmpty()) {
                mutations += RowMutation(family.relPath, add, replace, remove, previousHashes)
            }
        }
        return Output(merged, mutations, hashes, remoteChanged)
    }

    fun hashLocalRows(
        localFiles: List<ArchiveFile>,
        supportsRowFamily: (String) -> Boolean = { true },
    ): Map<String, String> {
        val byRel = localFiles.filter { it.suffix.isEmpty() }.associateBy { it.relPath }
        val hashes = linkedMapOf<String, String>()
        for (family in syncableFamilies) {
            if (!supportsRowFamily(family.relPath)) continue
            parseRowsByKey(family, byRel[family.relPath]?.content).forEach { (bk, row) ->
                hashes[SyncValueCodec.entryKey(family.relPath, bk)] = rowHash(family, row)
            }
        }
        return hashes
    }

    /**
     * 把 [relPath] 从 [now] 还原成 [restored] 之后，基线 [base] 该是什么样：两边都有但内容不同的记成还原后的那份，
     * 只有一边有的去掉，其余（没动过的、本来就都没有的）不变。有一份读不出来就整个文件都去掉。
     */
    fun hashesAfterUndo(base: Map<String, String>, relPath: String, now: String?, restored: String?): Map<String, String> {
        fun isHere(key: String) = SyncValueCodec.splitEntryKey(key)?.first == relPath
        return runCatching {
            fun rowsOf(text: String?) = hashLocalRows(listOfNotNull(text?.let { ArchiveFile("", relPath, it) }))
            val before = rowsOf(now)
            val after = rowsOf(restored)
            // 只认节次的旧键对不上行，也去掉
            val outdated = listOfNotNull(now, restored).flatMapTo(mutableSetOf<String>()) { sectionKeys(listOf(ArchiveFile("", relPath, it))) } -
                before.keys - after.keys
            val changed = base.keys.filter { isHere(it) && (before[it] != after[it] || it in outdated) }
            base - changed.toSet() + changed.mapNotNull { key -> after[key]?.takeIf { key in before }?.let { key to it } }
        }.getOrElse { base.filterKeys { !isHere(it) } }
    }

    /** 旧基线只记到节次，同一行在那里是另一个键。 */
    fun sectionKeys(files: List<ArchiveFile>): Set<String> {
        val family = ArchiveRowFamilies.Family.CUSTOM_COURSES
        val raw = files.firstOrNull { it.suffix.isEmpty() && it.relPath == family.relPath }?.content
        return parseRowsByKey(family, raw).values.mapNotNullTo(mutableSetOf()) { row ->
            ArchiveRowFamilies.courseSectionKey(row)?.let { SyncValueCodec.entryKey(family.relPath, it) }
        }
    }

    fun applyMutation(target: ArchiveImportTarget, m: RowMutation): Boolean {
        val family = ArchiveRowFamilies.of(m.relPath) ?: return true
        if (!target.supportsRowFamily(m.relPath)) return true
        val before = target.readFile("", m.relPath)
        val filtered = if (m.removeBusinessKeys.isEmpty() || before.isNullOrBlank()) before else {
            val arr = runCatching { AppJson.parseToJsonElement(before) as? JsonArray }.getOrNull() ?: return false
            JsonArray(arr.filterIsInstance<JsonObject>().filterNot {
                ArchiveRowFamilies.businessKey(family, it) in m.removeBusinessKeys
            }).toString()
        }
        return if (m.add.isNotEmpty() || m.replace.isNotEmpty()) {
            // 三方合并已按精确键和同步基线裁决，不再套用离线档案的旧键匹配。
            val content = ArchiveRowFamilies.applyRows(family, filtered, m.add, m.replace, matchLegacyCourses = false)
            target.applyRowFile("", m.relPath, content)
        } else if (filtered != before) {
            if (filtered.isNullOrBlank() || filtered == "[]") {
                target.deleteRowFile("", m.relPath) || target.readFile("", m.relPath) == null
            } else {
                target.applyRowFile("", m.relPath, filtered)
            }
        } else {
            true
        }
    }

    private fun pickRowWinner(
        baseHash: String?,
        localRow: JsonObject?,
        localHash: String?,
        remoteRow: JsonObject?,
        remoteHash: String?,
    ): JsonObject? = when {
        localRow == null && remoteRow == null -> null
        localRow == null -> if (baseHash != null && baseHash == remoteHash) null else remoteRow
        remoteRow == null -> if (baseHash != null && baseHash == localHash) null else localRow
        localHash == remoteHash -> localRow
        baseHash != null && localHash == baseHash -> remoteRow
        baseHash != null && remoteHash == baseHash -> localRow
        else -> localRow
    }

    private fun parseRowsByKey(family: ArchiveRowFamilies.Family, raw: String?): Map<String, JsonObject> {
        if (raw.isNullOrBlank()) return emptyMap()
        val strings = SettingsStrings.current
        val parsed = runCatching { AppJson.parseToJsonElement(raw) }
            .getOrElse { throw IllegalStateException(strings.syncErrRowJsonParse(family.relPath), it) }
        val arr = parsed as? JsonArray
            ?: throw IllegalStateException(strings.syncErrRowNotArray(family.relPath))
        val out = linkedMapOf<String, JsonObject>()
        arr.forEachIndexed { idx, element ->
            val row = element as? JsonObject
                ?: throw IllegalStateException(strings.syncErrRowNotObject(idx, family.relPath))
            val bk = ArchiveRowFamilies.businessKey(family, row)
                ?: throw IllegalStateException(strings.syncErrRowMissingKey(idx, family.relPath))
            if (!family.requiredColumns.all { row[it] != null }) {
                throw IllegalStateException(strings.syncErrRowMissingRequired(idx, family.relPath))
            }
            out[bk] = row
        }
        return out
    }

    private fun rowHash(family: ArchiveRowFamilies.Family, row: JsonObject): String {
        val normalized = if (family.autoId) JsonObject(row - family.primaryKey) else row
        return Sha256.hex(SyncValueCodec.canonicalJson(normalized))
    }
}
