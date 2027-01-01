@file:OptIn(ExperimentalForeignApi::class)

package com.xjtu.toolbox.campus

import kotlinx.coroutines.CancellationException
import com.xjtu.toolbox.lms.lmsUploadContentUrl
import com.xjtu.toolbox.auth.lmsAttachment
import com.xjtu.toolbox.jiaocai1.AppJiaocai1Source
import com.xjtu.toolbox.jiaocai.AppJiaocaiSource
import com.xjtu.toolbox.lms.LmsFiles
import com.xjtu.toolbox.lms.LmsApi
import com.xjtu.toolbox.lms.AppLmsSource
import com.xjtu.toolbox.auth.channel
import com.xjtu.toolbox.shared.data.l10n.SharedDataStrings
import com.xjtu.toolbox.auth.LoginType
import com.xjtu.toolbox.auth.casSha256
import com.xjtu.toolbox.jiaocai.JiaocaiSource
import com.xjtu.toolbox.jiaocai1.Jiaocai1PageDisk
import com.xjtu.toolbox.jiaocai1.Jiaocai1Source
import com.xjtu.toolbox.lms.LmsDownloadJob
import com.xjtu.toolbox.lms.LmsDownloadResult
import com.xjtu.toolbox.lms.LmsReplayTransfer
import com.xjtu.toolbox.lms.LmsReplayVideo
import com.xjtu.toolbox.lms.LmsSource
import com.xjtu.toolbox.lms.LmsUpload
import com.xjtu.toolbox.lms.lmsReplayTaskKey
import com.xjtu.toolbox.lms.readLmsReplay
import com.xjtu.toolbox.lms.resolveReplayDownload
import com.xjtu.toolbox.media.DownloadEngine
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlinx.io.files.Path
import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSDate
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileModificationDate
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask
import platform.Foundation.timeIntervalSince1970

/** 账号的散列，用来给本机目录起名：用户能在「文件」里看到目录名，不能直接写学号。 */
fun iosAccountHash(accountId: String): String =
    casSha256(accountId.encodeToByteArray()).toHexString().take(16)

/** 回放任务的键：同一个视频每次签名都不同，靠它认出是同一个。没有下载地址时是 null。 */
fun iosReplayTaskKey(activityId: Int, video: LmsReplayVideo): String? = lmsReplayTaskKey(activityId, video)

/** 思源学堂，附件能读不能存。页面上的那份在公共外壳里，这里给小岱、后台检查和回放下载用。 */
internal fun IosCampusSession.lms(interactive: Boolean = false): LmsSource {
    val site = campus.channel(LoginType.LMS, interactive)
    return AppLmsSource(
        siteProvider = { site },
        files = ReadOnlyLmsFiles(this),
        // Darwin 会在断线后自己重发 PUT，数字签到由学堂页面做
        canAnswerRollcall = false,
        // 录播服务是另一个站，用它自己的凭证，不带学堂的 Cookie
        createApi = { LmsApi(it) { request -> call { IosPublicHttp.client.readLmsReplay(request) } } },
    )
}

/** 回放下载：每次开始前按任务键重新取签名地址。[ownsPath] 返回 false 就停。 */
fun IosCampusSession.replayDownloads(ownsPath: (String) -> Boolean): DownloadEngine {
    val source = lms(interactive = true)
    return LmsReplayTransfer(
        client = IosPublicHttp.client,
        resolve = { key -> resolveReplayDownload(key) { source.activityDetail(it) } },
        ownsPath = { isCurrent() && ownsPath(it) },
    )
}

/** 教材中心的检索。 */
fun IosCampusSession.textbooks(): JiaocaiSource = AppJiaocaiSource(campus.channel(LoginType.JIAOCAI))

/** 教材全文库。页图缓存在系统的 Caches 目录，空间不够时系统会清。 */
fun IosCampusSession.textbookLibrary(): Jiaocai1Source =
    AppJiaocai1Source(campus.channel(LoginType.JIAOCAI), textbookDisk(accountId))

/** 删除账号时清掉它的全文库页图。 */
suspend fun clearIosTextbookPages(accountId: String) = withContext(Dispatchers.IO) {
    textbookDisk(accountId).clearPartition()
}

/** 本机 Caches 目录，里面的东西随时可能被系统清掉。 */
fun iosCachesDirectory(): String = checkNotNull(
    NSSearchPathForDirectoriesInDomains(NSCachesDirectory, NSUserDomainMask, true).firstOrNull() as? String,
) { SharedDataStrings.current.commonCannotAccessCacheDir }

/** 全文库页图在 Caches 下的目录名。 */
const val IOS_TEXTBOOK_PAGES = "textbook-online"

fun textbookDisk(accountId: String) = Jiaocai1PageDisk(
    root = { Path(iosCachesDirectory(), IOS_TEXTBOOK_PAGES, iosAccountHash(accountId)) },
    lastModified = { path ->
        val modified = NSFileManager.defaultManager.attributesOfItemAtPath(path.toString(), null)?.get(NSFileModificationDate) as? NSDate
        modified?.timeIntervalSince1970?.toLong() ?: 0L
    },
)

private class ReadOnlyLmsFiles(private val session: IosCampusSession) : LmsFiles {
    override val canSave: Boolean = false
    override suspend fun image(url: String): ByteArray? = null
    override suspend fun upload(upload: LmsUpload): ByteArray? {
        val url = lmsUploadContentUrl(upload, allowPreview = true) ?: return null
        return try {
            session.call { it.lmsAttachment(url, upload.name, upload.type, IosPublicHttp.client).bytes }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            null
        }
    }
    override suspend fun save(job: LmsDownloadJob): LmsDownloadResult = LmsDownloadResult.Failed
    override fun publicPathLabel(): String = ""
    override val supportsVideoQueue: Boolean = false
    override suspend fun queueReplayVideos(
        courseName: String, activityTitle: String, activityId: Int, videos: List<LmsReplayVideo>,
    ): Int = 0
    override suspend fun replayDownloadStates(activityId: Int): Map<String, String> = emptyMap()
}
