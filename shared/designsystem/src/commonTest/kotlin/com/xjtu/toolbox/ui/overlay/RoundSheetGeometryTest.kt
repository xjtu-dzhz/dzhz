package com.xjtu.toolbox.ui.overlay

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RoundSheetGeometryTest {
    private val density = 3f
    private fun frame(rise: Float, d: RoundSheetDetents) = RoundSheetGeometry.frame(rise, d, 2400f, 0f, 1080f, density)

    @Test
    fun shortContentKeepsItsMarginAndHasOneDetent() {
        val d = RoundSheetGeometry.detents(content = 800f, available = 2300f)
        assertNull(d.medium)
        val f = frame(d.large, d)
        assertEquals(24f, f.left)
        assertEquals(2400f - 24f, f.top + f.naturalHeight * f.scale, 0.5f)
    }

    @Test
    fun tallContentStopsHalfwayThenFillsTheEdges() {
        val d = RoundSheetGeometry.detents(content = 5000f, available = 2300f)
        assertEquals(24f, frame(d.lowest, d).inset, 0.01f)
        val full = frame(d.large, d)
        assertEquals(0f, full.inset, 0.01f)
        assertEquals(100f, full.top, 0.5f)
    }

    /** 往上拉过头：大小不变，整块上移；铺满的没有余地。 */
    @Test
    fun pullingPastTheTopLiftsThePanelWhole() {
        val d = RoundSheetGeometry.detents(800f, 2300f)
        val rest = frame(d.large, d)
        val pulled = frame(d.large + 60f, d)
        assertEquals(rest.naturalHeight, pulled.naturalHeight)
        assertEquals(rest.top - 60f, pulled.top, 0.01f)
        assertEquals(1500f, d.headroom)
        assertEquals(0f, RoundSheetGeometry.detents(5000f, 2300f).headroom)
        assertEquals(0f, RoundSheetGeometry.rubber(200f, 0f))
    }

    @Test
    fun closedPanelIsFullyOffScreen() {
        for (content in listOf(300f, 800f, 5000f)) {
            val d = RoundSheetGeometry.detents(content, 2300f)
            assertTrue(frame(0f, d).top >= 2400f - 0.5f, "内容高 $content")
        }
    }

    @Test
    fun flingDownDismissesUnlessLocked() {
        val d = RoundSheetGeometry.detents(800f, 2300f)
        assertEquals(0f, RoundSheetGeometry.settle(780f, -4000f, 800f, d, dismissible = true, density))
        assertEquals(800f, RoundSheetGeometry.settle(780f, -4000f, 800f, d, dismissible = false, density))
        assertEquals(800f, RoundSheetGeometry.settle(700f, 0f, 800f, d, dismissible = true, density))
    }

    /** 铺满时往下拖过 150dp 直接收起，不先停在中档；没拖够回到铺满。 */
    @Test
    fun fullHeightPanelClosesDirectly() {
        val d = RoundSheetGeometry.detents(5000f, 2300f)
        assertEquals(0f, RoundSheetGeometry.settle(d.large - 460f, 0f, d.large, d, dismissible = true, density))
        assertEquals(d.large, RoundSheetGeometry.settle(d.large - 300f, 0f, d.large, d, dismissible = true, density))
        assertEquals(d.large, RoundSheetGeometry.settle(d.lowest + 200f, 4000f, d.lowest, d, dismissible = true, density))
    }

    @Test
    fun bottomCornersFollowTheScreen() {
        assertEquals(126f, RoundSheetGeometry.bottomCorner(150f, 24f, 96f))
        assertEquals(96f, RoundSheetGeometry.bottomCorner(0f, 24f, 96f))
    }
}
