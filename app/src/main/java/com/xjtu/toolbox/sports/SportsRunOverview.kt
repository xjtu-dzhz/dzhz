package com.xjtu.toolbox.sports

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.fitness.*
import com.xjtu.toolbox.schedule.TermWeeks
import com.xjtu.toolbox.ui.rememberCampusNow
import com.xjtu.toolbox.ui.theme.SemanticColors
import kotlinx.datetime.LocalDate
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog

@Composable
internal fun SportsRunDashboard(
    page: SportsPage.Run,
    today: LocalDate = rememberCampusNow().date,
    onRecords: (() -> Unit)? = null,
    onLoadMore: (() -> Unit)? = null,
    loading: Boolean = false,
) {
    val score = page.score ?: return
    if (score.fields.any { it.value.trim() == "免跑" }) {
        RunInformationFields(listOf(SportsField("学校成绩", "免跑")))
        return
    }
    val counts = score.runCounts
    if (counts == null) {
        Text("学校未返回完整的 A / B 类次数，暂无法计算达标进度。",
            Modifier.padding(vertical = 16.dp), style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        return
    }
    val start = page.start
    val recordsVerified = page.records?.hasMore == false && page.recordsError == null && page.scoreError == null
    val weeks = remember(page.records, start, counts, recordsVerified) {
        start?.let {
            val parsed = sportsRunWeeks(page.records?.items, it, counts)
            if (recordsVerified) parsed else parsed.copy(complete = false)
        }
    }
    val week = start?.let { TermWeeks.weekOf(it, today) }
    val observed = weeks?.weeks?.getOrNull((week ?: 0) - 1)?.let { it.a + it.b } ?: 0
    val forecast = start?.let { sportsRunForecast(it, today, counts, if (weeks?.complete == true) observed else null, observed) }
    val largeFont = LocalDensity.current.fontScale > 1.3f
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("学期进度", style = MiuixTheme.textStyles.body2, fontWeight = FontWeight.SemiBold)
            BoxWithConstraints {
                if (maxWidth < 280.dp || largeFont) {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(20.dp)) {
                        SportsRunRing(counts)
                        RunOutlook(forecast, counts)
                    }
                } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        SportsRunRing(counts)
                        Column(Modifier.weight(1f)) { RunOutlook(forecast, counts) }
                    }
                }
            }
        }
        if (start != null && forecast != null && weeks != null) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                HorizontalDivider(Modifier.padding(bottom = 10.dp))
                val timing = when {
                    forecast.week < 1 -> "学期尚未开始"
                    forecast.week > 14 -> "计次已截止"
                    else -> "第 ${forecast.week} 周"
                }
                Text("$timing · 截止 ${forecast.deadline}", style = MiuixTheme.textStyles.body2)
                if (week in 1..14 && weeks.complete) Text("本周已计入 $observed 次", style = MiuixTheme.textStyles.body2)
                else if (week in 1..14 && observed > 0) Text("本周已读取 $observed 次", style = MiuixTheme.textStyles.body2)
            }
            RunWeekCalendar(weeks, start, forecast.week)
            if (!weeks.complete || weeks.outsidePeriodRecords > 0)
                RunRecordCheck(page, weeks, onRecords, onLoadMore, loading)
        } else {
            Text(page.calendarError ?: "日程尚未返回该学期起始时间，请刷新后重试。",
                Modifier.padding(horizontal = 8.dp), style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
    }
}

