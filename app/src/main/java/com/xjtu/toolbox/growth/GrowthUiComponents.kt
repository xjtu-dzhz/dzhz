package com.xjtu.toolbox.growth

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.ui.components.*
import com.xjtu.toolbox.ui.glass.*
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical

/**
 * 画在页面里的弹窗：不另开系统窗口，主窗口不会失焦，页面里的输入框也就不会跟着重绘闪一下。
 * 返回键先关弹窗。
 */
@Composable
internal fun GrowthDialog(show: Boolean, title: String, onDismissRequest: () -> Unit, content: @Composable () -> Unit) {
    BackHandler(show, onDismissRequest)
    OverlayDialog(show = show, title = title, onDismissRequest = onDismissRequest) {
        GrowthDialogContent(onDismissRequest, content)
    }
}

/** 选项选择用的底部面板，内容可滚动；返回键先关面板。 */
@Composable
internal fun GrowthOptionSheet(title: String, onDismissRequest: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = onDismissRequest)
    OverlayBottomSheet(show = true, title = title, onDismissRequest = onDismissRequest) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().heightIn(max = 560.dp).verticalScroll(rememberScrollState()).padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

/**
 * 成长子页骨架：玻璃顶栏 + 列表，滚动交给顶栏折叠大标题。
 * [onRefresh] 非空时可下拉刷新；表单页有未保存的草稿，传 null。
 */
@Composable
internal fun GrowthListPage(
    title: String,
    onBack: () -> Unit,
    refreshing: Boolean = false,
    onRefresh: (() -> Unit)? = null,
    state: LazyListState = rememberLazyListState(),
    actions: @Composable RowScope.() -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    overlay: @Composable () -> Unit = {},
    content: LazyListScope.() -> Unit,
) {
    val glass = rememberPageGlass(); val scroll = rememberCouiTopAppBarScrollBehavior()
    ReportScrollPosition(state, scroll)
    AppPageScaffold(topBar = { GlassTopAppBar(title, glass, scroll, onBack, actions = actions) }, bottomBar = bottomBar) { padding ->
        val top = padding.glassTop(glass)
        val frame = Modifier.fillMaxSize().padding(padding.withoutTop(glass)).glassSource(glass)
        val list = @Composable { modifier: Modifier ->
            LazyColumn(modifier.fillMaxSize().overScrollVertical(), state = state, contentPadding = PaddingValues(16.dp, top + 12.dp, 16.dp, 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
        }
        if (onRefresh != null) AppPullToRefresh(refreshing, onRefresh, frame, scroll, top) { list(Modifier) }
        else list(frame.nestedScroll(scroll.nestedScrollConnection))
        overlay()
    }
}

internal data class GrowthStep(val title: String, val time: String = "", val detail: String = "")

/** 审批流程时间线：一步一行，左侧圆点和竖线串起来。 */
@Composable
internal fun GrowthTimeline(steps: List<GrowthStep>) {
    val accent = MiuixTheme.colorScheme.primary; val line = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = .25f)
    Column(Modifier.fillMaxWidth().padding(16.dp)) {
        steps.forEachIndexed { index, step ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.padding(top = 5.dp).size(10.dp).clip(RoundedCornerShape(5.dp)).background(if (index == steps.lastIndex) accent else line))
                    if (index < steps.lastIndex) Box(Modifier.width(2.dp).weight(1f).background(line))
                }
                Column(Modifier.weight(1f).padding(bottom = if (index < steps.lastIndex) 14.dp else 0.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(step.title, Modifier.weight(1f), style = MiuixTheme.textStyles.body2, fontWeight = FontWeight.Medium)
                        if (step.time.isNotBlank()) Text(step.time, style = MiuixTheme.textStyles.footnote2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                    if (step.detail.isNotBlank()) Text(step.detail, style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
            }
        }
    }
}

internal enum class GrowthFieldSize { SHORT, INLINE, BLOCK }

/** 短值进网格，中等长度名值同行，长文本或多行独占上下两行。 */
internal fun growthFieldSize(label: String, value: String): GrowthFieldSize = when {
    '\n' in value || value.length > 24 -> GrowthFieldSize.BLOCK
    label.length <= 6 && value.length <= 12 -> GrowthFieldSize.SHORT
    label.length + value.length <= 26 -> GrowthFieldSize.INLINE
    else -> GrowthFieldSize.BLOCK
}

/** 保持原顺序，把相邻的短字段并成一段，供网格排布。 */
internal fun growthFieldRuns(fields: List<Pair<String, String>>): List<List<Pair<String, String>>> {
    val runs = mutableListOf<MutableList<Pair<String, String>>>()
    var shortRun = false
    fields.forEach { field ->
        val short = growthFieldSize(field.first, field.second) == GrowthFieldSize.SHORT
        if (short && shortRun) runs.last() += field else runs += mutableListOf(field)
        shortRun = short
    }
    return runs
}

/**
 * 只读字段的紧凑排布，替代逐行平铺：学号、性别这类短值两列（宽屏三四列）成网格，
 * 中等长度名值同行，地址、意见等长文本单独上下两行。
 */
@Composable
internal fun GrowthFields(fields: List<Pair<String, String>>, modifier: Modifier = Modifier) {
    if (fields.isEmpty()) return
    val runs = remember(fields) { growthFieldRuns(fields) }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val columns = (maxWidth / 150.dp).toInt().coerceIn(2, 4)
        Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
            runs.forEach { run ->
                val (label, value) = run.first()
                when {
                    run.size > 1 || growthFieldSize(label, value) == GrowthFieldSize.SHORT -> run.chunked(columns).forEach { row ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            row.forEach { (l, v) ->
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(l, style = MiuixTheme.textStyles.footnote2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                                    Text(v.ifBlank { "—" }, style = MiuixTheme.textStyles.body2)
                                }
                            }
                            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                    growthFieldSize(label, value) == GrowthFieldSize.INLINE ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            Text(label, style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                            Text(value.ifBlank { "—" }, Modifier.weight(1f), style = MiuixTheme.textStyles.body2, textAlign = TextAlign.End)
                        }
                    else -> Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(label, style = MiuixTheme.textStyles.footnote2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                        Text(value, style = MiuixTheme.textStyles.body2)
                    }
                }
            }
        }
    }
}

@Composable
internal fun GrowthDialogContent(onDismissRequest: () -> Unit, content: @Composable () -> Unit) {
    // Establish a finite height even inside an unbounded parent; otherwise Column's weighted
    // scroll area can collapse to zero and leave only the close button visible.
    Column(Modifier.fillMaxWidth().heightIn(max = 440.dp)) {
        Column(Modifier.weight(1f, fill = false).heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
        TextButton("关闭", onDismissRequest, modifier = Modifier.fillMaxWidth().padding(top = 12.dp))
    }
}

@Composable
internal fun GrowthChoiceRow(title: String, onClick: () -> Unit, enabled: Boolean = true, summary: String = "", attachment: Boolean = false) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MiuixTheme.colorScheme.surface)
        .clickable(enabled = enabled, onClick = onClick).padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (attachment) GrowthIcon(Icons.Outlined.AttachFile)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MiuixTheme.textStyles.body2)
            if (summary.isNotBlank()) Text(summary, style = MiuixTheme.textStyles.footnote2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
        Icon(Icons.Outlined.ChevronRight, null, Modifier.size(20.dp), tint = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    }
}

