package com.xjtu.toolbox.mail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.mail.l10n.MailStrings
import com.xjtu.toolbox.ui.components.SearchFromTop
import com.xjtu.toolbox.ui.l10n.CommonStrings
import io.github.dzhz.ui.controls.Avatar
import io.github.dzhz.ui.controls.Icon
import io.github.dzhz.ui.controls.PillButton
import io.github.dzhz.ui.controls.SoftIcons
import io.github.dzhz.ui.controls.Text
import io.github.dzhz.ui.feedback.DropRefresh
import io.github.dzhz.ui.feedback.EmptyState
import io.github.dzhz.ui.feedback.ErrorState
import io.github.dzhz.ui.feedback.FullPageState
import io.github.dzhz.ui.feedback.LoadingArc
import io.github.dzhz.ui.fields.SearchField
import io.github.dzhz.ui.glass.GlassIconMenu
import io.github.dzhz.ui.glass.GlassToolbarActionButton
import io.github.dzhz.ui.glass.PageScaffold
import io.github.dzhz.ui.glass.rememberGlassTopAppBarScrollBehavior
import io.github.dzhz.ui.glass.rememberReportedLazyListState
import io.github.dzhz.ui.lists.ListRow
import io.github.dzhz.ui.lists.PageList
import io.github.dzhz.ui.lists.SwipeActionRow
import io.github.dzhz.ui.lists.SwipeSpec
import io.github.dzhz.ui.motion.SkeletonList
import io.github.dzhz.ui.overlay.DialogButtons
import io.github.dzhz.ui.overlay.RoundDialog
import io.github.dzhz.ui.page.DockedPageTabs
import io.github.dzhz.ui.surface.SolidCard
import io.github.dzhz.ui.theme.DzhzTheme
import io.github.xjtudzhz.email.coremail.MailFolderRole
import io.github.xjtudzhz.email.coremail.MailSummary

@Composable
internal fun MailListPage(vm: MailViewModel, onCompose: () -> Unit, onBack: () -> Unit) {
    val strings = MailStrings.current
    val common = CommonStrings.current
    var folderMenu by remember { mutableStateOf(false) }
    var moreMenu by remember { mutableStateOf(false) }
    var confirmUnbind by remember { mutableStateOf(false) }
    val folder = vm.folders.firstOrNull { it.id == vm.folderId }
    val scrollBehavior = rememberGlassTopAppBarScrollBehavior()

    PageScaffold(
        title = folder?.title(strings) ?: strings.title,
        subtitle = vm.unread.takeIf { it > 0 }?.let { strings.unreadCount(it) },
        onBack = onBack,
        scrollBehavior = scrollBehavior,
        actions = {
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                GlassToolbarActionButton(onClick = onCompose) { Icon(SoftIcons.Edit.outline, contentDescription = strings.compose) }
                if (vm.folders.size > 1) GlassIconMenu(
                    expanded = folderMenu,
                    onExpandedChange = { folderMenu = it },
                    icon = { Icon(SoftIcons.Folder.outline, contentDescription = strings.switchFolder) },
                ) {
                    vm.folders.forEach { item ->
                        option(
                            item.title(strings), selected = item.id == vm.folderId,
                            note = item.unread.takeIf { it > 0 }?.let { strings.unreadCount(it) },
                        ) { vm.selectFolder(item.id) }
                    }
                }
                if (!vm.isDemo) GlassIconMenu(
                    expanded = moreMenu,
                    onExpandedChange = { moreMenu = it },
                    icon = { Icon(SoftIcons.More.outline, contentDescription = common.more) },
                ) {
                    option(strings.unbind, note = vm.address, danger = true) { confirmUnbind = true }
                }
            }
        },
        bottomContent = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SearchField(vm.keyword, vm::search, Modifier.fillMaxWidth().padding(horizontal = 16.dp), label = strings.searchHint)
                DockedPageTabs(
                    tabs = listOf(common.all, strings.filterUnread, strings.filterFlagged),
                    selectedTabIndex = vm.filter.ordinal,
                    onTabSelected = { vm.selectFilter(MailFilter.entries[it]) },
                )
            }
        },
    ) { page ->
        DropRefresh(vm.refreshing, vm::refresh, Modifier.fillMaxSize(), topPadding = page.top, scrollBehavior = scrollBehavior) {
            val error = vm.error
            when {
                !vm.loaded && error == null -> FullPageState(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = page.top)) {
                    SkeletonList(Modifier.fillMaxSize(), rowHeight = 76.dp)
                }
                !vm.loaded -> FullPageState(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = page.top)) {
                    ErrorState(
                        error.orEmpty(), onRetry = { vm.load() }, modifier = Modifier.fillMaxSize(),
                        secondaryAction = if (vm.passwordRejected && !vm.isDemo) {
                            { PillButton(strings.rebind, vm::unbind) }
                        } else null,
                    )
                }
                vm.items.isEmpty() -> FullPageState(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = page.top)) {
                    val filtered = vm.keyword.isNotBlank() || vm.filter != MailFilter.All
                    EmptyState(
                        if (filtered) strings.emptyFiltered else strings.empty, icon = SoftIcons.Mail.outline, modifier = Modifier.fillMaxSize(),
                        action = if (filtered) {
                            { PillButton(strings.viewAll, { vm.search(""); vm.selectFilter(MailFilter.All) }) }
                        } else null,
                    )
                }
                else -> MailList(vm, page.top, sent = folder?.role == MailFolderRole.Sent || folder?.role == MailFolderRole.Drafts, inTrash = folder?.role == MailFolderRole.Trash)
            }
        }
    }

    RoundDialog(confirmUnbind, { confirmUnbind = false }, title = strings.unbindTitle, summary = strings.unbindSummary) {
        DialogButtons(strings.unbind, { confirmUnbind = false; vm.unbind() }, cancel = common.cancel, onCancel = { confirmUnbind = false }, danger = true)
    }
}

