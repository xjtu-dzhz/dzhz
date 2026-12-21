package com.xjtu.toolbox.home

import androidx.compose.ui.geometry.Offset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class HomeBoardGeometryWideTest {

    private fun group(id: String, rows: Float): HomeGroup = HomeGroup(
        id = id,
        title = id,
        tiles = listOf(HomeTile(id = "$id/t0", routeId = "r_$id", x = 0f, y = 0f, w = 2f, h = rows)),
    )

    @Test
    fun `two-column board splits groups into balanced left and right columns with accurate hit and cell mapping`() {
        val groups = listOf(
            group("quick", 1f),
            group("class", 4f),
            group("study", 3f),
            group("life", 5f),
            group("tool", 2f),
        )
        val boardWidth = 924f
        val colGap = 24f
        val tileGap = 8f
        val header = 42f
        val groupGap = 20f
        val firstGap = 20f

        val g = buildBoardGeometry(
            groups = groups,
            left = 0f,
            top = 0f,
            width = boardWidth,
            gapPx = tileGap,
            headerPx = header,
            groupGapPx = groupGap,
            firstGapPx = firstGap,
            columns = 2,
            colGapPx = colGap,
        )

        val expectedColWidth = (boardWidth - colGap) / 2f
        val expectedUnit = (expectedColWidth + tileGap) / HomeGridMath.COLUMNS
        assertEquals(expectedUnit, g.colUnit, 0.01f)
        assertEquals(expectedUnit, g.rowUnit, 0.01f)

        val quick = assertNotNull(g.slot("quick"))
        val cls = assertNotNull(g.slot("class"))
        val study = assertNotNull(g.slot("study"))
        assertEquals(0, quick.column)
        assertEquals(0f, quick.left, 0.01f)
        assertEquals(firstGap, quick.top, 0.01f)

        assertEquals(1, cls.column)
        assertEquals(expectedColWidth + colGap, cls.left, 0.01f)
        assertEquals(firstGap, cls.top, 0.01f)

        // quick is shorter than class, so study goes to column 0 below quick
        assertEquals(0, study.column)
        assertEquals(quick.top + quick.height + groupGap, study.top, 0.01f)

        // Hit testing on right column tile works accurately
        val clsTile = cls.tiles.first()
        val clsOrigin = assertNotNull(g.tileOrigin("class", clsTile))
        assertEquals(cls.left, clsOrigin.x, 0.01f)
        assertEquals(cls.gridTop, clsOrigin.y, 0.01f)

        val center = Offset(clsOrigin.x + g.colUnit, clsOrigin.y + g.rowUnit)
        assertEquals(HomeHit.Tile(clsTile.id, "class"), g.hit(center, handlePx = 20f, removePx = 16f))
        assertEquals("class", g.groupAt(center, halfGap = groupGap / 2f))

        val cell = assertNotNull(g.cellAt("class", clsOrigin))
        assertEquals(0f, cell.x, 0.01f)
        assertEquals(0f, cell.y, 0.01f)

        // Total height is max across the two columns, much shorter than stacking all 5 vertically
        val singleCol = buildBoardGeometry(
            groups = groups,
            left = 0f,
            top = 0f,
            width = expectedColWidth,
            gapPx = tileGap,
            headerPx = header,
            groupGapPx = groupGap,
            firstGapPx = firstGap,
            columns = 1,
        )
        assertTrue(g.totalHeight(groupGap, firstGap) < singleCol.totalHeight(groupGap, firstGap))
    }
}
