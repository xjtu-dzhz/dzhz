package com.xjtu.toolbox.desktop

import com.xjtu.toolbox.archive.ArchiveAccount
import com.xjtu.toolbox.archive.ArchiveBinaryFile
import com.xjtu.toolbox.archive.ArchiveCodec
import com.xjtu.toolbox.archive.ArchiveFile
import com.xjtu.toolbox.archive.ArchiveImportTarget
import com.xjtu.toolbox.archive.ArchiveIo
import com.xjtu.toolbox.archive.ArchiveRegistry.DeviceFormFactor
import com.xjtu.toolbox.archive.StoreSnapshot
import com.xjtu.toolbox.archive.StoreValue
import com.xjtu.toolbox.archive.remote.WebDavSyncStore
import com.xjtu.toolbox.archive.sync.SyncBaseline
import com.xjtu.toolbox.archive.sync.SyncBaselineStorage
import com.xjtu.toolbox.archive.sync.SyncOptions
import com.xjtu.toolbox.archive.sync.SyncRollbackStorage
import com.xjtu.toolbox.archive.sync.SyncSnapshotProvider
import com.xjtu.toolbox.archive.sync.SyncTransport
import com.xjtu.toolbox.archive.sync.SyncZipCodec
import com.xjtu.toolbox.archive.sync.UnifiedSyncEngine
import com.xjtu.toolbox.core.net.webdav.RemoteBackupMeta
import com.xjtu.toolbox.core.net.webdav.WebDavConfig
import com.xjtu.toolbox.core.net.webdav.WebDavNotFoundException
import com.xjtu.toolbox.core.net.webdav.WebDavObjectResult
import com.xjtu.toolbox.desktop.archive.DesktopArchiveImportTarget
import com.xjtu.toolbox.desktop.archive.DesktopAutoSyncService
import com.xjtu.toolbox.platform.KeyValueStore
import io.ktor.http.ContentType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 桌面端 WebDAV 自动同步：#written_at 回滚清理、StoreWriteGate 与开关门控。 */
class DesktopWebDavAutoSyncJvmTest {

    @Test
    fun `putKey at 为 null 时移除旧 written_at 旁挂键`() {
        val store = InMemoryKeyValueStore()
        val target = DesktopArchiveImportTarget(
            storeOf = { store },
            storeBackend = object : com.xjtu.toolbox.archive.ArchiveStoreBackend {
                override fun storeNames(): List<String> = listOf("app_settings")
                override fun readStore(rawName: String): StoreSnapshot? = null
            },
            files = null,
            dataRoot = null,
        )
        val atKey = "dark_mode" + ArchiveCodec.WRITTEN_AT_SUFFIX
        target.putKey("app_settings", "dark_mode", StoreValue.S("dark"), 123456L)
        assertEquals("dark", store.getString("dark_mode"))
        assertEquals("123456", store.getString(atKey))

        target.putKey("app_settings", "dark_mode", StoreValue.S("light"), null)
        assertEquals("light", store.getString("dark_mode"))
        assertNull(store.getString(atKey))
    }

    @Test
    fun `DesktopAutoSyncService 遵守 StoreWriteGate 与 enabled 及 pausedAuth 门控`() = runBlocking {
        val config = InMemoryKeyValueStore()
        val creds = InMemoryKeyValueStore()
        val syncStore = WebDavSyncStore(config, creds).apply {
            saveConfig("https://dav.example.invalid", "dzhz-backup", "user", "pass")
            saveAutoSyncOptions(SyncOptions(enabled = true, intervalMinutes = 10, wifiOnly = false))
        }
        assertEquals(30, DesktopAutoSyncService.effectiveIntervalMinutes(10))

        val transport = CountingSyncTransport()
        val scope = CoroutineScope(SupervisorJob())
        try {
            val readOnly = DesktopAutoSyncService(
                scope = scope,
                syncStore = syncStore,
                engine = fakeEngine(syncStore, transport),
                allowsWrites = { false },
                debounceMs = 5_000L,
                shutdownTimeoutMs = 500L,
            )
            assertFalse(readOnly.canRun())
            readOnly.start()
            readOnly.markDirty()
            readOnly.flushOnShutdown()
            delay(50L)
            assertEquals(0, transport.getCount)
            readOnly.stop()

            syncStore.saveAutoSyncOptions(SyncOptions(enabled = false, intervalMinutes = 120, wifiOnly = false))
            val disabled = DesktopAutoSyncService(
                scope = scope,
                syncStore = syncStore,
                engine = fakeEngine(syncStore, transport),
                allowsWrites = { true },
                debounceMs = 5_000L,
                shutdownTimeoutMs = 500L,
            )
            assertFalse(disabled.canRun())
            disabled.start()
            disabled.markDirty()
            disabled.flushOnShutdown()
            delay(50L)
            assertEquals(0, transport.getCount)
            disabled.stop()

            syncStore.saveAutoSyncOptions(SyncOptions(enabled = true, intervalMinutes = 120, wifiOnly = false))
            val active = DesktopAutoSyncService(
                scope = scope,
                syncStore = syncStore,
                engine = fakeEngine(syncStore, transport),
                allowsWrites = { true },
                debounceMs = 5_000L,
                shutdownTimeoutMs = 1_000L,
            )
            assertTrue(active.canRun())
            active.markDirty()
            active.flushOnShutdown()
            assertTrue("flushOnShutdown 应触发一次同步", transport.getCount >= 1)
            active.stop()

            val countBeforeAuthPause = transport.getCount
            syncStore.recordAutoSyncOutcome(
                com.xjtu.toolbox.archive.sync.SyncOutcome.PausedAuthError("HTTP 401", 401),
                1_000L,
            )
            val paused = DesktopAutoSyncService(
                scope = scope,
                syncStore = syncStore,
                engine = fakeEngine(syncStore, transport),
                allowsWrites = { true },
                debounceMs = 5_000L,
                shutdownTimeoutMs = 500L,
            )
            assertFalse(paused.canRun())
            paused.start()
            paused.markDirty()
            paused.flushOnShutdown()
            delay(50L)
            assertEquals(countBeforeAuthPause, transport.getCount)
            paused.stop()
        } finally {
            scope.cancel()
        }
    }

