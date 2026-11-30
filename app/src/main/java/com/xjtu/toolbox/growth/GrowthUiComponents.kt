package com.xjtu.toolbox.growth

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.ui.components.*
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog

/** Uses the same window host and bounded scrolling as notification message details. */
@Composable
internal fun GrowthDialog(show: Boolean, title: String, onDismissRequest: () -> Unit, content: @Composable () -> Unit) {
    WindowDialog(show = show, title = title, onDismissRequest = onDismissRequest) {
        GrowthDialogContent(onDismissRequest, content)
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
