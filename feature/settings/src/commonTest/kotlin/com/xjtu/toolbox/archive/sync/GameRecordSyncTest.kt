package com.xjtu.toolbox.archive.sync

import com.xjtu.toolbox.archive.ArchiveRegistry.DeviceFormFactor
import com.xjtu.toolbox.archive.StoreSnapshot
import com.xjtu.toolbox.archive.StoreValue
import com.xjtu.toolbox.util.GameRecordKeys
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs

/** 小游戏成绩在两台设备之间同步：最高分取大，战绩各记各的，清掉的不回来。 */
class GameRecordSyncTest {
    private val config = MergeConfig(DeviceFormFactor.MOBILE_COMPACT)

    private class Device(var games: Map<String, StoreValue>, var base: SyncBaseline? = null, val writtenAt: Long)

    private class Cloud(var stores: List<StoreSnapshot> = emptyList())

    private fun Device.sync(cloud: Cloud): MergeOutcome.Ok {
        val local = SyncBundle(stores = listOf(StoreSnapshot("games", games, games.mapValues { writtenAt })))
        val ok = assertIs<MergeOutcome.Ok>(ThreeWayMerger.merge(base, local, SyncBundle(stores = cloud.stores), config))
        cloud.stores = ok.mergedSharedStores
        games = ok.mergedSharedStores.singleOrNull { it.rawName == "games" }?.keys.orEmpty()
        base = ok.nextBaseline
        return ok
    }

    private fun Device.int(key: String): Int? = (games[key] as? StoreValue.I)?.v

    /** 两台设备从同一份存档出发，各自离线玩过以后再同步。 */
    private fun twoDevices(start: Map<String, Int>, a: Map<String, Int>, b: Map<String, Int>, check: (Device, Device) -> Unit) {
        for (firstIsA in listOf(true, false)) {
            val cloud = Cloud()
            val first = Device(start.mapValues { StoreValue.I(it.value) }, writtenAt = 1_000)
            first.sync(cloud)
            val one = Device((start + a).mapValues { StoreValue.I(it.value) }, first.base, writtenAt = 2_000)
            val two = Device((start + b).mapValues { StoreValue.I(it.value) }, first.base, writtenAt = 3_000)
            val order = if (firstIsA) listOf(one, two, one) else listOf(two, one, two)
            order.forEach { it.sync(cloud) }
            check(one, two)
            listOf(one, two).forEach {
                val again = it.sync(cloud)
                assertFalse(again.localChanged || again.remoteChanged, "两边一致后不再来回写")
            }
            check(one, two)
        }
    }

    @Test
    fun `两端离线各打出一个最高分，不论谁先同步、谁后写，都留下高的`() {
        for (key in listOf("best_merge", "best_2048", "best_hop", "best_blocks_marathon", "best_blocks_ultra", "best_hop|g2")) {
            twoDevices(mapOf(key to 80), mapOf(key to 120), mapOf(key to 100)) { a, b ->
                assertEquals(120, a.int(key), key)
                assertEquals(120, b.int(key), key)
            }
        }
    }

    @Test
    fun `分设备之前的战绩两边不一样时取大的，不相加`() {
        twoDevices(mapOf("gomoku_win_easy" to 10), mapOf("gomoku_win_easy" to 12), mapOf("gomoku_win_easy" to 11)) { a, b ->
            assertEquals(12, a.int("gomoku_win_easy"))
            assertEquals(12, b.int("gomoku_win_easy"))
        }
    }

    @Test
    fun `名字恰好是数字时仍按新旧取，不当成绩比大小`() {
        twoDevices(mapOf("board_name_2048" to 1), mapOf("board_name_2048" to 999), mapOf("board_name_2048" to 7)) { a, b ->
            assertEquals(7, a.int("board_name_2048"))
            assertEquals(7, b.int("board_name_2048"))
        }
    }

    @Test
    fun `从同一份十胜出发各赢一局和两局，合起来是十三胜，再同步不重复加`() {
        val record = "gomoku_win_easy"
        val here = GameRecordKeys.devicePrefix(record, 0) + "aaaaaaaa"
        val there = GameRecordKeys.devicePrefix(record, 0) + "bbbbbbbb"
        twoDevices(mapOf(record to 10), mapOf(here to 1), mapOf(there to 2)) { a, b ->
            for (device in listOf(a, b)) assertEquals(13, listOf(record, here, there).sumOf { device.int(it) ?: 0 })
        }
    }

    @Test
    fun `一台清除过，另一台没联网时打的更高分不会让旧成绩回来`() {
        val cloud = Cloud()
        val start = Device(mapOf("best_hop" to StoreValue.I(90)), writtenAt = 1_000)
        start.sync(cloud)
        // 这台清除后又打了 30 分；另一台一直没联网，打到了 120
        val cleared = Device(
            mapOf(GameRecordKeys.clearedKey("best_hop") to StoreValue.I(1), GameRecordKeys.sharedKey("best_hop", 1) to StoreValue.I(30)),
            start.base, writtenAt = 3_000,
        )
        val offline = Device(mapOf("best_hop" to StoreValue.I(120)), start.base, writtenAt = 2_000)
        listOf(cleared, offline, cleared).forEach { it.sync(cloud) }
        for (device in listOf(cleared, offline)) {
            assertEquals(1, device.int(GameRecordKeys.clearedKey("best_hop")))
            assertEquals(30, device.int(GameRecordKeys.sharedKey("best_hop", 1)))
        }
    }
}
