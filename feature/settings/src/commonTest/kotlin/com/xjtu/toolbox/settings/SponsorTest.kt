package com.xjtu.toolbox.settings

import io.ktor.http.decodeURLQueryComponent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SponsorTest {
    private val sku = "cad3228e01e811f2aa1b52540083324c"
    private fun item(stock: Int?) =
        """{"planId":"cad018c801e811f2ac1652540083324c","sku":"$sku","stock":$stock}"""

    private fun board(cents: Int, month: String = "2027-01") =
        """{"month":"$month","monthCents":$cents,"capCents":10000,"thanks":[]}"""

    @Test
    fun newMonthRestoresBudgetEvenWhenInventoryHasNotChanged() {
        assertEquals(SponsorStock.Full, Sponsor.parse(board(10000, "2026-12"), item(84)))
        assertEquals(SponsorStock.Available(sku, 100, 84), Sponsor.parse(board(0), item(84)))
        assertEquals(SponsorStock.Full, Sponsor.parse(board(10500), item(null)))
    }

    @Test
    fun checkoutRespectsBothLimitsAndWholeYuan() {
        fun most(cents: Int, stock: Int?) =
            assertIs<SponsorStock.Available>(Sponsor.parse(board(cents), item(stock))).most
        assertEquals(10, most(0, null))
        assertEquals(3, most(9650, 84))
        assertEquals(2, most(0, 2))
        assertEquals(0, most(0, 0))
        assertEquals(SponsorStock.Unknown, Sponsor.parse("<html>", item(84)))
        assertEquals(SponsorStock.Unknown, Sponsor.parse(board(0), "{}"))
    }

    @Test
    fun remarkKeepsNameSeparateFromOptionalMessage() {
        assertEquals("称呼：小明", Sponsor.remark(" 小明 ", " "))
        assertEquals("加油", Sponsor.remark("", " 加油 "))
        assertEquals("称呼：\n称呼：保留原文", Sponsor.remark("", "称呼：保留原文"))
        assertEquals("称呼：小明\n加油", Sponsor.remark("小明\n其他", "加油"))
        assertEquals(500, Sponsor.remark("", "a".repeat(501)).length)
    }

    @Test
    fun checkoutEncodesOneRemarkWithoutChangingAmountOrSource() {
        val base = Sponsor.payUrl(sku, 7, " ", "6.7.0_android")
        assertFalse(base.contains("remark="))
        assertTrue(base.endsWith("&custom_order_id=dzhz_6.7.0_android"))
        assertTrue(base.decodeURLQueryComponent().contains(""""count":7"""))
        val url = Sponsor.payUrl(sku, 7, " A&B ", "6.7.0_android", "加油 + 1\n#&?")
        assertTrue(url.startsWith("$base&remark="))
        val encoded = url.substringAfter("&remark=")
        assertFalse(encoded.contains('&'))
        assertEquals("称呼：A&B\n加油 + 1\n#&?", encoded.decodeURLQueryComponent())
    }
}
