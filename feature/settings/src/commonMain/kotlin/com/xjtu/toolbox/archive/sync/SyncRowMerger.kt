package com.xjtu.toolbox.archive.sync

import com.xjtu.toolbox.archive.ArchiveFile
import com.xjtu.toolbox.archive.ArchiveImportTarget
import com.xjtu.toolbox.archive.ArchiveRowFamilies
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

    fun merge(
        baseRowHashes: Map<String, String>,
        localFiles: List<ArchiveFile>,
        remoteFiles: List<ArchiveFile>,
    ): Output {
        val localByRel = localFiles.filter { it.suffix.isEmpty() }.associateBy { it.relPath }
        val remoteByRel = remoteFiles.filter { it.suffix.isEmpty() }.associateBy { it.relPath }
        val merged = mutableListOf<ArchiveFile>()
        val mutations = mutableListOf<RowMutation>()
        val hashes = linkedMapOf<String, String>()
        var remoteChanged = false

        for (family in syncableFamilies) {
            val lRows = parseRowsByKey(family, localByRel[family.relPath]?.content)
            val rRows = parseRowsByKey(family, remoteByRel[family.relPath]?.content)
            val allKeys = (lRows.keys + rRows.keys).distinct().sorted()
            if (allKeys.isEmpty()) continue

            val finalRows = mutableListOf<JsonObject>()
            val add = mutableListOf<JsonObject>()
            val replace = mutableListOf<JsonObject>()
            val remove = linkedSetOf<String>()

            for (bk in allKeys) {
                val hKey = SyncValueCodec.entryKey(family.relPath, bk)
                val bHash = baseRowHashes[hKey]
                val lRow = lRows[bk]
                val rRow = rRows[bk]
                val lHash = lRow?.let { rowHash(family, it) }
                val rHash = rRow?.let { rowHash(family, it) }
                val winner = pickRowWinner(bHash, lRow, lHash, rRow, rHash)
                if (winner == null) {
                    if (lRow != null) remove += bk
                    if (rRow != null) remoteChanged = true
                } else {
                    finalRows += winner
                    val wHash = rowHash(family, winner)
                    hashes[hKey] = wHash
                    when {
                        lRow == null -> add += winner
                        lHash != wHash -> replace += winner
                    }
                    if (rRow == null || rHash != wHash) remoteChanged = true
                }
            }
            if (finalRows.isNotEmpty()) {
                merged += ArchiveFile("", family.relPath, ArchiveRowFamilies.sort(family, JsonArray(finalRows)).toString())
            }
            if (add.isNotEmpty() || replace.isNotEmpty() || remove.isNotEmpty()) {
                mutations += RowMutation(family.relPath, add, replace, remove)
            }
        }
        return Output(merged, mutations, hashes, remoteChanged)
    }

    fun hashLocalRows(localFiles: List<ArchiveFile>): Map<String, String> {
        val byRel = localFiles.filter { it.suffix.isEmpty() }.associateBy { it.relPath }
        val hashes = linkedMapOf<String, String>()
        for (family in syncableFamilies) {
            parseRowsByKey(family, byRel[family.relPath]?.content).forEach { (bk, row) ->
                hashes[SyncValueCodec.entryKey(family.relPath, bk)] = rowHash(family, row)
            }
        }
        return hashes
    }

    fun applyMutation(target: ArchiveImportTarget, m: RowMutation) {
        val family = ArchiveRowFamilies.of(m.relPath) ?: return
        val before = target.readFile("", m.relPath)
        val filtered = if (m.removeBusinessKeys.isEmpty() || before.isNullOrBlank()) before else {
            val arr = runCatching { AppJson.parseToJsonElement(before) as? JsonArray }.getOrNull()
            if (arr == null) before else JsonArray(arr.filterIsInstance<JsonObject>().filterNot {
                ArchiveRowFamilies.businessKey(family, it) in m.removeBusinessKeys
            }).toString()
        }
        if (m.add.isNotEmpty() || m.replace.isNotEmpty()) {
            target.putFile("", m.relPath, ArchiveRowFamilies.applyRows(family, filtered, m.add, m.replace))
        } else if (filtered != before) {
            target.putFile("", m.relPath, filtered ?: "[]")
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
        val arr = runCatching { AppJson.parseToJsonElement(raw) as? JsonArray }.getOrNull() ?: return emptyMap()
        return arr.filterIsInstance<JsonObject>()
            .mapNotNull { row ->
                val bk = ArchiveRowFamilies.businessKey(family, row) ?: return@mapNotNull null
                if (!family.requiredColumns.all { row[it] != null }) return@mapNotNull null
                bk to row
            }.toMap()
    }

    private fun rowHash(family: ArchiveRowFamilies.Family, row: JsonObject): String {
        val normalized = if (family.autoId) JsonObject(row - family.primaryKey) else row
        return Sha256.hex(SyncValueCodec.canonicalJson(normalized))
    }
}
