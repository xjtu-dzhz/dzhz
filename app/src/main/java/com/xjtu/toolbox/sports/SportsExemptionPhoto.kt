package com.xjtu.toolbox.sports

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.InputStream

/** Bound file and decoded bitmap size before accepting user-selected application materials. */
internal fun sportsExemptionPhoto(input: InputStream): String {
    val bytes = ByteArrayOutputStream().use { output ->
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            require(output.size() + count <= 12 * 1024 * 1024) { "单张图片不能超过 12 MB" }
            output.write(buffer, 0, count)
        }
        output.toByteArray()
    }
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    require(options.outWidth > 0 && options.outHeight > 0) { "所选文件不是可读取的图片" }
    options.inJustDecodeBounds = false
    options.inSampleSize = 1
    while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 1600) options.inSampleSize *= 2
    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: error("无法解码图片")
    var oriented = bitmap
    val jpeg = try {
        val orientation = runCatching {
            bytes.inputStream().use {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            }
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val matrix = Matrix().apply {
            when (orientation) {
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> setScale(-1f, 1f)
                ExifInterface.ORIENTATION_ROTATE_180 -> setRotate(180f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> setScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> { setRotate(90f); postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_ROTATE_90 -> setRotate(90f)
                ExifInterface.ORIENTATION_TRANSVERSE -> { setRotate(270f); postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_ROTATE_270 -> setRotate(270f)
            }
        }
        if (!matrix.isIdentity) oriented = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        ByteArrayOutputStream().use {
            check(oriented.compress(Bitmap.CompressFormat.JPEG, 75, it)) { "无法压缩图片" }
            require(it.size() <= 2 * 1024 * 1024) { "图片内容过大，请选择较小的图片" }
            it.toByteArray()
        }
    } finally {
        if (oriented !== bitmap) oriented.recycle()
        bitmap.recycle()
    }
    return "data:" + "image/jpeg;base64," + Base64.encodeToString(jpeg, Base64.NO_WRAP)
}
