package com.xjtu.toolbox.mail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.html.HtmlContent
import com.xjtu.toolbox.html.renderer.HtmlImageLoader
import com.xjtu.toolbox.mail.l10n.MailStrings
import com.xjtu.toolbox.ui.l10n.CommonStrings
import io.github.dzhz.ui.controls.Avatar
import io.github.dzhz.ui.controls.ButtonPhase
import io.github.dzhz.ui.controls.Icon
import io.github.dzhz.ui.controls.PillButton
import io.github.dzhz.ui.controls.SoftIcons
import io.github.dzhz.ui.controls.Text
import io.github.dzhz.ui.feedback.ErrorState
import io.github.dzhz.ui.feedback.FullPageState
import io.github.dzhz.ui.feedback.NoticeBar
import io.github.dzhz.ui.glass.GlassIconMenu
import io.github.dzhz.ui.glass.GlassToolbarActionButton
import io.github.dzhz.ui.glass.PageScaffold
import io.github.dzhz.ui.glass.rememberGlassTopAppBarScrollBehavior
import io.github.dzhz.ui.lists.ListRow
import io.github.dzhz.ui.lists.PageList
import io.github.dzhz.ui.motion.SkeletonList
import io.github.dzhz.ui.overlay.DialogButtons
import io.github.dzhz.ui.overlay.RoundDialog
import io.github.dzhz.ui.surface.SolidCard
import io.github.dzhz.ui.theme.DzhzTheme
import io.github.xjtudzhz.email.coremail.MailSummary
import io.github.xjtudzhz.email.mime.MailAttachment
import io.github.xjtudzhz.email.mime.MailMessage
import kotlinx.coroutines.launch

@Composable
internal fun MailDetailPage(
    vm: MailViewModel,
    mail: MailSummary,
    onCompose: (MailComposeState) -> Unit,
    onOpenUrl: (String) -> Unit,
    saveAttachment: suspend (name: String, mimeType: String, bytes: ByteArray) -> Unit,
    onBack: () -> Unit,
) {
    val strings = MailStrings.current
    // 滑出去的时候 vm 里可能已经换成别的信
    val content = vm.content?.takeIf { it.ref == mail.ref }
    val message = content?.message
    var menu by remember { mutableStateOf(false) }
    var link by remember { mutableStateOf<String?>(null) }
    // 只认网页和邮箱地址，file:、自定义协议这些不交给系统
    fun openLink(url: String) {
        when (val address = mailtoAddress(url)) {
            null -> if (isWebUrl(url)) link = url
            else -> onCompose(MailComposeState(to = address))
        }
    }
    val scrollBehavior = rememberGlassTopAppBarScrollBehavior()

    PageScaffold(
        title = strings.detailTitle,
        onBack = onBack,
        scrollBehavior = scrollBehavior,
        actions = {
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                if (message != null) GlassToolbarActionButton(onClick = { onCompose(replyTo(message, vm.address, all = false)) }) {
                    Icon(SoftIcons.Reply.outline, contentDescription = strings.reply)
                }
                GlassIconMenu(menu, { menu = it }, icon = { Icon(SoftIcons.More.outline, contentDescription = CommonStrings.current.more) }) {
                    if (message != null) {
                        option(strings.replyAll) { onCompose(replyTo(message, vm.address, all = true)) }
                        option(strings.forward) { onCompose(forwardOf(message)) }
                    }
                    option(if (mail.flagged) strings.unflag else strings.flag) { vm.toggleFlag(mail) }
                    option(if (mail.seen) strings.markUnread else strings.markRead) { vm.toggleSeen(mail) }
                    if (!vm.inTrash) option(strings.trash, danger = true) { vm.trash(mail) }
                }
            }
        },
    ) { page ->
        val error = vm.contentError
        when {
            content != null -> PageList(
                Modifier.fillMaxSize(), PaddingValues(start = 16.dp, end = 16.dp, top = page.top + 12.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "head") { MailHead(mail, message) }
                if (message == null) item(key = "large") { NoticeBar(strings.tooLarge(sizeText(content.size))) }
                else {
                    item(key = "body") { MailBody(message, "${mail.ref.uidValidity}-${mail.ref.uid}", onLink = ::openLink) }
                    if (message.attachments.isNotEmpty()) item(key = "files") { MailAttachments(message.attachments, saveAttachment) }
                }
            }
            error != null -> FullPageState(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = page.top)) {
                ErrorState(error, onRetry = vm::retryRead, modifier = Modifier.fillMaxSize())
            }
            else -> FullPageState(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = page.top)) { SkeletonList(Modifier.fillMaxSize()) }
        }
    }

    // 邮件里的链接可能写着甲指向乙，打开前把真正的地址给用户看
    RoundDialog(link, { link = null }, title = { strings.linkTitle }) { url ->
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            SelectionContainer { Text(url, style = DzhzTheme.type.small, color = DzhzTheme.colors.muted, maxLines = 8) }
            DialogButtons(strings.linkOpen, { link = null; onOpenUrl(url) }, cancel = CommonStrings.current.cancel, onCancel = { link = null })
        }
    }
}

