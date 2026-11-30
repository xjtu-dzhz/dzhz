package com.xjtu.toolbox.home

import androidx.compose.ui.graphics.Color
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HomeCardTintTest {

    @Test
    fun `glass mode omits solid tint border to preserve glass highlight`() {
        val lightGlass = homeCardTintSpec(dark = false, glass = true)
        val darkGlass = homeCardTintSpec(dark = true, glass = true)
        assertEquals(0f, lightGlass.borderAlpha)
        assertEquals(0f, darkGlass.borderAlpha)
        assertTrue(lightGlass.coreGlowAlpha > 0f)
        assertTrue(darkGlass.coreGlowAlpha > 0f)
        assertTrue(lightGlass.glowCenterAlpha > lightGlass.glowMidAlpha)
        assertTrue(darkGlass.glowCenterAlpha > darkGlass.glowMidAlpha)
    }

    @Test
    fun `solid mode has subtle tint gradient and border`() {
        val lightSolid = homeCardTintSpec(dark = false, glass = false)
        val darkSolid = homeCardTintSpec(dark = true, glass = false)
        assertTrue(lightSolid.borderAlpha > 0f)
        assertTrue(darkSolid.borderAlpha > 0f)
        assertTrue(lightSolid.tintBottomAlpha > lightSolid.tintTopAlpha)
        assertTrue(darkSolid.tintBottomAlpha > darkSolid.tintTopAlpha)
        assertTrue(lightSolid.glowCenterAlpha > lightSolid.glowMidAlpha)
        assertTrue(darkSolid.glowCenterAlpha > darkSolid.glowMidAlpha)
    }

    @Test
    fun `academic and study groups avoid color clashes`() {
        val fallback = Color.Gray
        val academicKeys = listOf(
            "schedule", "lms", "school_course", "attendance",
            "jwapp_score", "judge", "degree_progress", "transcript",
        )
        val studyKeys = listOf("empty_room", "jiaocai", "jiaocai1", "library", "zyxf")
        for (dark in listOf(false, true)) {
            assertEquals(
                academicKeys.size,
                academicKeys.map { homeCardVividColor(it, fallback, dark) }.toSet().size,
                "教务与课程组内不应出现重复配色 (dark=$dark)",
            )
            assertEquals(
                studyKeys.size,
                studyKeys.map { homeCardVividColor(it, fallback, dark) }.toSet().size,
                "资料与自习组内不应出现重复配色 (dark=$dark)",
            )
        }
    }

    @Test
    fun `watermark size adapts across classic and all tile spans`() {
        val classic = homeCardWatermarkSizeDp(widthDp = 160f, heightDp = 60f)
        assertEquals(44f, classic)

        val oneByOne = homeCardWatermarkSizeDp(widthDp = 76f, heightDp = 76f)
        val twoByOne = homeCardWatermarkSizeDp(widthDp = 160f, heightDp = 76f)
        val oneByTwo = homeCardWatermarkSizeDp(widthDp = 76f, heightDp = 160f)
        assertEquals(oneByOne, twoByOne)
        assertEquals(oneByOne, oneByTwo)
        assertTrue(oneByOne in 50f..60f)

        val large = homeCardWatermarkSizeDp(widthDp = 160f, heightDp = 160f)
        val board = homeCardWatermarkSizeDp(widthDp = 328f, heightDp = 244f)
        assertEquals(90f, large)
        assertEquals(90f, board)

        assertEquals(48f, homeCardWatermarkSizeDp(widthDp = 0f, heightDp = 76f))
    }
}
