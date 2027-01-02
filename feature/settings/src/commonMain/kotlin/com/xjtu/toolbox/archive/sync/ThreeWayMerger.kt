package com.xjtu.toolbox.archive.sync

import com.xjtu.toolbox.archive.ArchiveNames
import com.xjtu.toolbox.archive.ArchiveRedLines
import com.xjtu.toolbox.archive.ArchiveRegistry
import com.xjtu.toolbox.archive.ArchiveRegistry.SyncClass
import com.xjtu.toolbox.archive.ArchiveRowFamilies
import com.xjtu.toolbox.archive.StoreSnapshot
import com.xjtu.toolbox.archive.StoreValue
import com.xjtu.toolbox.game.GameSyncContract
import com.xjtu.toolbox.game.LeaderboardIdentityChoice
import com.xjtu.toolbox.game.LeaderboardIdentityConflict
import com.xjtu.toolbox.settings.l10n.SettingsStrings

/** 纯函数 `(base, local, remote)` 三方合并器：零 I/O、零凭据、保护红线与设备本地键。 */
object ThreeWayMerger {

    fun merge(base: SyncBaseline?, local: SyncBundle, remote: SyncBundle, config: MergeConfig): MergeOutcome {
        val allAccounts = (local.accounts + remote.accounts)
            .distinctBy { "${it.accountId}|${it.suffix}" }
            .sortedBy { it.suffix }
        val suffixes = allAccounts.map { it.suffix } + listOf("default", "_")
        val allBlobs = linkedMapOf<String, ByteArray>().apply {
            putAll(remote.blobBytes)
            putAll(local.blobBytes)
        }
        val localKv = SyncLocalApply.flattenSharedStores(local.stores, suffixes, config.syncMedia)
        val remoteKv = SyncLocalApply.flattenSharedStores(remote.stores, suffixes, config.syncMedia)
        val remoteFeedbackAnonId = remote.stores
            .firstOrNull { it.rawName == GameSyncContract.FEEDBACK_STORE_NAME }
            ?.keys?.get(GameSyncContract.FEEDBACK_ANON_ID_KEY)
            ?.let(GameIdentityMerger::rawStringOf)
        val kv = mergeKv(
            base = base?.keys.orEmpty(),
            local = localKv,
            remote = remoteKv,
            allBlobs = allBlobs,
            remoteFeedbackAnonId = remoteFeedbackAnonId,
            leaderboardIdentityChoice = config.leaderboardIdentityChoice,
        )
        val profile = mergeProfile(base?.profileKeys.orEmpty(), local.profileKeys, remote.profileKeys, config.syncProfile)
        val keyMutations = kv.mutations + profile.mutations
        val deletedKeys = keyMutations.count { it.value == null }
        val localTotal = localKv.size + if (config.syncProfile) local.profileKeys.size else 0
        val effectiveSessions = config.syncSessions && config.supportsSessions
        val sessions = SyncSessionMerger.mergeSessions(
            base?.files.orEmpty(),
            local.files,
            remote.files,
            effectiveSessions,
        )
        val rows = SyncRowMerger.merge(base?.rowHashes.orEmpty(), local.files, remote.files, config.supportsRowFamily)
        val plains = SyncFileAndBlobMerger.mergePlainFiles(base?.files.orEmpty(), local.files, remote.files)
        val bins = SyncFileAndBlobMerger.mergeBinaries(
            base?.binaryHashes.orEmpty(),
            local,
            remote,
            config.syncMedia,
            config.supportsBinaryFiles,
        )
        val fileMutations = plains.mutations + sessions.localMutations
        val strings = SettingsStrings.current
        fun rowsOf(relPath: String) = Deletion(
            rows.localMutations.filter { it.relPath == relPath }.sumOf { it.removeBusinessKeys.size },
            SyncRowMerger.hashLocalRows(local.files.filter { it.relPath == relPath }, config.supportsRowFamily).size,
        )
        val chats = Deletion(
            sessions.localMutations.count { it.content == null }, local.files.count { SyncSessionMerger.isSessionConvo(it.relPath) },
        )
        val otherQuestion = questionBefore(
            local, remote,
            listOf(
                Deletion(deletedKeys, localTotal) to strings::syncConfirmDeletesSettings,
                chats to strings::syncConfirmDeletesChats,
                rowsOf(ArchiveRowFamilies.CUSTOM_COURSES_REL) to strings::syncConfirmDeletesCourses,
                rowsOf(ArchiveRowFamilies.JIAOCAI_SHELF_REL) to strings::syncConfirmDeletesShelf,
            ).filter { it.first.isMany }.map { (deletion, text) -> deletion to text(deletion.deleted, deletion.total) },
        )
        val identityConflict = kv.leaderboardConflict
        val identityReason = identityConflict?.let { conflict ->
            if (conflict.isLegacyRemote) {
                strings.syncConfirmLeaderboardUidLegacyConflict(conflict.localUid, conflict.remoteUid)
            } else {
                strings.syncConfirmLeaderboardUidConflict(conflict.localUid, conflict.remoteUid)
            }
        }
        // 使用结构化的 otherConfirmationReason 精确匹配，不解析本地化换行文本。
        // 确认身份冲突不会静默跳过账号不一致/大量删除确认；反过来 force 也不会静默跳过身份冲突。
        val otherAnswered = otherQuestion == null || (
            config.force && (config.confirmedReason == null || config.confirmedReason == otherQuestion.reason)
            )
        val identityAnswered = identityConflict == null
        if (!identityAnswered || !otherAnswered) {
            val remainingReason = listOfNotNull(
                identityReason.takeUnless { identityAnswered },
                otherQuestion?.reason.takeUnless { otherAnswered },
            ).joinToString("\n")
            return MergeOutcome.NeedsConfirmation(
                reason = remainingReason,
                deletedKeysCount = if (otherAnswered) 0 else otherQuestion?.deletedKeysCount ?: 0,
                localTotalKeys = if (otherAnswered) 0 else otherQuestion?.localTotalKeys ?: 0,
                localAccounts = if (otherAnswered) emptyList() else otherQuestion?.localAccounts.orEmpty(),
                remoteAccounts = if (otherAnswered) emptyList() else otherQuestion?.remoteAccounts.orEmpty(),
                otherConfirmationReason = if (otherAnswered) null else otherQuestion?.reason,
                leaderboardIdentityConflict = identityConflict,
            )
        }

        val mergedBlobs = linkedMapOf<String, SyncBlobRef>().apply {
            putAll(kv.blobRefs)
            putAll(bins.blobRefs)
        }
        if (!config.syncMedia) {
            remote.blobRefs.filterValues { it.kind == SyncValueCodec.KIND_SETTINGS_MEDIA }
                .forEach { (k, v) -> if (!mergedBlobs.containsKey(k)) mergedBlobs[k] = v }
        }
        val uploads = SyncFileAndBlobMerger.computeUploads(mergedBlobs, remote.blobRefs, allBlobs)
        val mergedAccountIds = (local.accountIds + remote.accountIds).distinct().sorted()
        val mergedFiles = (plains.mergedFiles + sessions.mergedFiles + rows.mergedFiles)
            .sortedWith(compareBy({ it.suffix }, { it.relPath }))
        val remoteChanged = kv.remoteChanged || profile.remoteChanged || sessions.remoteChanged ||
            rows.remoteChanged || plains.remoteChanged || bins.remoteChanged ||
            uploads.isNotEmpty() || mergedAccountIds != remote.accountIds
        val localChanged = keyMutations.isNotEmpty() || fileMutations.isNotEmpty() ||
            bins.mutations.isNotEmpty() || rows.localMutations.isNotEmpty()
        val mergedSharedStores = SyncLocalApply.rebuildStores(
            keepRemoteEntries(kv.mergedEntries, remote.stores, suffixes, config.syncMedia),
        )
        val nextKeys = if (config.syncMedia) kv.baseline else LinkedHashMap(kv.baseline).apply {
            base?.keys.orEmpty().forEach { (k, v) ->
                if (isSettingsMediaEntryKey(k, suffixes) && !containsKey(k)) put(k, v)
            }
        }
        return MergeOutcome.Ok(
            mergedAccounts = allAccounts,
            mergedAccountIds = mergedAccountIds,
            mergedSharedStores = mergedSharedStores,
            mergedSharedFiles = mergedFiles,
            mergedProfile = profile.merged,
            mergedBlobs = mergedBlobs,
            blobsToUpload = uploads,
            localKeyMutations = keyMutations,
            localFileMutations = fileMutations,
            localBinaryMutations = bins.mutations,
            localRowMutations = rows.localMutations,
            remoteChanged = remoteChanged,
            localChanged = localChanged,
            nextBaseline = SyncBaseline(
                keys = nextKeys,
                profileKeys = profile.baseline,
                files = plains.hashes + sessions.fileHashes,
                binaryHashes = bins.hashes,
                rowHashes = rows.rowHashes,
                accountIds = mergedAccountIds,
                sessionsSkipped = !effectiveSessions,
            ),
            deletedKeysCount = deletedKeys,
        )
    }

