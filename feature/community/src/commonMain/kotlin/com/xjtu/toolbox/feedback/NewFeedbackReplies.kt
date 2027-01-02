package com.xjtu.toolbox.feedback

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import io.github.dzhz.ui.page.VisiblePageEffect
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val CHECK_GAP_MS = 30.minutes.inWholeMilliseconds

/** 有几条反馈有没看过的回复，只看本机已有的。 */
internal fun FeedbackStore.newReplyCount(): Int = unread(cachedReplies()).size

/** 到时候了就查一次回复，返回 [newReplyCount]。没提过反馈的不查，查不到就照本机已有的算。 */
internal suspend fun FeedbackStore.checkReplies(source: FeedbackSource, now: Long = Clock.System.now().toEpochMilliseconds()): Int {
    val asked = tickets().map { it.id }
    // 手机时间往回调过的，不等到那个时刻
    val due = now - repliesCheckedAt !in 0 until CHECK_GAP_MS
    if (asked.isNotEmpty() && source.isConfigured && due) {
        try {
            cacheReplies(source.replies(asked))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
        repliesCheckedAt = now
    }
    return newReplyCount()
}

/** 「我的」页反馈入口上的新回复条数：每次露出来时更新。[source] 为 null（演示账号）时不查，为 0。 */
@Composable
fun rememberNewFeedbackReplies(source: FeedbackSource?, store: FeedbackStore = FeedbackStore): Int {
    var count by remember(source, store) { mutableIntStateOf(0) }
    VisiblePageEffect(source to store) {
        if (source != null) {
            count = withContext(Dispatchers.Default) { store.newReplyCount() }
            count = withContext(Dispatchers.Default) { store.checkReplies(source) }
        }
    }
    return count
}
