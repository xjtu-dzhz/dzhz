package com.xjtu.toolbox.community

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.xjtu.toolbox.ui.components.TextLink
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

// GitHub 的公开分类接口不返回所属分区，按仓库网页端的分类 slug 对照。
internal enum class DiscussionSection(val title: String, val categorySlugs: List<String> = emptyList()) {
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

@Composable
internal fun DiscussionSectionSidebar(
    sections: Set<DiscussionSection>,
    selected: DiscussionSection?,
    categoriesError: Boolean,
    onSelect: (DiscussionSection?) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()).padding(8.dp).selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        DiscussionSectionRow("全部讨论", sectionIcon(null), selected == null) { onSelect(null) }
        for (section in sections) {
            DiscussionSectionRow(section.title, sectionIcon(section), selected == section) { onSelect(section) }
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

private fun sectionIcon(section: DiscussionSection?): ImageVector = when (section) {
    null -> Icons.Outlined.Forum
    DiscussionSection.CHAT -> Icons.Outlined.ChatBubbleOutline
    DiscussionSection.ANNOUNCEMENTS -> Icons.Outlined.Campaign
    DiscussionSection.FEEDBACK -> Icons.Outlined.Lightbulb
    DiscussionSection.DEVELOPMENT -> Icons.Outlined.Code
    DiscussionSection.PLUGINS -> Icons.Outlined.Extension
    DiscussionSection.OTHER -> Icons.Outlined.MoreHoriz
}

@Composable
private fun DiscussionSectionRow(title: String, icon: ImageVector, selected: Boolean, onClick: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) colors.primary.copy(alpha = 0.14f) else Color.Transparent)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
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

@Composable
internal fun DiscussionSectionDrawer(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.24f))) {
            Box(Modifier.matchParentSize().clearAndSetSemantics {}.clickable(onClick = onDismiss))
            Column(
                Modifier.align(Alignment.CenterStart).widthIn(max = 280.dp)
                    .fillMaxWidth().fillMaxHeight().clip(RoundedCornerShape(topEnd = 20.dp, bottomEnd = 20.dp))
                    .background(MiuixTheme.colorScheme.surface.copy(alpha = 1f)).systemBarsPadding(),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("社区分区", style = MiuixTheme.textStyles.title3, color = MiuixTheme.colorScheme.onSurface)
                    CommunityBarAction(Icons.Default.Close, "关闭分区侧栏", onClick = onDismiss)
                }
                content()
            }
        }
    }
}
