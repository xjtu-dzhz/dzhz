package com.xjtu.toolbox.sports

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.ExifInterface
import android.util.Base64
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SportsExemptionPhotoTest {
    @Test fun portraitAndMirroredMaterialsApplyExifBeforeReencoding() {
        for (orientation in 1..8) {
            val source = Bitmap.createBitmap(80, 40, Bitmap.Config.ARGB_8888)
            for (y in 0 until 40) for (x in 0 until 80)
                source.setPixel(x, y, if (x < 40) Color.RED else Color.BLUE)
            val file = File.createTempFile("sports-exif", ".jpg")
            try {
                file.outputStream().use { source.compress(Bitmap.CompressFormat.JPEG, 100, it) }
                ExifInterface(file.path).apply {
                    setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
                    saveAttributes()
                }
                val encoded = file.inputStream().use(::sportsExemptionPhoto)
                val bytes = Base64.decode(encoded.substringAfter(','), Base64.DEFAULT)
                val result = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                try {
                    assertEquals(if (orientation in 5..8) 40 else 80, result.width)
                    assertEquals(if (orientation in 5..8) 80 else 40, result.height)
                    val topLeft = result.getPixel(10, 10)
                    val redAtTopLeft = orientation in setOf(1, 4, 5, 6)
                    assertEquals("Orientation $orientation", redAtTopLeft, Color.red(topLeft) > Color.blue(topLeft))
                    assertTrue(bytes.size <= 2 * 1024 * 1024)
                } finally { result.recycle() }
            } finally { source.recycle(); file.delete() }
        }
    }
}
