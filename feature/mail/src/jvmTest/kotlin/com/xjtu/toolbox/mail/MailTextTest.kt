package com.xjtu.toolbox.mail

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.datetime.LocalDate

class MailTextTest {
    @Test fun `只填学号也补成完整地址，别的域名不收`() {
        assertEquals("student@stu.xjtu.edu.cn", schoolMailAddress(" student "))
        assertEquals("student@stu.xjtu.edu.cn", schoolMailAddress("student@STU.xjtu.edu.cn"))
        assertNull(schoolMailAddress("student@example.com"))
        assertNull(schoolMailAddress("@stu.xjtu.edu.cn"))
        assertNull(schoolMailAddress("a b"))
    }

    @Test fun `收件人用中英文逗号分号和换行都能隔开，认不出的单独列出`() {
        val (good, bad) = splitRecipients("a@example.com，b@example.com;\n<A@example.com> 小明") { '@' in it }
        assertEquals(listOf("a@example.com", "b@example.com"), good.map { it.address })
        assertEquals(listOf("小明"), bad)
    }

    @Test fun `两封信里同名的内嵌图不会串`() {
        val html = """<img src="cid:logo"><img SRC='cid:b'>正文里的 cid:logo 不动"""
        assertEquals("""<img src="cid:1-2/logo"><img SRC='cid:1-2/b'>正文里的 cid:logo 不动""", scopeInlineImages(html, "1-2"))
    }

    @Test fun `只有真的引用了网上的图才提示`() {
        assertTrue(hasRemoteImages("""<p><img width="1" src="https://example.com/a.png"></p>"""))
        assertTrue(hasRemoteImages("<img src=//example.com/a.png>"))
        assertFalse(hasRemoteImages("""<img src="cid:a"> https://example.com/a.png"""))
        assertEquals("""<p>一<img src="cid:a">二</p>""", withoutRemoteImages("""<p>一<img src="cid:a"><IMG alt=x src='http://example.com/a.png'/>二</p>"""))
    }

    @Test fun `链接只放行网页，mailto 不带预填内容`() {
        assertTrue(isWebUrl("HTTPS://example.com"))
        assertFalse(isWebUrl("file:///etc/hosts"))
        assertFalse(isWebUrl("javascript:alert(1)"))
        assertEquals("a@example.com", mailtoAddress("mailto:a%40example.com?bcc=b@example.com&body=x"))
        assertNull(mailtoAddress("https://example.com"))
    }

    @Test fun `列表时间今天写钟点，往年带年份，按北京时间`() {
        val today = LocalDate(2027, 1, 3)
        assertEquals("08:05", mailListTime(Instant.parse("2027-01-03T00:05:00Z"), today))
        assertEquals("1-2", mailListTime(Instant.parse("2027-01-02T00:05:00Z"), today))
        assertEquals("2026-12-31", mailListTime(Instant.parse("2026-12-31T00:05:00Z"), today))
        assertEquals("", mailListTime(null, today))
    }
}
