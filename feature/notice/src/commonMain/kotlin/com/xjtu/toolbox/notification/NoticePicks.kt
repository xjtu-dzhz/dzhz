package com.xjtu.toolbox.notification

import io.github.dzhz.ui.theme.DzhzTheme
import io.github.dzhz.ui.controls.Text
import io.github.dzhz.ui.theme.Corners
import io.github.dzhz.ui.surface.AppCardColor
import io.github.dzhz.ui.surface.OnSheet
import io.github.dzhz.ui.surface.SolidCard
import io.github.dzhz.ui.lists.ListRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import io.github.dzhz.ui.controls.AppFilterChip
import androidx.compose.ui.text.font.FontWeight
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddTask
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.agent.InsightSpec
import com.xjtu.toolbox.inbox.SelfTodoRules
import com.xjtu.toolbox.inbox.SelfTodoStore
import com.xjtu.toolbox.l10n.L10nFormat
import com.xjtu.toolbox.notice.l10n.NoticeStrings
import com.xjtu.toolbox.notice.l10n.NoticeStringsTable
import com.xjtu.toolbox.notice.l10n.localizedName
import com.xjtu.toolbox.notice.l10n.localizedTopicLabel
import com.xjtu.toolbox.platform.keyValueStore
import io.github.dzhz.ui.lists.InsightChipFlow
import io.github.dzhz.ui.lists.InsightContextLine
import io.github.dzhz.ui.lists.InsightIconAction
import com.xjtu.toolbox.ui.components.PidaiInsightPanel
import com.xjtu.toolbox.ui.components.PidaiPanelScope
import io.github.dzhz.ui.lists.InsightSummary
import com.xjtu.toolbox.ui.components.rememberInsight
import com.xjtu.toolbox.util.safeStringOrNull
import com.xjtu.toolbox.util.todayOnCampus
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** 通知页点小岱球出来的「通知盘点」：按身份（或用户自选的来源）和关注主题挑出跟这个人有关的几条。 */
private fun noticePicksSpec(strings: NoticeStringsTable) = InsightSpec(
    id = "notice_picks",
    tools = setOf("get_notifications"),
    ttlMs = 3 * 60 * 60 * 1000L,
    busyHint = strings.picksBusyHint,
    instruction = """ // l10n-ignore
任务：从学校通知里挑出跟用户真正相关、值得点开的通知。要快：工具最多调 4 次。
- 范围：给了「来源」就只查这些来源（get_notifications 的 source，一次一个，最多 3 个）；写着「按身份自动」就不给 source 查一次（它按学校系统里的身份合并了教务、书院、学院等来源）；用户记住的学院、书院跟画像不一样时，改用记住的那个当 source 查。
- 给了「关注主题」就挑最要紧的 1 个主题用 keyword 查一次；其余主题在已拿到的结果里按标题筛。
- 跳过与身份不符的（研究生院通知之于本科生等）、已过期的活动、纯新闻宣传和人事任免。
- 最多 6 条，按对用户的重要性排；同一件事多个来源只留一条。
只输出：
{"summary":"不超过 30 字的总括","picks":[{"title":"原标题","source":"来源名","date":"yyyy-MM-dd","link":"原链接","why":"不超过 25 字：为什么值得看","due":"报名或截止时间 yyyy-MM-dd 或 yyyy-MM-dd HH:mm，没有就 null","level":3}]}
level：3 必须处理，2 值得一看，1 顺便知道。没有值得看的就 picks 为空，summary 说一声。
    """.trimIndent(),
)

/** 精选的范围设置：按账号记在本机。 */
private object NoticePicksPrefs {
    private val store get() = keyValueStore("notice_picks" + AccountContext.safeSuffix())
    val TOPICS = listOf("奖学金", "推免", "竞赛", "讲座", "考试", "选课", "实习", "评优", "志愿") // l10n-ignore

    var sources: Set<NotificationSource>
        get() = store.getString("sources").orEmpty().split(',').mapNotNull { n -> NotificationSource.entries.firstOrNull { it.name == n } }.toSet()
        set(v) = store.putString("sources", v.joinToString(",") { it.name })

