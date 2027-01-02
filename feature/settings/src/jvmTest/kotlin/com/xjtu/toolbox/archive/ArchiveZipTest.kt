package com.xjtu.toolbox.archive

import com.xjtu.toolbox.platform.BoundedZip
import com.xjtu.toolbox.settings.l10n.SettingsStrings
import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.Inflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ArchiveZipTest {
    private val codec = object : BoundedZip.Codec {
        override fun inflateRaw(input: ByteArray, offset: Int, length: Int, emit: (ByteArray, Int) -> Unit) {
            val inflater = Inflater(true).apply { setInput(input, offset, length) }
            val buffer = ByteArray(1024)
            while (!inflater.finished()) inflater.inflate(buffer).let { if (it > 0) emit(buffer, it) else check(inflater.finished()) }
            inflater.end()
        }
        override fun crc32(previous: UInt, chunk: ByteArray, count: Int): UInt {
            seen = if (previous == 0u) CRC32() else seen
            seen.update(chunk, 0, count)
            return seen.value.toUInt()
        }
        private var seen = CRC32()
    }

    private fun deflated(vararg names: String): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip ->
            for (name in names) {
                zip.putNextEntry(ZipEntry(name))
                if (!name.endsWith("/")) zip.write("内容 $name".encodeToByteArray())
                zip.closeEntry()
            }
        }
    }.toByteArray()

    private val files = mapOf("manifest.json" to "{}".encodeToByteArray(), "头像/a.jpg" to byteArrayOf(1, -2, 3), "空" to ByteArray(0))

    @Test fun whatIsWrittenCanBeReadByOthersAndWritesTheSameBytesEveryTime() {
        val zip = ArchiveZip.encode(files)
        assertContentEquals(zip, ArchiveZip.encode(files))
        val read = linkedMapOf<String, ByteArray>()
        ZipInputStream(zip.inputStream()).use { input ->
            while (true) read[(input.nextEntry ?: break).name] = input.readBytes()
        }
        assertEquals(files.keys, read.keys)
        for ((name, data) in files) assertContentEquals(data, read[name], name)
        val decoded = ArchiveZip.decode(zip, codec)
        for ((name, data) in files) assertContentEquals(data, decoded[name], name)
    }

    @Test fun repackedOnAComputerStillOpensWithoutTheExtraFiles() {
        val zip = deflated("global/", "global/a.json", "__MACOSX/._a.json", "global/.DS_Store")
        assertEquals(setOf("global/a.json"), ArchiveZip.decode(zip, codec).keys)
    }

    @Test fun damagedOrUnsafeArchivesAreRefusedWithAReadableReason() {
        val zip = ArchiveZip.encode(files)
        val damaged = zip.copyOf().also { it[30 + "manifest.json".length] = 'x'.code.toByte() }
        for (broken in listOf(ByteArray(0), zip.copyOf(zip.size - 4), damaged)) {
            val error = assertFailsWith<IllegalArgumentException> { ArchiveZip.decode(broken, codec) }
            assertEquals(SettingsStrings.current.archiveZipCorrupted, error.message)
        }
        val escape = assertFailsWith<IllegalArgumentException> { ArchiveZip.decode(deflated("../evil"), codec) }
        assertEquals(SettingsStrings.current.zipIllegalPath, escape.message)
        assertFailsWith<IllegalArgumentException> { ArchiveZip.encode(mapOf("../evil" to byteArrayOf(1))) }
    }
}
