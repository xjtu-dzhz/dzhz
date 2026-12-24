package com.xjtu.toolbox.account

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ProvinceCodeTest {
    @Test
    fun `入学年只从像在校生的十位学号里读`() {
        assertEquals(2023, ProvinceCode.enrollYear("2236115135", 2026))
        assertNull(ProvinceCode.enrollYear("13912345678", 2026), "手机号")
        assertNull(ProvinceCode.enrollYear("3125151049", 2026), "研究生学号的年份不在这个位置")
        assertNull(ProvinceCode.enrollYear("22361151ab", 2026))
    }
}
