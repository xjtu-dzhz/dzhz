package com.xjtu.toolbox.platform

import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** `keyValueStore(name)` 的 jvm actual 真落盘的守卫。 */
class KeyValueStoreJvmTest {

    private fun withTempRoot(block: (File) -> Unit) {
        val root = Files.createTempDirectory("xjtu-kv-root").toFile()
        keyValueStoreRootOverride = root
        try {
            block(root)
        } finally {
            keyValueStoreRootOverride = null
        }
    }

    @Test
    fun `第二实例从磁盘读回：写进去之后新开一份能读到同一个值`() = withTempRoot { root ->
        val name = "second_instance_roundtrip"
        val first = keyValueStore(name)
        first.putString("k", "v1")
        first.putInt("i", 42)
        first.putBoolean("b", true)
        first.putStringSet("s", setOf("a", "b"))

        val second = newJvmFileKeyValueStore(name)
        assertEquals("v1", second.getString("k"))
        assertEquals(42, second.getInt("i", -1))
        assertEquals(true, second.getBoolean("b", false))
        assertEquals(setOf("a", "b"), second.getStringSet("s"))
    }

    @Test
    fun `落盘文件确实存在且权限是 0600`() = withTempRoot { root ->
        val name = "permission_check"
        keyValueStore(name).putString("k", "v")

        val file = File(root, "$name.properties")
        assertTrue(file.exists(), "应当真的在临时根里写出 $name.properties")
        // 0600 只在能读到权限时断言：Windows 上 setPosixFilePermissions 抛 UnsupportedOperationException。
        if (Files.getFileStore(file.toPath()).supportsFileAttributeView("posix")) {
            assertEquals(
                setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
                Files.getPosixFilePermissions(file.toPath()),
            )
        }
    }

    @Test
    fun `keys 列出本 store 的键，clear 之后为空`() = withTempRoot {
        val store = keyValueStore("keys_listing")
        store.clear()
        store.putString("a", "1")
        store.putInt("b", 2)
        store.putBoolean("c", true)
        assertEquals(setOf("a", "b", "c"), store.keys())
        store.remove("b")
        assertEquals(setOf("a", "c"), store.keys())
        store.clear()
        assertTrue(store.keys().isEmpty(), "清空之后不该还能列出键")
    }

    @Test
    fun failedReplacementKeepsCommittedMemory() = withTempRoot { root ->
        val store = keyValueStore("failed_write")
        store.putString("k", "old")
        val file = File(root, "failed_write.properties")
        val backup = File(root, "backup")
        assertTrue(file.renameTo(backup))
        assertTrue(file.mkdir())
        File(file, "sentinel").writeText("keep")
        kotlin.test.assertFailsWith<java.io.IOException> { store.putString("k", "new") }
        assertEquals("old", store.getString("k"), "S2_UNCOMMITTED_MEMORY: failed write changed the memory snapshot")
        assertEquals("keep", File(file, "sentinel").readText())
        assertTrue(root.listFiles().orEmpty().none { it.name.endsWith(".tmp") })
        file.deleteRecursively()
        assertTrue(backup.renameTo(file))
        assertEquals("old", newJvmFileKeyValueStore("failed_write").getString("k"))
    }

    @Test
    fun disposableCacheDiscardsUnreadableDataWithoutLeavingACopy() = withTempRoot { root ->
        val file = File(root, "broken_exam_cache.properties")
        file.writeText("k=\\uZZZZ\n")

        val store = keyValueStore("broken_exam_cache", retainCorruptCopy = false)
        assertTrue(store.keys().isEmpty())
        assertTrue(root.listFiles().orEmpty().isEmpty())
        store.putStringDurably("k", "fresh")
        assertEquals("fresh", newJvmFileKeyValueStore("broken_exam_cache").getString("k"))
    }

    @Test
    fun unreadableFileIsKeptAsideInsteadOfCrashing() = withTempRoot { root ->
        val file = File(root, "broken.properties")
        file.writeText("k=\\uZZZZ\n")
        val store = newJvmFileKeyValueStore("broken")
        assertEquals(null, store.getString("k"))
        assertEquals("k=\\uZZZZ\n", File(root, "broken.properties.corrupt").readText())
        store.putString("k", "fresh")
        assertEquals("fresh", newJvmFileKeyValueStore("broken").getString("k"))
    }

    @Test
    fun putWithWrittenAtAndRemoveKeepValueAndTimestampConsistent() = withTempRoot { root ->
        val name = "atomic_written_at"
        val store = keyValueStore(name) as WrittenAtKeyValueStore
        val atKey = "theme$WRITTEN_AT_SUFFIX"
        val file = File(root, "$name.properties")

        store.putWithWrittenAt("theme", "dark", 123_456L)
        val afterImport = newJvmFileKeyValueStore(name)
        assertEquals("dark", afterImport.getString("theme"))
        assertEquals("123456", java.util.Properties().apply {
            file.inputStream().use { load(it) }
        }.getProperty(atKey))

        store.putWithWrittenAt("theme", "light", null)
        val propsNullAt = java.util.Properties().apply { file.inputStream().use { load(it) } }
        assertEquals("light", propsNullAt.getProperty("theme"))
        assertEquals(null, propsNullAt.getProperty(atKey))

        store.putWithWrittenAt("theme", "system", 999L)
        store.removeWithWrittenAt("theme")
        val propsRemoved = java.util.Properties().apply { file.inputStream().use { load(it) } }
        assertEquals(null, propsRemoved.getProperty("theme"))
        assertEquals(null, propsRemoved.getProperty(atKey))
    }

    @Test
    fun concurrentPutWithWrittenAtNeverLeavesMismatchedTimestamp() = withTempRoot { root ->
        val name = "atomic_written_at_race"
        val store = keyValueStore(name) as WrittenAtKeyValueStore
        val file = File(root, "$name.properties")
        val atKey = "k$WRITTEN_AT_SUFFIX"
        val iterations = 150
        val errors = java.util.concurrent.CopyOnWriteArrayList<String>()

        val t1 = Thread {
            repeat(iterations) { i ->
                val ts = 10_000L + i
                store.putWithWrittenAt("k", "a-$ts", ts)
            }
        }
        val t2 = Thread {
            repeat(iterations) { i ->
                val ts = 20_000L + i
                store.putWithWrittenAt("k", "b-$ts", ts)
            }
        }
        val reader = Thread {
            repeat(iterations * 2) {
                if (!file.exists()) return@repeat
                val props = java.util.Properties()
                runCatching { file.inputStream().use { props.load(it) } }.onFailure { return@repeat }
                val value = props.getProperty("k") ?: return@repeat
                val ts = props.getProperty(atKey)
                val expectedTs = value.substringAfter('-')
                if (ts != expectedTs) {
                    errors += "value=$value ts=$ts"
                }
            }
        }
        t1.start(); t2.start(); reader.start()
        t1.join(); t2.join(); reader.join()
        assertTrue(errors.isEmpty(), "Observed mismatched value/timestamp pairs: $errors")
    }
}
