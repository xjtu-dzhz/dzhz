package com.xjtu.toolbox.campusmap

import kotlin.time.Clock
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readByteArray

/** 系统缓存目录里存底图的子目录，清缓存时按它找。 */
const val MAP_TILE_CACHE_DIR = "map_tiles"

private const val DAY_MS = 24 * 3600 * 1000L

/**
 * 看过的底图存在本机：14 天内直接用，过了先取新的、取不到再用旧的，满 30 天删掉——CARTO 最多让客户端存 30 天。
 * 超过 [maxBytes] 先删最久没看的。取回的时刻和最近一次看的日子写在文件名里，不另存索引，系统清掉几张也不会对不上。
 */
internal class MapTileCache(
    private val cacheRoot: suspend () -> String,
    private val maxBytes: Long = 50L * 1024 * 1024,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private class Tile(val path: Path, val size: Long, val fetchedAt: Long, val viewedDay: Long)

    private val fs = SystemFileSystem
    private val lock = Mutex()
    private var dir: Path? = null
    private val tiles = HashMap<String, Tile>()

    /** [key] 只用字母、数字和下划线。[download] 取不到时返回 null。 */
    suspend fun get(key: String, download: suspend () -> ByteArray?): ByteArray? {
        val saved = lock.withLock { runCatching { open(); read(key) }.getOrNull() }
        if (saved != null && now() - saved.second < FRESH_MS) return saved.first
        val bytes = download() ?: return saved?.first
        // 存不下不影响这次显示
        lock.withLock { runCatching { write(key, bytes) } }
        return bytes
    }

    /** 第一次用时列一遍目录，顺手删掉过期的和没写完的。 */
    private suspend fun open() {
        if (dir != null) return
        val path = Path(cacheRoot(), MAP_TILE_CACHE_DIR)
        fs.createDirectories(path)
        for (file in fs.list(path)) {
            val parts = file.name.split('.')
            val fetchedAt = parts.getOrNull(1)?.toLongOrNull()
            val viewedDay = parts.getOrNull(2)?.toLongOrNull()
            if (parts.size != 3 || fetchedAt == null || viewedDay == null || expired(fetchedAt) || parts[0] in tiles) fs.delete(file, mustExist = false)
            else tiles[parts[0]] = Tile(file, fs.metadataOrNull(file)?.size ?: 0, fetchedAt, viewedDay)
        }
        dir = path
    }

    private fun expired(fetchedAt: Long) = now() - fetchedAt !in 0 until KEEP_MS

    private fun read(key: String): Pair<ByteArray, Long>? {
        val tile = tiles[key] ?: return null
        // 先当作没有，读出来了再放回去：文件可能已经被系统清掉
        tiles -= key
        if (expired(tile.fetchedAt)) {
            fs.delete(tile.path, mustExist = false)
            return null
        }
        val bytes = fs.source(tile.path).buffered().use { it.readByteArray() }
        val today = now() / DAY_MS
        tiles[key] = if (tile.viewedDay == today) tile else {
            val path = pathOf(key, tile.fetchedAt, today)
            fs.atomicMove(tile.path, path)
            Tile(path, tile.size, tile.fetchedAt, today)
        }
        return bytes to tile.fetchedAt
    }

    private fun write(key: String, bytes: ByteArray) {
        val at = now()
        val path = pathOf(key, at, at / DAY_MS)
        val unfinished = Path("$path.tmp")
        fs.sink(unfinished).buffered().use { it.write(bytes) }
        fs.atomicMove(unfinished, path)
        tiles.put(key, Tile(path, bytes.size.toLong(), at, at / DAY_MS))?.let { if (it.path != path) fs.delete(it.path, mustExist = false) }
        var total = tiles.values.sumOf { it.size }
        if (total <= maxBytes) return
        for ((oldKey, tile) in tiles.entries.sortedWith(compareBy({ it.value.viewedDay }, { it.value.fetchedAt })).map { it.key to it.value }) {
            if (total <= maxBytes) break
            tiles -= oldKey
            total -= tile.size
            fs.delete(tile.path, mustExist = false)
        }
    }

    private fun pathOf(key: String, fetchedAt: Long, viewedDay: Long) = Path(checkNotNull(dir), "$key.$fetchedAt.$viewedDay")

    private companion object {
        const val FRESH_MS = 14 * DAY_MS
        const val KEEP_MS = 30 * DAY_MS
    }
}
