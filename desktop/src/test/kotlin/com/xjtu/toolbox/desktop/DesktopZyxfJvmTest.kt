package com.xjtu.toolbox.desktop

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 学辅资料在桌面的落盘：进下载目录、同名不覆盖、失败不留残缺文件。 */
class DesktopZyxfJvmTest {

    @Test
    fun `同名文件往后加序号，不覆盖已有的`() {
        val dir = Files.createTempDirectory("zyxf-saver").toFile()
        val saver = DesktopZyxfSaver { dir }
        val first = assertNotNull(saver.save("高数.pdf", "application/pdf") { it.write(byteArrayOf(1, 2, 3)); 3L })
        val second = assertNotNull(saver.save("高数.pdf", "application/pdf") { it.write(byteArrayOf(9)); 1L })
        assertEquals("高数.pdf", java.io.File(first).name)
        assertEquals("高数 (1).pdf", java.io.File(second).name)
        assertEquals(3, java.io.File(first).length())
        assertEquals(listOf("高数 (1).pdf", "高数.pdf"), dir.list()!!.sorted())
    }

    @Test
    fun `写到一半出错不留文件，返回 null`() {
        val dir = Files.createTempDirectory("zyxf-saver-fail").toFile()
        val saver = DesktopZyxfSaver { dir }
        val saved = saver.save("坏的.pdf", "application/pdf") { it.write(1); error("断网") }
        assertNull(saved)
        assertTrue(dir.list()!!.isEmpty(), "残留：${dir.list()!!.toList()}")
    }

    @Test
    fun `没有扩展名与带路径的名字也能落`() {
        val dir = Files.createTempDirectory("zyxf-name").toFile()
        assertEquals("README", uniqueFile(dir, "README").name)
        assertEquals("a.txt", uniqueFile(dir, "../../a.txt").name, "只取最后一段，不让文件写到别处")
    }
}
