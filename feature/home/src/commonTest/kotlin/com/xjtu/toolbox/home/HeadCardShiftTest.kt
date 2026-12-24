package com.xjtu.toolbox.home

import kotlin.test.Test
import kotlin.test.assertEquals

class HeadCardShiftTest {
    @Test
    fun restingBoardDoesNotMoveTheSubject() {
        assertEquals(0f, headCardShift(scale = 1f, pivotY = 500f, cardTop = 200f))
    }

    /** 不管滚到哪、收得多深，头图里的主体都站在收拢后的大卡上。 */
    @Test
    fun subjectStaysOnTheShrunkenCard() {
        val pivot = 500f
        val top = 200f
        for (scale in listOf(0.92f, 0.76f, 1.03f)) for (scroll in listOf(0f, 60f, 180f)) {
            val card = pivot + (top - scroll - pivot) * scale
            assertEquals(card, top + headCardShift(scale, pivot, top) - scroll * scale, 1e-3f)
        }
    }
}
