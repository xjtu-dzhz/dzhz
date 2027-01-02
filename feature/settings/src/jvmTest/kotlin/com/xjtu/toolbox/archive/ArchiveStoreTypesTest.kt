package com.xjtu.toolbox.archive

import com.xjtu.toolbox.archive.ArchiveRegistry.DeviceFormFactor
import com.xjtu.toolbox.archive.sync.MergeConfig
import com.xjtu.toolbox.archive.sync.MergeOutcome
import com.xjtu.toolbox.archive.sync.SyncBundle
import com.xjtu.toolbox.archive.sync.ThreeWayMerger
import java.io.File
import java.nio.file.Files
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** 桌面端落盘只有文本，类型靠内容认：认错了会把别的设备上的内容一起改掉。 */
class ArchiveStoreTypesTest {
    private fun read(vararg values: Pair<String, String>): StoreSnapshot {
        val root = Files.createTempDirectory("archive-types").toFile()
        try {
            File(root, "games.properties").outputStream().use { out ->
                Properties().apply { values.forEach { (key, value) -> setProperty(key, value) } }.store(out, null)
            }
            return JvmStoreBackend(root).readStore("games")!!
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `数字、开关、集合和看着像数字的文字都认得对`() {
        val keys = read(
            "best_2048" to "120", "board_silent_2048" to "true", "seats" to "A-1\u0000B-2", "board_name_2048" to "1234567f",
        ).keys
        assertEquals(StoreValue.I(120), keys["best_2048"])
        assertEquals(StoreValue.B(true), keys["board_silent_2048"])
        assertEquals(StoreValue.SetValue(listOf("A-1", "B-2")), keys["seats"])
        assertEquals(StoreValue.S("1234567f"), keys["board_name_2048"])
    }

    @Test
    fun `名字叫 007 的，从桌面同步到手机还是 007`() {
        val config = MergeConfig(DeviceFormFactor.DESKTOP_WEB)
        val desktop = SyncBundle(stores = listOf(read("board_name_2048" to "007")))
        val uploaded = assertIs<MergeOutcome.Ok>(ThreeWayMerger.merge(null, desktop, SyncBundle(), config)).mergedSharedStores
        val phone = SyncBundle(stores = listOf(StoreSnapshot("games", mapOf("best_2048" to StoreValue.I(1)))))
        val onPhone = assertIs<MergeOutcome.Ok>(ThreeWayMerger.merge(null, phone, SyncBundle(stores = uploaded), config))
        assertEquals(StoreValue.S("007"), onPhone.localKeyMutations.single().value)
    }

    @Test
    fun `没打完的一局只留在本机，别的设备不会来问要不要补传`() {
        val key = "run_pending_2048"
        assertEquals(ArchiveRegistry.SyncClass.DEVICE_LOCAL, ArchiveRegistry.syncClassForKey("games", key))
        assertTrue(ArchiveRegistry.isStillSyncedByOldVersions("games", key), "从云端拿掉的话，旧版本会当成被删")
        assertEquals(ArchiveRegistry.SyncClass.CORE_SYNC, ArchiveRegistry.syncClassForKey("games", "best_2048"))
    }
}
