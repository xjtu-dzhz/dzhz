package com.xjtu.toolbox.home

import org.junit.Assert.assertEquals
import org.junit.Test

class DegreeCreditSummaryTest {
    @Test fun keepsFractionalCreditsWithAndWithoutRequirement() {
        assertEquals("112.5/160.5", degreeCreditSummary(112.5, 160.5))
        assertEquals("0.5", degreeCreditSummary(0.5, null))
        assertEquals("4/160", degreeCreditSummary(4.0, 160.0))
    }
}
