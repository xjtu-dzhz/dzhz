package com.xjtu.toolbox.jiaocai1

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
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
    @Test
    fun rapidStrokesUndoAndRedoPersistInOrder() = runBlocking {
        val firstWrite = CompletableDeferred<Unit>()
        var saved = emptyList<Jiaocai1Annotation>()
        val store = object : Jiaocai1AnnotationStore {
            override suspend fun load(page: String) = saved
            override suspend fun update(
                page: String,
                change: (List<Jiaocai1Annotation>) -> List<Jiaocai1Annotation>,
            ): List<Jiaocai1Annotation> {
                firstWrite.await()
                saved = change(saved)
                return saved
            }
        }
        val editor = TextbookAnnotationEditor(store, "1", this)
        editor.load()
        val ink = Jiaocai1Annotation(Jiaocai1AnnotationKind.Ink, listOf(Offset(0.4f, 0.5f)))
        val highlighter = Jiaocai1Annotation(Jiaocai1AnnotationKind.Highlighter, listOf(Offset(0.2f, 0.4f)))
        editor.add(ink)
        editor.add(highlighter)
        editor.undo()
        assertEquals(listOf(ink), editor.marks)
        assertTrue(editor.canRedo)
        editor.redo()
        assertEquals(listOf(ink, highlighter), editor.marks)
        assertFalse(editor.canRedo)
        firstWrite.complete(Unit)
        yield()
        assertEquals(listOf(ink, highlighter), saved)
    }

    @Test
    fun freehandHighlighterHitFollowsTheStrokeAndLegacyRectangleKeepsItsArea() {
        val points = listOf(Offset(0.2f, 0.2f), Offset(0.8f, 0.8f))
        val freehand = Jiaocai1Annotation(Jiaocai1AnnotationKind.Highlighter, points)
        val legacy = Jiaocai1Annotation(Jiaocai1AnnotationKind.Highlight, points)
        val page = Size(600f, 900f)
        assertTrue(freehand.isNear(Offset(0.5f, 0.5f), page))
        assertFalse(freehand.isNear(Offset(0.25f, 0.75f), page))
        assertTrue(legacy.isNear(Offset(0.25f, 0.75f), page))
    }

}
