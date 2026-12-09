package com.xjtu.toolbox.jiaocai1

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntSize
import kotlin.test.Test
import kotlin.test.assertEquals

class Jiaocai1AnnotationCoordinatesTest {
    @Test
    fun annotationKeepsItsPagePositionWhenOrientationChanges() {
        val imageSize = IntSize(600, 800)
        val portrait = fitTextbookPage(IntSize(900, 1400), imageSize)
        val landscape = fitTextbookPage(IntSize(1400, 800), imageSize)
        assertEquals(IntSize(900, 1200), portrait)
        assertEquals(IntSize(600, 800), landscape)

        val saved = normalizedPagePoint(Offset(225f, 900f), portrait)
        val displayed = renderedPagePoint(saved, Size(landscape.width.toFloat(), landscape.height.toFloat()))
        assertEquals(Offset(0.25f, 0.75f), saved)
        assertEquals(Offset(150f, 600f), displayed)
    }

    @Test
    fun penDraggedOutsidePageStaysWithinImageCoordinates() {
        assertEquals(
            Offset(0f, 1f),
            normalizedPagePoint(Offset(-15f, 500f), IntSize(300, 400)),
        )
    }
}
