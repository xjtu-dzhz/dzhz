package com.xjtu.toolbox.home

import androidx.compose.ui.graphics.Color
import com.xjtu.toolbox.nav.AppRoute
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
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
    fun `academic and study groups match real AppRoute ids and avoid color clashes`() {
        val fallback = Color.Gray
        val academicKeys = listOf(
            AppRoute.Schedule.id,
            AppRoute.Lms().id,
            AppRoute.SchoolCourse.id,
            AppRoute.Attendance.id,
            AppRoute.JwappScore.id,
            AppRoute.Judge.id,
            AppRoute.DegreeProgress.id,
            AppRoute.Transcript.id,
        )
        val studyKeys = listOf(
            AppRoute.EmptyRoom.id,
            AppRoute.Jiaocai.id,
            AppRoute.Jiaocai1.id,
            AppRoute.Library.id,
            AppRoute.Zyxf.id,
        )
        for (dark in listOf(false, true)) {
            val academicColors = academicKeys.map { homeCardVividColor(it, fallback, dark) }
            assertEquals(academicKeys.size, academicColors.toSet().size, "教务与课程组内不应撞色 (dark=$dark)")
            // 确认考勤、移动交大、WebVPN 命中了色板而非回落到 fallback
            assertNotEquals(fallback, homeCardVividColor(AppRoute.Attendance.id, fallback, dark))
            assertNotEquals(fallback, homeCardVividColor(AppRoute.SuperApp.id, fallback, dark))
            assertNotEquals(fallback, homeCardVividColor(AppRoute.WebVpnConverter.id, fallback, dark))

            val studyColors = studyKeys.map { homeCardVividColor(it, fallback, dark) }
            assertEquals(studyKeys.size, studyColors.toSet().size, "资料与自习组内不应撞色 (dark=$dark)")
        }
    }

    @Test
    fun `plugin declared icon colors are preserved instead of overwritten`() {
        val customRed = Color(0xFFE53935)
        assertEquals(customRed, homeCardVividColor("plugin-web/demo", customRed, dark = false))
        assertEquals(customRed, homeCardVividColor("plugin/demo/main", customRed, dark = false))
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
