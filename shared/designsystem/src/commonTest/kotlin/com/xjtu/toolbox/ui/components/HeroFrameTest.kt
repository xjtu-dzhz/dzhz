package com.xjtu.toolbox.ui.components

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HeroFrameTest {
    @Test
    fun measuredHeadBecomesFractions() {
        val frame = assertNotNull(HeroFrame.of(width = 1000f, height = 800f, cardLeft = 40f, cardTop = 240f, cardBottom = 440f, fade = 200f))
        assertEquals(1.25f, frame.aspect)
        assertEquals(0.3f, frame.cardTop, 1e-4f)
        assertEquals(0.55f, frame.cardBottom, 1e-4f)
        assertEquals(0.04f, frame.cardInset, 1e-4f)
        assertEquals(0.75f, frame.fadeStart, 1e-4f)
        assertTrue(frame.hasCard)
    }

    /** 大卡收起后，记着的上沿会落到头部外面，不能画出一条反着的框。 */
    @Test
    fun headWithoutCardHasNoCardArea() {
        assertFalse(assertNotNull(HeroFrame.of(1000f, 800f, 0f, 0f, 440f, 200f)).hasCard)
        assertFalse(assertNotNull(HeroFrame.of(1000f, 800f, 40f, 460f, 440f, 200f)).hasCard)
    }

    @Test
    fun unmeasuredHeadIsIgnored() {
        assertNull(HeroFrame.of(0f, 800f, 0f, 0f, 0f, 200f))
        assertNull(HeroFrame.of(1000f, 0f, 0f, 0f, 0f, 200f))
    }
}
