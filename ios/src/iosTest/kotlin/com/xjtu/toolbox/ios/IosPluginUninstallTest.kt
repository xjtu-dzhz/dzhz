package com.xjtu.toolbox.ios

import com.xjtu.toolbox.plugin.PluginArchiveStore
import com.xjtu.toolbox.plugin.PluginFiles
import com.xjtu.toolbox.plugin.PluginManifest
import com.xjtu.toolbox.plugin.PluginRecord
import com.xjtu.toolbox.plugin.PluginRegistryFile
import com.xjtu.toolbox.util.AppJson
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class IosPluginUninstallTest {
    private val id = "top.dzhz.demo"
    private val record = PluginRecord(
        id = id, versionCode = 1, versionName = "1", signerSha256 = "a".repeat(64),
        manifest = PluginManifest(id = id, name = "Demo", versionCode = 1, type = "web"),
    )
    private val files = object : PluginFiles {
        var failWrite = false
        val data = mutableMapOf(
            "registry.json" to AppJson.encodeToString(
                PluginRegistryFile.serializer(), PluginRegistryFile(listOf(record)),
            ).encodeToByteArray(),
            "$id-1.zip" to byteArrayOf(1),
        )

        override fun read(key: String, limit: Int) = data[key]
        override fun names() = data.keys.toList()
        override fun remove(key: String) { data.remove(key) }
        override fun replace(key: String, bytes: ByteArray) {
            if (key == "registry.json" && failWrite) error("disk full")
            data[key] = bytes
        }
    }

    private fun store() = PluginArchiveStore(files, 120, { error("unexpected inspection") }, { null })

    @Test
    fun failedRegistryWritePreservesInstallationAndDataUntilRetry() = runTest {
        val archive = store()
        archive.refresh()
        val lifecycle = IosPluginLifecycle()
        val data = mutableSetOf("consent", "storage", "pins")
        val before = data.toSet()
        var visible = archive.records.value
        suspend fun uninstall() = archive.uninstallIosPlugin(id, lifecycle, { visible = archive.records.value }) {
            data.clear()
        }

        files.failWrite = true
        assertFailsWith<IllegalStateException> { uninstall() }
        assertEquals(before, data)
        assertEquals(0L, lifecycle.activeEpoch(id))
        assertEquals(listOf(record), visible)
        assertEquals(listOf(record), store().also { it.refresh() }.records.value)
        assertTrue("$id-1.zip" in files.data)

        files.failWrite = false
        uninstall()
        assertTrue(data.isEmpty())
        assertNull(lifecycle.activeEpoch(id))
        assertTrue(visible.isEmpty())
        assertTrue("$id-1.zip" !in files.data)
    }

    @Test
    fun cleanupFailureStillPublishesCommittedRemoval() = runTest {
        val archive = store()
        archive.refresh()
        var visible = archive.records.value
        assertFailsWith<IllegalStateException> {
            archive.uninstallIosPlugin(id, IosPluginLifecycle(), { visible = archive.records.value }) {
                error("cleanup failed")
            }
        }
        assertTrue(visible.isEmpty())
    }
}
