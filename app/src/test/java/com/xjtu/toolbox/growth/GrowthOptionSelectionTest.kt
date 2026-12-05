package com.xjtu.toolbox.growth

import org.junit.Assert.assertEquals
import org.junit.Test

class GrowthOptionSelectionTest {
    private val a = GrowthOption("a", "Alpha", false)
    private val b = GrowthOption("b", "Beta", false)

    @Test fun addsAndRemovesWithoutReplacingOtherSelections() {
        val options = listOf(a, b)
        assertEquals("a,b" to "Alpha、Beta", toggleGrowthOption("a", "Alpha", options, b))
        assertEquals("b" to "Beta", toggleGrowthOption("a,b", "Alpha、Beta", options, a))
        assertEquals("" to "", toggleGrowthOption("b", "Beta", options, b))
    }

    @Test fun preservesSavedOptionsNotReturnedInCurrentList() {
        assertEquals("old,b" to "Saved、Beta", toggleGrowthOption("old", "Saved", listOf(b), b))
    }
}
