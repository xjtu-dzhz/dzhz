package com.xjtu.toolbox.inbox

import io.github.dzhz.ui.controls.SwatchRow
import io.github.dzhz.ui.surface.SolidCard
import androidx.compose.foundation.layout.PaddingValues
import io.github.dzhz.ui.lists.PreferenceItem
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.dzhz.ui.platform.BackHandler
import com.xjtu.toolbox.schedule.CourseColorPickerDialog
import com.xjtu.toolbox.schedule.CourseColors
import com.xjtu.toolbox.schedule.TermWeeks
import io.github.dzhz.ui.controls.AppWheelPicker
import io.github.dzhz.ui.controls.AppDatePickerDialog
import io.github.dzhz.ui.overlay.AppDropdownPreference
import io.github.dzhz.ui.controls.AppSegmentedTabs
import io.github.dzhz.ui.controls.AppOptionGroup
import io.github.dzhz.ui.controls.PillButton
import io.github.dzhz.ui.overlay.RoundSheet
import com.xjtu.toolbox.util.CampusTimeZone
import com.xjtu.toolbox.util.formatTwoDigits
import com.xjtu.toolbox.util.todayOnCampus
import com.xjtu.toolbox.util.weekdayZh
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant
import top.yukonga.miuix.kmp.basic.Text
import io.github.dzhz.ui.fields.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme
import io.github.dzhz.ui.feedback.overScrollVertical
import io.github.dzhz.ui.overlay.RoundDialog

/** 新待办默认几点截止：当天结束。用户只改日期时不用再动时间。 */
private const val DEFAULT_DUE_HOUR = 23
private const val DEFAULT_DUE_MINUTE = 59

/** 日期最多往后挑这么久（AppDatePickerDialog 要上下界）。 */
private const val MAX_DAYS_AHEAD = 365

/**
 * 新建一条自建待办：两个输入框 + 一组设置行（截止、时间、重要程度、颜色），各行点开就地选。
 *
 * 待办**不占时段**，只要一个截止；提醒不在这里问，由 [SelfTodoRules.reminderAt] 推算
 * （截止前 48 小时，撞上 0–7 点顺延到 7 点）。
 */
