package com.xjtu.toolbox.agent

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AgentPdfReaderTest {
    private class FakePdf(
        private val pages: List<String>,
        override val textUnavailable: String? = null,
        private val local: Map<Int, AgentOcrClient.Result>? = null,
    ) : AgentPdf {
        val rendered = mutableListOf<Int>()
        override val pageCount get() = pages.size
        override suspend fun texts(pages: List<Int>) =
            pages.associateWith { if (textUnavailable == null) this.pages[it - 1] else "" }
        override suspend fun render(pages: List<Int>): Map<Int, ByteArray> {
            rendered += pages
            return pages.associateWith { byteArrayOf(it.toByte()) }
        }
        override suspend fun recognize(pages: List<Int>) = local
    }

    private fun read(
        pdf: AgentPdf, mode: String = "auto", pages: String? = null, offset: Int = 0, query: String? = null,
        ocr: AgentOcrClient? = null,
    ) = runBlocking {
        val options = AgentDocReader.Options(pages, mode, offset, query)
        AgentPdfReader.read("讲义.pdf", ByteArray(8), options, ocr, "test-${System.nanoTime()}") { it(pdf) }
    }

    @Test fun scannedPagesBecomeImagesAndTheRestAreListed() {
        val pdf = FakePdf(listOf("第一章", "", "", "", "", ""))
        val doc = read(pdf, pages = "1-6")
        assertContains(doc.text, "【PDF 第 1 页】\n第一章")
        assertContains(doc.text, "image_pages_pending: 6")
        assertEquals(listOf(2, 3, 4, 5), pdf.rendered)
        assertEquals(4, doc.images.size)
    }

    @Test fun textModeNeverRendersPages() {
        val pdf = FakePdf(listOf("第一章", ""))
        assertContains(read(pdf, mode = "text").text, "image_pages: 2; 可用 mode=images 读取")
        assertTrue(pdf.rendered.isEmpty())
    }

    @Test fun longPageContinuesFromTheReportedOffset() {
        val pdf = FakePdf(listOf("甲".repeat(20_000)))
        val first = read(pdf).text
        val offset = Regex("text_offset=(\\d+)").find(first)!!.groupValues[1].toInt()
        assertTrue(offset in 1 until 20_000)
        val rest = read(pdf, pages = "1", offset = offset).text
        assertFalse("text_truncated" in rest)
        assertEquals(20_000, (first + rest).count { it == '甲' })
    }

    @Test fun searchCountsIgnoringCaseAndReportsScannedPages() {
        val text = read(FakePdf(listOf("Kotlin 与 kotlin", "", "别的")), mode = "search", query = "KOTLIN").text
        assertContains(text, "hit_pages: 1")
        assertContains(text, "1（2 处）")
        assertContains(text, "unsearchable_pages: 1")
    }

    @Test fun systemWithoutTextSaysSoInsteadOfReportingNoHits() {
        val pdf = FakePdf(listOf("看不到"), textUnavailable = "系统太旧")
        assertContains(read(pdf, mode = "search", query = "到").text, "search_unavailable: 系统太旧")
        assertContains(read(pdf, mode = "info").text, "text_unavailable: 系统太旧")
    }

    @Test fun unreadableScansFallBackToTheirImages() {
        val results = mapOf(
            1 to AgentOcrClient.Result.Ok(listOf("识别出来的字")),
            2 to AgentOcrClient.Result.Failed("太糊"),
        )
        val local = FakePdf(listOf("", ""), local = results)
        val doc = read(local)
        assertContains(doc.text, "【PDF 第 1 页·本机 OCR】\n识别出来的字")
        assertContains(doc.text, "failed: 太糊")
        assertEquals(listOf(2), local.rendered)

        val cloud = FakePdf(listOf("", ""))
        val client = object : AgentOcrClient {
            override suspend fun recognize(fileName: String, bytes: ByteArray): AgentOcrClient.Result =
                AgentOcrClient.Result.Ok(listOf(if (bytes.single() == 1.toByte()) "云端识别" else ""))
        }
        val recognized = read(cloud, ocr = client)
        assertContains(recognized.text, "【PDF 第 1 页·OCR】\n云端识别")
        assertEquals(1, recognized.images.size)
        assertEquals(listOf(1, 2), cloud.rendered, "已经转好的图不再转一遍")
    }

    @Test fun badArgumentsAreReportedAndBrokenFilesExplained() {
        assertFailsWith<IllegalArgumentException> { read(FakePdf(listOf("a", "b")), offset = 5) }
        assertFailsWith<IllegalArgumentException> { read(FakePdf(listOf("a")), mode = "other") }
        assertContains(read(FakePdf(emptyList())).text, "没有页面")
    }
}