    /** 同步会从本机删掉 [total] 里的 [deleted] 个。 */
    private class Deletion(val deleted: Int, val total: Int) {
        /** 一类里删掉三成以上才问；总共没几个的，删一两个很平常。 */
        val isMany: Boolean get() = total >= 10 && deleted * 10 > total * 3
    }

    /** 要先问用户的事一次说全：确认一次就照做，不能确认了账号，顺带放过没提到的大量删除。 */
    private fun questionBefore(local: SyncBundle, remote: SyncBundle, deletions: List<Pair<Deletion, String>>): MergeOutcome.NeedsConfirmation? {
        val strings = SettingsStrings.current
        val here = local.accountIds.toSet()
        val there = remote.accountIds.toSet()
        val reasons = listOfNotNull(
            strings.syncConfirmAccountsMismatch.takeIf { here.isNotEmpty() && there.isNotEmpty() && here != there },
            deletions.takeIf { it.isNotEmpty() }?.let { all -> strings.syncConfirmDeletes(all.joinToString(strings.syncConfirmSeparator) { it.second }) },
        )
        if (reasons.isEmpty()) return null
        return MergeOutcome.NeedsConfirmation(
            reason = reasons.joinToString("\n"),
            deletedKeysCount = deletions.sumOf { it.first.deleted },
            localTotalKeys = deletions.sumOf { it.first.total },
            localAccounts = local.accountIds,
            remoteAccounts = remote.accountIds,
        )
    }