@Composable
internal fun GrowthAttachmentList(files: List<GrowthAttachment>, onOpen: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (files.isEmpty()) Text("没有可查看的附件", style = MiuixTheme.textStyles.body2)
        files.distinctBy { it.url }.forEach { file -> GrowthChoiceRow(file.name, { onOpen(file.url) }, summary = "打开附件", attachment = true) }
    }
}

@Composable
internal fun GrowthEmptyState(title: String, subtitle: String = "", modifier: Modifier = Modifier, icon: ImageVector = Icons.Outlined.Inbox) {
    Box(modifier) { GrowthStatus(title, subtitle, icon = icon) }
}

/** Shared card and row spacing follows the app's existing service and settings pages. */
@Composable
internal fun GrowthCard(content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)), cornerRadius = 24.dp, colors = CardDefaults.defaultColors(color = AppCardColor)) {
        Column(Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
internal fun GrowthSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, Modifier.padding(horizontal = 16.dp), style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontWeight = FontWeight.Medium)
        GrowthCard(content)
    }
}

@Composable
internal fun GrowthIcon(icon: ImageVector) {
    val accent = MiuixTheme.colorScheme.primary
    Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(accent.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(22.dp), tint = accent)
    }
}

@Composable
internal fun GrowthStatus(title: String, message: String, warning: Boolean = false, icon: ImageVector = Icons.Outlined.Info) {
    GrowthCard {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
            GrowthIcon(icon)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MiuixTheme.textStyles.body1, fontWeight = FontWeight.SemiBold,
                    color = if (warning) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurface)
                if (message.isNotBlank()) Text(message, style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
        }
    }
}

@Composable
internal fun GrowthReadRow(label: String, value: String) {
    // Long addresses, reasons and school-supplied captions must remain readable in full.
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(label, style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        Text(value.ifBlank { "未填写" }, style = MiuixTheme.textStyles.body2)
    }
}

@Composable
internal fun GrowthActionGroup(content: @Composable ColumnScope.() -> Unit) {
    GrowthCard { Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content) }
}

@Composable
internal fun GrowthErrorCard(message: String, onRetry: () -> Unit) {
    GrowthActionGroup {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            GrowthIcon(Icons.Outlined.Info)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("暂时未能加载", style = MiuixTheme.textStyles.body1, fontWeight = FontWeight.SemiBold)
                Text(message, style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
        }
        TextButton(text = "重新加载", onClick = onRetry, modifier = Modifier.align(Alignment.End), colors = appTonalTextButtonColors())
    }
}

@Composable
internal fun GrowthHelpStep(number: String, title: String, message: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(28.dp).clip(RoundedCornerShape(9.dp)).background(MiuixTheme.colorScheme.primary.copy(alpha = .1f)), contentAlignment = Alignment.Center) {
            Text(number, style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.primary)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MiuixTheme.textStyles.body1, fontWeight = FontWeight.SemiBold)
            Text(message, style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
    }
}