    var topics: Set<String>
        get() = store.getString("topics").orEmpty().split(',').filter { it.isNotBlank() }.toSet()
        set(v) = store.putString("topics", v.joinToString(","))
}

@Composable
internal fun NoticePicksPanel(scope: PidaiPanelScope, onOpen: (String) -> Unit) {
    val strings = NoticeStrings.current
    var sources by remember { mutableStateOf(NoticePicksPrefs.sources) }
    var topics by remember { mutableStateOf(NoticePicksPrefs.topics) }
    val input = remember(sources, topics) {
        buildString {
            append("今天是 ${todayOnCampus()}，用户打开了通知页。\n来源：") // l10n-ignore
            append(if (sources.isEmpty()) "按身份自动" else sources.joinToString("、") { it.displayName }) // l10n-ignore
            append("\n关注主题：").append(topics.joinToString("、").ifBlank { "无" }) // l10n-ignore
        }
    }
    val spec = remember(strings) { noticePicksSpec(strings) }
    val state = rememberInsight(spec, input)
    /** 记过待办的通知标题。重新生成后可能换到别的组，放在这里才不会丢。 */
    val noted = remember { mutableStateListOf<String>() }
    PidaiInsightPanel(
        title = strings.picksTitle,
        state = state,
        changedHint = strings.picksChangedHint,
        trailing = scope.trailing,
        controls = {
            InsightContextLine(
                lead = (if (sources.isEmpty()) strings.picksSourceAutoShort else strings.picksSourceCount(sources.size)) +
                    if (topics.isEmpty()) strings.picksTopicsAny else strings.picksTopicsLead,
                emphasis = topics.joinToString(" · ") { localizedTopicLabel(it, strings) },
            ) {
                FilterLabel(strings.picksFilterTopic)
                InsightChipFlow {
                    NoticePicksPrefs.TOPICS.forEach { t ->
                        AppFilterChip(selected = t in topics, onClick = {
                            topics = if (t in topics) topics - t else topics + t
                            NoticePicksPrefs.topics = topics
                        }, label = localizedTopicLabel(t, strings), multi = true)
                    }
                }
                SourcePicker(sources) { sources = it; NoticePicksPrefs.sources = it }
            }
        },
    ) { json ->
        InsightSummary(json["summary"].safeStringOrNull())
        val picks = (json["picks"] as? JsonArray).orEmpty().mapNotNull { runCatching { it.jsonObject }.getOrNull() }
            .filter { !it["title"].safeStringOrNull().isNullOrBlank() }
        picksByLevel(picks).forEach { (level, group) -> PickGroup(level, group, noted, onOpen) }
    }
}

/** 按轻重分组，重的在前，没有内容的组不出现；组内保持小岱排的先后。认不出的档次算「知道就行」。 */
internal fun picksByLevel(picks: List<JsonObject>): List<Pair<Int, List<JsonObject>>> =
    picks.groupBy { it["level"].safeStringOrNull()?.toIntOrNull()?.takeIf { level -> level in 2..3 } ?: 1 }
        .toList().sortedByDescending { it.first }

/** 一档：组名下面一张卡。一条占好几行，条与条之间靠留白分开，不画线。 */
@Composable
private fun PickGroup(level: Int, picks: List<JsonObject>, noted: MutableList<String>, onOpen: (String) -> Unit) {
    val strings = NoticeStrings.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            when (level) {
                3 -> strings.picksLevelHigh
                2 -> strings.picksLevelMedium
                else -> strings.picksLevelLow
            },
            Modifier.semantics { heading() },
            style = DzhzTheme.type.note,
            fontWeight = FontWeight.Medium,
            color = if (level == 3) DzhzTheme.colors.danger else DzhzTheme.colors.muted,
        )
        // 卡片直接放在面板上，不是嵌在另一张卡里：用嵌套那种淡底，浅色下看不出来
        OnSheet {
            SolidCard(Modifier.fillMaxWidth(), color = AppCardColor, corner = Corners.Block) {
                picks.forEach { PickRow(it, noted, onOpen) }
            }
        }
    }
}

