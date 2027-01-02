// l10n-ignore-file (LLM agent tool schema & result text)
package com.xjtu.toolbox.agent

import com.xjtu.toolbox.util.collapseWhitespace
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/** 系统打开的一份 PDF。页码从 1 开始，同一时刻只有一个读取在用。 */
interface AgentPdf {
    val pageCount: Int

    /** 系统取不了 PDF 里的文字时说明原因；能取时为 null。 */
    val textUnavailable: String? get() = null

    /** 这几页的文字，没有文字的页给空串。 */
    suspend fun texts(pages: List<Int>): Map<Int, String>

    /** 这几页转成 JPEG，转不出来的页不给。 */
    suspend fun render(pages: List<Int>): Map<Int, ByteArray>

    /** 系统自带的检索：命中的页 → 处数。没有的端返回 null，按取出的文字找。 */
    suspend fun search(query: String): Map<Int, Int>? = null

    /** 本机识别扫描页；没有的端返回 null，改用云端识别或给页面图。 */
    suspend fun recognize(pages: List<Int>): Map<Int, AgentOcrClient.Result>? = null
}

/**
 * 小岱读 PDF，各端同一份：文字页直接读；没有文字的页先识别，识别不了就转成图给模型看。
 * 系统接口不给书签，info 改列每页首行，search 按关键词找页。各端只负责打开文件（[AgentPdf]）。
 */
class AgentPdfReader(private val pdf: AgentPdf, private val name: String, private val byteSize: Int) {

    private val header = "file: $name; format: pdf; bytes: $byteSize; pages: ${pdf.pageCount}; page_numbering: physical_1_based"

    /** [ocrKey] 是这份文件在识别缓存里的名字，见 [AgentDocBackend.ocrCacheKey]。 */
    suspend fun read(options: AgentDocReader.Options, ocr: AgentOcrClient?, ocrKey: String): AgentDocReader.Doc {
        if (pdf.pageCount <= 0) return AgentDocReader.Doc(ToolReply.failed("read_pdf", "文件损坏、已加密或没有页面"))
        return when (options.mode) {
            "info" -> doc("$header\n${heads()}")
            "search" -> doc("$header\n${search(options.query?.trim().orEmpty())}")
            "images" -> {
                val selected = AgentDocumentPages.select(options.pages, pdf.pageCount, IMAGE_PAGES)
                doc("$header\nimage_pages: ${selected.joinToString(",")}", pdf.render(selected))
            }
            else -> readText(options, ocr, ocrKey)
        }
    }

    private suspend fun readText(options: AgentDocReader.Options, ocr: AgentOcrClient?, ocrKey: String): AgentDocReader.Doc {
        val (body, empty) = text(options.pages, options.textOffset)
        val text = "$header\n$body"
        if (empty.isEmpty()) return doc(text)
        if (options.mode == "text") return doc("$text\nimage_pages: ${empty.joinToString(",")}; 可用 mode=images 读取")
        val scanned = empty.take(OCR_PAGES)
        pdf.recognize(scanned)?.let { results -> return withOcr(text, scanned, results, "本机 OCR") }
        if (ocr != null) {
            val renders = pdf.render(scanned)
            val results = coroutineScope {
                renders.map { (page, jpeg) -> async { page to AgentDocReader.cachedOcr(ocr, "$ocrKey:$page", "$name-p$page.jpg", jpeg) } }
                    .awaitAll().toMap()
            }
            return withOcr(text, scanned, results, "OCR", renders)
        }
        val more = empty.drop(IMAGE_PAGES)
        return doc(
            text + if (more.isEmpty()) "" else "\nimage_pages_pending: ${more.joinToString(",")}",
            pdf.render(empty.take(IMAGE_PAGES)),
        )
    }

    private fun doc(text: String, renders: Map<Int, ByteArray> = emptyMap()): AgentDocReader.Doc {
        val note = if (renders.isEmpty()) "" else "\n页面图（第 ${renders.keys.joinToString(",")} 页）在下一条消息中。"
        return AgentDocReader.Doc("$text$note\n${ToolReply.EXTERNAL_DATA}", renders.values.map(AgentDocReader::dataUrl))
    }

    /** 识别为空（多半是纯图）或失败的页退回页面图。[renders] 是已经转好的图。 */
    private suspend fun withOcr(
        body: String, pages: List<Int>, results: Map<Int, AgentOcrClient.Result>, label: String,
        renders: Map<Int, ByteArray>? = null,
    ): AgentDocReader.Doc {
        val text = StringBuilder(body)
        val unread = mutableListOf<Int>()
        for (page in pages) {
            val result = results[page]
            val recognized = (result as? AgentOcrClient.Result.Ok)?.pages?.firstOrNull().orEmpty()
            if (recognized.isNotBlank()) {
                text.append("\n【PDF 第 $page 页·$label】\n").append(recognized.take(TEXT_LIMIT / OCR_PAGES * 2))
            } else {
                text.append("\n【PDF 第 $page 页·$label】")
                    .append(if (result is AgentOcrClient.Result.Ok) "无文字，可能是纯图" else "failed: ${(result as? AgentOcrClient.Result.Failed)?.reason ?: "页面图生成失败"}")
                unread += page
            }
        }
        text.append("\nocr_note: 扫描页已识别为文字；公式、图表要看原样用 mode=images")
        val fallback = unread.take(IMAGE_PAGES)
        return doc(text.toString(), when {
            fallback.isEmpty() -> emptyMap()
            renders != null -> renders.filterKeys { it in fallback }
            else -> pdf.render(fallback)
        })
    }

