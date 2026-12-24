package com.xjtu.toolbox.web

import com.xjtu.toolbox.archive.ArchiveRegistry
import com.xjtu.toolbox.platform.BoundedZip
import com.xjtu.toolbox.platform.base64UrlEncode
import com.xjtu.toolbox.platform.keyValueStore
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 网页端 WebDAV 纯 Kotlin ZIP32 编码、内存凭据与默认导出排除单测。 */
class WebRemoteBackupTest {

    @Test
    fun `zipBytes 确定性输出并可通过 BoundedZip CRC32 校验`() {
        val entries = linkedMapOf(
            "manifest.json" to """{"format":"xjtu-toolbox-archive","version":1}""".encodeToByteArray(),
            "global/stores/app_settings.json" to """{"dark":"1"}""".encodeToByteArray(),
            "bin/sample.bin" to byteArrayOf(0x00, 0x01, 0x7F, 0x80.toByte(), 0xFF.toByte()),
        )
        val first = WebArchiveIo.zipBytes(entries)
        val second = WebArchiveIo.zipBytes(entries)
        assertContentEquals(first, second, "固定 mtime=0 的 STORE ZIP 应字节确定")

        val zip = BoundedZip(first, maxEntries = 10, maxEntryBytes = 4096, codec = CrcOnlyCodec)
        assertEquals(entries.keys.toList(), zip.names)
        entries.forEach { (name, expected) ->
            val buf = ByteArray(zip.size(name))
            var pos = 0
            zip.read(name) { chunk, count ->
                chunk.copyInto(buf, pos, 0, count)
                pos += count
            }
            assertContentEquals(expected, buf, "条目内容应逐字节一致：$name")
        }
    }

    @Test
    fun `zipBytes 与 decodeUnzipPayload 拒绝路径穿越`() {
        listOf("../evil.txt", "/abs.txt", "a\\b.txt", "bad\u0000name").forEach { bad ->
            assertFailsWith<IllegalArgumentException> {
                WebArchiveIo.zipBytes(mapOf(bad to byteArrayOf(1)))
            }
            val escaped = bad.replace("\\", "\\\\").replace("\u0000", "\\u0000")
            val payload = """{"entries":{"$escaped":"AQ"}}"""
            assertTrue(WebArchiveIo.decodeUnzipPayload(payload).isFailure, "应拒绝非法条目：$bad")
        }
        val okPayload = """{"entries":{"ok.txt":"${base64UrlEncode("hi".encodeToByteArray())}"}}"""
        val decoded = WebArchiveIo.decodeUnzipPayload(okPayload).getOrThrow()
        assertContentEquals("hi".encodeToByteArray(), decoded.getValue("ok.txt"))
    }

    @Test
    fun `网页端远端宿主凭据仅存内存且不持久化到 localStorage`() {
        val credLs = keyValueStore(ArchiveRegistry.WEBDAV_CREDENTIALS_STORE)
        val syncLs = keyValueStore(ArchiveRegistry.WEBDAV_SYNC_STORE)
        credLs.clear()
        syncLs.clear()
        try {
            val memCred = InMemoryKeyValueStore()
            val host = WebArchiveHost.createWebRemoteBackupHost(configStore = syncLs, credentialStore = memCred)
            assertFalse(host.persistCredentialsSupported)
            val notice = host.platformNotice.orEmpty()
            assertTrue("CORS" in notice && "HTTPS" in notice && "Mixed Content" in notice && "serve" in notice)

            memCred.putString("password", "fake-web-dav-pass-1111")
            assertEquals("fake-web-dav-pass-1111", memCred.getString("password"))
            assertNull(credLs.getString("password"), "密码绝不能写入 localStorage")

            val zip = WebArchiveHost.exportArchiveZipBytes(now = { 1_760_000_000_000L })
            val parsed = BoundedZip(zip, maxEntries = 200, maxEntryBytes = 1024 * 1024, codec = CrcOnlyCodec)
            assertTrue(parsed.names.none { ArchiveRegistry.WEBDAV_CREDENTIALS_STORE in it })
            assertTrue(parsed.names.none { ArchiveRegistry.WEBDAV_SYNC_STORE in it })
        } finally {
            credLs.clear()
            syncLs.clear()
        }
    }

    private object CrcOnlyCodec : BoundedZip.Codec {
        private val table = UIntArray(256) { i ->
            var c = i.toUInt()
            repeat(8) { c = if (c and 1u != 0u) 0xEDB88320u xor (c shr 1) else c shr 1 }
            c
        }

        override fun inflateRaw(input: ByteArray, offset: Int, length: Int, emit: (ByteArray, Int) -> Unit) {
            error("STORE ZIP 不应调用 inflateRaw")
        }

        override fun crc32(previous: UInt, chunk: ByteArray, count: Int): UInt {
            var c = previous xor 0xFFFFFFFFu
            for (i in 0 until count) {
                val idx = ((c xor chunk[i].toUInt()) and 0xFFu).toInt()
                c = table[idx] xor (c shr 8)
            }
            return c xor 0xFFFFFFFFu
        }
    }
}
