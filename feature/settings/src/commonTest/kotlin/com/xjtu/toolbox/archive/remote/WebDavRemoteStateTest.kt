package com.xjtu.toolbox.archive.remote

import com.xjtu.toolbox.core.net.webdav.RemoteBackupMeta
import com.xjtu.toolbox.core.net.webdav.WebDavConfig
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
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

    private class MetaChannel(private val meta: Result<RemoteBackupMeta>) : RemoteBackupChannel {
        override val id = "fake"
        override val displayName = "fake"
        override suspend fun testConnection() = meta
        override suspend fun fetchMetadata() = meta
        override suspend fun uploadArchive(zipBytes: ByteArray): Result<RemoteBackupMeta> = error("检查阶段不该上传")
        override suspend fun downloadArchive(): Result<ByteArray> = error("检查阶段不该下载")
    }

    @Test
    fun `checkBeforeUpload asks only when remote backup exists`() = runTest {
        val config = WebDavConfig(serverUrl = "https://dav.example.com")
        val none = RemoteBackupMeta(exists = false, fileName = "a.zip")
        assertEquals(UploadCheck.Clear, checkBeforeUpload(MetaChannel(Result.success(none)), config))
        assertIs<UploadCheck.Exists>(checkBeforeUpload(MetaChannel(Result.success(none.copy(exists = true))), config))
        // 没查清就不上传，不能当成云端是空的
        val failed = checkBeforeUpload(MetaChannel(Result.failure(IllegalStateException("超时"))), config)
        assertEquals("上传未完成：超时", assertIs<UploadCheck.Failed>(failed).status.message)
    }

    @Test
    fun `overwriteSummary shows campus time and size when known`() {
        val meta = RemoteBackupMeta(
            exists = true,
            fileName = "a.zip",
            sizeBytes = 2048,
            lastModified = "Wed, 21 Oct 2026 07:28:00 GMT",
        )
        val text = overwriteSummary(meta)
        assertTrue("更新于 2026-10-21 15:28，" in text, text)
        assertEquals(
            "云端已有备份，上传后将被本机存档替换，无法恢复。",
            overwriteSummary(meta.copy(sizeBytes = null, lastModified = "昨天")),
        )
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
}
