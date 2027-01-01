package com.xjtu.toolbox.agent

import androidx.compose.ui.graphics.ImageBitmap
import com.xjtu.toolbox.platform.synchronizedBlock
import io.github.dzhz.ui.platform.BitmapLruCache
import io.github.dzhz.ui.platform.decodeImageDownToWidth
import io.github.dzhz.ui.platform.decodeImageSize
import io.ktor.http.URLProtocol
import io.ktor.http.parseUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/** 小岱回复里引用的网络图片。取图由各端给（[fetchBytes]，只许公网 HTTPS，不带登录信息），缓存按内存占用限制。 */
class NetworkAgentImageLoader(
    private val fetchBytes: suspend (url: String, maxBytes: Long) -> ByteArray?,
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
    private val targetPx: Int = DEFAULT_TARGET_PX,
    maxCacheBytes: Long = DEFAULT_MAX_CACHE_BYTES,
    private val maxFailedEntries: Int = DEFAULT_MAX_FAILED_ENTRIES,
) : AgentImageLoader {
    init {
        require(maxBytes > 0 && targetPx > 0 && maxCacheBytes > 0 && maxFailedEntries > 0)
    }

    private val lock = Any()
    private val cache = BitmapLruCache(maxCacheBytes)
    private val failed = MutableStateFlow<Set<String>>(emptySet())

    override fun cached(url: String): ImageBitmap? = synchronizedBlock(lock) { cache[url] }

    override fun hasFailed(url: String): Boolean = url in failed.value && cached(url) == null

    override suspend fun load(url: String): ImageBitmap? {
        cached(url)?.let { return it }
        if (url in failed.value || !url.startsWith("https://", ignoreCase = true) || url.length > 4096 ||
            url.any { it.isWhitespace() || it.isISOControl() || it == '\\' }
        ) return null
        // Redirect and public-network policy remain the responsibility of the host fetcher.
        val bytes = try {
            val parsed = parseUrl(url) ?: return null
            if (parsed.protocol != URLProtocol.HTTPS || parsed.host.isBlank() ||
                !parsed.user.isNullOrEmpty() || !parsed.password.isNullOrEmpty()
            ) return null
            fetchBytes(url, maxBytes) ?: return null
        } catch (failure: Throwable) {
            if (failure is CancellationException || failure is Error) throw failure
            return null // Transport failures must remain retryable.
        }
        val bitmap = if (bytes.isEmpty() || bytes.size > maxBytes) null else try {
            withContext(Dispatchers.Default) {
                val size = decodeImageSize(bytes) ?: return@withContext null
                // 按宽度缩：按长边缩会把长截图缩得看不清
                decodeImageDownToWidth(bytes, size, targetPx, halveSample = false)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            null // 很长的图解出来可能内存不够，按取不到处理
        }
        if (bitmap != null) {
            synchronizedBlock(lock) { cache[url] = bitmap }
        } else {
            failed.update { prev ->
                val base = if (prev.size >= maxFailedEntries) {
                    prev.drop(prev.size - maxFailedEntries + 1).toSet()
                } else prev
                base + url
            }
        }
        return bitmap
    }

    companion object {
        const val DEFAULT_MAX_BYTES = 8L * 1024 * 1024
        const val DEFAULT_TARGET_PX = 1080
        const val DEFAULT_MAX_CACHE_BYTES = 24L * 1024 * 1024
        const val DEFAULT_MAX_FAILED_ENTRIES = 128
    }
}
