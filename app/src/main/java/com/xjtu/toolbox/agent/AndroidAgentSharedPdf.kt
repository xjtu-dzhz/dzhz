package com.xjtu.toolbox.agent

import android.content.Context
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.xjtu.toolbox.account.AccountContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.util.UUID

internal const val MAX_SHARED_PDF_BYTES = 16L * 1024 * 1024

internal fun sharedPdfFile(context: Context, account: String?, id: String): File {
    require(UUID.fromString(id).toString() == id) { "PDF 编号无效。" }
    val directory = File(context.noBackupFilesDir, "agent_shared_pdfs${AccountContext.suffixFor(account)}")
    return File(directory, "$id.pdf")
}

internal fun deleteSharedPdf(context: Context, account: String?, pdf: AgentSharedPdf) {
    runCatching { sharedPdfFile(context, account, pdf.id).delete() }
}

internal suspend fun importSharedPdf(context: Context, uri: Uri, name: String, account: String?): AgentSharedPdf {
    val id = UUID.randomUUID().toString()
    val destination = sharedPdfFile(context, account, id)
    destination.parentFile?.mkdirs()
    var complete = false
    try {
        val input = requireNotNull(context.contentResolver.openInputStream(uri)) { "无法打开 PDF。" }
        input.buffered().use { source ->
            val header = ByteArray(5)
            var offset = 0
            while (offset < header.size) {
                val read = source.read(header, offset, header.size - offset)
                require(read > 0) { "文件不是有效的 PDF。" }
                offset += read
            }
            require(header.decodeToString() == "%PDF-") { "文件不是有效的 PDF。" }
            destination.outputStream().buffered().use { target ->
                target.write(header)
                val buffer = ByteArray(16 * 1024)
                var bytes = header.size.toLong()
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = source.read(buffer)
                    if (read < 0) break
                    bytes += read
                    require(bytes <= MAX_SHARED_PDF_BYTES) { "PDF 不能超过 16 MB。" }
                    target.write(buffer, 0, read)
                }
            }
        }
        val pageCount = ParcelFileDescriptor.open(destination, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { it.pageCount }
        }
        require(pageCount > 0) { "PDF 没有可读页面。" }
        val title = name.replace('\\', '/').substringAfterLast('/').filterNot { it.isISOControl() }.take(120)
            .ifBlank { "教材.pdf" }
        complete = true
        return AgentSharedPdf(id, title, pageCount)
    } finally {
        if (!complete) destination.delete()
    }
}