    /** 正文，以及其中没有文字的页（扫描件）。 */
    private suspend fun text(pages: String?, offset: Int): Pair<String, List<Int>> {
        val selected = AgentDocumentPages.select(pages, pdf.pageCount, TEXT_PAGES)
        require(offset == 0 || selected.size == 1) { "text_offset 只用于单页续读" }
        val texts = pdf.texts(selected)
        val empty = mutableListOf<Int>()
        val body = StringBuilder()
        var read = 0
        for (page in selected) {
            val text = texts[page].orEmpty().trim()
            read++
            body.append("\n【PDF 第 $page 页】\n")
            if (text.isEmpty()) {
                empty += page
                body.append("text: empty\n")
            } else {
                val from = offset.coerceAtMost(text.length)
                val end = minOf(text.length, from + (TEXT_LIMIT - body.length).coerceAtLeast(0))
                body.append(text, from, end).append('\n')
                if (end < text.length) {
                    body.append("text_truncated: page=$page; next: pages=$page, text_offset=$end\n")
                    break
                }
            }
            if (body.length >= TEXT_LIMIT) break
        }
        selected.drop(read).takeIf { it.isNotEmpty() }?.let { body.append("unread_pages: ${it.joinToString(",")}\n") }
        return body.toString() to empty
    }

    /** 每页首行（幻灯片多半就是标题）当目录用，无文字的页合并成区间。 */
    private suspend fun heads(): String {
        pdf.textUnavailable?.let { return "text_unavailable: $it；用 mode=auto 或 mode=images 读取" }
        val pages = (1..minOf(pdf.pageCount, HEAD_PAGES)).toList()
        val blank = mutableListOf<Int>()
        return buildString {
            append("page_heads（每页首行，可据此定位）:\n")
            for (chunk in pages.chunked(TEXT_PAGES)) {
                val texts = pdf.texts(chunk)
                for (page in chunk) {
                    val head = texts[page].orEmpty().lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }
                    if (head == null) blank += page else append("$page: ${head.take(40)}\n")
                }
            }
            if (pdf.pageCount > pages.size) append("heads_truncated: 只列前 ${pages.size} 页，后面用 mode=search 找\n")
            if (blank.isNotEmpty()) append("image_only_pages: ${ranges(blank)}（扫描或纯图，auto 会识别或转图）\n")
            append("outline: 系统接口不提供书签，找章节用 mode=search 加 query")
        }
    }

    private suspend fun search(query: String): String {
        if (query.isEmpty()) return ToolReply.missing("query")
        val found = pdf.search(query)
        if (found == null) pdf.textUnavailable?.let { return "search_unavailable: $it；用 mode=auto 或 mode=images 读取" }
        val hits = mutableListOf<String>()
        var hitPages = 0
        var blank = 0
        for (chunk in (1..pdf.pageCount).chunked(TEXT_PAGES)) {
            val texts = pdf.texts(chunk)
            for (page in chunk) {
                val text = texts[page].orEmpty()
                if (text.isBlank() && page !in found.orEmpty()) blank++
                // 系统检索认得跨行的词，按文字找认不出；反过来也一样，两边有一边命中就算
                val count = maxOf(found?.get(page) ?: 0, text.occurrences(query))
                if (count == 0) continue
                hitPages++
                if (hits.size < SEARCH_HITS) {
                    val at = text.indexOf(query, ignoreCase = true).coerceAtLeast(0)
                    val snippet = text.substring((at - 40).coerceAtLeast(0), (at + query.length + 60).coerceAtMost(text.length))
                    hits += "$page（$count 处）: ${snippet.collapseWhitespace()}"
                }
            }
        }
        return buildString {
            append("query: $query; hit_pages: $hitPages\n")
            hits.forEach { append(it).append('\n') }
            if (hitPages > hits.size) append("hits_truncated: 只列前 ${hits.size} 页\n")
            if (blank > 0) append("unsearchable_pages: $blank（无文字层的扫描页检索不到）\n")
        }.trimEnd()
    }

    private fun String.occurrences(word: String): Int {
        var count = 0
        var at = indexOf(word, ignoreCase = true)
        while (at >= 0) {
            count++
            at = indexOf(word, at + word.length, ignoreCase = true)
        }
        return count
    }

    private fun ranges(pages: List<Int>): String = buildList {
        var start = pages.first()
        var prev = start
        for (p in pages.drop(1) + Int.MIN_VALUE) {
            if (p == prev + 1) { prev = p; continue }
            add(if (start == prev) "$start" else "$start-$prev")
            start = p
            prev = p
        }
    }.joinToString(",")

    companion object {
        private val MODES = setOf("auto", "info", "search", "text", "images")
        private const val TEXT_LIMIT = 12_000
        private const val TEXT_PAGES = 20
        private const val IMAGE_PAGES = 4
        private const val OCR_PAGES = 8
        private const val HEAD_PAGES = 150
        private const val SEARCH_HITS = 30

        /** 检查参数，用 [open] 打开后读取；参数不对照样抛出，打不开、读坏了说明原因。 */
        suspend fun read(
            name: String, bytes: ByteArray, options: AgentDocReader.Options, ocr: AgentOcrClient?, ocrKey: String,
            open: suspend (read: suspend (AgentPdf) -> AgentDocReader.Doc) -> AgentDocReader.Doc,
        ): AgentDocReader.Doc {
            require(options.mode in MODES) { "mode 应为 auto、info、search、text 或 images" }
            require(options.textOffset >= 0) { "text_offset 不能为负数" }
            return try {
                open { AgentPdfReader(it, name, bytes.size).read(options, ocr, ocrKey) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (invalid: IllegalArgumentException) {
                throw invalid
            } catch (failure: Exception) {
                AgentDocReader.Doc(ToolReply.failed("read_pdf", failure.message ?: "pdf_error"))
            }
        }
    }
}
