package com.xjtu.toolbox.lms

import io.github.dzhz.ui.theme.DzhzTheme
import io.github.dzhz.ui.controls.Text
import io.github.dzhz.ui.controls.TextLinkDefaults
import io.github.dzhz.ui.controls.TextLink
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.lms.l10n.LmsStrings
import com.xjtu.toolbox.ui.l10n.CommonStrings
import kotlinx.coroutines.CancellationException

/** 课堂签到（[attendance]）或课堂互动。进行中和历史独立加载，单个接口异常不隐藏另一项；刷新后重新核对。 */
@Composable
internal fun LmsClassroomSection(source: LmsSource, courseId: Int, attendance: Boolean, onOpenUrl: ((String) -> Unit)?) {
    val classroom = source.classroom ?: return
    if (courseId <= 0) return
    val strings = LmsStrings.current
    val common = CommonStrings.current
    key(source, courseId, attendance) {
        var revision by remember { mutableStateOf(0) }
        key(revision) {
            LearningRecordCard {
                ClassroomResult(strings.classroomCurrentStatus) {
                    if (attendance) {
                        val active = classroom.rollcallOngoing(courseId)
                        listOf(LmsClassroomItem(if (active) strings.classroomRollcallActive else strings.classroomRollcallNone))
                    } else classroom.ongoingInteractions(courseId)
                }
            }
            LearningRecordCard {
                ClassroomResult(if (attendance) strings.classroomMyRollcalls else strings.classroomInteractions) {
                    if (attendance) classroom.rollcalls(courseId) else classroom.interactions(courseId)
                }
            }
        }
        if (onOpenUrl != null) {
            Text(
                strings.classroomHint,
                style = DzhzTheme.type.note,
                color = DzhzTheme.colors.muted,
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ExtraAction(common.refresh, Modifier.weight(1f)) { revision++ }
            if (onOpenUrl != null) ExtraAction(strings.openLmsWeb, Modifier.weight(1f)) {
                onOpenUrl("${source.siteUrl}/user/index")
            }
        }
    }
}

@Composable
private fun ClassroomResult(label: String, load: suspend () -> List<LmsClassroomItem>) {
    var rows by remember { mutableStateOf<List<LmsClassroomItem>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var limit by remember { mutableStateOf(5) }
    val strings = LmsStrings.current
    LaunchedEffect(Unit) {
        try {
            rows = load()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            failed = true
        }
    }
    val items = rows
    val summary = DzhzTheme.colors.muted
    RecordTitle(label)
    when {
        failed -> RecordLine(strings.classroomLoadFailed, summary)
        items == null -> RecordLine(strings.loadingDots, summary)
        items.isEmpty() -> RecordLine(strings.emptyRecords, summary)
        else -> {
            items.take(limit).forEach { item ->
                RecordLine(listOfNotNull(item.title, item.status, item.time).joinToString(" · "))
            }
            if (items.size > limit) TextLink(
                text = strings.showMore,
                onClick = { limit += 10 },
                modifier = Modifier.fillMaxWidth(),
                contentPadding = TextLinkDefaults.TouchPadding,
            )
        }
    }
}
