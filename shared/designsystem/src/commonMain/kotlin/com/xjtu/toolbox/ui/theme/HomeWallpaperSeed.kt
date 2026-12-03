package com.xjtu.toolbox.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import com.xjtu.toolbox.platform.decodeImage
import com.xjtu.toolbox.platform.decodeImageSize
import com.xjtu.toolbox.settings.HomeLayoutRevision
import com.xjtu.toolbox.settings.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.io.encoding.Base64

@Composable
internal fun rememberHomeWallpaperSeed(enabled: Boolean): Color? {
    if (!enabled) return null
    val settings = remember { SettingsStore() }
    val image = remember(HomeLayoutRevision.current) {
        if (settings.colorFromHomeWallpaper && settings.homeBackground == "image") settings.homeWallpaperImage else ""
    }
    var seed by remember(image) { mutableStateOf<Color?>(null) }
    LaunchedEffect(image) {
        if (image.isEmpty()) return@LaunchedEffect
        seed = withContext(Dispatchers.Default) { runCatching { wallpaperSeed(image) }.getOrNull() }
    }
    return seed
}

private fun wallpaperSeed(image: String): Color? {
    val bytes = Base64.Default.decode(image)
    val size = decodeImageSize(bytes) ?: return null
    val pixels = decodeImage(bytes, size, maxDim = 96)?.toPixelMap() ?: return null
    val buckets = Array(4096) { FloatArray(4) }
    for (y in 0 until pixels.height) {
        for (x in 0 until pixels.width) {
            val color = pixels[x, y]
            if (color.alpha < 0.5f) continue
            val r = (color.red * 15).toInt()
            val g = (color.green * 15).toInt()
            val b = (color.blue * 15).toInt()
            val bucket = buckets[r * 256 + g * 16 + b]
            val saturation = maxOf(color.red, color.green, color.blue) - minOf(color.red, color.green, color.blue)
            val weight = 0.25f + saturation
            bucket[0] += weight
            bucket[1] += color.red * weight
            bucket[2] += color.green * weight
            bucket[3] += color.blue * weight
        }
    }
    val best = buckets.maxBy { it[0] }
    val weight = best[0]
    return if (weight > 0f) Color(best[1] / weight, best[2] / weight, best[3] / weight) else null
}

/**
 * 自定义壁纸的平均底色（所有不透明像素的 RGB 均值）。
 * 玻璃课卡叠的是模糊后的壁纸，文字色需要按这个真实合成底色选，而不是主题 surface；
 * 解码失败或图片为空时返回 null，调用方回退到原有 surface 合成。
 */
fun wallpaperAverageColor(image: String): Color? {
    if (image.isEmpty()) return null
    val bytes = runCatching { Base64.Default.decode(image) }.getOrNull() ?: return null
    val size = decodeImageSize(bytes) ?: return null
    val pixels = decodeImage(bytes, size, maxDim = 96)?.toPixelMap() ?: return null
    var r = 0f
    var g = 0f
    var b = 0f
    var count = 0
    for (y in 0 until pixels.height) {
        for (x in 0 until pixels.width) {
            val color = pixels[x, y]
            if (color.alpha < 0.5f) continue
            r += color.red
            g += color.green
            b += color.blue
            count++
        }
    }
    if (count == 0) return null
    return Color(r / count, g / count, b / count)
}
