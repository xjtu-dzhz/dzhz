package com.xjtu.toolbox.harmony

import com.xjtu.toolbox.account.KtorAccounts
import com.xjtu.toolbox.lms.KtorLmsFiles
import com.xjtu.toolbox.lms.LmsSavedAttachment
import com.xjtu.toolbox.lms.LmsDownloadJob
import com.xjtu.toolbox.lms.LmsDownloadResult
import com.xjtu.toolbox.media.DownloadedFile
import com.xjtu.toolbox.media.ExportedFileHistory
import com.xjtu.toolbox.util.safeDocumentName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlin.time.Clock

/** Sends an existing attachment to the system document picker and records its selected URI. */
internal class HarmonyLmsFiles(
    private val accounts: KtorAccounts,
    epoch: Long,
    private val owner: String,
    private val files: ExportedFileHistory,
) : KtorLmsFiles(accounts, epoch, owner) {
    override fun current() = files.accountId == owner && super.current()

    override suspend fun store(
        job: LmsDownloadJob,
        fetch: suspend (write: (ByteArray) -> Unit) -> LmsSavedAttachment,
    ): LmsDownloadResult {
        val name = safeDocumentName(job.name)
        return withStagedExport(write = { sink -> fetch(sink) }) { token, attachment ->
            val uri = Host.call("exportDownload", token, name, enqueueWith = { enqueue ->
                accounts.withIdentityLock { if (current()) enqueue() }
            })
            requireCurrent()
            withContext(Dispatchers.IO) {
                files.recordLmsExport(DownloadedFile(
                    name = name,
                    mimeType = attachment.mime,
                    uri = uri,
                    savedAt = Clock.System.now().toEpochMilliseconds(),
                    category = DownloadedFile.CATEGORY_LMS,
                    size = attachment.size,
                    lmsUploadName = job.originalUploadName(name),
                ), ::current)
            }
        }
    }
}
