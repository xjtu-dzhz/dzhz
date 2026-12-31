package com.xjtu.toolbox.lms

/**
 * 学堂的文件：图片、附件、下载和回放队列。边下边存、跨站取图要用各端自己的网络库，落盘位置也不同，所以由各端实现。
 */
interface LmsFiles {
    /** 正文里的图，可能在外站。外站的图不带学堂的登录信息。取不到为 null。 */
    suspend fun image(url: String): ByteArray?

    /** 附件的完整内容，给页内预览用；取不到为 null。 */
    suspend fun upload(upload: LmsUpload): ByteArray?

    /** 本端能不能把文件存下来。 */
    val canSave: Boolean

    suspend fun save(job: LmsDownloadJob): LmsDownloadResult

    /** 「下载到哪儿」的展示前缀。 */
    fun publicPathLabel(): String

    /** 本端能不能把课堂回放排进下载队列。 */
    val supportsVideoQueue: Boolean

    /** 返回排进去的条数。 */
    suspend fun queueReplayVideos(courseName: String, activityTitle: String, activityId: Int, videos: List<LmsReplayVideo>): Int

    suspend fun replayDownloadStates(activityId: Int): Map<String, String>
}
