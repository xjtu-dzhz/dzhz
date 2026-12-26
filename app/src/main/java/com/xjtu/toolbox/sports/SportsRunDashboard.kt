package com.xjtu.toolbox.sports

import io.github.dzhz.ui.media.MiniBars
import io.github.dzhz.ui.media.MiniBar
import io.github.dzhz.ui.lists.LegendItem
import io.github.dzhz.ui.lists.Legend
import io.github.dzhz.ui.lists.Dot
import io.github.dzhz.ui.lists.SectionDivider
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.fitness.*
import com.xjtu.toolbox.schedule.TermWeeks
import io.github.dzhz.ui.theme.SemanticColors
import kotlinx.datetime.LocalDate
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun RunWeekCalendar(value: SportsRunWeeks, start: LocalDate, currentWeek: Int) {
    var selected by rememberSaveable(start.toString(), currentWeek) { mutableIntStateOf(currentWeek.coerceIn(1, 14)) }
    val primary = MiuixTheme.colorScheme.primary
    val bColor = SemanticColors.current.success.foreground
    val summary = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val fontScale = LocalDensity.current.fontScale
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("每周计次", Modifier.weight(1f), style = MiuixTheme.textStyles.body1, fontWeight = FontWeight.SemiBold)
            Text("14 周 · 每周 4 次", style = MiuixTheme.textStyles.footnote1, color = summary)
        }
        Legend(listOf(LegendItem("A 类 · 1 分 / 次", primary), LegendItem("B 类 · 0.5 分 / 次", bColor)))
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columns = (maxWidth / (40.dp * fontScale.coerceAtLeast(1f))).toInt().coerceIn(3, 7)
            MiniBars(
                value.weeks.map { week ->
                    val known = value.complete || week.number in value.observedWeeks
                    MiniBar(
                        listOf(week.a.toFloat() to primary, week.b.toFloat() to bColor), label = "${week.number}", known = known,
                        note = if (known) "第 ${week.number} 周，A 类 ${week.a} 次，B 类 ${week.b} 次" else "第 ${week.number} 周，记录待同步",
                    )
                },
                max = value.weeks.maxOf { it.a + it.b }.coerceAtLeast(3).toFloat(),
                columns = columns, isPicked = { value.weeks[it].number == selected }, onPick = { selected = value.weeks[it].number },
            )
        }
        SectionDivider(0.dp, 0.dp, Modifier.padding(top = 2.dp))
        val week = value.weeks[selected - 1]
        Text("第 $selected 周 · ${TermWeeks.dateOf(start, selected, 1)} 至 ${TermWeeks.dateOf(start, selected, 7)}", style = MiuixTheme.textStyles.body2)
        Text(if (value.complete || selected in value.observedWeeks) {
            "${if (value.complete) "" else "已读取 "}A 类 ${week.a} 次 · B 类 ${week.b} 次 · ${sportsPoints(week.a + week.b * .5)} 分"
        } else "该周记录待同步", style = MiuixTheme.textStyles.footnote1, color = summary)
    }
}

