package com.xjtu.toolbox.archive

import com.xjtu.toolbox.archive.sync.SyncZipCodec
import com.xjtu.toolbox.platform.BoundedZip
import com.xjtu.toolbox.settings.l10n.SettingsStrings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 存档和同步用的压缩包。写的时候不压缩、时间固定，同一份数据写两次字节一样；读的时候限制条目数和解压总大小，
 * 拒绝越出目录的路径。规则与安卓、桌面、服务端的 `ArchiveIo` 一致。
 */
object ArchiveZip {
    const val MAX_ENTRIES = 2_000
    const val MAX_TOTAL_BYTES = 64L * 1024 * 1024

    /** 只有文字的小存档的上限。 */
    const val MAX_TEXT_BYTES = 2 * 1024 * 1024

    private val crcTable = IntArray(256) { seed ->
        var value = seed
        repeat(8) { value = (value ushr 1) xor (if (value and 1 == 1) 0xedb88320.toInt() else 0) }
        value
    }

    private class Entry(val name: ByteArray, val data: ByteArray) {
        val crc = data.fold(-1) { crc, b -> (crc ushr 8) xor crcTable[(crc xor b.toInt()) and 255] }.inv()
        var offset = 0
    }

    fun encode(files: Map<String, ByteArray>): ByteArray {
        require(files.size <= 0xFFFF) { SettingsStrings.current.archiveZipTooLarge }
        val entries = files.map { (path, data) ->
            require(ArchivePaths.isSafeRelativePath(path)) { SettingsStrings.current.zipIllegalPath }
            val name = path.encodeToByteArray(throwOnInvalidSequence = true)
            require(name.size <= 0xFFFF) { SettingsStrings.current.zipIllegalPath }
            Entry(name, data)
        }
        val total = 22L + entries.sumOf { 30L + 46 + 2L * it.name.size + it.data.size }
        require(total <= Int.MAX_VALUE) { SettingsStrings.current.archiveZipTooLarge }
        val bytes = ByteArray(total.toInt())
        var pos = 0
        fun short(n: Int) {
            bytes[pos++] = n.toByte()
            bytes[pos++] = (n ushr 8).toByte()
        }
        fun int(n: Int) { short(n); short(n ushr 16) }
        fun copy(value: ByteArray) { value.copyInto(bytes, pos); pos += value.size }
        fun header(e: Entry) {
            short(20); short(0x800); short(0) // ZIP 2.0, UTF-8, stored
            short(0); short(33) // DOS 1980-01-01
            int(e.crc); int(e.data.size); int(e.data.size)
            short(e.name.size); short(0)
        }
        for (e in entries) {
            e.offset = pos
            int(0x04034b50); header(e); copy(e.name); copy(e.data)
        }
        val start = pos
        for (e in entries) {
            int(0x02014b50); short(20); header(e)
            short(0); short(0); short(0); int(0); int(e.offset); copy(e.name)
        }
        val size = pos - start
        int(0x06054b50); short(0); short(0); short(entries.size); short(entries.size)
        int(size); int(start); short(0)
        check(pos == bytes.size)
        return bytes
    }

    fun encodeText(files: Map<String, String>): ByteArray {
        require(files.size in 1..MAX_ENTRIES)
        var remaining = MAX_TEXT_BYTES
        return encode(files.mapValues { (path, text) ->
            require(path.length <= 1024 && text.length <= remaining)
            text.encodeToByteArray(throwOnInvalidSequence = true).also {
                remaining -= it.size
                require(remaining >= 0)
            }
        })
    }

    /** 解不开、超限、路径不对都抛 [IllegalArgumentException]，消息可以直接给用户看。[codec] 是各端系统自带的解压。 */
    fun decode(bytes: ByteArray, codec: BoundedZip.Codec): Map<String, ByteArray> {
        val strings = SettingsStrings.current
        val zip = intact { BoundedZip(bytes, MAX_ENTRIES, MAX_TOTAL_BYTES, codec) }
        var total = 0L
        val out = linkedMapOf<String, ByteArray>()
        for (name in zip.names) {
            require(ArchivePaths.isSafeRelativePath(name.removeSuffix("/"))) { strings.zipIllegalPath }
            val size = zip.size(name)
            total += size
            require(total <= MAX_TOTAL_BYTES) { strings.sharedArchiveImportExtractedArchiveExceedsSizeLimit }
            // 后两种是在电脑上重新打过包时带进来的
            if (name.endsWith('/') || name.startsWith("__MACOSX/") || name.endsWith(".DS_Store")) continue
            val content = ByteArray(size)
            var offset = 0
            intact {
                zip.read(name) { chunk, count ->
                    chunk.copyInto(content, offset, 0, count)
                    offset += count
                }
            }
            out[name] = content
        }
        return out
    }

    private inline fun <T> intact(read: () -> T): T = try {
        read()
    } catch (broken: IllegalArgumentException) {
        throw IllegalArgumentException(SettingsStrings.current.archiveZipCorrupted, broken)
    }
}

/** 同步引擎用的压缩包读写，给没有 `java.util.zip` 的端。 */
class ArchiveZipSyncCodec(private val codec: BoundedZip.Codec) : SyncZipCodec {
    override fun encode(entries: Map<String, ByteArray>): ByteArray = ArchiveZip.encode(entries)

    override suspend fun decode(bytes: ByteArray): Map<String, ByteArray> =
        withContext(Dispatchers.Default) { ArchiveZip.decode(bytes, codec) }
}
