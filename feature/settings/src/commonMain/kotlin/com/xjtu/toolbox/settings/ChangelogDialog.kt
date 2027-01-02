package com.xjtu.toolbox.settings

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xjtu.toolbox.settings.l10n.SettingsStrings
import io.github.dzhz.ui.controls.IconTile
import io.github.dzhz.ui.controls.PillButton
import io.github.dzhz.ui.controls.Text
import io.github.dzhz.ui.lists.ExpandItem
import io.github.dzhz.ui.lists.ExpandList
import io.github.dzhz.ui.overlay.RoundSheet
import io.github.dzhz.ui.surface.AppInsetColor
import io.github.dzhz.ui.surface.SolidCard
import io.github.dzhz.ui.theme.Corners
import io.github.dzhz.ui.theme.DzhzTheme
import io.github.dzhz.ui.theme.TextSizes
import io.github.dzhz.ui.theme.strong

/**
 * 更新后的弹窗，[entries] 最新在前：最新一版直接显示重点，它的各组和较早的版本折叠。
 * 关掉后先演完滑出才调 [onDismiss]。
 */
@Composable
fun ChangelogDialog(entries: List<ParsedChangelogVersion>, show: Boolean, onDismiss: () -> Unit) {
    if (entries.isEmpty()) return
    // 关掉时先演完滑出、再交给调用方（调用方一收到就把这一层移出组合，来不及演）
    var closing by remember { mutableStateOf(false) }
    val newest = entries.first()
    // 返回键、跟手返回、下拉、点外部都走 closing。不设表头：版本号只在题记下的落款里出现一次
    UpdateSheet(
        show = show && !closing,
        onDismissRequest = { closing = true },
        onClosed = onDismiss,
        actions = {
            PillButton(
                text = SettingsStrings.current.changelogGotIt,
                onClick = { closing = true },
                modifier = Modifier.fillMaxWidth(),
                primary = true,
            )
        },
    ) {
        // 卷首：最新那一版的 🪶 引言单独放大，像一本书的题记
        ChangelogEpigraph(
            quote = newest.quote,
            caption = buildString {
                append(SettingsStrings.current.changelogDialogTitle(newest.version))
                if (entries.size > 1) append(SettingsStrings.current.changelogVersionCount(entries.size.toString()))
            },
        )
        newest.notes.forEach { (emoji, text) -> ChangelogLine(emoji, text) }
        if (newest.issues.isNotEmpty()) ChangelogIssues(newest.issues)
        if (newest.groups.isNotEmpty()) {
            ChangelogSection(SettingsStrings.current.changelogAllChanges)
            ChangelogGroups(newest.groups) { emoji, text -> ChangelogLine(emoji, text) }
        }
        if (entries.size > 1) {
            ChangelogSection(SettingsStrings.current.changelogEarlierVersions)
            EarlierVersions(entries.drop(1))
        }
    }
}

/**
 * 更新弹窗的外壳：说明自己滚动，[actions] 固定在底部，说明再长也不用滑到底才能点。
 * 画在主窗口根部的同窗口覆盖层里，不靠 Scaffold、不另开窗口；导航条避让由弹层自己做。
 */
@Composable
fun UpdateSheet(
    show: Boolean,
    onDismissRequest: () -> Unit,
    onClosed: () -> Unit,
    title: String? = null,
    actions: @Composable ColumnScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) = RoundSheet(show = show, onDismissRequest = onDismissRequest, title = title, halfFirst = false, onClosed = onClosed) {
    Column(Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState()), content = content)
        Spacer(Modifier.height(16.dp))
        actions()
    }
}

@Composable
private fun ChangelogSection(title: String) =
    Text(title, Modifier.padding(top = 18.dp, bottom = 10.dp), style = DzhzTheme.type.small.strong, color = DzhzTheme.colors.ink)

