package com.xjtu.toolbox.notification

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import io.github.dzhz.ui.theme.DzhzTheme
import io.github.dzhz.ui.controls.Icon
import io.github.dzhz.ui.controls.Text
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.notice.l10n.NoticeStrings
import com.xjtu.toolbox.notice.l10n.localizedName
import com.xjtu.toolbox.ui.l10n.CommonStrings
import io.github.dzhz.ui.controls.AppIconButton
import io.github.dzhz.ui.controls.PillButton
import io.github.xjtudzhz.pinyin.matchesSearch
import io.github.dzhz.ui.platform.BackHandler
import io.github.dzhz.ui.fields.SearchField
import io.github.dzhz.ui.controls.AppCheckRow
import io.github.dzhz.ui.controls.AppOptionGroup
import io.github.dzhz.ui.fields.TextField
import io.github.dzhz.ui.controls.TextLink
import io.github.dzhz.ui.lists.ArrowPreference
import io.github.dzhz.ui.lists.ExpandRow
import io.github.dzhz.ui.overlay.RoundSheet

/** 来源面板里的两页：勾选来源、编辑通知规则。 */
internal enum class NoticeSheetPage { SOURCES, RULES }

/** 来源面板打开一次的状态，每次打开新建一个。[entry] 是打开时先看的那一页。 */
internal class NoticeSheetState(val entry: NoticeSheetPage, sources: Set<NotificationSource>) {
    var page by mutableStateOf(entry)
    var selected by mutableStateOf(sources)
    var query by mutableStateOf("")
    var expanded by mutableStateOf(emptySet<SourceCategory>())
}

/**
 * 通知页的来源面板：选哪些来源，以及这些来源的通知规则。两页在同一张面板里换，不叠第二层。
 *
 * 来源先选在面板内，点「查看」才生效；规则点「保存」就生效。从来源页进规则页，返回和保存都回到来源页，
 * 已勾选的还在；直接打开规则页的，返回和保存都关掉面板。往下拖或点面板外面一律整张关掉，没确认的不保留。
 *
 * @param state 给了就打开，null 是收起
 */
@Composable
internal fun NoticeSourceSheet(
    state: NoticeSheetState?,
    rules: Map<NotificationSource, NoticeRule>,
    onDismiss: () -> Unit,
    onConfirm: (Set<NotificationSource>) -> Unit,
    onSaveRules: (Map<NotificationSource, NoticeRule>) -> Unit,
) {
    val strings = NoticeStrings.current
    RoundSheet(
        state,
        onDismiss,
        title = {
            when (it.page) {
                NoticeSheetPage.SOURCES -> strings.sourceSheetTitle
                NoticeSheetPage.RULES -> strings.ruleSheetTitle
            }
        },
        halfFirst = false,
    ) { sheet ->
        val nested = sheet.entry == NoticeSheetPage.SOURCES
        val backToSources = { sheet.page = NoticeSheetPage.SOURCES }
        // 写在面板内容里、进了规则页才登记：比面板自己的返回处理晚，所以先轮到它
        if (state != null && nested && sheet.page == NoticeSheetPage.RULES) BackHandler(onBack = backToSources)
        key(sheet) {
            AnimatedContent(sheet.page, transitionSpec = { fadeIn(tween(180, 60)) togetherWith fadeOut(tween(90)) }) { page ->
                when (page) {
                    NoticeSheetPage.SOURCES -> NoticeSourcePage(
                        sheet = sheet,
                        rulesActive = sheet.selected.any { it in rules },
                        onConfirm = { onConfirm(sheet.selected) },
                    )
                    NoticeSheetPage.RULES -> NoticeRulePage(
                        sources = sheet.selected,
                        rules = rules,
                        onBack = backToSources.takeIf { nested },
                        onSave = {
                            onSaveRules(it)
                            if (nested) backToSources() else onDismiss()
                        },
                    )
                }
            }
        }
    }
}

