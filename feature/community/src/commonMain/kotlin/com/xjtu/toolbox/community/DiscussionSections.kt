package com.xjtu.toolbox.community

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.ui.components.TextLink
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

// GitHub 的公开分类接口不返回所属分区，按仓库网页端的分类 slug 对照。
enum class DiscussionSection(val title: String, val categorySlugs: List<String> = emptyList()) {
    CHAT("闲聊", listOf("校园闲聊")),
    ANNOUNCEMENTS("公告与自动管理", listOf("用户反馈", "通知公告")),
    FEEDBACK("建议与反馈", listOf("功能建议", "求助与反馈")),
    DEVELOPMENT("开发与维护", listOf("加入我们", "开发讨论")),
    PLUGINS("插件分享", listOf("插件公告", "插件开发与发布", "插件请求")),
    OTHER("其他分类"),
}

internal fun discussionSections(categories: List<GithubDiscussionCategory>): Map<DiscussionSection, List<GithubDiscussionCategory>> {
    val knownSlugs = DiscussionSection.entries.flatMap { it.categorySlugs }.toSet()
    val orderedCategories = categories.distinctBy { it.id }
    val bySlug = orderedCategories.groupBy { category ->
        category.slug.takeIf { it in knownSlugs } ?: category.name
    }
    return buildMap {
        for (section in DiscussionSection.entries) {
            val matches = if (section == DiscussionSection.OTHER) {
                orderedCategories.filter { it.slug !in knownSlugs && it.name !in knownSlugs }
            } else {
                section.categorySlugs.flatMap { bySlug[it].orEmpty() }
            }
            if (matches.isNotEmpty()) put(section, matches)
        }
    }
}

internal fun DiscussionsUiState.withSections(sections: Set<DiscussionSection>): DiscussionsUiState {
    val bySection = discussionSections(categories)
    val available = sections.intersect(bySection.keys)
    if (available == selectedSections) return this
    return copy(
        selectedSections = available,
        filter = available.singleOrNull()?.let { section ->
            bySection.getValue(section).first().id
        },
    )
}

internal fun DiscussionsUiState.withCategory(id: String?): DiscussionsUiState {
    if (id == null) return if (selectedSections.size > 1) copy(filter = null) else withSections(emptySet())
    val section = discussionSections(categories).entries.firstOrNull { (_, categories) ->
        categories.any { it.id == id }
    }?.key ?: return this
    return when {
        section in selectedSections -> copy(filter = id)
        selectedSections.isEmpty() -> copy(selectedSections = setOf(section), filter = id)
        else -> this
    }
}

@Composable
internal fun DiscussionSectionSidebar(
    sections: Set<DiscussionSection>,
    selected: Set<DiscussionSection>,
    pending: Set<DiscussionSection>,
    categoriesError: Boolean,
    onClear: () -> Unit,
    onToggle: (DiscussionSection) -> Unit,
    onApply: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        DiscussionSectionRow("全部讨论", sectionIcon(null), pending.isEmpty(), toggle = false, onClick = onClear)
        for (section in sections) {
            DiscussionSectionRow(section.title, sectionIcon(section), section in pending, toggle = true) { onToggle(section) }
        }
        if (pending != selected) {
            TextLink(text = "完成", onClick = onApply, modifier = Modifier.align(Alignment.End))
        }
        if (categoriesError) {
            TextLink(
                text = "分类加载失败，点此重试",
                onClick = onRetry,
                modifier = Modifier.padding(12.dp),
            )
        }
    }
}

internal fun sectionIcon(section: DiscussionSection?): ImageVector = when (section) {
    null -> Icons.Outlined.Forum
    DiscussionSection.CHAT -> Icons.Outlined.ChatBubbleOutline
    DiscussionSection.ANNOUNCEMENTS -> Icons.Outlined.Campaign
    DiscussionSection.FEEDBACK -> Icons.Outlined.Lightbulb
    DiscussionSection.DEVELOPMENT -> Icons.Outlined.Code
    DiscussionSection.PLUGINS -> Icons.Outlined.Extension
    DiscussionSection.OTHER -> Icons.Outlined.MoreHoriz
}

@Composable
private fun DiscussionSectionRow(
    title: String,
    icon: ImageVector,
    selected: Boolean,
    toggle: Boolean,
    onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val interaction = if (toggle) {
        Modifier.toggleable(value = selected, role = Role.Checkbox, onValueChange = { onClick() })
    } else {
        Modifier.selectable(selected = selected, role = Role.Tab, onClick = onClick)
    }
    Row(
        modifier = Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) colors.primary.copy(alpha = 0.14f) else Color.Transparent)
            .then(interaction)
            .heightIn(min = 48.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) colors.primary else colors.onSurfaceVariantSummary,
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = title,
            color = colors.onSurface,
            style = MiuixTheme.textStyles.body2,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}
