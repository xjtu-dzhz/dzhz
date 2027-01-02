package com.xjtu.toolbox.qrlogin

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.BitMatrix
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.xjtu.toolbox.platform.qr.QrFinder
import com.xjtu.toolbox.platform.qr.QrFinderRepair
import com.xjtu.toolbox.platform.qr.QrModules

/**
 * 一帧灰度图 → 二维码文本。纯 JVM，不碰 Android，便于拿照片做单元测试。
 * 先常规 zxing 解码，失败时补上破损的定位块再试，见 [QrFinderRepair]。
 */
object QrFrameDecoder {

    private val hints = mapOf(
        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
        // 分享码那种上千字的码是 25 版以上，模块密、容错只有 L 级，不开 TRY_HARDER 基本扫不出来
        DecodeHintType.TRY_HARDER to true,
    )

    /**
     * @param luma Y 平面；每行 [rowStride] 字节，前 [width] 个是有效像素。
     *   CameraX 的 Y 平面行尾常有填充，按 width 当行宽读会整幅错位。
     */
    fun decode(luma: ByteArray, rowStride: Int, width: Int, height: Int, repair: Boolean = true): String? {
        val source = PlanarYUVLuminanceSource(luma, rowStride, height, 0, 0, width, height, false)
        val matrix = try {
            HybridBinarizer(source).blackMatrix
        } catch (_: NotFoundException) {
            return null
        }
        decodeMatrix(matrix)?.let { return it }
        return if (repair) decodeWithRepairedFinder(matrix) else null
    }

    /** ARGB 像素（Bitmap.getPixels 的结果）→ 灰度再解。相册选图用。 */
    fun decodeArgb(pixels: IntArray, width: Int, height: Int): String? {
        val luma = ByteArray(width * height)
        for (i in luma.indices) {
            val p = pixels[i]
            val r = (p shr 16) and 0xff
            val g = (p shr 8) and 0xff
            val b = p and 0xff
            luma[i] = ((r * 299 + g * 587 + b * 114) / 1000).toByte()
        }
        return decode(luma, width, width, height)
    }

    private fun decodeMatrix(matrix: BitMatrix): String? = try {
        QRCodeReader().decode(BinaryBitmap(MatrixBinarizer(matrix)), hints).text
    } catch (_: Exception) {
        null
    }

    private fun decodeWithRepairedFinder(matrix: BitMatrix): String? = QrFinderRepair.decode(
        finders = com.google.zxing.qrcode.detector.FinderCandidates.of(matrix, hints)
            .map { QrFinder(it.x, it.y, it.estimatedModuleSize, it.count) },
        copy = { ZxingModules(matrix.clone()) },
        decode = { decodeMatrix(it.matrix) },
    )

    private class ZxingModules(val matrix: BitMatrix) : QrModules {
        override val width get() = matrix.width
        override val height get() = matrix.height
        override fun isDark(x: Int, y: Int) = matrix.get(x, y)
        override fun paint(x: Int, y: Int, dark: Boolean) = if (dark) matrix.set(x, y) else matrix.unset(x, y)
    }

    /** 把已经二值化好的矩阵原样交给 zxing，不再二值化一遍。 */
    private class MatrixBinarizer(private val matrix: BitMatrix) :
        com.google.zxing.Binarizer(DummySource(matrix.width, matrix.height)) {
        override fun getBlackRow(y: Int, row: com.google.zxing.common.BitArray?): com.google.zxing.common.BitArray =
            matrix.getRow(y, row)
        override fun getBlackMatrix(): BitMatrix = matrix
        override fun createBinarizer(source: com.google.zxing.LuminanceSource) = this
    }

    private class DummySource(w: Int, h: Int) : com.google.zxing.LuminanceSource(w, h) {
        override fun getRow(y: Int, row: ByteArray?): ByteArray = row ?: ByteArray(width)
        override fun getMatrix(): ByteArray = ByteArray(width * height)
    }
}
