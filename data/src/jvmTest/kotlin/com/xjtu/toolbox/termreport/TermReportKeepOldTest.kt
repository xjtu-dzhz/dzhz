package com.xjtu.toolbox.termreport

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TermReportKeepOldTest {
    private val failed = listOf(FillStep("grades", "成绩", FillState.FAILED))
    private val skipped = listOf(FillStep("grades", "成绩", FillState.WAITING))
    private val done = listOf(FillStep("grades", "成绩", FillState.DONE), FillStep("fitness", "体测", FillState.UNAVAILABLE))

    @Test
    fun `数据没取到又比原来缺得多，留着原来的存档`() {
        val old = TermReportMeta("旧", missing = listOf("体测"))
        assertTrue(TermReportMeta.keepsOld(true, old, listOf("体测", "学业"), failed))
        assertTrue(TermReportMeta.keepsOld(true, old, listOf("学业"), skipped))
        // 早先的存档没记缺什么：按完整的对待
        assertTrue(TermReportMeta.keepsOld(true, TermReportMeta("旧"), listOf("学业"), failed))
        assertTrue(TermReportMeta.keepsOld(true, null, listOf("学业"), failed))
    }

    @Test
    fun `没有旧存档、没比原来缺、或都取到了，照常保存`() {
        val old = TermReportMeta("旧", missing = listOf("学业"))
        assertFalse(TermReportMeta.keepsOld(false, null, listOf("学业"), failed))
        assertFalse(TermReportMeta.keepsOld(true, old, listOf("学业"), failed))
        assertFalse(TermReportMeta.keepsOld(true, null, listOf("体测"), done))
    }

    @Test
    fun `年度手账：登不上而跳过的算没取全，教务还没有成绩和个人档案没拉到的不算`() {
        fun step(key: String, state: FillState) = FillStep(key, key, state)
        assertTrue(YearDataFill.incomplete(listOf(step(TermDataFill.CARD, FillState.SKIPPED))))
        assertTrue(YearDataFill.incomplete(listOf(step(TermDataFill.GRADES, FillState.FAILED))))
        assertFalse(YearDataFill.incomplete(listOf(
            step(TermDataFill.CARD, FillState.DONE), step(TermDataFill.GRADES, FillState.UNAVAILABLE), step(YearDataFill.PROFILE, FillState.SKIPPED),
        )))
    }
}
