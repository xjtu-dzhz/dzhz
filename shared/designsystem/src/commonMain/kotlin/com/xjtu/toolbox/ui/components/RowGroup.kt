package com.xjtu.toolbox.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xjtu.toolbox.ui.theme.LocalIsDarkTheme
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 分组的列表：一组一个小标题、一张大圆角卡，里面一行一条。通知、消息、流水这类按日期分的内容用它，不要一条一张小卡。
 * 每一行仍是惰性列表自己的一项，组再长也不会一次全排出来。
 *
 * [row] 里通常放 [NewsRow]；要从这一行长成页面，把它的修饰符挂在 [NewsRow] 上，形状用给的那个。
 */
fun <T> LazyListScope.rowGroup(
    title: String,
    rows: List<T>,
    key: (T) -> Any,
    row: @Composable (item: T, shape: Shape) -> Unit,
) {
    if (rows.isEmpty()) return
    item(key = "group-$title", contentType = "groupTitle") {
        Text(
            title, Modifier.padding(start = 4.dp, top = 20.dp, bottom = 8.dp),
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 14.sp, fontWeight = FontWeight.Medium,
        )
    }
    items(rows.size, key = { key(rows[it]) }, contentType = { "groupRow" }) { i ->
        val shape = remember(i == 0, i == rows.lastIndex) { GroupRowShape(i == 0, i == rows.lastIndex) }
        val line = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f)
        Box(
            Modifier.clip(shape).background(LayerColors.card).drawWithContent {
                drawContent()
                if (i < rows.lastIndex) drawRect(line, Offset(RowEdge.toPx(), size.height - 1f), Size(size.width - RowEdge.toPx() * 2f, 1f))
            },
        ) { row(rows[i], shape) }
    }
}

/** 一组里的一行：第一行圆上面两角，最后一行圆下面两角。 */
@Immutable
data class GroupRowShape(val first: Boolean, val last: Boolean, val corner: Dp = 26.dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        if (!first && !last) return Outline.Rectangle(Rect(Offset.Zero, size))
        val r = with(density) { corner.toPx() }
        // 不圆的那一头伸出去一截，角弯在外面，这一行里看到的是直边
        val rect = Rect(0f, if (first) 0f else -r * 2f, size.width, if (last) size.height else size.height + r * 2f)
        val path = Path().apply { addContinuousRoundRect(rect, r, r) }
        if (first && last) return Outline.Generic(path)
        return Outline.Generic(Path.combine(PathOperation.Intersect, path, Path().apply { addRect(Rect(Offset.Zero, size)) }))
    }
}

/** 一条消息：标题最多两行，下面一行小字写来源、时间。没读过的字重一点、左边一个小圆点；读过了圆点缩掉，字退一档。 */
@Composable
fun NewsRow(
    title: String,
    note: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    unread: Boolean = false,
    onLongClick: (() -> Unit)? = null,
) {
    val colors = MiuixTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val shade = animateFloatAsState(if (pressed) 1f else 0f, spring(1f, if (pressed) 900f else 260f))
    val dot = animateFloatAsState(if (unread) 1f else 0f, spring(0.8f, 420f))
    val dark = LocalIsDarkTheme.current
    Row(
        modifier.fillMaxWidth().background(LayerColors.card)
            .drawBehind { if (shade.value > 0f) drawRect(if (dark) Color.White else Color.Black, alpha = 0.06f * shade.value) }
            .combinedClickable(source, null, onLongClick = onLongClick, onClick = onClick)
            .padding(end = RowEdge, top = 15.dp, bottom = 15.dp),
    ) {
        Box(Modifier.size(RowEdge, 22.dp).drawBehind { drawCircle(colors.primary, 3.5.dp.toPx() * dot.value) })
        Column(Modifier.weight(1f), Arrangement.spacedBy(5.dp)) {
            Text(
                title, color = if (unread) colors.onSurface else colors.onSurface.copy(alpha = 0.72f), fontSize = 16.sp, lineHeight = 22.sp,
                fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Normal, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Text(note, color = colors.onSurfaceVariantSummary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private val RowEdge = 20.dp
