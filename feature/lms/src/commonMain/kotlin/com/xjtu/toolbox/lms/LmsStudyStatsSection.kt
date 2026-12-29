package com.xjtu.toolbox.lms

import io.github.dzhz.ui.feedback.ErrorState
import io.github.dzhz.ui.lists.FieldRow
import io.github.dzhz.ui.theme.DzhzTheme
import io.github.dzhz.ui.controls.Text
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import com.xjtu.toolbox.lms.l10n.LmsStrings
import kotlinx.coroutines.CancellationException

@Composable
internal fun LmsStudyStatsSection(source: LmsSource, courseId: Int) {
    val stats = source.studyStats ?: return
    if (courseId <= 0) return
    val strings = LmsStrings.current
    key(stats, courseId) {
        LearningRecordCard {
            StatsResult(strings.statsPersonal, { stats.studentStats(courseId) }) { record ->
                StatsLine(strings.statsCompleteness, record.completeness)
                StatsLine(strings.statsHomeworkRatio, record.homeworkRatio)
                StatsLine(strings.statsExamRatio, record.examRatio)
                StatsLine(strings.statsCourseAverage, record.courseAverage)
                StatsLine(strings.statsStudentCount, record.studentCount?.toString())
            }
            StatsResult(strings.statsCourseCompleteness, { stats.myCompleteness(courseId) }) { value ->
                StatsLine(strings.statsPageCompleteness, value)
            }
        }
        Text(
            strings.statsFootnote,
            style = DzhzTheme.type.note,
            color = DzhzTheme.colors.muted,
        )
    }
}

@Composable
private fun StatsLine(name: String, value: String?) = FieldRow(name, value ?: "—")

/** 两个接口分开加载、重试，任一失败仍然可以查看另一项。 */
@Composable
private fun <T> StatsResult(label: String, load: suspend () -> T, content: @Composable (T) -> Unit) {
    val strings = LmsStrings.current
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
    val current = result
    when {
        current == null -> RecordLine(strings.loadingItem(label), DzhzTheme.colors.muted)
        current.isSuccess -> content(current.getOrThrow())
        else -> {
            val message = if (current.exceptionOrNull() is UnknownStudyStats) {
                strings.statsUnknownFormat(label)
            } else {
                strings.statsLoadFailed(label)
            }
            ErrorState(message, onRetry = { attempt++ }, compact = true)
        }
    }
}
