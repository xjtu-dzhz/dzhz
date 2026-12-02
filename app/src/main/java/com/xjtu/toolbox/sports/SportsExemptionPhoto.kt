package com.xjtu.toolbox.sports

import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
    val jpeg = try {
        ByteArrayOutputStream().use {
            check(bitmap.compress(Bitmap.CompressFormat.JPEG, 75, it)) { "无法压缩图片" }
            require(it.size() <= 2 * 1024 * 1024) { "图片内容过大，请选择较小的图片" }
            it.toByteArray()
        }
    } finally { bitmap.recycle() }
    return "data:" + "image/jpeg;base64," + Base64.encodeToString(jpeg, Base64.NO_WRAP)
}
