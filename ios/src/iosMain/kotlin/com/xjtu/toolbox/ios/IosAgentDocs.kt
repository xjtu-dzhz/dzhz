package com.xjtu.toolbox.ios

import com.xjtu.toolbox.agent.AgentDocBackend
import com.xjtu.toolbox.agent.AgentDocReader
import com.xjtu.toolbox.agent.AgentPdf
import com.xjtu.toolbox.agent.AgentPdfReader
import com.xjtu.toolbox.agent.AgentOcrClient
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGSizeMake
import platform.PDFKit.PDFDocument
import platform.PDFKit.PDFPage
import platform.PDFKit.kPDFDisplayBoxCropBox

/**
 * iPhone 上的文档读法，全在本机做：PDF 用系统的 PDFKit 取文字，扫描页转成图给模型看；图片缩放后给模型看。
 * 没有接 OCR，老式 doc、ppt 读不了。
 */
internal object IosAgentDocs : AgentDocBackend {
    private const val PAGE_EDGE = 1_600.0

    override val zip = iosZipCodec

    override val legacyOfficeNote get() = "iPhone 上读不了老式 doc、ppt，请先另存为 docx、pptx 或 PDF 再读" // l10n-ignore

    override fun image(name: String, bytes: ByteArray) = AgentDocReader.imageDoc(name, iosJpeg(bytes, PAGE_EDGE))

    override suspend fun pdf(name: String, bytes: ByteArray, options: AgentDocReader.Options, ocr: AgentOcrClient?): AgentDocReader.Doc =
        AgentPdfReader.read(name, bytes, options, ocr, ocrCacheKey(bytes)) { read ->
            // 打不开的文件，构造会直接抛空指针
            read(IosPdf(runCatching { PDFDocument(data = bytes.toNSData()) }.getOrNull()))
        }

    private class IosPdf(private val document: PDFDocument?) : AgentPdf {
        override val pageCount: Int = document?.pageCount?.toInt() ?: 0

        private fun page(number: Int): PDFPage? = document?.pageAtIndex((number - 1).toULong())

        override suspend fun texts(pages: List<Int>) = pages.associateWith { page(it)?.string?.trim().orEmpty() }

        override suspend fun render(pages: List<Int>): Map<Int, ByteArray> = buildMap {
            for (number in pages) page(number)?.let(::jpeg)?.let { put(number, it) }
        }

        private fun jpeg(page: PDFPage): ByteArray? {
            val (width, height) = page.boundsForBox(kPDFDisplayBoxCropBox).useContents { size.width to size.height }
            if (width <= 0.0 || height <= 0.0) return null
            // 旋转过的页宽高是反的，给一个正方形的框，系统按实际比例缩进去
            return iosJpeg(page.thumbnailOfSize(CGSizeMake(PAGE_EDGE, PAGE_EDGE), kPDFDisplayBoxCropBox), PAGE_EDGE)
        }
    }
}
