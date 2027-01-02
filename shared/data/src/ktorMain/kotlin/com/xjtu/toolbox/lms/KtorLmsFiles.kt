package com.xjtu.toolbox.lms

import com.xjtu.toolbox.account.KtorAccounts
import com.xjtu.toolbox.auth.AccountSwitchedException
import com.xjtu.toolbox.auth.CampusHttpError
import com.xjtu.toolbox.auth.ktorCampusPublicClient
import com.xjtu.toolbox.auth.lmsAttachment
import com.xjtu.toolbox.auth.saveLmsAttachment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** 下完的附件：实际大小与类型。 */
data class LmsSavedAttachment(val size: Long, val mime: String)

/** 学堂的附件：页内图片、预览和下载。取数 iOS、鸿蒙共用，存到哪由 [store] 定。 */
abstract class KtorLmsFiles(
    private val accounts: KtorAccounts,
    private val epoch: Long,
    private val owner: String,
) : KtorLmsFileDelegate {
    protected open fun current(): Boolean = accounts.ownsSession(epoch, owner)

    protected suspend fun requireCurrent() {
        currentCoroutineContext().ensureActive()
        if (!current()) throw CancellationException("账号已切换") // l10n-ignore
    }

    /** [fetch] 边下边把字节交给收到的函数，全部收完才返回；失败、取消时抛出，由实现方清掉半截文件。 */
    protected abstract suspend fun store(
        job: LmsDownloadJob,
        fetch: suspend (write: (ByteArray) -> Unit) -> LmsSavedAttachment,
    ): LmsDownloadResult

    private suspend fun fetch(url: String, name: String, mime: String): LmsAttachment = withContext(Dispatchers.IO) {
        requireCurrent()
        try {
            accounts.withAccount(epoch) { it.lmsAttachment(url, name, mime, ktorCampusPublicClient) }.also { requireCurrent() }
        } catch (_: AccountSwitchedException) {
            throw CancellationException("账号已切换") // l10n-ignore
        }
    }

    override suspend fun image(url: String): ByteArray? = withContext(Dispatchers.IO) {
        requireCurrent()
        ktorCampusPublicClient.lmsInlineImage(url) { fetch(it, "", "").bytes }.also { requireCurrent() }
    }

    override suspend fun preview(upload: LmsUpload): ByteArray? {
        val url = lmsUploadContentUrl(upload, allowPreview = true) ?: return null
        return try {
            fetch(url, upload.name, upload.type).bytes
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            null
        }
    }

    override suspend fun save(job: LmsDownloadJob): LmsDownloadResult {
        val upload = job.upload
        val url = if (upload != null) lmsUploadContentUrl(upload, allowPreview = false) else job.url
        if (url.isNullOrBlank()) return LmsDownloadResult.Failed
        return try {
            store(job) { write ->
                requireCurrent()
                accounts.withAccount(epoch) {
                    it.saveLmsAttachment(url, job.name, job.mimeType, ktorCampusPublicClient, write)
                }.also { requireCurrent() }
            }.also { requireCurrent() }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: CampusHttpError) {
            if (error.status == 403) LmsDownloadResult.Forbidden else LmsDownloadResult.Failed
        } catch (_: Exception) {
            requireCurrent()
            LmsDownloadResult.Failed
        }
    }
}
