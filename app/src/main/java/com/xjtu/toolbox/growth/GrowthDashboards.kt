package com.xjtu.toolbox.growth

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.ui.components.*
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.*

private fun fundCurrency(value: Long?) = if (value == null) "未提供" else "¥${growthMoney(value)}"

@Composable
internal fun GrowthFundsDashboard(items: List<GrowthBusinessItem>, hasMore: Boolean) {
    val funds = remember(items) { growthFunds(items) }
    val years = remember(funds) { growthFundYears(funds) }
    var year by remember { mutableStateOf("全部学年") }
    if (year != "全部学年" && years.none { it.year == year }) year = "全部学年"
    val selected = funds.filter { year == "全部学年" || it.year == year }
    val paid = growthFundPaidTotal(selected)
    val primary = MiuixTheme.colorScheme.primary
    val summary = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val shape = RoundedCornerShape(24.dp)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.fillMaxWidth().clip(shape).background(AppCardColor)) {
            HeroMesh(base = AppCardColor, accent = primary, modifier = Modifier.matchParentSize())
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("$year · 已发金额合计", style = MiuixTheme.textStyles.footnote1, color = summary)
                Text(if (paid == null) "金额超出范围" else "¥${growthMoney(paid)}", style = MiuixTheme.textStyles.title1, fontWeight = FontWeight.Bold)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    FundFact("计入统计", "${selected.count { it.paid != null }} 笔", Modifier.weight(1f))
                    FundFact("金额待确认", "${selected.count { it.paid == null }} 笔", Modifier.weight(1f))
                    FundFact("发放失败", "${selected.count { it.failed }} 笔", Modifier.weight(1f))
                }
                Text(if (hasMore) "统计已加载 ${funds.size} 笔，加载更多后自动更新" else "统计已加载 ${funds.size} 笔 · 已发金额按记录累加", style = MiuixTheme.textStyles.footnote2, color = summary)
            }
        }
        if (years.size > 1) AppChipTabRow(listOf("全部学年") + years.map { it.year }, year, { year = it }, { it }, bleed = 16.dp)
        if (years.isNotEmpty()) GrowthCard {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("学年发放统计", style = MiuixTheme.textStyles.body1, fontWeight = FontWeight.SemiBold)
                Text("已发金额", style = MiuixTheme.textStyles.footnote2, color = summary)
                val max = years.mapNotNull { it.paid }.maxOrNull()?.coerceAtLeast(1) ?: 1
                val reveal by rememberRevealProgress(years)
                years.filter { year == "全部学年" || it.year == year }.forEach { entry ->
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(entry.year, style = MiuixTheme.textStyles.body2)
                        Canvas(Modifier.fillMaxWidth().height(10.dp).semantics { contentDescription = "${entry.year}，已发${growthMoney(entry.paid)}元" }) {
                            drawRoundRect(primary.copy(alpha = .1f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2))
                            entry.paid?.let { drawRoundRect(primary, size = size.copy(width = size.width * it.toFloat() / max * reveal), cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2)) }
                        }
                        Text("${fundCurrency(entry.paid)} · ${entry.count} 笔记录", style = MiuixTheme.textStyles.footnote1, color = summary)
                    }
                }
            }
        }
    }
}

@Composable private fun FundFact(label: String, value: String, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(label, style = MiuixTheme.textStyles.footnote2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        Text(value, style = MiuixTheme.textStyles.body2, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun GrowthAbilityDashboard(items: List<GrowthBusinessItem>) {
    val abilities = remember(items) { growthAbilities(items) }
    if (abilities.isEmpty()) return
    val primary = MiuixTheme.colorScheme.primary
    val summary = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val reveal by rememberRevealProgress(abilities)
    GrowthCard {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("素养能力画像", style = MiuixTheme.textStyles.title3, fontWeight = FontWeight.SemiBold)
            Text("${abilities.size} 项能力 · 学校成长积分", style = MiuixTheme.textStyles.footnote1, color = summary)
            if (abilities.size >= 3) BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1f)) {
                Canvas(Modifier.fillMaxSize().semantics { contentDescription = abilities.joinToString("；") { "${it.name}：${it.points ?: "未提供"}" } }) {
                    val radius = size.minDimension * .37f
                    fun point(i: Int, fraction: Float): Offset {
                        val a = -PI / 2 + i * 2 * PI / abilities.size
                        return center + Offset(cos(a).toFloat(), sin(a).toFloat()) * radius * fraction
                    }
                    fun polygon(fractions: List<Float>) = Path().apply {
                        fractions.forEachIndexed { i, f -> val p = point(i, f); if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) }; close()
                    }
                    (1..4).forEach { ring -> drawPath(polygon(List(abilities.size) { ring / 4f }), summary.copy(alpha = .14f), style = Stroke(1.dp.toPx())) }
                    abilities.indices.forEach { drawLine(summary.copy(alpha = .14f), center, point(it, 1f), 1.dp.toPx()) }
                    if (abilities.all { it.plotted != null }) {
                        val path = polygon(abilities.map { checkNotNull(it.plotted) / 100 * reveal })
                        drawPath(path, primary.copy(alpha = .16f)); drawPath(path, primary, style = Stroke(2.dp.toPx()))
                    } else abilities.indices.forEach { i ->
                        val j = (i + 1) % abilities.size
                        val a = abilities[i].plotted; val b = abilities[j].plotted
                        if (a != null && b != null) drawLine(primary, point(i, a / 100 * reveal), point(j, b / 100 * reveal), 2.dp.toPx())
                    }
                    abilities.forEachIndexed { i, ability -> ability.plotted?.let { drawCircle(primary, 4.dp.toPx(), point(i, it / 100 * reveal)) } }
                }
                abilities.forEachIndexed { i, _ ->
                    val angle = -PI / 2 + i * 2 * PI / abilities.size
                    val x = maxWidth * (.5f + cos(angle).toFloat() * .46f) - 12.dp
                    val y = maxHeight * (.5f + sin(angle).toFloat() * .46f) - 12.dp
                    Box(Modifier.offset(x, y).size(24.dp).clip(RoundedCornerShape(8.dp)).background(primary.copy(alpha = .1f)), contentAlignment = Alignment.Center) {
                        Text("${i + 1}", style = MiuixTheme.textStyles.footnote2, color = primary)
                    }
                }
            }
            abilities.chunked(2).forEachIndexed { row, pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    pair.forEachIndexed { col, ability -> Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("${row * 2 + col + 1}  ${ability.name}", style = MiuixTheme.textStyles.footnote1, color = summary, minLines = 2)
                        Text(ability.points?.let { if (it % 1.0 == 0.0) "${it.toLong()} 分" else "$it 分" } ?: "未提供", style = MiuixTheme.textStyles.body1, fontWeight = FontWeight.SemiBold)
                    } }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            Text("雷达图刻度 0–100，超出部分按 100 绘制；各项保留原始积分，缺失值留空。", style = MiuixTheme.textStyles.footnote2, color = summary)
        }
    }
}
