package com.xjtu.toolbox.inbox

import com.xjtu.toolbox.schedule.colorOf
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.notice.l10n.NoticeStrings
import com.xjtu.toolbox.schedule.TermAgenda
import com.xjtu.toolbox.schedule.XjtuTime
import com.xjtu.toolbox.schedule.rememberCourseColors
import com.xjtu.toolbox.util.formatTwoDigits
import io.github.dzhz.ui.controls.Text
import io.github.dzhz.ui.surface.ContinuousRoundedShape
import io.github.dzhz.ui.theme.DzhzTheme
import kotlinx.datetime.LocalDate

/** 一天里的一段，单位是从 0 点起的分钟。 */
internal data class TodoSlot(val start: Int, val end: Int)

/** 点在 [minute] 上选中的一小时：从半点起，前后碰到课就让到下课之后、上课之前，不出这一天。点在课上是 null。 */
internal fun todoSlotAt(minute: Int, busy: List<TodoSlot>): TodoSlot? {
    if (busy.any { minute in it.start until it.end }) return null
    val at = minute.coerceIn(0, DAY_END - 1)
    val free = busy.filter { it.end <= at }.maxOfOrNull { it.end } ?: 0
    val start = maxOf((at / 30 * 30).coerceAtMost(LAST_START), free)
    val next = busy.filter { it.start > at }.minOfOrNull { it.start } ?: DAY_END
    return TodoSlot(start, minOf(start + 60, next, DAY_END))
}

private const val FIRST_HOUR = 6
private const val LAST_START = 23 * 60
private const val DAY_END = 23 * 60 + 59
private val HOUR_WIDTH = 52.dp

/** 当天的课横着排开，点空处选一段时间；要更细的用下面的滚轮。 */
@Composable
internal fun TodoDayStrip(agenda: TermAgenda, day: LocalDate, start: Int?, due: Int, onPick: (TodoSlot) -> Unit) {
    val courses = remember(agenda, day) {
        val summer = XjtuTime.isSummerTime(day.monthNumber)
        agenda.coursesOn(day).map { c -> c.courseName to c.clockMinutes(summer).let { (from, to) -> TodoSlot(from, to) } }
    }
    val colors = rememberCourseColors(courses.map { it.first })
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    fun at(minute: Int) = HOUR_WIDTH * ((minute - FIRST_HOUR * 60) / 60f)
    // 打开、换了一天：滚到已经选的那段，没选的滚到早上八点
    LaunchedEffect(day) {
        val from = (start ?: due.takeIf { it < DAY_END } ?: (8 * 60)) - 60
        scroll.scrollTo(with(density) { at(from).roundToPx() }.coerceAtLeast(0))
    }
    val pick by rememberUpdatedState(onPick)
    val label = NoticeStrings.current.todoStripA11y
    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp).horizontalScroll(scroll)) {
        Box(
            Modifier.width(at(24 * 60)).height(72.dp)
                .semantics { contentDescription = label }
                .pointerInput(courses) {
                    detectTapGestures { tap ->
                        todoSlotAt(FIRST_HOUR * 60 + (tap.x / HOUR_WIDTH.toPx() * 60).toInt(), courses.map { it.second })?.let(pick)
                    }
                },
        ) {
            for (hour in FIRST_HOUR until 24) Text(
                "${formatTwoDigits(hour)}:00", Modifier.offset(x = at(hour * 60) + 4.dp),
                style = DzhzTheme.type.note, color = DzhzTheme.colors.muted,
            )
            courses.forEach { (name, slot) ->
                StripBlock(name, slot, colors.colorOf(name).copy(alpha = 0.2f), DzhzTheme.colors.ink, ::at)
            }
            if (due < DAY_END || start != null) {
                StripBlock("", TodoSlot(start ?: (due - 10), due), DzhzTheme.colors.accent.copy(alpha = 0.45f), Color.Unspecified, ::at)
            }
        }
    }
}

@Composable
private fun StripBlock(text: String, slot: TodoSlot, color: Color, ink: Color, at: (Int) -> androidx.compose.ui.unit.Dp) {
    val from = maxOf(slot.start, FIRST_HOUR * 60)
    if (slot.end <= from) return
    Box(
        Modifier.offset(x = at(from), y = 22.dp).width(at(slot.end) - at(from)).height(44.dp).padding(end = 2.dp)
            .clip(ContinuousRoundedShape(8.dp)).background(color).padding(horizontal = 6.dp, vertical = 4.dp),
    ) { if (text.isNotEmpty()) Text(text, style = DzhzTheme.type.note, color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis) }
}
