package com.xjtu.toolbox.lms

import androidx.compose.foundation.layout.PaddingValues
import io.github.dzhz.ui.lists.ExpandRow
import io.github.dzhz.ui.theme.DzhzTheme
import io.github.dzhz.ui.controls.Text
import io.github.dzhz.ui.theme.Corners
import io.github.dzhz.ui.surface.ContinuousRoundedShape
import io.github.dzhz.ui.lists.ListRow
import io.github.dzhz.ui.feedback.ErrorState
import androidx.compose.ui.draw.clip
import io.github.dzhz.ui.surface.SolidCard
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.lms.l10n.LmsStrings
import com.xjtu.toolbox.ui.l10n.CommonStrings
import kotlin.coroutines.cancellation.CancellationException

@Composable
internal fun LmsRecentCourses(source: LmsSource, onOpenCourse: (LmsCourseSummary) -> Unit) {
    if (!source.supportsLearningRecords) return
    val strings = LmsStrings.current
    key(source) {
        LearningRecordCard {
            RecordResult(source::recentCourses) { courses ->
                if (courses.isEmpty()) RecordLine(strings.recentCoursesEmpty)
                for (course in courses) {
                    ListRow(
                        course.name,
                        Modifier.clip(ContinuousRoundedShape(Corners.Block)),
                        titleLines = Int.MAX_VALUE,
                        chevron = true,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                        onClick = { onOpenCourse(course) },
                    )
                }
            }
        }
    }
}

/** 录播、在线视频的课件小测。每道题的提交记录点开才取。 */
@Composable
internal fun LmsCoursewareQuizzes(source: LmsSource, activity: LmsActivity) {
    val online = activity.type == LmsActivityType.ONLINE_VIDEO
    val strings = LmsStrings.current
    key(source, activity.id, online) {
        LearningRecordCard {
            RecordResult({ source.coursewareQuizzes(activity.id, online) }) { quizzes ->
                if (quizzes.isEmpty()) RecordLine(strings.quizzesEmpty)
                quizzes.forEachIndexed { index, quiz ->
                    key(quiz.id) {
                        val title = quiz.title.ifBlank { strings.quizFallbackTitle(index + 1) }
                        val time = quiz.timeSeconds?.let { "${videoTime(it)} · " }.orEmpty()
                        Text(time + title, Modifier.padding(top = 8.dp))
                        RecordSection(strings.mySubmission, { source.quizSubmission(quiz.id, online) }) { submission ->
                            if (submission == null) {
                                Text(strings.noSubmissionOpen)
                            } else {
                                Text(submission.submittedAt?.let { strings.submittedAt(formatLmsTime(it)) } ?: strings.tagSubmitted)
                                submission.score?.let { Text(strings.scoreLabel(it)) }
                                submission.answer?.let { Text(strings.myAnswer(it)) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 在线视频还没看的片段。 */
@Composable
internal fun LmsUnplayedSegments(source: LmsSource, activity: LmsActivity) {
    val strings = LmsStrings.current
    key(source, activity.id) {
        LearningRecordCard {
            RecordResult({ source.unplayedSegments(activity.id) }) { segments ->
                if (segments.isEmpty()) RecordLine(strings.unplayedEmpty)
                for (segment in segments) {
                    RecordLine("${videoTime(segment.startSeconds)} – ${videoTime(segment.endSeconds)}")
                }
            }
        }
    }
}

private fun videoTime(seconds: Int) = "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"

@Composable
internal fun LearningRecordCard(content: @Composable () -> Unit) {
    SolidCard(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) { content() }
    }
}

/** 按需展开，分别加载。未点开的小测不逐条请求提交记录，收起时取消加载协程，不再展示结果。已发出的阻塞式 HTTP 调用可能继续至返回或超时。 */
@Composable
internal fun <T> RecordSection(title: String, load: suspend () -> T, content: @Composable (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    // 展开了才取；收起后整段拿掉，再展开会重新取
    ExpandRow(title, expanded, { expanded = !expanded }, contentPadding = PaddingValues(vertical = 10.dp)) { RecordResult(load, content) }
}

/** 直接加载并显示一项结果，失败可单独重试。 */
@Composable
internal fun <T> RecordResult(load: suspend () -> T, content: @Composable (T) -> Unit) {
    val colors = DzhzTheme.colors
    val strings = LmsStrings.current
    val common = CommonStrings.current
    var attempt by remember { mutableIntStateOf(0) }
    var result by remember(attempt) { mutableStateOf<Result<T>?>(null) }
    LaunchedEffect(attempt) {
        result = try {
            Result.success(load())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
    val value = result
    when {
        value == null -> RecordLine(strings.loadingDots, colors.muted)
        value.isFailure -> ErrorState(common.loadFailed, onRetry = { attempt++ }, compact = true)
        else -> content(value.getOrThrow())
    }
}

/** 半屏页卡片里的小标题。 */
@Composable
internal fun RecordTitle(text: String) {
    Text(text, Modifier.padding(top = 8.dp, bottom = 2.dp), fontWeight = FontWeight.Medium)
}

/** 半屏页卡片里的一行文字。 */
@Composable
internal fun RecordLine(text: String, color: Color = DzhzTheme.colors.ink) {
    Text(text, Modifier.padding(vertical = 6.dp), color = color, style = DzhzTheme.type.small)
}
