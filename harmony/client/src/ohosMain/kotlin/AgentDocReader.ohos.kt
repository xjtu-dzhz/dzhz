package com.xjtu.toolbox.harmony

import com.xjtu.toolbox.agent.AgentConfig
import com.xjtu.toolbox.agent.AgentDocReader
import com.xjtu.toolbox.agent.AgentPdf
import com.xjtu.toolbox.agent.AgentPdfReader
import com.xjtu.toolbox.agent.AgentOcrClient
import com.xjtu.toolbox.agent.KtorDeepSeekOcr
import com.xjtu.toolbox.agent.ToolReply
import com.xjtu.toolbox.auth.casSha256
import com.xjtu.toolbox.platform.SystemZipCodec
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.platform.synchronizedBlock
import com.xjtu.toolbox.util.AppJson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Surface
import org.jetbrains.skia.impl.use
import kotlin.io.encoding.Base64
import kotlin.math.roundToInt

internal fun ocrPreferences(accountId: String) = keyValueStore(
    "doc_ocr_" + casSha256(accountId.encodeToByteArray()).toHexString(),
)

private val readerCounterLock = Any()
private var readerCounter = 0L

private fun nextReaderInstanceKey(): String = synchronizedBlock(readerCounterLock) {
    readerCounter++
    "ohos_doc_$readerCounter"
}

/**
 * HarmonyOS 文档读取器（方案 A：本机离线 `@kit.CoreVisionKit` OCR 优先 + 可切换 DeepSeek 云端 OCR）。
 * - `cfg.offlineOcr == true`：绝不实例化 [KtorDeepSeekOcr]；PDF 扫描页走 `agentPdf` `ocr`（本机识别），
 *   老式 `.doc`/`.ppt` 拒绝上传并返回 `needs_cloud_ocr`。
 * - `cfg.offlineOcr == false`：只要 `cfg.deepSeekToolKey` 非空（独立于 `searchEngine`），
 *   PDF 扫描页和老式 `.doc`/`.ppt` 使用 [KtorDeepSeekOcr] 识别并走 LRU 缓存。
 */
internal class HarmonyAgentDocReader(
    private val config: () -> AgentConfig,
    private val current: () -> Boolean,
) {
    private val instanceKey = nextReaderInstanceKey()

    suspend fun read(
        name: String,
        bytes: ByteArray,
        pages: String? = null,
        mode: String = "auto",
        textOffset: Int = 0,
        query: String? = null,
    ): AgentDocReader.Doc = withContext(Dispatchers.IO) {
        if (!current()) throw CancellationException("账号已切换")
        val cfg = config()
        val backend = HarmonyAgentDocBackend(instanceKey, current, cfg.offlineOcr)
        val doc = backend.read(
            name = name,
            bytes = bytes,
            options = AgentDocReader.Options(pages = pages, mode = mode, textOffset = textOffset, query = query),
        ) {
            cfg.deepSeekToolKey.takeIf { it.isNotBlank() }?.let { KtorDeepSeekOcr(apiKey = it, current = current) }
        }
        if (!current()) throw CancellationException("账号已切换")
        doc
    }
}

