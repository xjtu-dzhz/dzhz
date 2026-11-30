package com.xjtu.toolbox.desktop

import com.xjtu.toolbox.archive.ArchiveStoreBackend
import com.xjtu.toolbox.archive.StoreSnapshot
import com.xjtu.toolbox.desktop.archive.DesktopArchiveImportTarget
import com.xjtu.toolbox.desktop.archive.DesktopArchiveIo
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 桌面端存档导入路径边界校验与 zip 解压上限单测（Issue #594）。 */
class DesktopArchiveSecurityJvmTest {

    private lateinit var sandbox: File
    private lateinit var dataRoot: File

    private val emptyStoreBackend = object : ArchiveStoreBackend {
        override fun storeNames(): List<String> = emptyList()
        override fun readStore(rawName: String): StoreSnapshot? = null
    }

    @BeforeTest
    fun setUp() {
        sandbox = Files.createTempDirectory("xjtu-desktop-archive-sec").toFile()
        dataRoot = File(sandbox, "data").apply { mkdirs() }
    }

    @AfterTest
    fun tearDown() {
        sandbox.deleteRecursively()
    }

    @Test
    fun `DesktopArchiveImportTarget putFile 与 removeFile 拒绝路径穿越与非法 suffix`() {
        val target = DesktopArchiveImportTarget(
            storeBackend = emptyStoreBackend,
            files = null,
            dataRoot = dataRoot,
        )
        val outside = File(sandbox, "outside.txt").apply { writeText("keep") }

        val badRelPaths = listOf(
            "agent_sessions/../../outside.txt",
            "agent_sessions/../outside.txt",
            "agent_sessions/./index.json",
            "agent_sessions/..\\..\\outside.txt",
            "agent_sessions/index.json\u0000",
        )
        badRelPaths.forEach { rel ->
            assertFailsWith<IllegalArgumentException>("应拒绝写入：$rel") {
                target.putFile("_123", rel, "pwned")
            }
            assertFalse(target.removeFile("_123", rel), "应拒绝删除：$rel")
        }

        listOf("../evil", "..", ".", "a\\b", "a/b", "bad\u0000").forEach { badSuffix ->
            assertFailsWith<IllegalArgumentException>("应拒绝非法 suffix 写入：$badSuffix") {
                target.putFile(badSuffix, "agent_sessions/index.json", "pwned")
            }
            assertFalse(target.removeFile(badSuffix, "agent_sessions/index.json"))
        }

        // 合法路径仍能正常写入与删除
        target.putFile("_123", "agent_sessions/index.json", "[]")
        val okFile = File(dataRoot, "agent_sessions_123/index.json")
        assertTrue(okFile.isFile)
        assertTrue(target.removeFile("_123", "agent_sessions/index.json"))
        assertFalse(okFile.exists())

        // 目录外文件完好无损
        assertTrue(outside.exists())
        assertEquals("keep", outside.readText())
    }

    @Test
    fun `DesktopArchiveIo writeDirectory 与 dataRootTarget 拒绝越界路径`() {
        val archiveDir = File(sandbox, "archive")
        val escaped = File(sandbox, "escaped.txt")
        listOf("../escaped.txt", "./a.json", "a\\b.json", "/abs.json", "a\u0000b.json").forEach { badRel ->
            assertFailsWith<IllegalArgumentException>("应拒绝写目录：$badRel") {
                DesktopArchiveIo.writeDirectory(mapOf(badRel to "pwned"), archiveDir)
            }
        }
        assertFalse(escaped.exists())

        assertNull(DesktopArchiveIo.dataRootTarget(dataRoot, "accounts/../stores/evil.json"))
        assertNull(DesktopArchiveIo.dataRootTarget(dataRoot, "global/stores/..json"))
        assertNull(DesktopArchiveIo.dataRootTarget(dataRoot, "/global/stores/app_settings.json"))
    }

    @Test
    fun `DesktopArchiveIo unzip 强制条目数上限、总字节上限与合法路径校验`() {
        // 正常 zip 往返
        val normal = mapOf("manifest.json" to "{}", "global/stores/app.json" to "{}")
        assertEquals(normal, DesktopArchiveIo.unzip(DesktopArchiveIo.zip(normal)))

        // 条目数上限
        val many = (1..10).associate { "global/files/agent_sessions/f$it.json" to "{}" }
        assertFailsWith<IllegalArgumentException> {
            DesktopArchiveIo.unzip(DesktopArchiveIo.zip(many), maxEntries = 5)
        }

        // 高压缩比 zip bomb 触发总字节上限
        val bombZip = buildCompressedZip("global/files/agent_sessions/bomb.json", ByteArray(512 * 1024))
        assertFailsWith<IllegalArgumentException> {
            DesktopArchiveIo.unzip(bombZip, maxTotalBytes = 64 * 1024)
        }

        // 含路径穿越的 zip 条目被拒绝
        val traversalZip = buildCompressedZip("../../evil.txt", "pwned".toByteArray())
        assertFailsWith<IllegalArgumentException> {
            DesktopArchiveIo.unzip(traversalZip)
        }

        // 正常空目录项跳过不影响同包文件
        val withEmptyDir = buildMultiEntryZip(listOf("global/" to ByteArray(0), "manifest.json" to "{}".toByteArray()))
        assertEquals(mapOf("manifest.json" to "{}"), DesktopArchiveIo.unzip(withEmptyDir))

        // 空目录项也计入 maxEntries，超限拒绝
        val manyDirs = buildMultiEntryZip((1..6).map { "dir$it/" to ByteArray(0) })
        assertFailsWith<IllegalArgumentException> {
            DesktopArchiveIo.unzip(manyDirs, maxEntries = 5)
        }

        // 携带超限压缩数据的恶意目录条目触发总字节上限
        val dirBombZip = buildCompressedZip("payload/", ByteArray(512 * 1024))
        assertFailsWith<IllegalArgumentException> {
            DesktopArchiveIo.unzip(dirBombZip, maxTotalBytes = 64 * 1024)
        }
    }

    private fun buildCompressedZip(entryName: String, payload: ByteArray): ByteArray =
        buildMultiEntryZip(listOf(entryName to payload))

    private fun buildMultiEntryZip(entries: List<Pair<String, ByteArray>>): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { zos ->
            zos.setLevel(Deflater.BEST_COMPRESSION)
            entries.forEach { (entryName, payload) ->
                zos.putNextEntry(ZipEntry(entryName))
                if (payload.isNotEmpty()) zos.write(payload)
                zos.closeEntry()
            }
        }
        return bos.toByteArray()
    }
}
