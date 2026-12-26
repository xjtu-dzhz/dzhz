package com.xjtu.toolbox.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xjtu.toolbox.ui.theme.AppFontFamily
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.daysUntil
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.number
import kotlinx.datetime.plus
import kotlinx.datetime.yearMonth
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 月历：最上面用大字写着选中的那天，下面是一个月。左右滑、点箭头换月；点年月就退远一步，看到一整年的十二个月，挑一个再走近。
 * 换一天时，那颗圆从原来的日子流过去，经过的数字跟着变色。
 *
 * 翻月、换年只是看，点了哪天才算选。[title] 写在大字上面，说明这是在选什么。
 */
@Composable
fun DayCalendar(
    value: LocalDate,
    onValueChange: (LocalDate) -> Unit,
    minDate: LocalDate,
    maxDate: LocalDate,
    today: LocalDate,
    modifier: Modifier = Modifier,
    title: String = "",
) {
    val first = minDate.yearMonth
    val last = maxDate.yearMonth
    val pager = rememberPagerState(initialPage = first.monthsUntil(value.yearMonth)) { first.monthsUntil(last) + 1 }
    val scope = rememberCoroutineScope()
    val mark = remember { DayMark(value) }
    LaunchedEffect(value) {
        launch { mark.moveTo(value) }
        val page = first.monthsUntil(value.yearMonth)
        if (pager.targetPage != page) pager.animateScrollToPage(page, animationSpec = PageSpring)
    }

    // 退远看月份
    var far by remember { mutableStateOf(false) }
    var farYear by remember { mutableIntStateOf(value.year) }
    val zoom = animateFloatAsState(if (far) 1f else 0f, spring(1f, 240f, 0.001f))
    val nearShown by remember { derivedStateOf { zoom.value < 1f } }
    val farShown by remember { derivedStateOf { zoom.value > 0f } }

    val shown by remember { derivedStateOf { first.plus(pager.targetPage, DateTimeUnit.MONTH) } }
    fun turn(by: Int) {
        if (far) farYear += by
        else scope.launch { pager.animateScrollToPage((pager.targetPage + by).coerceIn(0, pager.pageCount - 1), animationSpec = PageSpring) }
    }

    Column(modifier.fillMaxWidth()) {
        ChosenDay(value, today, title)
        Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 6.dp).height(36.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Row(
                Modifier.clickable(remember { MutableInteractionSource() }, null, role = Role.Button) { farYear = shown.year; far = !far }
                    .semantics(mergeDescendants = false) { contentDescription = "选择年月" }.fillMaxHeight().padding(start = 4.dp),
                Arrangement.spacedBy(5.dp), Alignment.CenterVertically,
            ) {
                RollText(if (far) "${farYear}年" else "${shown.year}年${shown.month.number}月", fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                Chevron(MiuixTheme.colorScheme.onSurfaceVariantSummary, 13.dp) { 90f + 180f * zoom.value }
            }
            Spacer(Modifier.weight(1f))
            val away = today in minDate..maxDate && !far && (value != today || shown != today.yearMonth)
            SoftSwap(away, align = Alignment.CenterEnd, blur = 5.dp) { on ->
                if (on) RoundTap("今天", { onValueChange(today); scope.launch { pager.animateScrollToPage(first.monthsUntil(today.yearMonth), animationSpec = PageSpring) } }, Modifier.height(36.dp)) {
                    Text("今天", Modifier.padding(horizontal = 14.dp), fontSize = 14.sp, fontWeight = FontWeight.Medium)
                }
            }
            RoundTap(if (far) "上一年" else "上个月", { turn(-1) }, Modifier.size(36.dp), if (far) farYear > minDate.year else shown > first) { Chevron(it, 15.dp) { 180f } }
            RoundTap(if (far) "下一年" else "下个月", { turn(1) }, Modifier.size(36.dp), if (far) farYear < maxDate.year else shown < last) { Chevron(it, 15.dp) { 0f } }
        }
        Box(Modifier.fillMaxWidth().height(WeekRow + DaysHeight)) {
            if (nearShown) Column(
                Modifier.fillMaxSize().graphicsLayer {
                    // 往这个月在十二宫格里的位置缩过去
                    val month = if (far) shown.month.number - 1 else pager.currentPage.let { first.plus(it, DateTimeUnit.MONTH).month.number - 1 }
                    transformOrigin = TransformOrigin((month % 3 + 0.5f) / 3f, (month / 3 + 0.5f) / 4f)
                    zoomed(1f - 0.55f * zoom.value, zoom.value)
                },
            ) {
                Row(Modifier.fillMaxWidth().height(WeekRow), verticalAlignment = Alignment.CenterVertically) {
                    WeekNames.forEach { Text(it, Modifier.weight(1f), MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 13.sp, textAlign = TextAlign.Center) }
                }
                HorizontalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = !far, pageSpacing = 16.dp) { page ->
                    MonthDays(first.plus(page, DateTimeUnit.MONTH), value, mark, today, minDate, maxDate, !far, onValueChange)
                }
            }
            if (farShown) Box(
                Modifier.fillMaxSize().graphicsLayer {
                    val month = shown.month.number - 1
                    transformOrigin = TransformOrigin((month % 3 + 0.5f) / 3f, (month / 3 + 0.5f) / 4f)
                    zoomed(1f + 0.9f * (1f - zoom.value), 1f - zoom.value)
                },
            ) {
                SoftSwap(farYear, Modifier.fillMaxSize(), blur = 6.dp) { year ->
                    YearMonths(year, value, today, first, last, far) { month ->
                        far = false
                        scope.launch { pager.scrollToPage(first.monthsUntil(month)) }
                    }
                }
            }
        }
    }
}