/** `2026-11-30` → 「11月30日」；不是今年的带上年份，认不出的原样返回。 */
private fun shortDate(raw: String, today: LocalDate): String {
    val day = runCatching { LocalDate.parse(raw.trim().take(10)) }.getOrNull() ?: return raw
    return if (day.year == today.year) L10nFormat.monthDay(day) else L10nFormat.yearMonthDay(day)
}

/**
 * 截止时间怎么说、要不要用警示色：三天内（含今天）的说「今天 / 明天 / N 天后截止」并强调，
 * 过了的说「已截止」，再远的只写日期。带了钟点的把钟点留着。
 */
private fun dueLabel(raw: String, today: LocalDate, strings: NoticeStringsTable): Pair<String, Boolean> {
    val day = runCatching { LocalDate.parse(raw.trim().take(10)) }.getOrNull() ?: return strings.picksDueFallback(raw) to false
    val clock = raw.trim().drop(10).trim().takeIf { it.length >= 4 }?.let { " $it" }.orEmpty()
    val left = today.daysUntil(day)
    return when {
        left < 0 -> strings.picksOverdue to false
        left == 0 -> strings.picksDueToday(clock) to true
        left == 1 -> strings.picksDueTomorrow(clock) to true
        left <= 3 -> strings.picksDueInDays(left) to true
        else -> strings.dueOnDate(shortDate(raw, today)) to false
    }
}

@Composable
private fun FilterLabel(text: String) {
    Text(text, style = DzhzTheme.type.note, color = DzhzTheme.colors.muted)
}

/** 来源多选：按分类分组；一个都不选 = 按身份自动。 */
@Composable
private fun SourcePicker(selected: Set<NotificationSource>, onChange: (Set<NotificationSource>) -> Unit) {
    val strings = NoticeStrings.current
    FilterLabel(strings.picksFilterSource)
    InsightChipFlow {
        AppFilterChip(selected = selected.isEmpty(), onClick = { onChange(emptySet()) }, label = strings.picksSourceAuto, multi = true)
    }
    SourceCategory.entries.forEach { cat ->
        val list = NotificationSource.entries.filter { it.category == cat }
        if (list.isEmpty()) return@forEach
        FilterLabel(cat.localizedName(strings))
        InsightChipFlow {
            list.forEach { s ->
                AppFilterChip(selected = s in selected, onClick = {
                    onChange(if (s in selected) selected - s else selected + s)
                }, label = s.localizedName(strings), multi = true)
            }
        }
    }
}

@Composable
private fun PickRow(pick: JsonObject, noted: MutableList<String>, onOpen: (String) -> Unit) {
    val strings = NoticeStrings.current
    val title = pick["title"].safeStringOrNull().orEmpty()
    val link = pick["link"].safeStringOrNull().orEmpty()
    val due = pick["due"].safeStringOrNull()?.takeIf { it.isNotBlank() && it != "null" }
    val added = title in noted
    val parsed = due?.let { SelfTodoRules.parseDue(it) }
    val today = remember { todayOnCampus() }
    val (dueText, urgent) = due?.let { dueLabel(it, today, strings) } ?: ("" to false)
    ListRow(
        title = title,
        // 来源 · 日期 ·（不急的）截止；快到的截止单独用警示色接在后面
        overline = listOfNotNull(
            pick["source"].safeStringOrNull(),
            pick["date"].safeStringOrNull()?.let { shortDate(it, today) },
            dueText.takeIf { !urgent },
        ).filter { it.isNotBlank() }.joinToString(" · "),
        overlineAccent = if (urgent) dueText else "",
        note = pick["why"].safeStringOrNull().orEmpty(),
        noteLines = Int.MAX_VALUE,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        onClick = if (link.startsWith("https://") || link.startsWith("http://")) ({ onOpen(link) }) else null,
        // 每条都能记待办：有截止时间的带上截止和提醒，没有的记成不限期
        trailing = {
            InsightIconAction(Icons.Filled.AddTask, if (added) strings.picksTodoAdded else strings.picksAddTodo, emphasized = true, done = added, onClick = {
                val made = SelfTodoStore.create(title = title, content = link, dueDate = parsed?.first,
                    source = "agent", allDay = parsed?.second ?: false, remind = parsed != null) != null
                if (made) noted += title
            })
        },
    )
}