@Composable
private fun SportsRunRing(counts: SportsRunCounts) {
    val primary = MiuixTheme.colorScheme.primary
    val secondary = SemanticColors.current.success.foreground
    val diameter = (144f * LocalDensity.current.fontScale.coerceIn(1f, 1.6f)).dp
    Box(Modifier.size(diameter).semantics {
        contentDescription = "乐跑环形统计，A类${counts.normal}次，B类${counts.b}次，${sportsPoints(counts.points)}分，目标40分"
    }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 10.dp.toPx()
            val inset = stroke / 2
            val arcSize = Size(size.width - stroke, size.height - stroke)
            val top = Offset(inset, inset)
            val denominator = maxOf(40f, counts.points.toFloat())
            val a = (counts.normal / denominator).coerceIn(0f, 1f) * 360f
            val b = (counts.b * .5f / denominator * 360f).coerceIn(0f, 360f - a)
            drawArc(primary.copy(alpha = .08f), -90f, 360f, false, top, arcSize, style = Stroke(stroke))
            if (a > 0) drawArc(primary, -90f, a, false, top, arcSize, style = Stroke(stroke, cap = StrokeCap.Butt))
            if (b > 0) drawArc(secondary, -90f + a, b, false, top, arcSize, style = Stroke(stroke, cap = StrokeCap.Butt))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("${sportsPoints(counts.points)} 分", style = MiuixTheme.textStyles.title3, fontWeight = FontWeight.Bold)
            Text("A 类 ${counts.normal} 次", style = MiuixTheme.textStyles.footnote1, color = primary)
            Text("B 类 ${counts.b} 次", style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            Text("目标 40 分", style = MiuixTheme.textStyles.footnote2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
    }
}

@Composable
private fun RunOutlook(forecast: SportsRunForecast?, counts: SportsRunCounts) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val label = when {
            counts.points >= 40 -> "已达标"
            forecast == null -> "待获取日程"
            forecast.outlook == SportsRunOutlook.POSSIBLE -> "仍可达标"
            forecast.outlook == SportsRunOutlook.CHECK_THIS_WEEK -> "需核对本周记录"
            else -> "本学期名额不足"
        }
        val tone = when {
            counts.points >= 40 -> SemanticColors.current.success.foreground
            forecast?.outlook == SportsRunOutlook.IMPOSSIBLE -> SemanticColors.current.danger.foreground
            forecast?.outlook == SportsRunOutlook.CHECK_THIS_WEEK -> SemanticColors.current.warning.foreground
            else -> MiuixTheme.colorScheme.primary
        }
        Text(label, style = MiuixTheme.textStyles.title3, fontWeight = FontWeight.SemiBold, color = tone)
        if (counts.points < 40) Text("还差 ${sportsPoints(40 - counts.points)} 分", style = MiuixTheme.textStyles.body2)
        if (forecast != null && counts.points < 40) {
            val capacity = if (forecast.remainingMin == forecast.remainingMax) "${forecast.remainingMax}"
                else "${forecast.remainingMin}–${forecast.remainingMax}"
            Text("剩余 $capacity 次名额", style = MiuixTheme.textStyles.body2)
            Text("最高 ${sportsPoints(forecast.maximumPoints)} 分", style = MiuixTheme.textStyles.body2)
        }
    }
}

@Composable
private fun RunRecordCheck(
    page: SportsPage.Run, weeks: SportsRunWeeks, onRecords: (() -> Unit)?, onLoadMore: (() -> Unit)?, loading: Boolean,
) {
    var show by remember(page) { mutableStateOf(false) }
    val reason = when {
        page.scoreError != null -> page.scoreError
        page.records == null -> "记录读取失败"
        page.recordsError != null -> "记录尚未更新完整"
        page.records.hasMore -> "记录尚未加载完整"
        weeks.unparsedRecords > 0 -> "${weeks.unparsedRecords} 条记录的日期或次数无法识别"
        page.score?.runCounts?.let { it.normal != weeks.totalA || it.b != weeks.totalB } == true ->
            "明细 A ${weeks.totalA} / B ${weeks.totalB} 次，与学校统计不一致"
        else -> "${weeks.outsidePeriodRecords} 条记录位于第 1–14 周以外"
    }
    TextButton("记录校对", { show = true }, modifier = Modifier.fillMaxWidth())
    Text(reason, Modifier.padding(horizontal = 8.dp), style = MiuixTheme.textStyles.footnote1,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    WindowDialog(show = show, title = "记录校对", onDismissRequest = { show = false }) {
        Column(Modifier.fillMaxWidth().heightIn(max = 440.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f, fill = false).heightIn(max = 340.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(reason, style = MiuixTheme.textStyles.body2)
                Text("日程第 1 周：${page.start}", style = MiuixTheme.textStyles.body2)
                page.records?.items.orEmpty().filter { row ->
                    row.count == null || row.kind == null || page.start?.let { sportsRunDate(row.monthLabel, row.dayLabel, it) } == null
                }.forEach { row ->
                    Text("${row.kind?.name.orEmpty()} 类 · ${row.monthLabel} ${row.dayLabel}\n" +
                        row.fields.joinToString(" · ") { "${it.label}：${it.value}" }, style = MiuixTheme.textStyles.body2)
                }
            }
            if (onLoadMore != null) TextButton("加载更多记录", { show = false; onLoadMore() },
                enabled = !loading, modifier = Modifier.fillMaxWidth())
            if (onRecords != null) TextButton("查看乐跑记录", { show = false; onRecords() }, modifier = Modifier.fillMaxWidth())
            TextButton("关闭", { show = false }, modifier = Modifier.fillMaxWidth())
        }
    }
}
