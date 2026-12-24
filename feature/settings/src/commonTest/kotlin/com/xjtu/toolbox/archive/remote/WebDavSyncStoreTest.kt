package com.xjtu.toolbox.archive.remote

import com.xjtu.toolbox.platform.KeyValueStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WebDavSyncStoreTest {

    private class MemoryKeyValueStore : KeyValueStore {
        val data = mutableMapOf<String, String>()
        val durableWrites = mutableListOf<Pair<String, String?>>()

        override fun getString(key: String): String? = data[key]
        override fun putString(key: String, value: String?) {
            if (value == null) data.remove(key) else data[key] = value
        }

        override fun putStringDurably(key: String, value: String?) {
            durableWrites += key to value
            putString(key, value)
        }

        override fun getBoolean(key: String, default: Boolean): Boolean = data[key]?.toBooleanStrictOrNull() ?: default
        override fun putBoolean(key: String, value: Boolean) = putString(key, value.toString())
        override fun getInt(key: String, default: Int): Int = data[key]?.toIntOrNull() ?: default
        override fun putInt(key: String, value: Int) = putString(key, value.toString())
        override fun getStringSet(key: String): Set<String>? = data[key]?.split('\u0000')?.filter { it.isNotEmpty() }?.toSet()
        override fun putStringSet(key: String, value: Set<String>) = putString(key, value.joinToString("\u0000"))
        override fun remove(key: String) {
            data.remove(key)
        }

        override fun contains(key: String): Boolean = key in data
        override fun keys(): Set<String> = data.keys.toSet()
        override fun clear() {
            data.clear()
        }
    }

    private val samplePassword = "test-dav-pass-123"

    @Test
    fun `saveConfig trims and splits config from credentials durably`() {
        val config = MemoryKeyValueStore()
        val creds = MemoryKeyValueStore()
        val store = WebDavSyncStore(config, creds)

        store.saveConfig(
            serverUrl = "  https://dav.example.com/remote.php/webdav  ",
            remoteDir = "  my-backups  ",
            username = "  alice  ",
            password = "  $samplePassword  ",
        )

        assertEquals("https://dav.example.com/remote.php/webdav", config.getString(WebDavSyncStore.KEY_SERVER_URL))
        assertEquals("my-backups", config.getString(WebDavSyncStore.KEY_REMOTE_DIR))
        assertNull(config.getString(WebDavSyncStore.KEY_USERNAME))
        assertNull(config.getString(WebDavSyncStore.KEY_PASSWORD))

        assertEquals("alice", creds.getString(WebDavSyncStore.KEY_USERNAME))
        assertEquals(samplePassword, creds.getString(WebDavSyncStore.KEY_PASSWORD))
        assertNull(creds.getString(WebDavSyncStore.KEY_SERVER_URL))

        assertEquals(2, config.durableWrites.size)
        assertEquals(2, creds.durableWrites.size)
        assertTrue(store.isConfigured())

        val loaded = store.load()
        assertEquals("https://dav.example.com/remote.php/webdav", loaded.serverUrl)
        assertEquals("my-backups", loaded.remoteDir)
        assertEquals("alice", loaded.username)
        assertEquals(samplePassword, loaded.password)

        val davConfig = store.toWebDavConfig()
        assertEquals("https://dav.example.com/remote.php/webdav", davConfig.serverUrl)
        assertEquals("my-backups", davConfig.remoteDir)
        assertEquals("alice", davConfig.username)
        assertEquals(samplePassword, davConfig.password)
        assertEquals(com.xjtu.toolbox.core.net.webdav.WebDavUrlPolicy.DEFAULT_FILE_NAME, davConfig.fileName)
    }

    @Test
    fun `blank remoteDir falls back to default directory`() {
        val config = MemoryKeyValueStore()
        val creds = MemoryKeyValueStore()
        val store = WebDavSyncStore(config, creds)

        store.saveConfig("https://dav.example.com", "   ", "bob", samplePassword)
        assertEquals(WebDavSyncRecord.DEFAULT_REMOTE_DIR, store.load().remoteDir)
    }

    @Test
    fun `toString hides password`() {
        val filled = WebDavSyncRecord(
            serverUrl = "https://dav.example.com",
            username = "alice",
            password = samplePassword,
        )
        assertFalse(filled.toString().contains(samplePassword))
        assertTrue(filled.toString().contains("password=***"))

        val empty = WebDavSyncRecord(serverUrl = "https://dav.example.com", password = "")
        assertTrue(empty.toString().contains("password=,"))
    }

    @Test
    fun `recordUpload and recordDownload persist metadata durably`() {
        val config = MemoryKeyValueStore()
        val creds = MemoryKeyValueStore()
        val store = WebDavSyncStore(config, creds)

        store.recordUpload(sizeBytes = 4096L, etag = "  \"abc-123\"  ", nowMs = 1_760_000_000_000L)
        store.recordDownload(nowMs = 1_760_000_123_000L)

        val loaded = store.load()
        assertEquals(1_760_000_000_000L, loaded.lastUploadAtMs)
        assertEquals(4096L, loaded.lastUploadSizeBytes)
        assertEquals("\"abc-123\"", loaded.lastEtag)
        assertEquals(1_760_000_123_000L, loaded.lastDownloadAtMs)
        assertEquals(4, config.durableWrites.size)
    }

    @Test
    fun `clear removes only module keys and resets isConfigured`() {
        val config = MemoryKeyValueStore()
        val creds = MemoryKeyValueStore()
        config.putString("unrelated_config", "keep")
        creds.putString("unrelated_cred", "keep")
        val store = WebDavSyncStore(config, creds)

        assertFalse(store.isConfigured())
        store.saveConfig("https://dav.example.com", "dzhz-backup", "alice", samplePassword)
        store.recordUpload(sizeBytes = 128L, etag = "e1", nowMs = 1000L)
        store.recordDownload(nowMs = 2000L)
        assertTrue(store.isConfigured())

        store.clear()

        assertFalse(store.isConfigured())
        assertEquals("keep", config.getString("unrelated_config"))
        assertEquals("keep", creds.getString("unrelated_cred"))
        assertEquals(setOf("unrelated_config"), config.keys())
        assertEquals(setOf("unrelated_cred"), creds.keys())
    }
}