/** 四类来源默认收起，点开再勾；搜索时不分类，直接列出匹配的。 */
@Composable
private fun NoticeSourcePage(sheet: NoticeSheetState, rulesActive: Boolean, onConfirm: () -> Unit) {
    val strings = NoticeStrings.current
    val colors = DzhzTheme.colors
    val selected = sheet.selected
    val row: @Composable (NotificationSource) -> Unit = { item ->
        AppCheckRow(item.localizedName(strings), item in selected) { sheet.selected = if (item in selected) selected - item else selected + item }
    }
    Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
        SearchField(query = sheet.query, onQueryChange = { sheet.query = it }, label = strings.sourceSearchLabel, modifier = Modifier.padding(top = 2.dp))
        // 定高：展开一类或搜索时，弹窗不跟着跳
        Column(Modifier.fillMaxWidth().height(380.dp).verticalScroll(rememberScrollState()).padding(top = 12.dp)) {
            val keyword = sheet.query.trim()
            if (keyword.isNotEmpty()) {
                val matching = NotificationSource.entries.filter { it.displayName.matchesSearch(keyword) || it.localizedName(strings).matchesSearch(keyword) }
                if (matching.isEmpty()) Text(strings.sourceNoMatch, modifier = Modifier.padding(20.dp), color = colors.muted)
                else AppOptionGroup { matching.forEach { row(it) } }
            } else {
                AppOptionGroup {
                    SourceCategory.entries.forEach { category ->
                        val items = NotificationSource.byCategory(category)
                        val picked = items.count { it in selected }
                        val open = category in sheet.expanded
                        ExpandRow(
                            title = category.localizedName(strings),
                            expanded = open,
                            onToggle = { sheet.expanded = if (open) sheet.expanded - category else sheet.expanded + category },
                            trailing = {
                                if (open) {
                                    val allOn = picked == items.size
                                    TextLink(if (allOn) strings.actionClearAll else strings.actionSelectAll, { sheet.selected = if (allOn) selected - items.toSet() else selected + items })
                                } else {
                                    Text(
                                        if (picked == 0) strings.sourceCategoryTotal(items.size) else strings.sourceCategorySelected(picked, items.size),
                                        style = DzhzTheme.type.note,
                                        color = colors.muted,
                                    )
                                }
                            },
                        ) { items.forEach { row(it) } }
                    }
                }
                Spacer(Modifier.height(12.dp))
                AppOptionGroup {
                    ArrowPreference(
                        title = strings.ruleSheetTitle,
                        onClick = { sheet.page = NoticeSheetPage.RULES },
                        summary = if (rulesActive) strings.ruleStatusActive else null,
                        enabled = selected.isNotEmpty(),
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        PillButton(
            text = if (selected.isEmpty()) strings.sourcePickAtLeastOne else strings.sourceConfirmCount(selected.size),
            onClick = onConfirm,
            enabled = selected.isNotEmpty(),
            primary = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))
    }
}

/** 只编辑 [sources] 的规则，没选的来源规则原样保留。点保存才生效。[onBack] 为 null 时不画返回按钮。 */
@Composable
private fun NoticeRulePage(
    sources: Set<NotificationSource>,
    rules: Map<NotificationSource, NoticeRule>,
    onBack: (() -> Unit)?,
    onSave: (Map<NotificationSource, NoticeRule>) -> Unit,
) {
    val strings = NoticeStrings.current
    val common = CommonStrings.current
    var draft by remember { mutableStateOf(rules) }
    val colors = DzhzTheme.colors
    Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) {
                AppIconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = common.back) }
                Spacer(Modifier.width(4.dp))
            }
            Text(
                strings.ruleSheetDesc,
                style = DzhzTheme.type.note,
                color = colors.muted,
                modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
            )
        }
        Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
            sources.sorted().forEach { source ->
                val rule = draft[source] ?: NoticeRule()
                fun update(new: NoticeRule) { draft = draft + (source to new) }
                Row(
                    Modifier.fillMaxWidth().padding(start = 4.dp, top = 16.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(source.localizedName(strings), style = DzhzTheme.type.small, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    if (!rule.isEmpty) TextLink(text = strings.actionClearAll, onClick = { update(NoticeRule()) })
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextField(
                        value = rule.only,
                        onValueChange = { update(rule.copy(only = it)) },
                        label = strings.ruleOnlyLabel,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextField(
                        value = rule.block,
                        onValueChange = { update(rule.copy(block = it)) },
                        label = strings.ruleBlockLabel,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        PillButton(
            text = common.save,
            onClick = { onSave(draft) },
            primary = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))
    }
}