/** 糊着退场、对着焦进场，两层在最糊的时候交接。 */
private fun GraphicsLayerScope.zoomed(scale: Float, gone: Float) {
    val away = gone.coerceIn(0f, 1f)
    scaleX = scale
    scaleY = scale
    alpha = (1f - away * 1.7f).coerceIn(0f, 1f)
    val blur = 14.dp.toPx() * away
    renderEffect = if (blur > 0.5f && alpha > 0f) BlurEffect(blur, blur, TileMode.Decal) else null
}

/** 选中的那天：大字写月日，下面一行是周几、离今天多远。 */
@Composable
private fun ChosenDay(value: LocalDate, today: LocalDate, title: String) = Column(Modifier.fillMaxWidth().padding(start = 4.dp)) {
    val muted = MiuixTheme.colorScheme.onSurfaceVariantSummary
    if (title.isNotEmpty()) Text(title, color = muted, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    RollText("${value.month.number}月${value.day}日", style = MiuixTheme.textStyles.main.copy(lineHeight = 44.sp), fontSize = 36.sp, fontWeight = FontWeight.Bold)
    val far = today.daysUntil(value)
    val distance = when (far) {
        0 -> "今天"
        1 -> "明天"
        2 -> "后天"
        -1 -> "昨天"
        -2 -> "前天"
        else -> if (far > 0) "$far 天后" else "${-far} 天前"
    }
    val year = if (value.year == today.year) "" else "${value.year}年 · "
    RollText("${year}周${WeekNames[value.dayOfWeek.isoDayNumber - 1]} · $distance", color = muted, fontSize = 15.sp)
}

@Composable
private fun MonthDays(
    month: YearMonth, value: LocalDate, mark: DayMark, today: LocalDate, minDate: LocalDate, maxDate: LocalDate, enabled: Boolean, pick: (LocalDate) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val lead = month.firstDay.dayOfWeek.isoDayNumber - 1
    val weeks = (lead + month.numberOfDays + 6) / 7
    val row = minOf(DaysHeight / weeks, RowMax)
    val dot = minOf(row - 2.dp, DotSize)
    Column(
        Modifier.fillMaxSize().drawBehind {
            if (mark.date.yearMonth != month) return@drawBehind
            // 圆头走得快、圆尾跟得慢，中间拉长，拉得越长越细
            val head = mark.head.value.inPixels(size.width, row.toPx())
            val tail = mark.tail.value.inPixels(size.width, row.toPx())
            val long = (head - tail).getDistance()
            val wide = dot.toPx() * mark.size.value * (1f - 0.35f * (long / (size.width * 0.5f)).coerceAtMost(1f))
            if (long < 0.5f) drawCircle(colors.primary, wide / 2f, head) else drawLine(colors.primary, tail, head, wide, StrokeCap.Round)
        },
    ) {
        repeat(weeks) { week ->
            Row(Modifier.fillMaxWidth().height(row)) {
                repeat(7) { col ->
                    val day = week * 7 + col - lead + 1
                    if (day !in 1..month.numberOfDays) return@repeat Spacer(Modifier.weight(1f))
                    val date = LocalDate(month.year, month.month, day)
                    DayCell(
                        date, Offset(col.toFloat(), week.toFloat()), mark.takeIf { it.date.yearMonth == month }, date == value, date == today,
                        enabled && date in minDate..maxDate, date in minDate..maxDate, dot, Modifier.weight(1f).fillMaxHeight(),
                    ) { pick(date) }
                }
            }
        }
    }
}

private fun Offset.inPixels(width: Float, row: Float) = Offset((x + 0.5f) * width / 7f, (y + 0.5f) * row)

@Composable
private fun DayCell(
    date: LocalDate, cell: Offset, mark: DayMark?, selected: Boolean, today: Boolean, enabled: Boolean, inRange: Boolean, dot: Dp, modifier: Modifier, pick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val plain = when {
        !inRange -> colors.onSurface.copy(alpha = 0.24f)
        today -> colors.primary
        else -> colors.onSurface
    }
    fun ink() = if (mark == null) plain else lerp(plain, colors.onPrimary, mark.over(cell))
    Box(
        modifier.selectable(selected, source, null, enabled, Role.RadioButton, pick)
            .semantics { contentDescription = "${date.month.number}月${date.day}日 周${WeekNames[date.dayOfWeek.isoDayNumber - 1]}" + if (today) "，今天" else "" }
            .drawBehind {
                if (pressed && !selected) drawCircle(colors.onSurface, dot.toPx() / 2f, alpha = 0.08f)
                if (today) drawCircle(ink(), 2.dp.toPx(), Offset(center.x, center.y + dot.toPx() / 2f - 6.dp.toPx()))
            },
        Alignment.Center,
    ) { BasicText(date.day.toString(), style = DayText, color = { ink() }, maxLines = 1) }
}

/** 选中的那颗圆，位置按“第几列、第几行”记；头尾各一根弹簧，换日子时拉长了流过去。 */
@Stable
private class DayMark(at: LocalDate) {
    var date by mutableStateOf(at)
        private set
    val head = Animatable(at.cell(), Offset.VectorConverter)
    val tail = Animatable(at.cell(), Offset.VectorConverter)
    val size = Animatable(1f)

    suspend fun moveTo(next: LocalDate) {
        if (next == date) return
        val to = next.cell()
        if (next.yearMonth == date.yearMonth) {
            date = next
            coroutineScope {
                launch { head.animateTo(to, spring(0.9f, 620f)) }
                launch { tail.animateTo(to, spring(1f, 230f)) }
                launch { size.animateTo(1f, spring(1f, 400f)) }
            }
        } else {
            // 换了一个月，在新的那天上长出来
            head.snapTo(to)
            tail.snapTo(to)
            size.snapTo(0.4f)
            date = next
            size.animateTo(1f, spring(0.72f, 360f, 0.001f))
        }
    }

    /** 这一格被圆盖住几成，绘制阶段读。 */
    fun over(cell: Offset): Float {
        val a = tail.value
        val b = head.value
        val way = b - a
        val long = way.getDistanceSquared()
        val t = if (long < 1e-4f) 1f else (((cell - a).x * way.x + (cell - a).y * way.y) / long).coerceIn(0f, 1f)
        val near = (cell - (a + way * t)).getDistance()
        return (1f - (near - 0.2f) / 0.4f).coerceIn(0f, 1f)
    }
}

private fun LocalDate.cell(): Offset {
    val index = yearMonth.firstDay.dayOfWeek.isoDayNumber - 1 + day - 1
    return Offset((index % 7).toFloat(), (index / 7).toFloat())
}

@Composable
private fun YearMonths(year: Int, value: LocalDate, today: LocalDate, first: YearMonth, last: YearMonth, enabled: Boolean, pick: (YearMonth) -> Unit) = Column(Modifier.fillMaxSize()) {
    val colors = MiuixTheme.colorScheme
    repeat(4) { row ->
        Row(Modifier.fillMaxWidth().weight(1f)) {
            repeat(3) { col ->
                val month = YearMonth(year, row * 3 + col + 1)
                val on = month == value.yearMonth
                val usable = month in first..last
                val source = remember { MutableInteractionSource() }
                val pressed by source.collectIsPressedAsState()
                Box(
                    Modifier.weight(1f).fillMaxHeight().selectable(on, source, null, enabled && usable, Role.RadioButton) { pick(month) }
                        .semantics { contentDescription = "${year}年${month.month.number}月" },
                    Alignment.Center,
                ) {
                    Box(
                        Modifier.size(76.dp, 44.dp).clip(ContinuousCapsule)
                            .background(if (on) colors.primary else if (pressed) colors.onSurface.copy(alpha = 0.08f) else Color.Transparent),
                        Alignment.Center,
                    ) {
                        Text(
                            "${month.month.number}月", fontSize = 17.sp, fontWeight = FontWeight.Medium,
                            color = if (on) colors.onPrimary else if (!usable) colors.onSurface.copy(alpha = 0.24f) else if (month == today.yearMonth) colors.primary else colors.onSurface,
                        )
                    }
                }
            }
        }
    }
}

/** 月历上的小圆钮、小胶囊：和大按钮同一种上沿细光。 */
@Composable
private fun RoundTap(label: String, onClick: () -> Unit, modifier: Modifier, enabled: Boolean = true, content: @Composable (Color) -> Unit) {
    val touch = rememberTouch(enabled, light = null, follow = false)
    Box(
        modifier.touchable(touch) { alpha = if (enabled) 1f else 0.4f }
            .solidSurface(touch, ContinuousCapsule, LayerColors.card)
            .clickable(remember { MutableInteractionSource() }, null, enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        Alignment.Center,
    ) { content(MiuixTheme.colorScheme.onSurface) }
}

/** 朝右的尖角，[turn] 是转了多少度（绘制阶段读）。 */
@Composable
private fun Chevron(ink: Color, size: Dp, turn: () -> Float) = Canvas(Modifier.size(size).graphicsLayer { rotationZ = turn() }) {
    val w = this.size.width
    val tip = Offset(w * 0.68f, w * 0.5f)
    drawLine(ink, Offset(w * 0.34f, w * 0.12f), tip, 2.dp.toPx(), StrokeCap.Round)
    drawLine(ink, Offset(w * 0.34f, w * 0.88f), tip, 2.dp.toPx(), StrokeCap.Round)
}

private fun YearMonth.monthsUntil(to: YearMonth): Int = (to.year - year) * 12 + to.month.number - month.number

private val WeekNames = listOf("一", "二", "三", "四", "五", "六", "日")
private val PageSpring = spring<Float>(1f, 260f)
private val WeekRow = 32.dp
private val DaysHeight = 270.dp
private val RowMax = 54.dp
private val DotSize = 42.dp
private val DayText = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Medium, fontFamily = AppFontFamily, textAlign = TextAlign.Center)
