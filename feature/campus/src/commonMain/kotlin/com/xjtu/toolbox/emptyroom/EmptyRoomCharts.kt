package com.xjtu.toolbox.emptyroom

import io.github.dzhz.ui.motion.SegmentedBar
import io.github.dzhz.ui.media.MiniBars
import io.github.dzhz.ui.media.MiniBar
import io.github.dzhz.ui.media.HeatGrid
import io.github.dzhz.ui.lists.ExpandRow
import io.github.dzhz.ui.controls.TextLink
import io.github.dzhz.ui.surface.SolidCard
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 其它使用（没排课但有人）：琥珀色，和空闲的主色、上课中的错误色都分得开。 */
/** 「其它使用」（不是上课、但有人）：语义上的提醒色，跟随深浅主题。小岱的空闲教室卡同用这一个。 */
internal val IN_USE_COLOR: Color
    @androidx.compose.runtime.Composable get() = io.github.dzhz.ui.theme.SemanticColors.current.warning.foreground

/** 一栋楼每节的空闲间数。 */
internal class BuildingFree(val name: String, val total: Int, val free: List<Int>)

/** 节次滑条上方的柱子：每节有多少间空着，点一根就只看这一节。 */
@Composable
internal fun PeriodFreeBars(
    counts: List<Int>,
    selected: IntRange,
    current: Int,
    onPick: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val primary = MiuixTheme.colorScheme.primary
    MiniBars(
        counts.mapIndexed { i, n -> MiniBar(listOf(n.toFloat() to primary), label = "$n", note = "第 ${i + 1} 节${if (i == current) "，现在" else ""}，空 $n 间") },
        max = (counts.maxOrNull() ?: 0).coerceAtLeast(1).toFloat(),
        modifier = modifier.fillMaxWidth(), height = 36.dp, isPicked = { it in selected }, onPick = onPick,
    )
}

/** 楼栋 × 节次的空闲热力图，默认收起；点一格只看那一节。 */
@Composable
internal fun BuildingHeatmap(
    buildings: List<BuildingFree>,
    selected: IntRange,
    current: Int,
    onPick: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val periods = buildings.firstOrNull()?.free?.size ?: 0
    SolidCard(modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        ExpandRow("各楼空闲分布", open, { open = !open }, summary = if (open) "越深空教室越多" else null) {
            HeatGrid(
                buildings.map { it.name }, List(periods) { "${it + 1}" },
                value = { r, c -> buildings[r].let { b -> if (b.total > 0) b.free[c].toFloat() / b.total else 0f } },
                text = { r, c -> "${buildings[r].free[c]}" },
                picked = selected, marked = current, onPick = onPick,
            )
        }
    }
}

/**
 * 实时状态的分段条：空闲 / 其它使用 / 上课中按间数分段，点一段只看这一类，再点回到全部。
 * 平台没给状态的算进「全部」，画成灰段、不能点。
 */
@Composable
internal fun LiveStatusBar(
    free: Int,
    inUse: Int,
    inClass: Int,
    total: Int,
    selected: String,
    onSelect: (String) -> Unit,
) {
    val muted = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val segments = listOf(
        Triple("空闲", free, MiuixTheme.colorScheme.primary),
        Triple("其它使用", inUse, IN_USE_COLOR),
        Triple("上课中", inClass, MiuixTheme.colorScheme.error),
        Triple(null, (total - free - inUse - inClass).coerceAtLeast(0), MiuixTheme.colorScheme.outline.copy(alpha = 0.35f)),
    ).filter { it.second > 0 }
    if (segments.isEmpty()) return
    // 太窄的段也要点得到、写得下数字
    val minWeight = total * 0.1f
    val weights = segments.map { maxOf(it.second.toFloat(), minWeight) }
    val weightSum = weights.sum()
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().height(30.dp).clip(RoundedCornerShape(10.dp)), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            segments.forEachIndexed { i, (label, n, color) ->
                val dimmed = selected != "全部" && label != selected
                Box(
                    Modifier
                        .weight(weights[i])
                        .fillMaxHeight()
                        .background(color.copy(alpha = color.alpha * if (dimmed) 0.3f else 1f))
                        .then(if (label != null) Modifier.clickable { onSelect(if (selected == label) "全部" else label) } else Modifier),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (label != null && weights[i] / weightSum >= 0.24f) "$label $n" else "$n",
                        style = MiuixTheme.textStyles.footnote1,
                        fontWeight = FontWeight.Bold,
                        color = if (label != null) Color.White else muted,
                        maxLines = 1,
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (selected == "全部") "共 $total 间，点一段只看这一类" else "只看「$selected」· 共 $total 间",
                style = MiuixTheme.textStyles.footnote1,
                color = muted,
                modifier = Modifier.weight(1f),
            )
            if (selected != "全部") {
                TextLink("显示全部", { onSelect("全部") })
            }
        }
    }
}

/** 楼栋标题旁的小分段条，配色同 [LiveStatusBar]。 */
@Composable
internal fun LiveMiniBar(rooms: List<LiveRoom>, modifier: Modifier = Modifier) {
    if (rooms.isEmpty()) return
    val parts = listOf(
        rooms.count { it.isFree } to MiuixTheme.colorScheme.primary,
        rooms.count { it.isInUse } to IN_USE_COLOR,
        rooms.count { it.isInClass } to MiuixTheme.colorScheme.error,
    )
    val rest = rooms.size - parts.sumOf { it.first }
    SegmentedBar((parts + (rest to MiuixTheme.colorScheme.outline.copy(alpha = 0.3f))).filter { it.first > 0 }.map { (n, color) -> n.toFloat() to color }, modifier.width(48.dp), height = 5.dp)
}

/** 一天 11 节的分段处：第 4、8 节之后（上午 / 下午 / 晚上）。 */
internal val DaySlotBreaks: Set<Int> = setOf(3, 7)