    internal fun isSettingsMediaEntryKey(entryKey: String, suffixes: List<String>): Boolean {
        val colon = entryKey.indexOf(':')
        if (colon <= 0) return false
        val len = entryKey.substring(0, colon).toIntOrNull() ?: return false
        val start = colon + 1
        val slash = start + len
        if (slash >= entryKey.length || entryKey[slash] != '/') return false
        val rawName = entryKey.substring(start, slash)
        val key = entryKey.substring(slash + 1)
        val base = ArchiveNames.split(listOf(rawName), suffixes).first().base
        return base == "app_settings" && ArchiveRegistry.syncClassForKey("app_settings", key) == SyncClass.OPTIONAL_HEAVY
    }

    private data class KvResult(
        val mergedEntries: Map<String, TypedEntry>,
        val mutations: List<KeyMutation>,
        val baseline: Map<String, BaselineKeyEntry>,
        val blobRefs: Map<String, SyncBlobRef>,
        val remoteChanged: Boolean,
        val leaderboardConflict: LeaderboardIdentityConflict? = null,
    )

    private fun mergeKv(
        base: Map<String, BaselineKeyEntry>,
        local: Map<String, TypedEntry>,
        remote: Map<String, TypedEntry>,
        allBlobs: Map<String, ByteArray>,
        remoteFeedbackAnonId: String? = null,
        leaderboardIdentityChoice: LeaderboardIdentityChoice? = null,
    ): KvResult {
        val merged = linkedMapOf<String, TypedEntry>()
        val mutations = mutableListOf<KeyMutation>()
        val baseline = linkedMapOf<String, BaselineKeyEntry>()
        val blobRefs = linkedMapOf<String, SyncBlobRef>()
        var remoteChanged = false

        val localGames = local.values.filter { it.base == GameSyncContract.STORE_NAME && it.suffix.isEmpty() }.associateBy { it.key }
        val remoteGames = remote.values.filter { it.base == GameSyncContract.STORE_NAME && it.suffix.isEmpty() }.associateBy { it.key }
        val idResult = if (localGames.isNotEmpty() || remoteGames.isNotEmpty()) {
            GameIdentityMerger.merge(localGames, remoteGames, remoteFeedbackAnonId, leaderboardIdentityChoice)
        } else {
            GameIdentityMerger.MergeResult(emptyMap(), null)
        }
        val idWinnerByEk = idResult.identityEntries.entries.associate { (k, e) ->
            SyncValueCodec.entryKey(e.rawName, k) to e
        }
        val idEntryKeys = buildSet {
            addAll(idWinnerByEk.keys)
            (local.keys + remote.keys).forEach { ek ->
                val sample = local[ek] ?: remote[ek] ?: return@forEach
                if (sample.base == GameSyncContract.STORE_NAME && sample.suffix.isEmpty() && GameSyncContract.isIdentityKey(sample.key)) {
                    add(ek)
                }
            }
        }

        for (ek in (local.keys + remote.keys + idWinnerByEk.keys).distinct().sorted()) {
            val l = local[ek]
            val r = remote[ek]
            val winner = if (ek in idEntryKeys) idWinnerByEk[ek] else (SyncValueUnion.merge(l, r) ?: pickKvWinner(base[ek], l, r))
            if (winner == null) {
                val sample = l ?: r ?: continue
                if (l != null && (ArchiveRedLines.isProtected(sample.base) || ArchiveRedLines.isProtected(sample.rawName))) {
                    merged[ek] = l
                    baseline[ek] = BaselineKeyEntry(l.hash, l.at)
                    continue
                }
                if (l != null) mutations += KeyMutation(l.rawName, l.key, null, null)
                if (r != null) remoteChanged = true
                continue
            }
            merged[ek] = winner
            baseline[ek] = BaselineKeyEntry(winner.hash, winner.at)
            SyncLocalApply.registerMediaRef(winner, allBlobs, blobRefs)
            if (l == null || l.hash != winner.hash) {
                mutations += KeyMutation(winner.rawName, winner.key, SyncLocalApply.materializeForLocal(winner.value, allBlobs), winner.at)
            }
            if (r == null || r.hash != winner.hash) remoteChanged = true
        }
        return KvResult(merged, mutations, baseline, blobRefs, remoteChanged, idResult.conflict)
    }

