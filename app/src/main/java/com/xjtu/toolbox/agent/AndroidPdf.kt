package com.xjtu.toolbox.agent

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.ParcelFileDescriptor
import com.xjtu.toolbox.platform.JvmZipCodec
import java.io.File

/** 系统 [PdfRenderer] 打开的 PDF。取文字、检索要 Android 15；更低版本一律当无文字页，交给识别或转图。 */
internal class AndroidPdf private constructor(private val renderer: PdfRenderer) : AgentPdf {
    private val readsText = Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM

    override val pageCount: Int get() = renderer.pageCount

    override val textUnavailable: String? get() = if (readsText) null else "系统低于 Android 15，取不了 PDF 里的文字" // l10n-ignore

    override suspend fun texts(pages: List<Int>): Map<Int, String> = pages.associateWith(::text)

    override suspend fun render(pages: List<Int>): Map<Int, ByteArray> = pages.associateWith(::renderPage)

    override suspend fun search(query: String): Map<Int, Int>? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return null
        return buildMap {
            for (page in 1..pageCount) {
                val count = renderer.openPage(page - 1).use { it.searchText(query).size }
                if (count > 0) put(page, count)
            }
        }
    }

    fun text(page: Int): String =
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) ""
        else renderer.openPage(page - 1).use { p -> p.textContents.joinToString("\n") { it.text } }.trim()

    fun renderPage(page: Int): ByteArray = renderer.openPage(page - 1).use { p ->
        val h = (p.height.toFloat() / p.width * PAGE_WIDTH).toInt().coerceIn(1, PAGE_WIDTH * 3)
        val bmp = Bitmap.createBitmap(PAGE_WIDTH, h, Bitmap.Config.ARGB_8888)
        try {
            bmp.eraseColor(Color.WHITE)
            p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            agentJpeg(bmp)
        } finally {
            bmp.recycle()
        }
    }

    /** 分享进来的 PDF：[text] 是各页文字；整份都没有文字（扫描件，或系统低于 Android 15）时改给前几页的图。 */
    class Shared(val text: String, val pageImages: List<ByteArray>, val pageCount: Int)

    companion object {
        private const val PAGE_WIDTH = 1400

        inline fun <T> open(context: Context, bytes: ByteArray, block: (AndroidPdf) -> T): T {
            val tmp = File.createTempFile("read-", ".pdf", File(context.cacheDir, "agent_docs").apply { mkdirs() })
            return try {
                tmp.writeBytes(bytes)
                ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY).use { fd -> PdfRenderer(fd).use { block(of(it)) } }
            } finally {
                tmp.delete()
            }
        }

        fun of(renderer: PdfRenderer) = AndroidPdf(renderer)

        fun shared(context: Context, bytes: ByteArray, maxChars: Int, maxImages: Int): Shared = open(context, bytes) { pdf ->
            val text = StringBuilder()
            for (page in 1..pdf.pageCount) {
                if (text.length > maxChars) break
                val body = pdf.text(page)
                if (body.isNotBlank()) text.append("【第 $page 页】\n").append(body).append('\n') // l10n-ignore
            }
            val images = if (text.isEmpty()) (1..minOf(pdf.pageCount, maxImages)).map(pdf::renderPage) else emptyList()
            Shared(text.toString(), images, pdf.pageCount)
        }
    }
}

internal fun agentJpeg(bmp: android.graphics.Bitmap): ByteArray =
    java.io.ByteArrayOutputStream().also { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, it) }.toByteArray()

/** 手机上的文档读法：PDF 用系统 PdfRenderer，图片按 1600px 长边缩放成 JPEG。 */
internal class AndroidDocBackend(private val context: Context) : AgentDocBackend {
    override val zip = JvmZipCodec

    override suspend fun pdf(name: String, bytes: ByteArray, options: AgentDocReader.Options, ocr: AgentOcrClient?) =
        AgentPdfReader.read(name, bytes, options, ocr, ocrCacheKey(bytes)) { read -> AndroidPdf.open(context, bytes) { read(it) } }

    override fun image(name: String, bytes: ByteArray): AgentDocReader.Doc {
        val bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            ?: return AgentDocReader.imageDoc(name, null)
        val scale = minOf(1f, 1600f / maxOf(bmp.width, bmp.height))
        val scaled = if (scale < 1f) {
            android.graphics.Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true)
        } else bmp
        return AgentDocReader.imageDoc(name, agentJpeg(scaled))
    }
}
