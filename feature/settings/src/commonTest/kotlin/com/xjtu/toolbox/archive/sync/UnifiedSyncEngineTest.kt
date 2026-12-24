package com.xjtu.toolbox.archive.sync

import com.xjtu.toolbox.archive.ArchiveAccount
import com.xjtu.toolbox.archive.ArchiveBinaryFile
import com.xjtu.toolbox.archive.ArchiveBinaryPaths
import com.xjtu.toolbox.archive.ArchiveFile
import com.xjtu.toolbox.archive.ArchiveImportTarget
import com.xjtu.toolbox.archive.ArchiveInspection
import com.xjtu.toolbox.archive.ArchiveRegistry
import com.xjtu.toolbox.archive.ArchiveRegistry.DeviceFormFactor
import com.xjtu.toolbox.archive.StoreArchive
import com.xjtu.toolbox.archive.StoreSnapshot
import com.xjtu.toolbox.archive.StoreValue
import com.xjtu.toolbox.archive.archiveSourceOfBytes
import com.xjtu.toolbox.core.net.webdav.RemoteBackupMeta
import com.xjtu.toolbox.core.net.webdav.WebDavConfig
import com.xjtu.toolbox.core.net.webdav.WebDavNotFoundException
import com.xjtu.toolbox.core.net.webdav.WebDavObjectResult
import com.xjtu.toolbox.core.net.webdav.WebDavPreconditionFailedException
import com.xjtu.toolbox.util.AppJson
import io.ktor.http.ContentType
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalEncodingApi::class)
class UnifiedSyncEngineTest {

    private val account = ArchiveAccount("2210000001", "_2210000001", "UNDERGRADUATE", 1_000L)
    private val config = WebDavConfig("https://dav.example.com", "dzhz-sync", "alice", "dummy-pw")
    private val options = SyncOptions(enabled = true, wifiOnly = false)
    private val fakeZip = JsonZipCodec()

    @Test
    fun `首次推送与无变更 UpToDate 快速路径不重下快照，且凭据零泄露`() = runTest {
        val transport = FakeSyncTransport()
        val host = FakeHost(listOf(account)).apply {
            seed(StoreSnapshot("app_settings", mapOf("dark_mode" to StoreValue.S("dark"), "home_layout" to StoreValue.S("cards"))))
            seed(StoreSnapshot("xjtu_credentials", mapOf("password" to StoreValue.S("never-upload"))))
            seed(StoreSnapshot(ArchiveRegistry.WEBDAV_CREDENTIALS_STORE, mapOf("password" to StoreValue.S("dav-secret"))))
            seed(StoreSnapshot(ArchiveRegistry.WEBDAV_SYNC_STORE, mapOf("token" to StoreValue.S("sync-meta"))))
            seed(StoreSnapshot(ArchiveRegistry.WRITTEN_AT_STORE, mapOf("k" to StoreValue.L(123L))))
            seed(StoreSnapshot("cookies_normal_2210000001", mapOf("c" to StoreValue.S("cookie-val"))))
            seed(StoreSnapshot("agent_config_secure_2210000001", mapOf("api_key" to StoreValue.S("dummy-api-token"))))
        }
        val engine = engineFor(transport, host, DeviceFormFactor.MOBILE_COMPACT, "mobile-001")

        val first = assertIs<SyncOutcome.Synced>(engine.syncNow(SyncTrigger.MANUAL_SYNC))
        assertEquals(1L, first.rev)
        assertTrue(first.uploaded)
        assertTrue(transport.objects.containsKey(SyncPaths.STATE_FILE))
        assertTrue(transport.objects.containsKey(SyncPaths.profilePath("mobile-compact")))
        assertTrue(transport.objects.keys.any { it.startsWith("shared/snapshot-1-") })

        // Assert zero credential leakage across every uploaded object and decoded snapshot entry
        val forbiddenMarkers = listOf(
            "never-upload", "dav-secret", "sync-meta", "cookie-val", "dummy-api-token",
            "xjtu_credentials", "webdav_credentials", "webdav_sync", "archive_written_at",
            "cookies_normal", "agent_config_secure",
        )
        transport.objects.forEach { (path, entry) ->
            val raw = entry.bytes.decodeToString()
            forbiddenMarkers.forEach { marker ->
                assertFalse(marker in raw, "Uploaded object $path leaked forbidden marker: $marker")
            }
            if (path.endsWith(".zip")) {
                fakeZip.decode(entry.bytes).forEach { (entryPath, entryBytes) ->
                    val entryText = entryBytes.decodeToString()
                    forbiddenMarkers.forEach { marker ->
                        assertFalse(marker in entryPath || marker in entryText, "Snapshot entry $entryPath leaked: $marker")
                    }
                }
            }
        }

        transport.getPaths.clear()
        val second = assertIs<SyncOutcome.UpToDate>(engine.syncNow(SyncTrigger.AUTO_APP_START))
        assertEquals(1L, second.rev)
        assertEquals(listOf(SyncPaths.STATE_FILE), transport.getPaths)
    }

