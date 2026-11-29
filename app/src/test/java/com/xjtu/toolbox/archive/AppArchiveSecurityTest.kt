package com.xjtu.toolbox.archive

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Android 存档导入路径边界校验与 zip 解压上限单测（Issue #594）。 */
class AppArchiveSecurityTest {

    private lateinit var sandbox: File
    private lateinit var filesRoot: File
    private lateinit var cacheRoot: File

    private val noopRoom = object : RoomRowWriter {
        override fun read(relPath: String): String? = null
        override fun write(relPath: String, content: String) = Unit
    }

    @Before
    fun setUp() {
        sandbox = Files.createTempDirectory("xjtu-app-archive-sec").toFile()
        filesRoot = File(sandbox, "files").apply { mkdirs() }
        cacheRoot = File(sandbox, "cache").apply { mkdirs() }
    }

    @After
    fun tearDown() {
        sandbox.deleteRecursively()
    }

    private inline fun <reified T : Throwable> assertFailsWith(
        message: String? = null,
        crossinline block: () -> Unit,
    ) {
        if (message == null) {
            assertThrows(T::class.java) { block() }
        } else {
            assertThrows(message, T::class.java) { block() }
        }
    }

    @Test
    fun `AndroidArchiveFileWriter 拒绝路径穿越写入与删除，绝不触碰目标目录外文件`() {
        val writer = AndroidArchiveFileWriter(filesRoot, cacheRoot, noopRoom)
        val outside = File(sandbox, "outside.txt").apply { writeText("keep") }

        val badRelPaths = listOf(
            "agent_sessions/../../outside.txt",
            "agent_sessions/../outside.txt",
            "agent_sessions/./index.json",
            "agent_sessions/..\\..\\outside.txt",
            "agent_sessions//outside.txt",
            "agent_sessions/index.json\u0000",
            "schedule/../../outside.txt",
            "schedule/..\\outside.txt",
        )
        badRelPaths.forEach { rel ->
            assertFailsWith<IllegalArgumentException>("应拒绝写入：$rel") {
                writer.write("_123", rel, "pwned")
            }
            assertFalse("应拒绝删除：$rel", writer.delete("_123", rel))
            assertNull("应拒绝读取：$rel", writer.read("_123", rel))
        }

        // 非法 suffix 同样被拒绝
        listOf("../evil", "..", ".", "a\\b", "a/b", "bad\u0000").forEach { badSuffix ->
            assertFailsWith<IllegalArgumentException>("应拒绝非法 suffix 写入：$badSuffix") {
                writer.write(badSuffix, "agent_sessions/index.json", "pwned")
            }
            assertFalse(writer.delete(badSuffix, "agent_sessions/index.json"))
            assertNull(writer.read(badSuffix, "agent_sessions/index.json"))
        }

        assertTrue(outside.exists())
        assertEquals("keep", outside.readText())
    }

    @Test
    fun `AppArchiveHost writeToDirectory 拒绝越界相对路径`() {
        val exportDir = File(sandbox, "export")
        val outside = File(sandbox, "escaped.txt")
        assertFailsWith<IllegalArgumentException> {
            AppArchiveHost.writeToDirectory(mapOf("../escaped.txt" to "pwned"), exportDir)
        }
        assertFalse(outside.exists())
    }

    @Test
    fun `AppArchiveUx unzipArchive 强制条目数上限、总字节上限与合法路径校验`() {
        // 正常 zip 往返
        val normal = mapOf("manifest.json" to "{}", "global/stores/app.json" to "{}")
        assertEquals(normal, AppArchiveUx.unzipArchive(AppArchiveUx.zipArchive(normal)))

        // 条目数超限
        val many = (1..10).associate { "global/files/agent_sessions/f$it.json" to "{}" }
        assertFailsWith<IllegalArgumentException> {
            AppArchiveUx.unzipArchive(AppArchiveUx.zipArchive(many), maxEntries = 5)
        }

        // 高压缩比 zip bomb 触发总字节上限
        val bombZip = buildCompressedZip("global/files/agent_sessions/bomb.json", ByteArray(512 * 1024))
        assertFailsWith<IllegalArgumentException> {
            AppArchiveUx.unzipArchive(bombZip, maxTotalBytes = 64 * 1024)
        }

        // 含路径穿越的 zip 条目被拒绝
        val traversalZip = buildCompressedZip("../evil.txt", "pwned".toByteArray())
        assertFailsWith<IllegalArgumentException> {
            AppArchiveUx.unzipArchive(traversalZip)
        }
    }

    private fun buildCompressedZip(entryName: String, payload: ByteArray): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { zos ->
            zos.setLevel(Deflater.BEST_COMPRESSION)
            zos.putNextEntry(ZipEntry(entryName))
            zos.write(payload)
            zos.closeEntry()
        }
        return bos.toByteArray()
    }
}
