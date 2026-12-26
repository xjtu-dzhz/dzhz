package com.xjtu.toolbox.nav

import androidx.compose.ui.geometry.Size
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RecordedPictureTest {
    /** 通栏的一行长成整页：窗口越来越高，录下的字不能跟着被竖着拉长。 */
    @Test fun wideCardIsNeverStretched() {
        val own = Size(368f, 84f)
        for (t in 0..20) {
            val window = Size(368f + 32f * t / 20f, 84f + 716f * t / 20f)
            val (x, y) = CardZoom.pictureScale(window, own)
            assertTrue(y / x <= 1.05f && y / x >= 0.95f, "$window")
        }
        assertEquals(1f to 1f, CardZoom.pictureScale(own, own))
    }
}