/** 一次跨了几版时，较早的每版收成一行，引言作摘要，点开看那一版的重点（没有分组的就是全部）。 */
@Composable
private fun EarlierVersions(entries: List<ParsedChangelogVersion>) {
    var opened by remember { mutableStateOf(emptySet<Int>()) }
    ExpandList(
        items = entries.map { changelog ->
            ExpandItem("v${changelog.version}", summary = changelog.quote, trailing = { ChangelogCount(changelog.notes.size) }) {
                Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 10.dp)) {
                    changelog.notes.forEach { (emoji, text) -> ChangelogLine(emoji, text) }
                    if (changelog.issues.isNotEmpty()) ChangelogIssues(changelog.issues)
                }
            }
        },
        opened = opened,
        onToggle = { opened = if (it in opened) opened - it else opened + it },
    )
}

/** 每版第一条 🪶 是题记（一句引言），不算改动条目。 */
private const val QUOTE_MARK = "🪶"

private val ParsedChangelogVersion.quote: String? get() = items.firstOrNull { it.first == QUOTE_MARK }?.second

private val ParsedChangelogVersion.notes: List<Pair<String, String>> get() = items.filterNot { it.first == QUOTE_MARK }

/** 两句的引言在逗号处断成两行，像诗；断不匀（一边过长）就让它自然换行。 */
private fun verse(quote: String): String {
    val cut = quote.indexOfFirst { it == '，' || it == '；' }
    if (cut <= 0 || cut == quote.lastIndex) return quote
    val head = quote.substring(0, cut + 1)
    val tail = quote.substring(cut + 1)
    return if (head.length <= 14 && tail.length <= 14) "$head\n$tail" else quote
}

/** 卷首题记：大号衬线字、居中，进场时缓缓浮起。 */
@Composable
private fun ChangelogEpigraph(quote: String?, caption: String) {
    val cs = DzhzTheme.colors
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val alpha by animateFloatAsState(if (shown) 1f else 0f, tween(900), label = "epigraph-alpha")
    val rise by animateFloatAsState(if (shown) 0f else 14f, tween(900), label = "epigraph-rise")
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 24.dp)
            .graphicsLayer {
                this.alpha = alpha
                translationY = rise * density
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (quote != null) {
            Text(
                "“",
                fontFamily = FontFamily.Serif,
                fontSize = 54.sp,
                lineHeight = 54.sp,
                color = cs.accent.copy(alpha = 0.32f),
                modifier = Modifier.height(34.dp),
            )
            Text(
                verse(quote),
                fontFamily = FontFamily.Serif,
                fontSize = 21.sp,
                lineHeight = 36.sp,
                letterSpacing = 2.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                color = cs.ink,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            Spacer(Modifier.height(18.dp))
        }
        Spacer(Modifier.height(10.dp))
        Text(
            caption,
            style = DzhzTheme.type.note,
            letterSpacing = 1.sp,
            color = cs.muted,
        )
    }
}

/** 一条改动：emoji 落在浅色圆底里，正文留足行距。 */
@Composable
private fun ChangelogLine(emoji: String, text: String) {
    val cs = DzhzTheme.colors
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
        IconTile(cs.accent, size = 32.dp) {
            Text(emoji, fontSize = TextSizes.Small)
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text,
            style = DzhzTheme.type.small,
            lineHeight = 22.sp,
            color = cs.ink,
            modifier = Modifier.weight(1f).padding(top = 5.dp),
        )
    }
}

/** 已知问题：浅红底的一小块，与改动条目分开。 */
@Composable
private fun ChangelogIssues(issues: List<String>) {
    val cs = DzhzTheme.colors
    SolidCard(Modifier.fillMaxWidth().padding(top = 10.dp), color = AppInsetColor, corner = Corners.Block, padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)) {
        Text(SettingsStrings.current.changelogKnownIssues, style = DzhzTheme.type.note, fontWeight = FontWeight.Bold, color = cs.danger)
        issues.forEach { issue ->
            Row(Modifier.padding(top = 6.dp)) {
                Text("·", style = DzhzTheme.type.small, color = cs.danger)
                Spacer(Modifier.width(8.dp))
                Text(issue, style = DzhzTheme.type.small, lineHeight = 21.sp, color = cs.muted)
            }
        }
    }
}
