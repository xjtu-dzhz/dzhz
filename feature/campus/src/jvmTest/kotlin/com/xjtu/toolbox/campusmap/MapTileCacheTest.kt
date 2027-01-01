package com.xjtu.toolbox.campusmap

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class MapTileCacheTest {
    private val root = Files.createTempDirectory("map-tiles").toFile()
    private val folder = File(root, MAP_TILE_CACHE_DIR)
    private var now = 1_800_000_000_000L
    private val day = 24 * 3600 * 1000L

    @AfterTest
    fun clean() {
        root.deleteRecursively()
    }

    /** 每次都新建，相当于重新打开地图页。 */
    private fun cache(maxBytes: Long = 1024) = MapTileCache({ root.path }, maxBytes) { now }

    private suspend fun MapTileCache.text(key: String, fetched: String?) = get(key) { fetched?.encodeToByteArray() }?.decodeToString()

    @Test
    fun `十四天内用存着的，过了先取新的，取不到再用旧的，满三十天不再用`() = runTest {
        assertEquals("旧", cache().text("a", "旧"))
        now += 14 * day - 1
        assertEquals("旧", cache().text("a", "新"))
        now += 1
        assertEquals("旧", cache().text("a", null))
        now += 16 * day
        assertNull(cache().text("a", null))
        assertEquals(emptyList(), folder.list()!!.toList())
    }

    @Test
    fun `取到新的就换掉旧的那份`() = runTest {
        cache().text("a", "旧")
        now += 20 * day
        assertEquals("新", cache().text("a", "新"))
        assertEquals(1, folder.list()!!.size)
        assertEquals("新", cache().text("a", null))
    }

    @Test
    fun `超过上限先删最久没看的`() = runTest {
        cache(maxBytes = 10).text("a", "12345")
        now += day
        cache(maxBytes = 10).text("b", "12345")
        now += day
        // a 存得早，但今天刚看过
        cache(maxBytes = 10).text("a", null)
        cache(maxBytes = 10).text("c", "12345")
        assertEquals(setOf("a", "c"), folder.list()!!.map { it.substringBefore('.') }.toSet())
    }

    @Test
    fun `同一天里也先删最久没看的`() = runTest {
        val cache = cache(maxBytes = 10)
        cache.text("a", "12345")
        now += 1000
        cache.text("b", "12345")
        cache.text("a", null)
        cache.text("c", "12345")
        assertEquals(setOf("a", "c"), folder.list()!!.map { it.substringBefore('.') }.toSet())
    }

    @Test
    fun `打开地图就删掉满三十天的，不用等到取底图；没存过的不建目录`() = runTest {
        cache().tidy()
        assertFalse(folder.exists())
        cache().text("a", "旧")
        now += 30 * day
        cache().tidy()
        assertEquals(emptyList(), folder.list()!!.toList())
    }

    @Test
    fun `等下载时刚好满三十天，旧的也不再用`() = runTest {
        cache().text("a", "旧")
        now += 30 * day - 1
        assertNull(cache().get("a") { now += 1; null })
    }

    @Test
    fun `用着的时候整个目录被清掉，后面照样能存`() = runTest {
        val open = cache()
        open.text("a", "旧")
        folder.deleteRecursively()
        open.text("b", "新")
        assertEquals("新", cache().text("b", null))
    }

    @Test
    fun `文件被系统清掉就重新取，没写完的不当成底图`() = runTest {
        val open = cache()
        open.text("a", "旧")
        folder.listFiles()!!.forEach { it.delete() }
        assertEquals("新", open.text("a", "新"))
        File(folder, "b.$now.${now / day}.part").writeText("半张")
        assertEquals("整张", cache().text("b", "整张"))
        assertFalse(folder.list()!!.any { it.endsWith(".part") })
    }

    @Test
    fun `存不下也照样显示`() = runTest {
        val blocked = File(root, "file").apply { writeText("") }
        val cache = MapTileCache({ blocked.path }) { now }
        assertContentEquals(byteArrayOf(1), cache.get("a") { byteArrayOf(1) })
    }

    @Test
    fun `没有密钥不用 CARTO，有密钥时它取不到再用备用的`() = runTest {
        val asked = mutableListOf<String>()
        suspend fun load(key: String, dark: Boolean): ByteArray? {
            asked.clear()
            return campusTileLoader(key, cache()) { url -> asked += url; if ("cartocdn" in url) null else byteArrayOf(1) }.load(16, 1, 2, dark)
        }
        assertNull(load("", dark = true))
        assertEquals(emptyList(), asked)
        assertTrue(load("k", dark = false) != null)
        assertEquals(listOf("https://basemaps.cartocdn.com/rastertiles/voyager/16/1/2.png?key=k", "https://tile.openstreetmap.org/16/1/2.png"), asked)
        // 备用的存在自己名下，CARTO 恢复后不会还用它
        load("k", dark = false)
        assertEquals(1, asked.size)
        load("", dark = false)
        assertEquals(emptyList(), asked)
    }
}
