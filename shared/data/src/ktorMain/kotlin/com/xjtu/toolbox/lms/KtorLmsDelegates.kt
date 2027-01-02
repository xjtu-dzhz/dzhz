package com.xjtu.toolbox.lms

import kotlinx.coroutines.flow.Flow

interface KtorLmsFileDelegate {
    suspend fun image(url: String): ByteArray?
    suspend fun preview(upload: LmsUpload): ByteArray?
    suspend fun save(job: LmsDownloadJob): LmsDownloadResult
}

interface KtorLmsReplayDelegate {
    val changes: Flow<Unit>
    suspend fun enqueue(courseName: String, activityTitle: String, activityId: Int, videos: List<LmsReplayVideo>): Int
    suspend fun states(activityId: Int): Map<String, String>
}