    @Test
    fun `Pull-Before-Push 合并两端修改并递增 rev`() = runTest {
        val transport = FakeSyncTransport()
        val phone = FakeHost(listOf(account)).apply {
            seed(StoreSnapshot("app_settings", mapOf("dark_mode" to StoreValue.S("dark"))))
        }
        val tablet = FakeHost(listOf(account)).apply {
            seed(StoreSnapshot("app_settings", mapOf("skin_id" to StoreValue.S("aurora"))))
        }
        val phoneEngine = engineFor(transport, phone, DeviceFormFactor.MOBILE_COMPACT, "phone-01")
        val tabletEngine = engineFor(transport, tablet, DeviceFormFactor.TABLET_WIDE, "tablet-01")

        assertIs<SyncOutcome.Synced>(phoneEngine.syncNow(SyncTrigger.MANUAL_SYNC))
        val tabletRes = assertIs<SyncOutcome.Synced>(tabletEngine.syncNow(SyncTrigger.MANUAL_SYNC))
        assertEquals(2L, tabletRes.rev)
        assertEquals(StoreValue.S("dark"), tablet.store("app_settings")?.keys?.get("dark_mode"))
        assertEquals(StoreValue.S("aurora"), tablet.store("app_settings")?.keys?.get("skin_id"))

        val phoneRes = assertIs<SyncOutcome.Synced>(phoneEngine.syncNow(SyncTrigger.MANUAL_SYNC))
        assertFalse(phoneRes.uploaded)
        assertEquals(StoreValue.S("aurora"), phone.store("app_settings")?.keys?.get("skin_id"))
    }

    @Test
    fun `412 乐观锁冲突自动重试并在第 2 次重试成功`() = runTest {
        val transport = FakeSyncTransport().apply { stateConflictBudget = 2 }
        val host = FakeHost(listOf(account)).apply {
            seed(StoreSnapshot("app_settings", mapOf("dark_mode" to StoreValue.S("dark"))))
        }
        val engine = engineFor(transport, host, DeviceFormFactor.DESKTOP_WEB, "desktop01")
        val outcome = assertIs<SyncOutcome.Synced>(engine.syncNow(SyncTrigger.MANUAL_SYNC))
        assertEquals(1L, outcome.rev)
        assertEquals(3, transport.statePutAttempts)
    }

    @Test
    fun `旧版 dzhz-archive_zip 平滑迁移且保留旧文件，preview 可正常解包`() = runTest {
        val transport = FakeSyncTransport()
        val legacyEntries = StoreArchive.exportBinary(
            accounts = listOf(account),
            createdBy = "android",
            appVersion = "5.1.0",
            stores = listOf(
                StoreSnapshot(
                    "app_settings",
                    mapOf("dark_mode" to StoreValue.S("dark"), "home_layout" to StoreValue.S("classic")),
                ),
            ),
            now = 1_000L,
        )
        transport.putDirect(SyncPaths.LEGACY_ARCHIVE_FILE, fakeZip.encode(legacyEntries))
        val host = FakeHost(listOf(account))
        val engine = engineFor(transport, host, DeviceFormFactor.MOBILE_COMPACT, "mig-0001")

        val migrated = assertIs<SyncOutcome.Synced>(engine.syncNow(SyncTrigger.MANUAL_SYNC))
        assertTrue(migrated.migratedLegacy)
        assertEquals(1L, migrated.rev)
        assertTrue(transport.objects.containsKey(SyncPaths.LEGACY_ARCHIVE_FILE))
        assertTrue(transport.objects.containsKey(SyncPaths.STATE_FILE))
        assertEquals(StoreValue.S("dark"), host.store("app_settings")?.keys?.get("dark_mode"))
        assertEquals(StoreValue.S("classic"), host.store("app_settings")?.keys?.get("home_layout"))

        val previewBytes = engine.downloadForPreview().getOrThrow()
        val inspected = assertIs<ArchiveInspection.Ok>(StoreArchive.inspect(archiveSourceOfBytes(fakeZip.decode(previewBytes))))
        assertEquals(1, inspected.manifest.version)
    }