@Composable
private fun MailList(vm: MailViewModel, top: Dp, sent: Boolean, inTrash: Boolean) {
    val state = rememberReportedLazyListState()
    val nearEnd by remember(state) {
        derivedStateOf {
            val last = state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: return@derivedStateOf false
            last >= state.layoutInfo.totalItemsCount - 4
        }
    }
    LaunchedEffect(nearEnd, vm.loadingMore, vm.loading) {
        if (nearEnd && vm.hasMore && vm.moreError == null) vm.loadMore()
    }
    SearchFromTop(state, vm.keyword, vm.items)
    PageList(
        Modifier.fillMaxSize(), PaddingValues(start = 16.dp, end = 16.dp, top = top + 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp), state = state,
    ) {
        items(vm.items, key = { "${it.ref.uidValidity}-${it.ref.uid}" }) { mail ->
            MailRow(mail, sent, onOpen = { vm.open(mail) }, onSeen = { vm.toggleSeen(mail) }, onTrash = if (inTrash) null else ({ vm.trash(mail) }))
        }
        val error = vm.moreError
        if (vm.hasMore || error != null) item(key = "more") {
            Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                if (error == null) LoadingArc(size = 20.dp)
                else Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(error, color = DzhzTheme.colors.muted, style = DzhzTheme.type.note)
                    PillButton(CommonStrings.current.retry, vm::loadMore, small = true)
                }
            }
        }
    }
}

@Composable
private fun MailRow(mail: MailSummary, sent: Boolean, onOpen: () -> Unit, onSeen: () -> Unit, onTrash: (() -> Unit)?) {
    val strings = MailStrings.current
    val colors = DzhzTheme.colors
    val who = mail.who(sent).ifEmpty { strings.unknownSender }
    SwipeActionRow(
        swipeLeft = onTrash?.let { SwipeSpec(strings.trash, SoftIcons.Trash.outline, colors.danger, run = it) },
        swipeRight = SwipeSpec(if (mail.seen) strings.markUnread else strings.markRead, SoftIcons.Mail.outline, colors.accent, removesRow = false, run = onSeen),
    ) {
        SolidCard(Modifier.fillMaxWidth()) {
            ListRow(
                title = mail.subject.ifBlank { strings.noSubject },
                overline = who,
                leading = { Avatar(who) },
                marker = colors.accent.takeIf { !mail.seen },
                titleWeight = if (mail.seen) FontWeight.Normal else FontWeight.SemiBold,
                titleLines = 1,
                trailing = {
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(mailListTime(mail.date), style = DzhzTheme.type.note, color = colors.muted, maxLines = 1)
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (mail.hasAttachments) Icon(SoftIcons.Paperclip.outline, strings.hasAttachments, Modifier.size(14.dp), tint = colors.muted)
                            if (mail.flagged) Icon(SoftIcons.Star.solid, strings.flagged, Modifier.size(14.dp), tint = colors.accent)
                        }
                    }
                },
                onClick = onOpen,
            )
        }
    }
}