    private fun pickKvWinner(b: BaselineKeyEntry?, l: TypedEntry?, r: TypedEntry?): TypedEntry? = when {
        l == null && r == null -> null
        l == null -> if (b != null && b.hash == r!!.hash) null else r
        r == null -> if (b != null && b.hash == l.hash) null else l
        l.hash == r.hash -> if (l.at != null) l else r
        b != null && l.hash == b.hash -> r
        b != null && r.hash == b.hash -> l
        r.at != null && l.at != null && r.at > l.at -> r
        else -> l
    }

    private data class ProfileResult(
        val merged: Map<String, Pair<StoreValue, Long?>>,
        val mutations: List<KeyMutation>,
        val baseline: Map<String, BaselineKeyEntry>,
        val remoteChanged: Boolean,
    )

    private fun mergeProfile(
        base: Map<String, BaselineKeyEntry>,
        local: Map<String, Pair<StoreValue, Long?>>,
        remote: Map<String, Pair<StoreValue, Long?>>,
        syncProfile: Boolean,
    ): ProfileResult {
        if (!syncProfile) return ProfileResult(remote, emptyList(), base, remoteChanged = false)
        val lMap = local.mapValues { (k, p) -> TypedEntry("app_settings", "app_settings", "", k, p.first, p.second, SyncValueCodec.hashValue(p.first)) }
        val rMap = remote.mapValues { (k, p) -> TypedEntry("app_settings", "app_settings", "", k, p.first, p.second, SyncValueCodec.hashValue(p.first)) }
        val kv = mergeKv(base, lMap, rMap, emptyMap())
        return ProfileResult(kv.mergedEntries.mapValues { (_, e) -> e.value to e.at }, kv.mutations, kv.baseline, kv.remoteChanged)
    }

    /**
     * 本机不参与同步、但远端得原样留着的：没开媒体同步时的图片，和旧版还在同步的札记计数、问卷记录
     * （从远端拿掉的话，还没升级的设备会当成被删，把自己那份也清掉）。
     */
    private fun keepRemoteEntries(
        merged: Map<String, TypedEntry>,
        remoteStores: List<StoreSnapshot>,
        suffixes: List<String>,
        syncMedia: Boolean,
    ): Map<String, TypedEntry> {
        val out = LinkedHashMap(merged)
        val ids = ArchiveNames.split(remoteStores.map { it.rawName }, suffixes)
        remoteStores.zip(ids).forEach { (snap, id) ->
            snap.keys.forEach { (k, v) ->
                val media = !syncMedia && id.base == "app_settings" && ArchiveRegistry.syncClassForKey("app_settings", k) == SyncClass.OPTIONAL_HEAVY
                if (media || ArchiveRegistry.isStillSyncedByOldVersions(id.base, k)) {
                    val ek = SyncValueCodec.entryKey(snap.rawName, k)
                    if (!out.containsKey(ek)) out[ek] = TypedEntry(snap.rawName, id.base, id.suffix, k, v, snap.writtenAt[k], SyncValueCodec.hashValue(v))
                }
            }
        }
        return out
    }
}
