package com.xjtu.toolbox.inbox

import kotlin.test.assertNull
import kotlin.test.Test
import kotlin.test.assertEquals

class TodoDayStripTest {
    private val classes = listOf(TodoSlot(8 * 60, 9 * 60 + 50), TodoSlot(14 * 60 + 15, 16 * 60))

    @Test fun snapsToHalfHoursAndStopsBeforeTheNextClass() {
        assertEquals(TodoSlot(10 * 60 + 30, 11 * 60 + 30), todoSlotAt(10 * 60 + 47, classes))
        assertEquals(TodoSlot(13 * 60 + 30, 14 * 60 + 15), todoSlotAt(13 * 60 + 40, classes))
        assertEquals(TodoSlot(14 * 60, 14 * 60 + 15), todoSlotAt(14 * 60 + 5, classes))
    }

    @Test fun neverCoversAClassThatJustEnded() {
        assertEquals(TodoSlot(9 * 60 + 50, 10 * 60 + 50), todoSlotAt(9 * 60 + 55, classes))
        assertNull(todoSlotAt(9 * 60, classes), "点在课上不选")
    }

    @Test fun staysWithinTheDay() {
        assertEquals(TodoSlot(23 * 60, 23 * 60 + 59), todoSlotAt(24 * 60, emptyList()))
        assertEquals(TodoSlot(0, 60), todoSlotAt(-20, emptyList()))
    }
}
