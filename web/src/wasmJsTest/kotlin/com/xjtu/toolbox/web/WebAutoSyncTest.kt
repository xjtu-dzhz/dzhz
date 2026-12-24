package com.xjtu.toolbox.web

import com.xjtu.toolbox.archive.ArchiveCodec
import com.xjtu.toolbox.archive.ArchiveRegistry
import com.xjtu.toolbox.archive.StoreValue
import com.xjtu.toolbox.platform.keyValueStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class WebAutoSyncTest {

    @Test
    fun `putKey with null timestamp removes stale written_at key`() {
        val mem = InMemoryKeyValueStore()
        val target = WebArchiveImportTarget(storeOf = { mem })
        val key = "dark_mode"
        val atKey = key + ArchiveCodec.WRITTEN_AT_SUFFIX

        target.putKey("app_settings", key, StoreValue.S("dark"), at = 1_760_000_000_000L)
        assertEquals("1760000000000", mem.getString(atKey))

        target.putKey("app_settings", key, StoreValue.S("light"), at = null)
        assertEquals("light", mem.getString(key))
        assertNull(mem.getString(atKey), "at == null 时必须移除旧的 #written_at")
    }

    @Test
    fun `ServeRemoteBackupHost parses config without leaking password to localStorage`() = runTest {
        val credLs = keyValueStore(ArchiveRegistry.WEBDAV_CREDENTIALS_STORE)
        val syncLs = keyValueStore(ArchiveRegistry.WEBDAV_SYNC_STORE)
        credLs.clear()
        syncLs.clear()
        try {
            val responseBody = """
                {
                  "code": 0,
                  "data": {
                    "serverUrl": "https://dav.example.com/dav",
                    "remoteDir": "dzhz-backup",
                    "username": "alice",
                    "hasPassword": true,
                    "lastUploadAtMs": 1760000000000,
                    "lastUploadSizeBytes": 4096,
                    "lastDownloadAtMs": 0,
                    "lastEtag": "\"e1\"",
                    "autoSync": {
                      "enabled": true,
                      "intervalMinutes": 30,
                      "syncSessions": true,
                      "syncMedia": false,
                      "syncProfile": true,
                      "pausedAuth": false,
                      "lastAtMs": 1760000000000,
                      "lastRev": 5,
                      "lastStatus": "synced",
                      "pendingConfirmReason": "",
                      "tested": true,
                      "canUndo": true
                    }
                  },
                  "message": null
                }
            """.trimIndent()
            val mockClient = HttpClient(
                MockEngine {
                    respond(
                        content = responseBody,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                },
            )
            val host = createServeRemoteBackupHost(mockClient, baseUrl = "")
            assertTrue(host.persistCredentialsSupported)
            assertEquals(SERVE_SYNC_NOTICE, host.platformNotice)

            val cfg = host.refreshConfig().getOrThrow()
            assertEquals("https://dav.example.com/dav", cfg.serverUrl)
            assertEquals("alice", cfg.username)
            assertTrue(cfg.hasPassword)
            assertTrue(host.hasSavedPassword)
            assertTrue(cfg.autoSync.enabled)
            assertEquals(30, cfg.autoSync.intervalMinutes)
            assertFalse(cfg.autoSync.syncMedia)
            assertTrue(cfg.autoSync.tested)
            assertTrue(cfg.autoSync.canUndo)

            assertEquals("", host.store.load().password, "内存凭据仓不得缓存服务端密码")
            assertNull(credLs.getString("password"), "密码绝不能写入 localStorage")
            assertNull(syncLs.getString("server_url"), "serve 代理配置不应污染 localStorage")
        } finally {
            credLs.clear()
            syncLs.clear()
        }
    }
}
