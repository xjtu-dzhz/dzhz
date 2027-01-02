package com.xjtu.toolbox.lms

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertNull

class LmsAttachmentCheckTest {
    /** 文件不在了学堂也回 200 的网页，不能存成一份打不开的 PDF。 */
    @Test
    fun `网页冒充附件时拒收，本来就是网页的照收`() {
        val page = "<!DOCTYPE html><html>请登录</html>".encodeToByteArray()
        assertFails { lmsAttachmentMime("作业.pdf", "", "text/html; charset=utf-8", page) }
        assertFails { lmsAttachmentMime("作业.pdf", "application/pdf", "application/octet-stream", page) }
        assertEquals("text/html", lmsAttachmentMime("课件.html", "", "text/html", page))
        assertEquals("application/pdf", lmsAttachmentMime("作业.pdf", "application/pdf", null, "%PDF-1.7".encodeToByteArray()))
    }

    @Test
    fun `老课件里校内的 http 图改走 https，外站的不取`() = runBlocking {
        suspend fun target(raw: String): String? {
            var seen: String? = null
            readLmsInlineImage(raw, { seen = it; null }, { seen = it; null })
            return seen
        }
        assertEquals("https://lms.xjtu.edu.cn/a.png", target("http://lms.xjtu.edu.cn/a.png"))
        assertNull(target("http://example.org/a.png"))
        assertNull(target("http://xjtu.edu.cn.example.org/a.png"))
        assertNull(target("http://lms.xjtu.edu.cn:8080/a.png"))
    }
}
