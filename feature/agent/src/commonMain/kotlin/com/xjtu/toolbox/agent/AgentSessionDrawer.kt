@file:OptIn(ExperimentalFoundationApi::class)

package com.xjtu.toolbox.agent

import io.github.dzhz.ui.overlay.RoundSheet
import io.github.dzhz.ui.feedback.EmptyState
import io.github.dzhz.ui.theme.DzhzTheme
import io.github.dzhz.ui.controls.Icon
import io.github.dzhz.ui.controls.Text
import io.github.dzhz.ui.theme.Corners
import io.github.dzhz.ui.surface.ContinuousRoundedShape
import io.github.dzhz.ui.lists.ListRow
import io.github.dzhz.ui.lists.RecordRows
import io.github.dzhz.ui.controls.PillButton
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.util.campusDateTimeOf
import com.xjtu.toolbox.util.formatTwoDigits
import kotlin.time.Clock

/** 窄屏的历史对话：底部面板，长按一条交给 [onLongPress]（改名 / 删除）。 */
@Composable
internal fun SessionSheet(
    show: Boolean,
    sessions: List<AgentSession>,
    currentId: String?,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
    onLongPress: (AgentSession) -> Unit,
    onNewChat: () -> Unit,
) {
    // 行自己带左右留白，面板少留一点，文字才和标题那一行对齐
    RoundSheet(show = show, onDismissRequest = onDismiss, title = "历史对话", sideMargin = 8.dp) {
        Column(Modifier.fillMaxWidth()) {
            SheetHeader(count = sessions.count { it.id != AgentPushFocus.SESSION_ID }, onNewChat = onNewChat)
            LazyColumn(contentPadding = PaddingValues(top = 6.dp, bottom = 10.dp)) {
                sessionItems(sessions, currentId, onSelect, onLongPress)
            }
        }
    }
}

/** 宽屏常驻左栏：同一份列表，不弹出。 */
@Composable
internal fun SessionListPane(
    sessions: List<AgentSession>,
    currentId: String?,
    onSelect: (String) -> Unit,
    onLongPress: (AgentSession) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxSize().navigationBarsPadding().padding(top = 8.dp)) {
        Text(
            "历史对话",
            modifier = Modifier.padding(start = 18.dp, top = 6.dp, bottom = 8.dp),
            style = DzhzTheme.type.title,
            fontWeight = FontWeight.Bold,
        )
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
            sessionItems(sessions, currentId, onSelect, onLongPress)
        }
    }
}

@Composable
private fun SheetHeader(count: Int, onNewChat: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (count == 0) "" else "$count 个对话",
            Modifier.weight(1f),
            style = DzhzTheme.type.note,
            color = DzhzTheme.colors.muted,
        )
        PillButton("新对话", onNewChat, small = true, tonal = true, icon = Icons.Default.Add)
    }
}

/** 置顶的推送记录 + 按日期分组的会话。 */
private fun LazyListScope.sessionItems(
    sessions: List<AgentSession>,
    currentId: String?,
    onSelect: (String) -> Unit,
    onLongPress: (AgentSession) -> Unit,
) {
    val model = buildSessionList(sessions, Clock.System.now().toEpochMilliseconds())
    if (model.isEmpty) {
        item(key = "empty") {
            EmptyState("还没有对话", compact = true)
        }
        return
    }
    model.pinned?.let { pinned ->
        item(key = pinned.id) {
            RecordRows(
                items = listOf(pinned),
                current = if (pinned.id == currentId) 0 else -1,
                title = { it.title },
                note = { formatSessionTime(it.updatedAt) },
                onClick = { onSelect(it.id) },
                leading = { Icon(Icons.Default.Notifications, null, Modifier.size(20.dp), tint = DzhzTheme.colors.muted) },
            )
        }
    }
    model.sections.forEach { section ->
        item(key = "group-${section.group.name}") {
            Text(
                section.group.label,
                modifier = Modifier.padding(start = 12.dp, top = 10.dp, bottom = 4.dp),
                style = DzhzTheme.type.note,
                fontWeight = FontWeight.Medium,
                color = DzhzTheme.colors.muted,
            )
        }
        if (section.group == SessionGroup.EARLIER) {
            section.sessions.forEach { session ->
                item(key = session.id) {
                    SessionRow(
                        session = session,
                        isCurrent = session.id == currentId,
                        onSelect = { onSelect(session.id) },
                        onLongClick = { onLongPress(session) },
                    )
                }
            }
        } else {
            item(key = "section-${section.group.name}") {
                RecordRows(
                    items = section.sessions,
                    current = section.sessions.indexOfFirst { it.id == currentId },
                    title = { it.title },
                    note = { formatSessionTime(it.updatedAt) },
                    onClick = { onSelect(it.id) },
                    onLongClick = { onLongPress(it) },
                )
            }
        }
    }
}

/** 较早分组的惰性行：条数可能很多，保持按需组合。 */
@Composable
private fun SessionRow(
    session: AgentSession,
    isCurrent: Boolean,
    onSelect: () -> Unit,
    onLongClick: () -> Unit,
) {
    val fill by animateColorAsState(if (isCurrent) DzhzTheme.colors.fill else Color.Transparent, tween(200), label = "sessionRow")
    ListRow(
        session.title,
        Modifier.clip(ContinuousRoundedShape(Corners.Menu)).background(fill),
        note = formatSessionTime(session.updatedAt),
        titleWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
        titleLines = 1,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        onClick = onSelect,
        onLongClick = onLongClick,
    )
}

internal fun formatSessionTime(ts: Long): String =
    // `SimpleDateFormat("MM-dd HH:mm")` 的跨端等价（commonMain 没有 `java.text`）
    campusDateTimeOf(ts)
        .let { "${formatTwoDigits(it.monthNumber)}-${formatTwoDigits(it.dayOfMonth)} " +
            "${formatTwoDigits(it.hour)}:${formatTwoDigits(it.minute)}" }