private class HarmonyAgentDocBackend(
    instanceKey: String,
    private val current: () -> Boolean,
    offlineOcr: Boolean,
) : HarmonyDocumentBackend(instanceKey, offlineOcr) {
    override val zip = SystemZipCodec

    override suspend fun pdf(
        name: String,
        bytes: ByteArray,
        options: AgentDocReader.Options,
        ocr: AgentOcrClient?,
    ): AgentDocReader.Doc {
        if (bytes.isEmpty() || bytes.size > MAX_PDF_BYTES) {
            return AgentDocReader.Doc(ToolReply.failed("read_pdf", "empty_or_too_large"))
        }
        return AgentPdfReader.read(name, bytes, options, ocr, ocrCacheKey(bytes)) { read ->
            withStagedExport(bytes) { token ->
                try {
                    val info = callPdf("count", token)
                    read(HostPdf(
                        token,
                        pageCount = info["pageCount"]?.jsonPrimitive?.intOrNull ?: error("PDF 页数无效"),
                        readsText = info["textAvailable"]?.jsonPrimitive?.booleanOrNull == true,
                    ))
                } finally {
                    // A post survives cancellation of this coroutine. The Ability also closes on reset.
                    Host.post("agentPdf", token, """{"action":"close"}""")
                }
            }
        }
    }

    private inner class HostPdf(
        private val token: String, override val pageCount: Int, readsText: Boolean,
    ) : AgentPdf {
        override val textUnavailable: String? = if (readsText) null else "系统版本低于 API 23，取不了 PDF 里的文字"

        override suspend fun texts(pages: List<Int>): Map<Int, String> {
            if (textUnavailable != null) return emptyMap()
            val texts = callPdf("text", token, pages = pages)["pages"]?.jsonObject ?: return emptyMap()
            return pages.associateWith { texts[it.toString()]?.jsonPrimitive?.content.orEmpty() }
        }

        override suspend fun render(pages: List<Int>): Map<Int, ByteArray> {
            if (pages.isEmpty()) return emptyMap()
            val images = callPdf("render", token, pages = pages)["pages"]?.jsonObject ?: return emptyMap()
            return buildMap {
                for (page in pages) {
                    val encoded = images[page.toString()]?.jsonPrimitive?.content.orEmpty()
                    if (encoded.isNotBlank()) runCatching { Base64.decode(encoded) }.onSuccess { put(page, it) }
                }
            }
        }

        override suspend fun search(query: String): Map<Int, Int>? {
            val found = callPdf("search", token, query = query)
            if (found["available"]?.jsonPrimitive?.booleanOrNull != true) return null
            return found["hits"]?.jsonArray.orEmpty().mapNotNull { item ->
                val page = item.jsonObject["page"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
                page to (item.jsonObject["count"]?.jsonPrimitive?.intOrNull ?: 1)
            }.toMap()
        }

        override suspend fun recognize(pages: List<Int>): Map<Int, AgentOcrClient.Result>? {
            if (!offlineOcr) return null
            return callPdf("ocr", token, pages = pages)["results"]?.jsonArray.orEmpty().mapNotNull { item ->
                val row = item.jsonObject
                val page = row["page"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
                page to if (row["ok"]?.jsonPrimitive?.booleanOrNull == true) {
                    AgentOcrClient.Result.Ok(listOf(row["text"]?.jsonPrimitive?.content.orEmpty().trim()))
                } else {
                    AgentOcrClient.Result.Failed(row["reason"]?.jsonPrimitive?.content.orEmpty().ifBlank { "ocr_failed" })
                }
            }.toMap()
        }
    }

    override fun image(name: String, bytes: ByteArray): AgentDocReader.Doc =
        AgentDocReader.imageDoc(name, scaleImageToJpeg(bytes))

    private suspend fun callPdf(
        action: String,
        token: String,
        pages: List<Int>? = null,
        query: String? = null,
        maxWidth: Int = PAGE_WIDTH,
    ): JsonObject {
        if (!current()) throw CancellationException("账号已切换")
        val body = buildJsonObject {
            put("action", action)
            if (pages != null) {
                put("pages", buildJsonArray { pages.forEach { add(JsonPrimitive(it)) } })
            }
            if (query != null) put("query", query)
            if (action == "render" || action == "ocr") put("maxWidth", maxWidth)
        }.toString()
        val raw = Host.call("agentPdf", token, body)
        if (!current()) throw CancellationException("账号已切换")
        return AppJson.parseToJsonElement(raw).jsonObject
    }

    private fun scaleImageToJpeg(bytes: ByteArray): ByteArray? = runCatching {
        Image.makeFromEncoded(bytes).use { source ->
            val longest = maxOf(source.width, source.height)
            if (longest <= 0) return@use null
            val scale = minOf(1.0, IMAGE_MAX_EDGE.toDouble() / longest.toDouble())
            if (scale >= 1.0) {
                source.encodeToData(EncodedImageFormat.JPEG, IMAGE_JPEG_QUALITY)?.use { it.bytes }
            } else {
                val outW = (source.width * scale).roundToInt().coerceAtLeast(1)
                val outH = (source.height * scale).roundToInt().coerceAtLeast(1)
                Surface.makeRasterN32Premul(outW, outH).use { surface ->
                    surface.canvas.drawImageRect(
                        source,
                        Rect.makeWH(source.width.toFloat(), source.height.toFloat()),
                        Rect.makeWH(outW.toFloat(), outH.toFloat()),
                        SamplingMode.LINEAR,
                        null,
                        true,
                    )
                    surface.makeImageSnapshot().use { scaled ->
                        scaled.encodeToData(EncodedImageFormat.JPEG, IMAGE_JPEG_QUALITY)?.use { it.bytes }
                    }
                }
            }
        }
    }.getOrNull()

    private companion object {
        const val MAX_PDF_BYTES = 32 * 1024 * 1024
        const val PAGE_WIDTH = 1400
        const val IMAGE_MAX_EDGE = 1600
        const val IMAGE_JPEG_QUALITY = 82
    }
}