    @Test
    fun `Blob 去重不重传未变媒体且旧快照只保留最近 2 个 rev`() = runTest {
        val transport = FakeSyncTransport()
        val avatar = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3, 4)
        val wallpaper = Base64.Default.encode(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 5, 6, 7, 8))
        val host = FakeHost(listOf(account)).apply {
            seed(StoreSnapshot("app_settings", mapOf("dark_mode" to StoreValue.S("v1"), "home_wallpaper_image" to StoreValue.S(wallpaper))))
            seedBinary(account.suffix, ArchiveBinaryPaths.CUSTOM_AVATAR_REL, avatar)
        }
        val engine = engineFor(transport, host, DeviceFormFactor.MOBILE_COMPACT, "dedup-01")

        val r1 = assertIs<SyncOutcome.Synced>(engine.syncNow(SyncTrigger.MANUAL_SYNC))
        assertEquals(2, r1.blobsUploaded)
        val blobPutsAfterR1 = transport.putPaths.count { it.startsWith("blobs/") }

        host.seed(StoreSnapshot("app_settings", mapOf("dark_mode" to StoreValue.S("v2"), "home_wallpaper_image" to StoreValue.S(wallpaper))))
        val r2 = assertIs<SyncOutcome.Synced>(engine.syncNow(SyncTrigger.MANUAL_SYNC))
        assertEquals(0, r2.blobsUploaded)
        assertEquals(blobPutsAfterR1, transport.putPaths.count { it.startsWith("blobs/") })

        host.seed(StoreSnapshot("app_settings", mapOf("dark_mode" to StoreValue.S("v3"), "home_wallpaper_image" to StoreValue.S(wallpaper))))
        val r3 = assertIs<SyncOutcome.Synced>(engine.syncNow(SyncTrigger.MANUAL_SYNC))
        assertEquals(3L, r3.rev)
        val snapshots = transport.objects.keys.filter { it.startsWith("shared/snapshot-") }.sorted()
        assertEquals(2, snapshots.size)
        assertTrue(snapshots.none { it.startsWith("shared/snapshot-1-") })
    }

    @Test
    fun `401 熔断返回 PausedAuthError，undoLastAutoSync 恢复，copyProfileLayoutFrom 仅复制槽位键`() = runTest {
        val authFailTransport = FakeSyncTransport().apply { failNextWith = IllegalStateException("WebDAV 鉴权失败（HTTP 401）") }
        val host = FakeHost(listOf(account))
        val authEngine = engineFor(authFailTransport, host, DeviceFormFactor.MOBILE_COMPACT, "auth-01")
        val paused = assertIs<SyncOutcome.PausedAuthError>(authEngine.syncNow(SyncTrigger.AUTO_APP_START))
        assertEquals(401, paused.statusCode)

        val transport = FakeSyncTransport()
        val tablet = FakeHost(listOf(account)).apply {
            seed(StoreSnapshot("app_settings", mapOf("dark_mode" to StoreValue.S("tablet-dark"), "home_layout" to StoreValue.S("classic"), "bottom_bar_tabs" to StoreValue.S("a,b"))))
        }
        val phone = FakeHost(listOf(account)).apply {
            seed(StoreSnapshot("app_settings", mapOf("dark_mode" to StoreValue.S("phone-light"), "home_layout" to StoreValue.S("cards"))))
        }
        val tabletEngine = engineFor(transport, tablet, DeviceFormFactor.TABLET_WIDE, "tab-01")
        val phoneEngine = engineFor(transport, phone, DeviceFormFactor.MOBILE_COMPACT, "pho-01")
        assertIs<SyncOutcome.Synced>(tabletEngine.syncNow(SyncTrigger.MANUAL_SYNC))
        assertIs<SyncOutcome.Synced>(phoneEngine.syncNow(SyncTrigger.MANUAL_SYNC))

        // Phone layout stays isolated after sync
        assertEquals(StoreValue.S("cards"), phone.store("app_settings")?.keys?.get("home_layout"))
        assertTrue(phoneEngine.listRemoteProfiles().getOrThrow().containsKey("tablet-wide"))

        phoneEngine.copyProfileLayoutFrom(DeviceFormFactor.TABLET_WIDE).getOrThrow()
        assertEquals(StoreValue.S("classic"), phone.store("app_settings")?.keys?.get("home_layout"))
        assertEquals(StoreValue.S("a,b"), phone.store("app_settings")?.keys?.get("bottom_bar_tabs"))
        assertTrue(phoneEngine.canUndoLastSync())

        phoneEngine.undoLastAutoSync().getOrThrow()
        assertEquals(StoreValue.S("cards"), phone.store("app_settings")?.keys?.get("home_layout"))
        assertEquals(null, phone.store("app_settings")?.keys?.get("bottom_bar_tabs"))
    }

    private fun engineFor(
        transport: SyncTransport,
        host: FakeHost,
        formFactor: DeviceFormFactor,
        deviceId: String,
    ): UnifiedSyncEngine {
        var now = 1_760_000_000_000L
        return UnifiedSyncEngine(
            formFactor = formFactor,
            deviceId = deviceId,
            transport = transport,
            loadConfig = { config },
            loadOptions = { options },
            provider = host,
            zipCodec = fakeZip,
            baselineStorage = MemoryBaselineStorage(),
            rollbackStorage = MemoryRollbackStorage(),
            nowMs = { now++ },
        )
    }

    private class MemoryBaselineStorage : SyncBaselineStorage {
        private val data = mutableMapOf<String, SyncBaseline>()
        override fun load(destinationKey: String): SyncBaseline? = data[destinationKey]
        override fun save(destinationKey: String, baseline: SyncBaseline) { data[destinationKey] = baseline }
        override fun clear(destinationKey: String) { data.remove(destinationKey) }
    }

    private class MemoryRollbackStorage : SyncRollbackStorage {
        private var raw: String? = null
        override fun loadAll(): String? = raw
        override fun saveAll(json: String) { raw = json }
    }

    private class JsonZipCodec : SyncZipCodec {
        override fun encode(entries: Map<String, ByteArray>): ByteArray =
            AppJson.encodeToString(entries.mapValues { Base64.Default.encode(it.value) }).encodeToByteArray()

        override suspend fun decode(bytes: ByteArray): Map<String, ByteArray> =
            AppJson.decodeFromString<Map<String, String>>(bytes.decodeToString())
                .mapValues { Base64.Default.decode(it.value) }
    }

    private class FakeSyncTransport : SyncTransport {
        data class Obj(val bytes: ByteArray, val etag: String)
        val objects = linkedMapOf<String, Obj>()
        val getPaths = mutableListOf<String>()
        val putPaths = mutableListOf<String>()
        var etagCounter = 1
        var stateConflictBudget = 0
        var statePutAttempts = 0
        var failNextWith: Throwable? = null

        fun putDirect(path: String, bytes: ByteArray) {
            objects[path] = Obj(bytes.copyOf(), "\"e${etagCounter++}\"")
        }

        override suspend fun getObject(config: WebDavConfig, relativePath: String, maxBytes: Long): Result<WebDavObjectResult> {
            failNextWith?.let { err -> failNextWith = null; return Result.failure(err) }
            getPaths += relativePath
            val obj = objects[relativePath] ?: return Result.failure(WebDavNotFoundException("404: $relativePath"))
            return Result.success(WebDavObjectResult(obj.bytes.copyOf(), obj.etag))
        }

        override suspend fun headObject(config: WebDavConfig, relativePath: String): Result<RemoteBackupMeta> {
            val obj = objects[relativePath] ?: return Result.success(RemoteBackupMeta(exists = false, fileName = relativePath))
            return Result.success(RemoteBackupMeta(exists = true, fileName = relativePath, sizeBytes = obj.bytes.size.toLong(), etag = obj.etag))
        }

        override suspend fun putObject(
            config: WebDavConfig, relativePath: String, bytes: ByteArray, contentType: ContentType,
            ifMatch: String?, ifNoneMatch: String?, maxBytes: Long,
        ): Result<RemoteBackupMeta> {
            if (relativePath == SyncPaths.STATE_FILE) {
                statePutAttempts++
                if (stateConflictBudget > 0) {
                    stateConflictBudget--
                    return Result.failure(WebDavPreconditionFailedException("412 simulated"))
                }
            }
            val existing = objects[relativePath]
            if (ifMatch != null && existing?.etag != ifMatch) return Result.failure(WebDavPreconditionFailedException("412 etag mismatch"))
            if (ifNoneMatch == "*" && existing != null) return Result.failure(WebDavPreconditionFailedException("412 already exists"))
            val etag = "\"e${etagCounter++}\""
            objects[relativePath] = Obj(bytes.copyOf(), etag)
            putPaths += relativePath
            return Result.success(RemoteBackupMeta(exists = true, fileName = relativePath, sizeBytes = bytes.size.toLong(), etag = etag))
        }

        override suspend fun deleteObject(config: WebDavConfig, relativePath: String): Result<Boolean> =
            Result.success(objects.remove(relativePath) != null)
    }

    private class FakeHost(private val accountList: List<ArchiveAccount>) : SyncSnapshotProvider {
        private val stores = linkedMapOf<String, StoreSnapshot>()
        private val files = linkedMapOf<Pair<String, String>, String>()
        private val binaries = linkedMapOf<Pair<String, String>, ByteArray>()

        override val createdBy = "test"
        override val appVersion = "1.0"
        override fun accounts(): List<ArchiveAccount> = accountList
        override fun readStores(): List<StoreSnapshot> = stores.values.toList()
        override fun readFiles(): List<ArchiveFile> = files.map { (k, v) -> ArchiveFile(k.first, k.second, v) }
        override fun readBinaryFiles(): List<ArchiveBinaryFile> = binaries.map { (k, v) -> ArchiveBinaryFile(k.first, k.second, v.copyOf()) }
        override fun importTarget(): ArchiveImportTarget = target

        fun seed(snapshot: StoreSnapshot) { stores[snapshot.rawName] = snapshot }
        fun seedBinary(suffix: String, relPath: String, bytes: ByteArray) { binaries[suffix to relPath] = bytes.copyOf() }
        fun store(rawName: String): StoreSnapshot? = stores[rawName]

        private val target = object : ArchiveImportTarget {
            override fun readStore(rawName: String): StoreSnapshot? = stores[rawName]
            override fun putKey(rawName: String, key: String, value: StoreValue, at: Long?) {
                val old = stores[rawName]
                val k = linkedMapOf<String, StoreValue>().apply { old?.keys?.let(::putAll); put(key, value) }
                val a = linkedMapOf<String, Long>().apply { old?.writtenAt?.let(::putAll); if (at != null) put(key, at) }
                stores[rawName] = StoreSnapshot(rawName, k, a)
            }
            override fun removeKey(rawName: String, key: String): Boolean {
                val old = stores[rawName] ?: return false
                if (key !in old.keys) return false
                stores[rawName] = StoreSnapshot(rawName, old.keys - key, old.writtenAt - key)
                return true
            }
            override fun readFile(suffix: String, relPath: String): String? = files[suffix to relPath]
            override fun putFile(suffix: String, relPath: String, content: String) { files[suffix to relPath] = content }
            override fun readBinaryFile(suffix: String, relPath: String): ByteArray? = binaries[suffix to relPath]?.copyOf()
            override fun putBinaryFile(suffix: String, relPath: String, bytes: ByteArray) { binaries[suffix to relPath] = bytes.copyOf() }
            override fun removeFile(suffix: String, relPath: String): Boolean =
                files.remove(suffix to relPath) != null || binaries.remove(suffix to relPath) != null
        }
    }
}
