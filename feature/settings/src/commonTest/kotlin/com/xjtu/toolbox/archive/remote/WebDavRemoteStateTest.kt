package com.xjtu.toolbox.archive.remote

import com.xjtu.toolbox.core.net.webdav.WebDavConfig
import kotlinx.coroutines.Job
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class WebDavRemoteStateTest {

    @Test
    fun `previewGuard cancels stale job and rejects stale token`() {
        val guard = PreviewGuard()
        val firstToken = guard.token
        val firstJob = Job()
        guard.mirrorJob = firstJob
        assertTrue(guard.isCurrent(firstToken))

        val secondToken = guard.advanceAndCancel()
        assertNotEquals(firstToken, secondToken)
        assertTrue(firstJob.isCancelled)
        assertFalse(guard.isCurrent(firstToken))
        assertTrue(guard.isCurrent(secondToken))

        val secondJob = Job()
        guard.mirrorJob = secondJob
        guard.clearJobIfCurrent(firstToken)
        assertSame(secondJob, guard.mirrorJob)

        guard.clearJobIfCurrent(secondToken)
        assertEquals(null, guard.mirrorJob)
        assertFalse(secondJob.isCancelled)
    }

    @Test
    fun `formatRemoteDirForInput maps root empty string to slash`() {
        assertEquals("/", formatRemoteDirForInput(""))
        assertEquals("dzhz-backup", formatRemoteDirForInput("dzhz-backup"))
        assertEquals("nested/dir", formatRemoteDirForInput("nested/dir"))
    }

    @Test
    fun `isSameDestination compares url dir and username only`() {
        val record = WebDavSyncRecord(
            serverUrl = "https://dav.example.com",
            remoteDir = "",
            username = "alice",
            password = "old",
        )
        val same = WebDavConfig(
            serverUrl = "https://dav.example.com",
            remoteDir = "",
            username = "alice",
            password = "new",
            fileName = "other.zip",
        )
        assertTrue(isSameDestination(record, same))
        assertFalse(isSameDestination(record, same.copy(serverUrl = "https://other.example.com")))
        assertFalse(isSameDestination(record, same.copy(remoteDir = "dzhz-backup")))
        assertFalse(isSameDestination(record, same.copy(username = "bob")))
    }

    @Test
    fun `formatRemoteMeta distinguishes auto-created backup dir`() {
        val missingRootDir = com.xjtu.toolbox.core.net.webdav.RemoteBackupMeta(
            exists = false,
            fileName = "dzhz-archive.zip",
            dirExists = false,
        )
        assertEquals("连接成功，主目录可用；首次上传时将自动创建备份目录", formatRemoteMeta(missingRootDir))
        assertEquals("连接成功，远端目录尚未存在备份文件", formatRemoteMeta(missingRootDir.copy(dirExists = true)))
    }

    @Test
    fun `previewBackupFileUrl resolves default subdir and explicit root`() {
        assertEquals(
            "https://dav.jianguoyun.com/dav/dzhz-backup/dzhz-archive.zip",
            previewBackupFileUrl("https://dav.jianguoyun.com/dav/", "").getOrThrow(),
        )
        assertEquals(
            "https://dav.jianguoyun.com/dav/dzhz-archive.zip",
            previewBackupFileUrl("https://dav.jianguoyun.com/dav", "/").getOrThrow(),
        )
        assertTrue(previewBackupFileUrl("https://dav.jianguoyun.com/dav", "../bad").isFailure)
    }

    @Test
    fun `serverUrlInputError only warns on http or invalid urls`() {
        assertNull(serverUrlInputError("", evaluateServerUrl("")))
        assertNull(serverUrlInputError("https://dav.example.com/dav", evaluateServerUrl("https://dav.example.com/dav")))

        val publicHttp = serverUrlInputError("http://dav.example.com/dav", evaluateServerUrl("http://dav.example.com/dav"))
        assertTrue(publicHttp != null && "HTTPS" in publicHttp)

        val localHttp = serverUrlInputError("http://192.168.1.2/dav", evaluateServerUrl("http://192.168.1.2/dav"))
        assertTrue(localHttp != null && "局域网" in localHttp)

        val upperHttp = serverUrlInputError("HTTP://", evaluateServerUrl("HTTP://"))
        assertTrue(upperHttp != null && "HTTPS" in upperHttp)

        val malformed = serverUrlInputError("dav.example.com", evaluateServerUrl("dav.example.com"))
        assertTrue(malformed != null && "地址格式不正确" in malformed)
    }

    @Test
    fun `remoteDirInputError and displayRemoteDir handle empty root and traversal`() {
        assertNull(remoteDirInputError(""))
        assertNull(remoteDirInputError("/"))
        assertNull(remoteDirInputError("dzhz-backup"))
        assertTrue(remoteDirInputError("../bad") != null)

        assertEquals("/", displayRemoteDir(""))
        assertEquals("/", displayRemoteDir(" / "))
        assertEquals("dzhz-backup", displayRemoteDir("dzhz-backup"))
        assertEquals("nested/dir", displayRemoteDir("/nested/dir/"))
    }

    @Test
    fun `resolveWebDavScreenMode covers unconfigured configured and editing`() {
        assertEquals(WebDavScreenMode.UNCONFIGURED, resolveWebDavScreenMode(isConfigured = false, editingConfig = false))
        assertEquals(WebDavScreenMode.UNCONFIGURED, resolveWebDavScreenMode(isConfigured = false, editingConfig = true))
        assertEquals(WebDavScreenMode.CONFIGURED, resolveWebDavScreenMode(isConfigured = true, editingConfig = false))
        assertEquals(WebDavScreenMode.EDITING, resolveWebDavScreenMode(isConfigured = true, editingConfig = true))
    }
}
