package com.xjtu.toolbox.archive.sync

import com.xjtu.toolbox.archive.ArchiveAccount
import com.xjtu.toolbox.archive.ArchiveFile
import com.xjtu.toolbox.archive.ArchiveImportMode
import com.xjtu.toolbox.archive.ArchiveImportPrompt
import com.xjtu.toolbox.archive.ArchiveImportTarget
import com.xjtu.toolbox.archive.ArchivePlanOutcome
import com.xjtu.toolbox.archive.ArchiveRegistry
import com.xjtu.toolbox.archive.ArchiveRegistry.DeviceFormFactor
import com.xjtu.toolbox.archive.ArchiveRegistry.SyncClass
import com.xjtu.toolbox.archive.ArchiveSource
import com.xjtu.toolbox.archive.ExportOptions
import com.xjtu.toolbox.archive.ImportResult
import com.xjtu.toolbox.archive.StoreArchive
import com.xjtu.toolbox.archive.StoreSnapshot
import com.xjtu.toolbox.archive.StoreValue
import com.xjtu.toolbox.archive.remote.loadAutoSyncStateFrom
import com.xjtu.toolbox.archive.remote.recordAutoSyncOutcomeTo
import com.xjtu.toolbox.game.GameStoreChangeNotifier
import com.xjtu.toolbox.game.LeaderboardIdentityChoice
import com.xjtu.toolbox.platform.KeyValueStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LeaderboardIdentitySyncTest {

    private val accountA = ArchiveAccount("2210000001", "_2210000001", "UG", 100L)
    private val accountB = ArchiveAccount("2210000002", "_2210000002", "UG", 200L)
    private val cfg = MergeConfig(formFactor = DeviceFormFactor.MOBILE_COMPACT)

    private fun bundle(
        accounts: List<ArchiveAccount> = listOf(accountA),
        games: Map<String, StoreValue> = emptyMap(),
        settings: Map<String, StoreValue> = emptyMap(),
        feedback: Map<String, StoreValue> = emptyMap(),
        usageLog: Map<String, StoreValue> = emptyMap(),
    ): SyncBundle = SyncBundle(
        accounts = accounts,
        stores = buildList {
            if (games.isNotEmpty()) add(StoreSnapshot("games", games))
            if (settings.isNotEmpty()) add(StoreSnapshot("app_settings", settings))
            if (feedback.isNotEmpty()) add(StoreSnapshot("feedback", feedback))
            if (usageLog.isNotEmpty()) add(StoreSnapshot("usage_log", usageLog))
        },
    )

    private fun MergeOutcome.Ok.gameKeys(): Map<String, StoreValue> =
        mergedSharedStores.firstOrNull { it.rawName == "games" }?.keys.orEmpty()

    private class MemoryKvStore : KeyValueStore {
        private val data = linkedMapOf<String, Any>()
        override fun getString(key: String): String? = data[key] as? String
        override fun putString(key: String, value: String?) {
            if (value == null) data.remove(key) else data[key] = value
        }
        override fun getBoolean(key: String, default: Boolean): Boolean = data[key] as? Boolean ?: default
        override fun putBoolean(key: String, value: Boolean) { data[key] = value }
        override fun getInt(key: String, default: Int): Int = data[key] as? Int ?: default
        override fun putInt(key: String, value: Int) { data[key] = value }
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String): Set<String>? = (data[key] as? Set<String>)?.toSet()
        override fun putStringSet(key: String, value: Set<String>) { data[key] = value.toSet() }
        override fun remove(key: String) { data.remove(key) }
        override fun contains(key: String): Boolean = key in data
        override fun keys(): Set<String> = data.keys.toSet()
        override fun clear() { data.clear() }
    }

    @Test
    fun `identity conflict handles explicit legacy numeric feedback id and clean adoption`() {
        val local = bundle(games = mapOf("board_uid" to StoreValue.S("01234567"), "board_name_2048" to StoreValue.S("007")))
        val remote = bundle(games = mapOf("board_uid" to StoreValue.S("1234567f"), "board_silent_2048" to StoreValue.B(true)))

        val conflict = assertIs<MergeOutcome.NeedsConfirmation>(ThreeWayMerger.merge(null, local, remote, cfg))
        assertEquals("01234567", conflict.leaderboardIdentityConflict?.localUid)
        assertEquals("1234567f", conflict.leaderboardIdentityConflict?.remoteUid)
        assertFalse(conflict.leaderboardIdentityConflict?.isLegacyRemote == true)
        assertIs<MergeOutcome.NeedsConfirmation>(ThreeWayMerger.merge(null, local, remote, cfg.copy(force = true)))

        // 选 KEEP_LOCAL 与 KEEP_REMOTE 均在下次同步零震荡
        val keepLocal = assertIs<MergeOutcome.Ok>(
            ThreeWayMerger.merge(null, local, remote, cfg.copy(leaderboardIdentityChoice = LeaderboardIdentityChoice.KEEP_LOCAL)),
        )
        assertEquals(StoreValue.S("01234567"), keepLocal.gameKeys()["board_uid"])
        assertEquals(StoreValue.S("007"), keepLocal.gameKeys()["board_name_2048"])
        assertEquals(StoreValue.B(true), keepLocal.gameKeys()["board_silent_2048"])
        assertIs<MergeOutcome.Ok>(ThreeWayMerger.merge(null, bundle(games = keepLocal.gameKeys()), bundle(games = keepLocal.gameKeys()), cfg))

        val keepRemote = assertIs<MergeOutcome.Ok>(
            ThreeWayMerger.merge(null, local, remote, cfg.copy(leaderboardIdentityChoice = LeaderboardIdentityChoice.KEEP_REMOTE)),
        )
        assertEquals(StoreValue.S("1234567f"), keepRemote.gameKeys()["board_uid"])

        // 旧版远端：feedback/anon_id 被反推成 Int 且仅有 board_name_* 时仍识别为旧版冲突
        val legacyNumericRemote = bundle(
            games = mapOf("board_name_hop" to StoreValue.S("老玩家")),
            feedback = mapOf("anon_id" to StoreValue.I(12345678)),
        )
        val legacyConflict = assertIs<MergeOutcome.NeedsConfirmation>(ThreeWayMerger.merge(null, local, legacyNumericRemote, cfg))
        val legacyInfo = assertNotNull(legacyConflict.leaderboardIdentityConflict)
        assertTrue(legacyInfo.isLegacyRemote)
        assertEquals("12345678", legacyInfo.remoteUid)

        // 旧版远端只有 best_* 没有榜单偏好时，不误报旧版身份冲突
        val legacyScoresOnly = bundle(
            games = mapOf("best_hop" to StoreValue.I(80)),
            feedback = mapOf("anon_id" to StoreValue.S("deadbeef")),
        )
        val noSpuriousConflict = assertIs<MergeOutcome.Ok>(ThreeWayMerger.merge(null, local, legacyScoresOnly, cfg))
        assertEquals(StoreValue.S("01234567"), noSpuriousConflict.gameKeys()["board_uid"])

        // 仅一端有 board_uid 时直接采用，无冲突
        val adopted = assertIs<MergeOutcome.Ok>(ThreeWayMerger.merge(null, bundle(games = mapOf("best_hop" to StoreValue.I(5))), remote, cfg))
        assertEquals(StoreValue.S("1234567f"), adopted.gameKeys()["board_uid"])
    }

    @Test
    fun `dual confirmation flow completes in both orders without deadlock`() {
        val keys10 = (1..10).associate { "custom_color_k$it" to StoreValue.S("v$it") }
        val keys6 = keys10.filterKeys { it.endsWith("5") || it.endsWith("6") || it.endsWith("7") || it.endsWith("8") || it.endsWith("9") || it.endsWith("10") }
        val baseBundle = bundle(
            games = mapOf("board_uid" to StoreValue.S("01234567")),
            settings = keys10,
        )
        val base = SyncBaseline(
            keys = baseBundle.stores.flatMap { snap ->
                snap.keys.map { (k, v) -> SyncValueCodec.entryKey(snap.rawName, k) to BaselineKeyEntry(SyncValueCodec.hashValue(v)) }
            }.toMap(),
            accountIds = listOf(accountA.accountId),
        )
        val remote = bundle(
            games = mapOf("board_uid" to StoreValue.S("1234567f")),
            settings = keys6,
        )

        // 顺序 1：先选 KEEP_REMOTE，再确认删除（经 AutoSyncStore 持久化状态，无死循环）
        val stateStore = MemoryKvStore()
        val first = assertIs<MergeOutcome.NeedsConfirmation>(ThreeWayMerger.merge(base, baseBundle, remote, cfg))
        assertNotNull(first.leaderboardIdentityConflict)
        assertNotNull(first.otherConfirmationReason)
        recordAutoSyncOutcomeTo(
            stateStore,
            SyncOutcome.NeedsConfirmation(
                reason = first.reason,
                deletedKeysCount = first.deletedKeysCount,
                localTotalKeys = first.localTotalKeys,
                otherConfirmationReason = first.otherConfirmationReason,
                leaderboardLocalUid = first.leaderboardIdentityConflict?.localUid,
                leaderboardRemoteUid = first.leaderboardIdentityConflict?.remoteUid,
            ),
            nowMs = 100L,
        )
        val saved1 = loadAutoSyncStateFrom(stateStore)
        assertTrue(saved1.hasLeaderboardIdentityConflict)

        // 第一步：用户点击 KEEP_REMOTE（force = false）
        val step1 = assertIs<MergeOutcome.NeedsConfirmation>(
            ThreeWayMerger.merge(
                base,
                baseBundle,
                remote,
                cfg.copy(
                    force = false,
                    confirmedReason = saved1.effectiveOtherConfirmReason,
                    leaderboardIdentityChoice = LeaderboardIdentityChoice.KEEP_REMOTE,
                ),
            ),
        )
        assertNull(step1.leaderboardIdentityConflict, "身份冲突已解决")
        assertNotNull(step1.otherConfirmationReason, "大量删除确认仍必须拦截")
        recordAutoSyncOutcomeTo(
            stateStore,
            SyncOutcome.NeedsConfirmation(
                reason = step1.reason,
                deletedKeysCount = step1.deletedKeysCount,
                localTotalKeys = step1.localTotalKeys,
                otherConfirmationReason = step1.otherConfirmationReason,
            ),
            nowMs = 200L,
            submittedIdentityChoice = LeaderboardIdentityChoice.KEEP_REMOTE,
        )
        val saved2 = loadAutoSyncStateFrom(stateStore)
        assertFalse(saved2.hasLeaderboardIdentityConflict)
        assertEquals(LeaderboardIdentityChoice.KEEP_REMOTE, saved2.pendingLeaderboardChoiceEnum, "第一步的身份选择必须保留给第二步")

        // 第二步：用户点击「确认并继续同步」（force = true，携带已保存的选择）
        val step2 = assertIs<MergeOutcome.Ok>(
            ThreeWayMerger.merge(
                base,
                baseBundle,
                remote,
                cfg.copy(
                    force = true,
                    confirmedReason = saved2.effectiveOtherConfirmReason,
                    leaderboardIdentityChoice = saved2.pendingLeaderboardChoiceEnum,
                ),
            ),
        )
        assertEquals(StoreValue.S("1234567f"), step2.gameKeys()["board_uid"])
        recordAutoSyncOutcomeTo(stateStore, SyncOutcome.UpToDate(rev = 2L), nowMs = 300L)
        assertNull(loadAutoSyncStateFrom(stateStore).pendingLeaderboardChoiceEnum, "同步成功后必须清空暂存选择")

        // 顺序 2：先确认删除（force = true），再选 KEEP_LOCAL
        val revStep1 = assertIs<MergeOutcome.NeedsConfirmation>(
            ThreeWayMerger.merge(
                base,
                baseBundle,
                remote,
                cfg.copy(force = true, confirmedReason = first.otherConfirmationReason, leaderboardIdentityChoice = null),
            ),
        )
        assertNotNull(revStep1.leaderboardIdentityConflict, "force 不得绕过身份冲突")
        val revStep2 = assertIs<MergeOutcome.Ok>(
            ThreeWayMerger.merge(
                base,
                baseBundle,
                remote,
                cfg.copy(force = true, confirmedReason = first.otherConfirmationReason, leaderboardIdentityChoice = LeaderboardIdentityChoice.KEEP_LOCAL),
            ),
        )
        assertEquals(StoreValue.S("01234567"), revStep2.gameKeys()["board_uid"])
    }

    @Test
    fun `manual archive merge surfaces leaderboard identity conflict instead of swallowing it`() {
        val stores = linkedMapOf<String, MutableMap<String, StoreValue>>(
            "games" to linkedMapOf("board_uid" to StoreValue.S("aaaaaaaa")),
        )
        val target = object : ArchiveImportTarget {
            override fun readStore(rawName: String): StoreSnapshot? = stores[rawName]?.let { StoreSnapshot(rawName, LinkedHashMap(it)) }
            override fun putKey(rawName: String, key: String, value: StoreValue, at: Long?) {
                stores.getOrPut(rawName) { linkedMapOf() }[key] = value
            }
            override fun removeKey(rawName: String, key: String): Boolean = stores[rawName]?.remove(key) != null
            override fun readFile(suffix: String, relPath: String): String? = null
            override fun putFile(suffix: String, relPath: String, content: String) {}
        }
        val archiveMap = StoreArchive.export(
            listOf(accountA),
            "test",
            "1.0",
            listOf(StoreSnapshot("games", mapOf("board_uid" to StoreValue.S("bbbbbbbb"), "best_2048" to StoreValue.I(512)))),
            emptyList(),
            ExportOptions(now = { 1000L }),
        )
        val source = object : ArchiveSource {
            override fun readManifest() = archiveMap["manifest.json"]
            override fun storeNames() = archiveMap.keys.filter { it.endsWith(".json") && it != "manifest.json" }
            override fun readStore(name: String) = archiveMap[name]
            override fun filePaths() = emptyList<String>()
            override fun readFile(rel: String) = null
        }

        val planned = assertIs<ArchivePlanOutcome.Ok>(StoreArchive.plan(source, target, ArchiveImportMode.MERGE))
        val conflict = assertNotNull(planned.plan.diff.leaderboardIdentityConflict)
        assertEquals("aaaaaaaa", conflict.localUid)
        assertEquals("bbbbbbbb", conflict.remoteUid)
        val summary = ArchiveImportPrompt.mergeSummary(planned.plan.diff)
        assertTrue("aaaaaaaa" in summary && "bbbbbbbb" in summary, summary)

        val applied = assertIs<ImportResult.Ok>(StoreArchive.apply(planned.plan, target))
        assertTrue(applied.changedLocal)
        assertEquals(StoreValue.S("aaaaaaaa"), stores["games"]?.get("board_uid"), "手动合并默认保留本机身份")
        assertEquals(StoreValue.I(512), stores["games"]?.get("best_2048"))
    }

    @Test
    fun `type fidelity run_pending exclusion feedback isolation and usage_log validation`() {
        assertEquals(SyncClass.DEVICE_LOCAL, ArchiveRegistry.syncClassForKey("feedback", "anon_id"))
        assertTrue(ArchiveRegistry.isStillSyncedByOldVersions("feedback", "anon_id"))
        assertEquals(SyncClass.DEVICE_LOCAL, ArchiveRegistry.syncClassForKey("games", "run_pending_2048"))

        for (uid in listOf("01234567", "1234567f", "1234e567", "12345678")) {
            assertEquals(StoreValue.S(uid), StoreArchive.declaredValue("games", "board_uid", StoreValue.S(uid)))
        }
        assertEquals(StoreValue.S("007"), StoreArchive.declaredValue("games", "board_name_2048", StoreValue.S("007")))
        assertEquals(StoreValue.B(true), StoreArchive.declaredValue("games", "board_silent_2048", StoreValue.S("true")))
        assertEquals(StoreValue.I(120), StoreArchive.declaredValue("games", "best_2048", StoreValue.S("120")))

        val local = bundle(
            games = mapOf("board_uid" to StoreValue.S("01234567"), "run_pending_2048" to StoreValue.S("999|100|UNSENT")),
            feedback = mapOf("anon_id" to StoreValue.S("localfb")),
            usageLog = mapOf(
                "game_playtime|dev1|2027-01" to StoreValue.S("""{"01":{"2048":100},"02":{"hop":50}}"""),
                "cleared|dev1" to StoreValue.S("2027-01-05"),
                "cleared|dev2" to StoreValue.S("2027-01-01"),
            ),
        )
        val remote = bundle(
            games = mapOf("board_uid" to StoreValue.S("01234567"), "run_pending_2048" to StoreValue.S("888|50|ENDED")),
            feedback = mapOf("anon_id" to StoreValue.S("remotefb")),
            usageLog = mapOf(
                "game_playtime|dev1|2027-01" to StoreValue.S("""{"01":{"2048":140,"merge":30},"03":{"hop":20}}"""),
                "cleared|dev1" to StoreValue.S("not-a-date"),
                "cleared|dev2" to StoreValue.S("2027-01-09"),
            ),
        )
        val ok = assertIs<MergeOutcome.Ok>(ThreeWayMerger.merge(null, local, remote, cfg))
        assertNull(ok.gameKeys()["run_pending_2048"])
        assertTrue(ok.localKeyMutations.none { it.rawName == "feedback" && it.key == "anon_id" })

        val usageMerged = ok.mergedSharedStores.first { it.rawName == "usage_log" }.keys
        assertEquals(StoreValue.S("2027-01-05"), usageMerged["cleared|dev1"], "非法日期字符串不得覆盖有效的 cleared|* 墓碑")
        assertEquals(StoreValue.S("2027-01-09"), usageMerged["cleared|dev2"])
        val daysJson = (usageMerged["game_playtime|dev1|2027-01"] as StoreValue.S).v
        assertTrue(""""2048":140""" in daysJson && """"merge":30""" in daysJson && """"02":{"hop":50}""" in daysJson && """"03":{"hop":20}""" in daysJson, daysJson)
    }

    @Test
    fun `change notifier fires on SyncLocalApply StoreArchive apply and SyncRollbackStore popLatest`() {
        var notifications = 0
        val listener: () -> Unit = { notifications++ }
        GameStoreChangeNotifier.addListener(listener)
        try {
            val stores = linkedMapOf<String, MutableMap<String, StoreValue>>()
            val target = object : ArchiveImportTarget {
                override fun readStore(rawName: String): StoreSnapshot? = stores[rawName]?.let { StoreSnapshot(rawName, LinkedHashMap(it)) }
                override fun putKey(rawName: String, key: String, value: StoreValue, at: Long?) {
                    stores.getOrPut(rawName) { linkedMapOf() }[key] = value
                }
                override fun removeKey(rawName: String, key: String): Boolean = stores[rawName]?.remove(key) != null
                override fun readFile(suffix: String, relPath: String): String? = null
                override fun putFile(suffix: String, relPath: String, content: String) {}
            }
            val provider = object : SyncSnapshotProvider {
                override val createdBy = "test"
                override val appVersion = "1.0"
                override fun accounts() = listOf(accountA)
                override fun readStores() = stores.map { (k, v) -> StoreSnapshot(k, LinkedHashMap(v)) }
                override fun readFiles() = emptyList<ArchiveFile>()
                override fun readBinaryFiles() = emptyList<com.xjtu.toolbox.archive.ArchiveBinaryFile>()
                override fun importTarget() = target
            }
            var rollbackJson: String? = null
            val rollbackStore = SyncRollbackStore(object : SyncRollbackStorage {
                override fun loadAll(): String? = rollbackJson
                override fun saveAll(json: String) { rollbackJson = json }
            })

            val ok = assertIs<MergeOutcome.Ok>(
                ThreeWayMerger.merge(null, bundle(), bundle(games = mapOf("best_2048" to StoreValue.I(256))), cfg),
            )
            SyncLocalApply.applyLocalChanges(rollbackStore, provider, ok, rev = 1L, ts = 100L).getOrThrow()
            assertEquals(1, notifications)

            rollbackStore.popLatest(target).getOrThrow()
            assertEquals(2, notifications)

            val archiveMap = StoreArchive.export(
                listOf(accountA),
                "test",
                "1.0",
                listOf(StoreSnapshot("games", mapOf("best_2048" to StoreValue.I(512)))),
                emptyList(),
                ExportOptions(now = { 1000L }),
            )
            val source = object : ArchiveSource {
                override fun readManifest() = archiveMap["manifest.json"]
                override fun storeNames() = archiveMap.keys.filter { it.endsWith(".json") && it != "manifest.json" }
                override fun readStore(name: String) = archiveMap[name]
                override fun filePaths() = emptyList<String>()
                override fun readFile(rel: String) = null
            }
            val planned = assertIs<ArchivePlanOutcome.Ok>(StoreArchive.plan(source, target, ArchiveImportMode.MERGE))
            assertTrue(assertIs<ImportResult.Ok>(StoreArchive.apply(planned.plan, target)).changedLocal)
            assertEquals(3, notifications)
        } finally {
            GameStoreChangeNotifier.removeListener(listener)
        }
    }
}
