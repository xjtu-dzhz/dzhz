package com.xjtu.toolbox.ui.effect

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TextEffectsTest {
    @Test fun emojiStayWhole() {
        val family = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67"
        val flag = "\uD83C\uDDE8\uD83C\uDDF3"
        val wave = "\uD83D\uDC4B\uD83C\uDFFD"
        assertEquals(listOf("查", family, flag, flag, wave, "e\u0301", "1\uFE0F\u20E3", "a"),
            graphemes("查$family$flag$flag${wave}e\u03011\uFE0F\u20E3a"))
        assertEquals(emptyList(), graphemes(""))
    }

    @Test fun halfAnEmojiWaitsForTheRest() {
        assertEquals("好 的", singleLine("好\r\n的\uD83D"))
        assertEquals("a", singleLine("a\u200D"))
    }

    @Test fun onlyTheNewTailMoves() {
        val line = RevealTimeline(startSettled = true)
        line.update(20, animate = true)
        assertTrue(line.idle)
        line.update(24, animate = true)
        assertEquals(1f, line.progress(19)); assertEquals(0f, line.progress(23))
        repeat(60) { line.advance(0.016f) }
        assertTrue(line.idle); assertEquals(24, line.settled)
    }

    @Test fun shrinkingTextDoesNotReplay() {
        val line = RevealTimeline(startSettled = true)
        // 「**粗」收尾成「粗」：变短以后再长，只有长出来的算新字
        line.update(10, true); line.update(12, true)
        repeat(60) { line.advance(0.016f) }
        line.update(9, true); assertTrue(line.idle)
        line.update(10, true); assertEquals(1f, line.progress(8)); assertEquals(0f, line.progress(9))
    }

    @Test fun aFastStreamNeverFallsFarBehind() {
        val line = RevealTimeline(startSettled = false)
        var length = 0
        repeat(300) { length += 4; line.update(length, true); line.advance(0.016f) }
        assertTrue(length - line.settled < 200, "落后 ${length - line.settled} 个字")
        repeat(60) { line.advance(0.016f) }
        assertEquals(length, line.settled)
    }

    @Test fun aBigChunkComesOutAtASteadyPace() {
        val line = StreamLine(emptyList())
        line.update(graphemes("一下子收到一大段文字也不会一起冒出来"))
        val counts = (1..60).map { line.advance(0.015f); line.text.length }
        assertTrue(counts.zipWithNext().all { (a, b) -> b - a in 0..1 }, "$counts")
        assertEquals("一下子收到一大段文字也不会一起冒出来", line.text)
        repeat(100) { line.advance(0.015f) }
        assertTrue(!line.busy)
    }

    @Test fun correctionsReplaceFromTheChange() {
        val line = StreamLine(graphemes("正在查课表"))
        line.update(graphemes("正在查成绩"))
        assertEquals("正在查", line.text)
        repeat(100) { line.advance(0.015f) }
        assertEquals("正在查成绩", line.text)
    }
}
