package com.xjtu.toolbox.qrlogin

import com.xjtu.toolbox.platform.qr.QrBitMatrix as BitMatrix
import com.xjtu.toolbox.platform.qr.QrDecoder
import com.xjtu.toolbox.platform.qr.QrDetector
import com.xjtu.toolbox.platform.qr.QrFinder
import com.xjtu.toolbox.platform.qr.QrFinderPatternFinder
import com.xjtu.toolbox.platform.qr.QrFinderRepair
import com.xjtu.toolbox.platform.qr.QrHybridBinarizer
import com.xjtu.toolbox.platform.qr.QrNotFoundException
import com.xjtu.toolbox.platform.qr.QrPlanarYuvLuminanceSource

/**
 * 一帧灰度图 → 二维码文本。复用共享的 Kotlin ZXing 移植和移动端定位块修复。
 */
object QrFrameDecoder {

    const val REPAIR_INTERVAL_MS = 300L

    fun decode(luma: ByteArray, rowStride: Int, width: Int, height: Int, repair: Boolean = true): String? {
        if (width <= 0 || height <= 0 || rowStride < width ||
            (height - 1L) * rowStride + width > luma.size) return null
        val source = QrPlanarYuvLuminanceSource(luma, rowStride, height, 0, 0, width, height)
        val matrix = try {
            QrHybridBinarizer(source).blackMatrix()
        } catch (_: QrNotFoundException) {
            return null
        }
        decodeMatrix(matrix)?.let { return it }
        return if (repair) decodeWithRepairedFinder(matrix) else null
    }

    /** 同一路相机串行送帧。只在画幅变化时重建两块缓冲，连续出现的同一码只交付一次。 */
    internal class FrameReader {
        private var pixels = IntArray(0)
        private var luma = ByteArray(0)
        private var previous: String? = null

        fun read(width: Int, height: Int, repair: Boolean, fill: (IntArray) -> Unit): String? {
            val count = width.toLong() * height
            if (width <= 0 || height <= 0 || count > Int.MAX_VALUE) return null
            if (pixels.size != count.toInt()) {
                pixels = IntArray(count.toInt())
                luma = ByteArray(pixels.size)
            }
            fill(pixels)
            val text = decodeArgb(pixels, width, height, repair, luma)
            val fresh = text?.takeUnless { it == previous }
            previous = text
            return fresh
        }
    }

    fun decodeArgb(pixels: IntArray, width: Int, height: Int, repair: Boolean = true): String? {
        if (width <= 0 || height <= 0) return null
        if (pixels.size < width.toLong() * height) return null
        return decodeArgb(pixels, width, height, repair, ByteArray(width * height))
    }

    private fun decodeArgb(pixels: IntArray, width: Int, height: Int, repair: Boolean, luma: ByteArray): String? {
        return try {
            for (i in luma.indices) {
                val p = pixels[i]
                val r = (p shr 16) and 0xff
                val g = (p shr 8) and 0xff
                val b = p and 0xff
                luma[i] = ((r * 299 + g * 587 + b * 114) / 1000).toByte()
            }
            decode(luma, width, width, height, repair)
        } catch (_: Exception) {
            null
        }
    }

    private fun decodeMatrix(matrix: BitMatrix): String? = try {
        QrDecoder().decode(QrDetector(matrix).detect(tryHarder = true).bits)
    } catch (_: Exception) {
        null
    }

    private fun decodeWithRepairedFinder(matrix: BitMatrix): String? = QrFinderRepair.decode(
        finders = QrFinderPatternFinder(matrix).candidates()
            .map { QrFinder(it.x, it.y, it.estimatedModuleSize, it.count) },
        copy = { matrix.copy() },
        decode = ::decodeMatrix,
    )
}
