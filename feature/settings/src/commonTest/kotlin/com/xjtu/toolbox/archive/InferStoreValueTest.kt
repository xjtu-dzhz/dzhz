package com.xjtu.toolbox.archive

import kotlin.test.Test
import kotlin.test.assertEquals

/** 落盘只有文本的各端共用的类型判断：认错了会把别的设备上的内容一起改掉。 */
class InferStoreValueTest {
    @Test
    fun `写回去会变样的不当成数字`() {
        val kept = listOf(
            "007", "01234567", "1234567f", "12d", "1234e567", "3.10", "+5", "-0", "NaN", "Infinity", "-Infinity",
            "1e42", "0x1p3", " 4", "1.00000001", "99999999999999999999", "", "TRUE",
        )
        for (raw in kept) assertEquals(StoreValue.S(raw), inferStoreValue(raw), raw)
    }

    @Test
    fun `正常的数字和开关照旧认得`() {
        assertEquals(StoreValue.I(-3), inferStoreValue("-3"))
        assertEquals(StoreValue.L(1_760_000_000_000L), inferStoreValue("1760000000000"))
        assertEquals(StoreValue.F(12.5f), inferStoreValue("12.5"))
        assertEquals(StoreValue.B(true), inferStoreValue("true"))
    }
}