@Composable
private fun MailHead(mail: MailSummary, message: MailMessage?) {
    val strings = MailStrings.current
    val colors = DzhzTheme.colors
    val from = message?.from ?: mail.from
    val to = message?.to ?: mail.to
    val cc = message?.cc.orEmpty()
    val sender = from.firstOrNull()?.label ?: strings.unknownSender
    SelectionContainer {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(mail.subject.ifBlank { strings.noSubject }, style = DzhzTheme.type.large)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Avatar(sender)
                Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                    Text(from.joinToString { it.full }.ifEmpty { strings.unknownSender }, style = DzhzTheme.type.body)
                    if (to.isNotEmpty()) Text(strings.toLine(to.joinToString { it.full }), style = DzhzTheme.type.note, color = colors.muted, maxLines = 4)
                    if (cc.isNotEmpty()) Text(strings.ccLine(cc.joinToString { it.full }), style = DzhzTheme.type.note, color = colors.muted, maxLines = 4)
                    Text(mailFullTime(mail.date), style = DzhzTheme.type.note, color = colors.muted)
                }
            }
        }
    }
}

/** 网上的图片默认不取：取图会让发信人知道信被打开了。点了才取，只管这一封。 */
@Composable
private fun MailBody(message: MailMessage, scope: String, onLink: (String) -> Unit) {
    val strings = MailStrings.current
    val html = message.html
    if (html == null) {
        SelectionContainer { Text(message.text.orEmpty().ifBlank { strings.emptyBody }, Modifier.fillMaxWidth(), style = DzhzTheme.type.body) }
        return
    }
    val body = remember(html, scope) { scopeInlineImages(html, scope) }
    val hasRemote = remember(html) { hasRemoteImages(html) }
    var showRemote by remember(scope) { mutableStateOf(false) }
    val remote = rememberRemoteImages()
    val loader: HtmlImageLoader = remember(message, showRemote) {
        { url ->
            if (url.startsWith("cid:", ignoreCase = true)) {
                val id = url.substringAfter("$scope/").replace("%40", "@")
                message.inlineImages.firstOrNull { it.contentId == id }?.content
            } else if (showRemote) remote(url) else null
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        NoticeBar(
            strings.imagesBlocked, visible = hasRemote && !showRemote,
            trailing = { PillButton(strings.imagesShow, { showRemote = true }, small = true) },
        )
        HtmlContent(body, Modifier.fillMaxWidth(), imageLoader = loader, onLinkClick = onLink)
    }
}

@Composable
private fun MailAttachments(files: List<MailAttachment>, save: suspend (String, String, ByteArray) -> Unit) {
    val strings = MailStrings.current
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(-1) }
    SolidCard(Modifier.fillMaxWidth()) {
        files.forEachIndexed { index, file ->
            val name = file.fileName ?: strings.attachmentName(index + 1)
            ListRow(
                title = name,
                note = sizeText(file.content.size.toLong()),
                leading = { Icon(SoftIcons.File.outline, contentDescription = null) },
                trailing = {
                    PillButton(
                        CommonStrings.current.save,
                        {
                            saving = index
                            scope.launch { try { save(name, file.contentType, file.content) } finally { saving = -1 } }
                        },
                        small = true, enabled = saving < 0 || saving == index,
                        phase = if (saving == index) ButtonPhase.Busy else ButtonPhase.Idle,
                    )
                },
            )
        }
    }
}
