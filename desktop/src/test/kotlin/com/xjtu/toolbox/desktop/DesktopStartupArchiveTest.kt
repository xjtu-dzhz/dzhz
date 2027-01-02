package com.xjtu.toolbox.desktop

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException

class DesktopStartupArchiveTest {
    private val root = Files.createTempDirectory("startup-archive").toFile()
    private val app = File(root, "app").apply { mkdirs() }
    private val jar = File(app, "a.jar").apply { writeText("one") }
    private val archive = File(app, "startup.jsa")
    private var runs = 0
    private var exit: Int? = 0
    private var quitting = false

    private fun refresh() = DesktopStartupArchive(app) { dir, _, output ->
        runs++
        if (quitting) throw CancellationException()
        // 失败时也留下半份，看会不会清掉
        File(dir, output).writeText("archive $runs")
        exit
    }.refresh()

    @AfterTest
    fun clean() { root.deleteRecursively() }

    @Test
    fun `没有类清单的包不生成`() {
        assertFalse(refresh())
        assertEquals(0, runs)
    }

    @Test
    fun `同一版只生成一次，换了 jar 再生成`() {
        File(app, "startup.classlist").writeText("A")
        assertTrue(refresh())
        assertFalse(refresh())
        assertEquals("archive 1", archive.readText())

        // 同名同大小、只有修改时间变了，JVM 也会拒绝旧归档
        jar.setLastModified(jar.lastModified() - 60_000)
        assertTrue(refresh())
        assertEquals("archive 2", archive.readText())
    }

    @Test
    fun `应用退出造成的中断不算失败`() {
        File(app, "startup.classlist").writeText("A")
        quitting = true
        repeat(5) { assertFailsWith<CancellationException> { refresh() } }
        quitting = false
        assertTrue(refresh())
    }

    @Test
    fun `归档被删掉后重新生成`() {
        File(app, "startup.classlist").writeText("A")
        refresh()
        archive.delete()
        assertTrue(refresh())
    }

    @Test
    fun `生成失败不留半份，三次之后换版本之前不再试`() {
        File(app, "startup.classlist").writeText("A")
        exit = 1
        repeat(5) { assertFalse(refresh()) }
        assertEquals(3, runs)
        assertFalse(archive.exists())
        assertFalse(File(app, "startup.jsa.tmp").exists())
        jar.writeText("two!")
        exit = 0
        assertTrue(refresh())
    }
}
