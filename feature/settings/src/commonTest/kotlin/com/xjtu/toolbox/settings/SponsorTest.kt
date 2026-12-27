package com.xjtu.toolbox.settings

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SponsorTest {
    @Test
    fun readsStockWrittenAsNumberOrText() {
        val body = """{"ec":200,"em":"","data":{"plan":{"plan_id":"p"},"list":[
            {"sku_id":"a","name":"柠檬水","price":"5.00","stock":0},{"sku_id":"b","name":"鸡腿","price":"8.50","stock":"3"},{"sku_id":"c","name":"其他","price":"1.00","stock":""}]}}"""
        assertEquals(
            listOf(SponsorOption("a", "柠檬水", "5", 0), SponsorOption("b", "鸡腿", "8.50", 3), SponsorOption("c", "其他", "1", null)),
            Sponsor.parse(body),
        )
        assertNull(Sponsor.parse("""{"ec":400,"em":"","data":[]}"""))
        assertNull(Sponsor.parse("<html>"))
    }

    @Test
    fun payUrlEncodesNameAndOmitsItWhenBlank() {
        val base = "https://ifdian.net/order/create?product_type=1&plan_id=p&sku=%5B%7B%22sku_id%22%3A%22a%22%2C%22count%22%3A1%7D%5D&custom_order_id=dzhz_6.7.0_android"
        assertEquals(base, Sponsor.payUrl("a", "  ", "6.7.0_android", plan = "p"))
        assertEquals("$base&remark=%E7%A7%B0%E5%91%BC%EF%BC%9AA%26B%20c", Sponsor.payUrl("a", " A&B c ", "6.7.0_android", plan = "p"))
    }
}
