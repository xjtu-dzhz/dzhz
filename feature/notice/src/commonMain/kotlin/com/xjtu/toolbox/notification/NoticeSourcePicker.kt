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
import androidx.compose.foundation.ScrollState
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
internal class NoticeSheetState(val entry: NoticeSheetPage, sources: Set<NotificationSource>, rules: Map<NotificationSource, NoticeRule>) {
    var page by mutableStateOf(entry)
        private set
    var selected by mutableStateOf(sources)
    var query by mutableStateOf("")
    var expanded by mutableStateOf(emptySet<SourceCategory>())
    /** 来源页滚到哪了，从规则页回来还在原处。 */
    val sourceScroll = ScrollState(0)
    /** 正在编辑、还没保存的规则。每次进规则页都从已保存的开始。 */
    var ruleDraft by mutableStateOf(rules)

    fun openRules(rules: Map<NotificationSource, NoticeRule>) {
        ruleDraft = rules
        page = NoticeSheetPage.RULES
    }

    fun backToSources() {
        page = NoticeSheetPage.SOURCES
    }

    fun toggle(source: NotificationSource) {
        selected = if (source in selected) selected - source else selected + source
    }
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
        // 写在面板内容里、进了规则页才登记：比面板自己的返回处理晚，所以先轮到它
        if (state != null && nested && sheet.page == NoticeSheetPage.RULES) BackHandler(onBack = sheet::backToSources)
        key(sheet) {
            AnimatedContent(sheet.page, transitionSpec = { fadeIn(tween(180, 60)) togetherWith fadeOut(tween(90)) }) { page ->
                when (page) {
                    NoticeSheetPage.SOURCES -> NoticeSourcePage(
                        sheet = sheet,
                        rules = rules,
                        onConfirm = { onConfirm(sheet.selected) },
                    )
                    NoticeSheetPage.RULES -> NoticeRulePage(
                        sheet = sheet,
                        onBack = sheet::backToSources.takeIf { nested },
                        onSave = {
                            onSaveRules(sheet.ruleDraft)
                            if (nested) sheet.backToSources() else onDismiss()
                        },
                    )
                }
            }
        }
    }
}

/** 四类来源默认收起，点开再勾；搜索时不分类，直接列出匹配的。 */
@Composable
private fun NoticeSourcePage(sheet: NoticeSheetState, rules: Map<NotificationSource, NoticeRule>, onConfirm: () -> Unit) {
    val strings = NoticeStrings.current
    val selected = sheet.selected
    Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
        SearchField(query = sheet.query, onQueryChange = { sheet.query = it }, label = strings.sourceSearchLabel, modifier = Modifier.padding(top = 2.dp))
        // 定高：展开一类或搜索时，弹窗不跟着跳
        Column(Modifier.fillMaxWidth().height(380.dp).verticalScroll(sheet.sourceScroll).padding(top = 12.dp)) {
            val keyword = sheet.query.trim()
            if (keyword.isNotEmpty()) {
                NoticeSourceMatches(sheet, keyword)
            } else {
                AppOptionGroup { SourceCategory.entries.forEach { NoticeSourceCategory(sheet, it) } }
                Spacer(Modifier.height(12.dp))
                AppOptionGroup {
                    ArrowPreference(
                        title = strings.ruleSheetTitle,
                        onClick = { sheet.openRules(rules) },
                        summary = if (selected.any { it in rules }) strings.ruleStatusActive else null,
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

/** 搜索结果，不分类。 */
@Composable
private fun NoticeSourceMatches(sheet: NoticeSheetState, keyword: String) {
    val strings = NoticeStrings.current
    val matching = NotificationSource.entries.filter { it.displayName.matchesSearch(keyword) || it.localizedName(strings).matchesSearch(keyword) }
    if (matching.isEmpty()) Text(strings.sourceNoMatch, modifier = Modifier.padding(20.dp), color = DzhzTheme.colors.muted)
    else AppOptionGroup { matching.forEach { NoticeSourceRow(sheet, it) } }
}

/** 一类来源：收起时右边写选了几个，展开后换成「全选 / 清空」。 */
@Composable
private fun NoticeSourceCategory(sheet: NoticeSheetState, category: SourceCategory) {
    val strings = NoticeStrings.current
    val items = NotificationSource.byCategory(category)
    val picked = items.count { it in sheet.selected }
    val open = category in sheet.expanded
    ExpandRow(
        title = category.localizedName(strings),
        expanded = open,
        onToggle = { sheet.expanded = if (open) sheet.expanded - category else sheet.expanded + category },
        trailing = {
            if (open) {
                val allOn = picked == items.size
                TextLink(
                    if (allOn) strings.actionClearAll else strings.actionSelectAll,
                    { sheet.selected = if (allOn) sheet.selected - items.toSet() else sheet.selected + items },
                )
            } else {
                Text(
                    if (picked == 0) strings.sourceCategoryTotal(items.size) else strings.sourceCategorySelected(picked, items.size),
                    style = DzhzTheme.type.note,
                    color = DzhzTheme.colors.muted,
                )
            }
        },
    ) { items.forEach { NoticeSourceRow(sheet, it) } }
}

@Composable
private fun NoticeSourceRow(sheet: NoticeSheetState, source: NotificationSource) =
    AppCheckRow(source.localizedName(NoticeStrings.current), source in sheet.selected) { sheet.toggle(source) }

/** 只编辑已勾选来源的规则，没选的来源规则原样保留。点保存才生效。[onBack] 为 null 时不画返回按钮。 */
@Composable
private fun NoticeRulePage(sheet: NoticeSheetState, onBack: (() -> Unit)?, onSave: () -> Unit) {
    val strings = NoticeStrings.current
    val common = CommonStrings.current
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
            sheet.selected.sorted().forEach { source ->
                val rule = sheet.ruleDraft[source] ?: NoticeRule()
                fun update(new: NoticeRule) { sheet.ruleDraft = sheet.ruleDraft + (source to new) }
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
            onClick = onSave,
            primary = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))
    }
}