@Composable
internal fun AddTodoSheet(termStart: LocalDate?, onDismiss: () -> Unit) {
    val today = remember { todayOnCampus() }
    var title by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var colorArgb by remember { mutableStateOf<Int?>(null) }
    // 选了科目就是作业：显示和颜色都跟思源学堂作业一样走那门课。课名取自看过的课表
    var course by remember { mutableStateOf<String?>(null) }
    val courses = remember { com.xjtu.toolbox.schedule.ScheduleColorSeen.names().distinct().sorted() }
    var importance by remember { mutableIntStateOf(InboxRules.IMPORTANCE_NONE) }
    var day by remember { mutableStateOf(today) }
    var hour by remember { mutableIntStateOf(DEFAULT_DUE_HOUR) }
    var minute by remember { mutableIntStateOf(DEFAULT_DUE_MINUTE) }
    var noDue by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    var editingTime by remember { mutableStateOf(false) }

    // 截止的快捷选项：今天、明天、后天、本周日；挑过别的日子就把它也列进来
    val quickDays = remember(today) {
        listOf(
            "今天" to today,
            "明天" to today.plus(1, DateTimeUnit.DAY),
            "后天" to today.plus(2, DateTimeUnit.DAY),
            "本周日" to today.plus(7 - today.dayOfWeek.isoDayNumber, DateTimeUnit.DAY),
        ).distinctBy { it.second }
    }
    val dayChoices = quickDays.map { it.first } +
        listOfNotNull(shortDate(day).takeIf { quickDays.none { q -> q.second == day } }) +
        listOf("选择日期…", "不设截止")
    val dayIndex = when {
        noDue -> dayChoices.lastIndex
        else -> quickDays.indexOfFirst { it.second == day }.takeIf { it >= 0 } ?: quickDays.size
    }

    RoundSheet(
        halfFirst = false,
        show = true,
        title = "新建待办",
        onDismissRequest = onDismiss,
    ) {
        // 面板是限高的 Column：滚动区用 weight(fill = false)，「添加」才不会被挤出去
        Column(Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .overScrollVertical()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TextField(
                    value = title,
                    onValueChange = { title = it.take(80) },
                    label = "要做什么",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                TextField(
                    value = note,
                    onValueChange = { note = it.take(500) },
                    label = "备注（可选）",
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
                AppOptionGroup {
                    AppDropdownPreference(
                        title = "截止",
                        summary = if (noDue) null else dateText(day, termStart),
                        items = dayChoices,
                        selectedIndex = dayIndex,
                        onSelectedIndexChange = { index ->
                            when {
                                index == dayChoices.lastIndex -> noDue = true
                                index == dayChoices.lastIndex - 1 -> picking = true
                                index < quickDays.size -> {
                                    noDue = false
                                    day = quickDays[index].second
                                }
                                else -> noDue = false
                            }
                        },
                    )
                    AnimatedVisibility(visible = !noDue) {
                        Column {
                            PreferenceItem(
                                title = "时间",
                                trailing = {
                                    Text(
                                        "${formatTwoDigits(hour)}:${formatTwoDigits(minute)}",
                                        style = MiuixTheme.textStyles.body2,
                                        color = if (editingTime) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantActions,
                                    )
                                },
                                onClick = { editingTime = !editingTime },
                            )
                            AnimatedVisibility(visible = editingTime) {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 48.dp).padding(bottom = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    AppWheelPicker(hour, { hour = it }, 0..23, "小时", Modifier.weight(1f))
                                    Text(":", style = MiuixTheme.textStyles.title3, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                                    AppWheelPicker(minute, { minute = it }, 0..59, "分钟", Modifier.weight(1f))
                                }
                            }
                        }
                    }
                    AppDropdownPreference(
                        title = "重要程度",
                        items = IMPORTANCE_CHOICES.map { it.first },
                        selectedIndex = IMPORTANCE_CHOICES.indexOfFirst { it.second == importance }.coerceAtLeast(0),
                        onSelectedIndexChange = { importance = IMPORTANCE_CHOICES[it].second },
                    )
                    if (courses.isNotEmpty()) {
                        AppDropdownPreference(
                            title = "作业",
                            summary = if (course == null) "选科目后按作业显示，颜色跟课" else null,
                            items = listOf("不是作业") + courses,
                            selectedIndex = course?.let { courses.indexOf(it) + 1 } ?: 0,
                            onSelectedIndexChange = { course = if (it == 0) null else courses[it - 1] },
                        )
                    }
                    AnimatedVisibility(visible = course == null) {
                        TodoColorRow(current = colorArgb, onPick = { colorArgb = it })
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            PillButton(
                text = "添加",
                onClick = {
                    val todo = SelfTodoStore.create(
                        title = title,
                        content = note,
                        dueDate = if (noDue) null else SelfTodoRules.dueAt(day, hour, minute),
                        colorArgb = colorArgb,
                        course = course,
                    )
                    // 重要程度按「收纳里那条」存（学校推来的待办也能标），所以建完再贴
                    if (todo != null && importance != InboxRules.IMPORTANCE_NONE) {
                        InboxStore.setImportance(SelfTodoRules.inboxId(todo.id), importance)
                    }
                    onDismiss()
                },
                enabled = title.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
                primary = true,
            )
        }
    }

    AppDatePickerDialog(
        show = picking,
        title = "截止日期",
        date = day,
        minDate = today,
        maxDate = today.plus(MAX_DAYS_AHEAD, DateTimeUnit.DAY),
        onDismiss = { picking = false },
        onConfirm = { picked ->
            day = picked
            noDue = false
            picking = false
        },
    )
}

/** 「11月20日 周五」：菜单里放得下的短日期。 */
private fun shortDate(date: LocalDate): String =
    "${date.monthNumber}月${date.dayOfMonth}日 ${weekdayZh(date.dayOfWeek.isoDayNumber)}"

/** 颜色一行：右边几个快捷色片 + 调色盘，点色片直接用。 */
@Composable
private fun TodoColorRow(current: Int?, onPick: (Int?) -> Unit) {
    PreferenceItem(title = "颜色", below = { TodoSwatches(current, onPick) })
}

/** 待办能用的颜色：「自动」是待办自己的颜色，中间取课程用过的，最后那颗彩虹点开调色盘。 */
@Composable
private fun TodoSwatches(current: Int?, onPick: (Int?) -> Unit) {
    var showPalette by remember { mutableStateOf(false) }
    // revision 变了说明课程颜色改过，跟着重读一遍。自选色不在课程颜色里时放在最前面，始终看得到现在用的是哪个
    val colors = remember(CourseColors.revision, current) {
        val quick = CourseColors.palette().map { it.toArgb() }
        (listOfNotNull(current?.takeIf { it !in quick }) + quick).distinct().map { Color(it) }
    }
    if (showPalette) {
        CourseColorPickerDialog(
            title = "待办颜色",
            summary = "仅修改当前项图标颜色",
            initial = current?.let { Color(it) } ?: Color(InboxCategories.argb(InboxCategories.SELF)),
            onDismiss = { showPalette = false },
            onConfirm = { picked ->
                onPick(picked?.toArgb())
                showPalette = false
            },
        )
    }
    SwatchRow(
        colors = colors,
        selected = current?.let { Color(it) },
        onSelect = { onPick(it.toArgb()) },
        onAuto = { onPick(null) },
        more = { showPalette = true },
    )
}

/** 重要程度的四档；文案与 [InboxRules.importanceLabel] 一致，这里多一个「普通」。 */
private val IMPORTANCE_CHOICES = listOf(
    "普通" to InboxRules.IMPORTANCE_NONE,
    "次要" to InboxRules.IMPORTANCE_LOW,
    "重要" to InboxRules.IMPORTANCE_MEDIUM,
    "紧急" to InboxRules.IMPORTANCE_HIGH,
)

/** 「10月30日 · 第9周周五」；不知道开学日期或不在学期内时只给「周五」。 */
internal fun dateText(date: LocalDate, termStart: LocalDate?): String {
    val week = termStart?.let { TermWeeks.weekOf(it, date) }?.takeIf { it in 1..TermWeeks.MAX_REASONABLE }
    val prefix = week?.let { "第${it}周" }.orEmpty()
    return "${date.monthNumber}月${date.dayOfMonth}日 · $prefix${weekdayZh(date.dayOfWeek.isoDayNumber)}"
}

/**
 * 日期 + 时间两行，新建抽屉和「改截止」共用：日期点开系统日历（桌面 / Web 是填 `YYYY-MM-DD`），
 * 时、分是两个 miuix 轮盘。
 *
 * [enabled] 为 false（选了「不设截止」）时整块变淡、轮盘不可见，免得以为还能改。
 */
@Composable
private fun DueEditor(
    day: LocalDate,
    termStart: LocalDate?,
    hour: Int,
    minute: Int,
    enabled: Boolean,
    onPickDate: () -> Unit,
    onHour: (Int) -> Unit,
    onMinute: (Int) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        PreferenceItem(title = "日期", value = dateText(day, termStart), showChevron = true, enabled = enabled, onClick = onPickDate)
        Row(
            modifier = Modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.45f).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "时间",
                style = MiuixTheme.textStyles.body1,
                color = MiuixTheme.colorScheme.onSurface,
                modifier = Modifier.width(52.dp),
            )
            AppWheelPicker(
                value = hour,
                onValueChange = onHour,
                range = 0..23,
                label = "小时",
                enabled = enabled,
                modifier = Modifier.weight(1f).alpha(if (enabled) 1f else 0f),
            )
            Text(
                ":",
                style = MiuixTheme.textStyles.title3,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(horizontal = 2.dp),
            )
            AppWheelPicker(
                value = minute,
                onValueChange = onMinute,
                range = 0..59,
                label = "分钟",
                enabled = enabled,
                modifier = Modifier.weight(1f).alpha(if (enabled) 1f else 0f),
            )
        }
    }
}

/**
 * 改一条自建待办的截止（长按抽屉里的「改截止」）。
 *
 * 改完之后这条会按新的截止**重新提醒一次**：[SelfTodoStore.setDue] 落盘后，宿主在
 * [SelfTodoHooks.onChanged] 里看到截止变了，就把「已提醒」的记录清掉再按新时间排期。
 */
@Composable
internal fun EditDueDialog(
    title: String,
    /** 现在的截止（毫秒）；null = 原来不设截止 */
    currentDue: Long?,
    termStart: LocalDate?,
    onDismiss: () -> Unit,
    onConfirm: (String?) -> Unit,
) {
    val today = remember { todayOnCampus() }
    val current = remember(currentDue) {
        currentDue?.let { Instant.fromEpochMilliseconds(it).toLocalDateTime(CampusTimeZone) }
    }
    // 原来的截止已经过了就不沿用那一天（日期选择器也不让选过去）
    var day by remember(current, today) { mutableStateOf(current?.date?.takeIf { it >= today } ?: today) }
    var hour by remember(current) { mutableIntStateOf(current?.hour ?: DEFAULT_DUE_HOUR) }
    var minute by remember(current) { mutableIntStateOf(current?.minute ?: DEFAULT_DUE_MINUTE) }
    var noDue by remember(currentDue) { mutableStateOf(currentDue == null) }
    var picking by remember { mutableStateOf(false) }

    BackHandler { onDismiss() }
    RoundDialog(show = true, title = "改截止", summary = title, onDismissRequest = onDismiss) {
        Column {
            SheetSection(
                title = "截止",
                trailing = if (noDue) "不设截止" else "${dateText(day, termStart)} ${formatTwoDigits(hour)}:${formatTwoDigits(minute)}",
            )
            SheetCard {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    DueEditor(
                        day = day,
                        termStart = termStart,
                        hour = hour,
                        minute = minute,
                        enabled = !noDue,
                        onPickDate = { picking = true },
                        onHour = { hour = it },
                        onMinute = { minute = it },
                    )
                    AppSegmentedTabs(
                        tabs = listOf("按时截止", "不设截止"),
                        selectedTabIndex = if (noDue) 1 else 0,
                        onTabSelected = { noDue = it == 1 },
                        modifier = Modifier.padding(horizontal = 12.dp),
                        compact = true,
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PillButton(text = "取消", onClick = onDismiss, modifier = Modifier.weight(1f))
                PillButton(
                    text = "保存",
                    onClick = { onConfirm(if (noDue) null else SelfTodoRules.dueAt(day, hour, minute)) },
                    modifier = Modifier.weight(1f),
                    primary = true,
                )
            }
        }
    }

    AppDatePickerDialog(
        show = picking,
        title = "截止日期",
        date = day,
        minDate = today,
        maxDate = today.plus(MAX_DAYS_AHEAD, DateTimeUnit.DAY),
        onDismiss = { picking = false },
        onConfirm = { picked ->
            day = picked
            picking = false
        },
    )
}

/**
 * 待办颜色：一块显示当前色，右上角「调色盘」进完整面板（色板 + Hex，和课程颜色同一个面板），
 * 下面那排快捷色片取自「日程里出现过的颜色」——课表与自建日程里那些课的颜色，
 * 用户挑过的自选色和没挑过的默认色都算（见 `CourseColors.palette`）。
 *
 * 只负责「挑」，落盘交给 [onPick]：新建抽屉先记在本地状态里，长按抽屉直接写回那条待办。
 */
@Composable
internal fun TodoColorField(current: Int?, onPick: (Int?) -> Unit) {
    val empty = remember(CourseColors.revision) { CourseColors.palette().isEmpty() }
    Text("颜色", style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    Spacer(Modifier.height(4.dp))
    TodoSwatches(current, onPick)
    Spacer(Modifier.height(4.dp))
    Text(
        if (empty) "色片取自课程颜色，日程里还没有课；调色盘可以自己挑"
        else "色片取自课程颜色；想要别的颜色用调色盘",
        style = MiuixTheme.textStyles.footnote2,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
    )
}

/** 长按抽屉里的重要程度：四档单选。只影响角标与通知措辞，不参与排序。 */
@Composable
internal fun ImportanceRow(level: Int, onPick: (Int) -> Unit) {
    Text("重要程度", style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    Spacer(Modifier.height(6.dp))
    AppSegmentedTabs(
        tabs = IMPORTANCE_CHOICES.map { it.first },
        selectedTabIndex = IMPORTANCE_CHOICES.indexOfFirst { it.second == level }.coerceAtLeast(0),
        onTabSelected = { onPick(IMPORTANCE_CHOICES[it].second) },
        compact = true,
    )
}

/** 分区标题：左边名称，右边一句实时摘要。和日程面板同一个样子。 */
@Composable
private fun SheetSection(title: String, trailing: String? = null) {
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            style = MiuixTheme.textStyles.subtitle,
            fontWeight = FontWeight.SemiBold,
            color = MiuixTheme.colorScheme.onSurface,
        )
        if (trailing != null) {
            Spacer(Modifier.weight(1f))
            Text(trailing, style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
    }
}

/**
 * 抽屉里的分组块，和日程面板的 GroupCard 一致。
 */
@Composable
private fun SheetCard(content: @Composable ColumnScope.() -> Unit) = SolidCard(Modifier.fillMaxWidth(), padding = PaddingValues(top = 4.dp, bottom = 12.dp), content = content)
