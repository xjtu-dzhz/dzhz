package com.xjtu.toolbox.campusmap

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import com.xjtu.toolbox.core.net.createToolboxClient
import com.xjtu.toolbox.ui.components.MapTileLoader
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.readRawBytes
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private const val TILE_USER_AGENT = "XJTUToolbox/3.0 (https://github.com/xjtu-dzhz/dzhz)"
private const val TILE_TIMEOUT_MS = 5_000L

private val anonymousTileClient by lazy { createToolboxClient() }

/** 一种底图。[name] 也用在缓存的文件名里。 */
internal class TileSource(val name: String, val url: (z: Int, x: Int, y: Int) -> String)

/** 按顺序试的底图。CARTO 不带密钥时给的是写着「API key required」的图，所以没有密钥就不用它；深色只有 CARTO 有。 */
internal fun tileSources(key: String, dark: Boolean): List<TileSource> {
    fun carto(style: String) = TileSource(style) { z, x, y -> "https://basemaps.cartocdn.com/rastertiles/$style/$z/$x/$y.png?key=$key" }
    return when {
        dark -> if (key.isEmpty()) emptyList() else listOf(carto("dark_all"))
        else -> listOfNotNull(
            if (key.isEmpty()) null else carto("voyager"),
            TileSource("osm") { z, x, y -> "https://tile.openstreetmap.org/$z/$x/$y.png" },
        )
    }
}

/**
 * 不带校园登录状态的联网底图，看过的存在 [cacheRoot] 给的系统缓存目录里；没有这个目录的端（网页）由浏览器自己缓存。
 * 都取不到时返回 null，地图停在内置的离线底图上。
 */
@Composable
internal fun rememberCampusTileLoader(cacheRoot: (suspend () -> String)?): MapTileLoader {
    val cache = remember { cacheRoot?.let { MapTileCache(it) } }
    LaunchedEffect(cache) { withContext(Dispatchers.Default) { cache?.tidy() } }
    return remember(cache) { campusTileLoader(CARTO_BASEMAP_KEY, cache, ::downloadTile) }
}

internal fun campusTileLoader(key: String, cache: MapTileCache?, download: suspend (url: String) -> ByteArray?) = MapTileLoader { z, x, y, dark ->
    withContext(Dispatchers.Default) {
        tileSources(key, dark).firstNotNullOfOrNull { source ->
            val url = source.url(z, x, y)
            if (cache == null) download(url) else cache.get("${source.name}_${z}_${x}_$y") { download(url) }
        }
    }
}

private suspend fun downloadTile(url: String): ByteArray? = try {
    withTimeoutOrNull(TILE_TIMEOUT_MS) {
        val response = anonymousTileClient.get(url) { header(HttpHeaders.UserAgent, TILE_USER_AGENT) }
        if (response.status.isSuccess()) response.readRawBytes().takeIf { it.isNotEmpty() } else null
    }
} catch (cancel: CancellationException) {
    throw cancel
} catch (_: Exception) {
    null
}