    private fun fakeEngine(store: WebDavSyncStore, transport: SyncTransport): UnifiedSyncEngine =
        UnifiedSyncEngine(
            formFactor = DeviceFormFactor.DESKTOP_WEB,
            deviceId = "test-desktop",
            transport = transport,
            loadConfig = { store.toWebDavConfig() },
            loadOptions = { store.loadAutoSyncState().options },
            provider = object : SyncSnapshotProvider {
                override val createdBy: String = "desktop-test"
                override val appVersion: String = "test"
                override fun accounts(): List<ArchiveAccount> = emptyList()
                override fun readStores(): List<StoreSnapshot> = emptyList()
                override fun readFiles(): List<ArchiveFile> = emptyList()
                override fun readBinaryFiles(): List<ArchiveBinaryFile> = emptyList()
                override fun importTarget(): ArchiveImportTarget = DesktopArchiveImportTarget(
                    storeOf = { InMemoryKeyValueStore() },
                    storeBackend = object : com.xjtu.toolbox.archive.ArchiveStoreBackend {
                        override fun storeNames(): List<String> = emptyList()
                        override fun readStore(rawName: String): StoreSnapshot? = null
                    },
                    files = null,
                    dataRoot = null,
                )
            },
            zipCodec = object : SyncZipCodec {
                override fun encode(entries: Map<String, ByteArray>): ByteArray = ArchiveIo.zipBytes(entries)
                override suspend fun decode(bytes: ByteArray): Map<String, ByteArray> = ArchiveIo.unzipBytes(bytes)
            },
            baselineStorage = object : SyncBaselineStorage {
                override fun load(destinationKey: String): SyncBaseline? = null
                override fun save(destinationKey: String, baseline: SyncBaseline) {}
                override fun clear(destinationKey: String) {}
            },
            rollbackStorage = object : SyncRollbackStorage {
                override fun loadAll(): String? = null
                override fun saveAll(json: String) {}
            },
        )
}

private class CountingSyncTransport : SyncTransport {
    @Volatile
    var getCount: Int = 0

    override suspend fun getObject(config: WebDavConfig, relativePath: String, maxBytes: Long): Result<WebDavObjectResult> {
        getCount++
        return Result.failure(WebDavNotFoundException("404 $relativePath"))
    }

    override suspend fun headObject(config: WebDavConfig, relativePath: String): Result<RemoteBackupMeta> =
        Result.success(RemoteBackupMeta(exists = false, fileName = relativePath))

    override suspend fun putObject(
        config: WebDavConfig,
        relativePath: String,
        bytes: ByteArray,
        contentType: ContentType,
        ifMatch: String?,
        ifNoneMatch: String?,
        maxBytes: Long,
    ): Result<RemoteBackupMeta> = Result.success(RemoteBackupMeta(exists = true, fileName = relativePath, etag = "\"e1\""))

    override suspend fun deleteObject(config: WebDavConfig, relativePath: String): Result<Boolean> =
        Result.success(true)
}

private class InMemoryKeyValueStore : KeyValueStore {
    private val map = linkedMapOf<String, Any>()

    override fun getString(key: String): String? = map[key] as? String
    override fun putString(key: String, value: String?) {
        if (value == null) map.remove(key) else map[key] = value
    }
    override fun getBoolean(key: String, default: Boolean): Boolean = map[key] as? Boolean ?: default
    override fun putBoolean(key: String, value: Boolean) {
        map[key] = value
    }
    override fun getInt(key: String, default: Int): Int = map[key] as? Int ?: default
    override fun putInt(key: String, value: Int) {
        map[key] = value
    }
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String): Set<String>? = (map[key] as? Set<String>)?.toSet()
    override fun putStringSet(key: String, value: Set<String>) {
        map[key] = value.toSet()
    }
    override fun remove(key: String) {
        map.remove(key)
    }
    override fun contains(key: String): Boolean = map.containsKey(key)
    override fun keys(): Set<String> = map.keys.toSet()
    override fun clear() {
        map.clear()
    }
}
