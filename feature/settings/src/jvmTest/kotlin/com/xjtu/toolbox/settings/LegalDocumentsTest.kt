package com.xjtu.toolbox.settings

import com.xjtu.toolbox.legal.LegalDocument
import com.xjtu.toolbox.legal.legalSections
import com.xjtu.toolbox.platform.readBundledText
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 协议正文的格式：专抓人工改 Markdown 时的手误。 */
class LegalDocumentsTest {
    private val texts = LegalDocument.entries.associateWith { runBlocking { readBundledText(it.file) } }

    @Test fun `开头写明日期和主体，各节连着编号`() {
        for ((document, text) in texts) {
            val sections = legalSections(text)
            assertTrue(Regex("更新日期：20\\d{2} 年 \\d{1,2} 月 \\d{1,2} 日").containsMatchIn(sections.first()), document.file)
            assertTrue("岱宗盒子开发团队" in sections.first(), document.file)
            assertEquals(List(sections.size - 1) { "# ${NUMBERS[it]}、" }, sections.drop(1).map { it.take(4) }, document.file)
        }
        assertEquals(1, texts.values.map { it.lineSequence().first() }.distinct().size, "两份文件的更新日期应当一致")
    }

    @Test fun `没有没填完的内容，也没有手机上看不全的表格`() {
        for ((document, text) in texts) {
            assertFalse("待填" in text || "【" in text, document.file)
            assertFalse(text.lines().any { it.startsWith("|") }, document.file)
        }
    }

    @Test fun `正文里提到的第几节都存在`() {
        for ((document, text) in texts) {
            val last = legalSections(text).size - 1
            for (ref in Regex("第([一二三四五六七八九十])节").findAll(text)) {
                assertTrue(NUMBERS.indexOf(ref.groupValues[1]) in 0 until last, "${document.file}：${ref.value}")
            }
        }
    }

    private companion object {
        const val NUMBERS = "一二三四五六七八九十"
    }
}
