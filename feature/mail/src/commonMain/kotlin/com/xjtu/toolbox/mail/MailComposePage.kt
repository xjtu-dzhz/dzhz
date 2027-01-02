package com.xjtu.toolbox.mail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.mail.l10n.MailStrings
import com.xjtu.toolbox.platform.showBriefMessage
import com.xjtu.toolbox.platform.showFailure
import com.xjtu.toolbox.ui.components.rememberHeroImagePicker
import com.xjtu.toolbox.ui.l10n.CommonStrings
import io.github.dzhz.ui.controls.ButtonPhase
import io.github.dzhz.ui.controls.ClosableChip
import io.github.dzhz.ui.controls.Icon
import io.github.dzhz.ui.controls.PillButton
import io.github.dzhz.ui.controls.SoftIcons
import io.github.dzhz.ui.feedback.NoticeBar
import io.github.dzhz.ui.feedback.NoticeTone
import io.github.dzhz.ui.fields.TextField
import io.github.dzhz.ui.glass.GlassToolbarActionButton
import io.github.dzhz.ui.glass.PageScaffold
import io.github.dzhz.ui.glass.rememberGlassTopAppBarScrollBehavior
import io.github.dzhz.ui.lists.PageList
import io.github.dzhz.ui.overlay.DialogButtons
import io.github.dzhz.ui.overlay.RoundDialog
import io.github.xjtudzhz.email.coremail.MailSendOutcome
import io.github.xjtudzhz.email.mime.MailAddress
import io.github.xjtudzhz.email.mime.MailAttachment
import io.github.xjtudzhz.email.mime.MailDraft
import io.github.xjtudzhz.email.mime.MailMessage
import io.github.xjtudzhz.email.mime.forwardSubject
import io.github.xjtudzhz.email.mime.isValidMailAddress
import io.github.xjtudzhz.email.mime.reply

/** 服务器上限 20 MiB，附件编码后会变大三分之一。 */
private const val MAX_ATTACHMENT_BYTES = 14L * 1024 * 1024

/** 正在写的一封信。 */
internal class MailComposeState(
    to: String = "",
    cc: String = "",
    subject: String = "",
    private val initialBody: String = "",
    attachments: List<MailAttachment> = emptyList(),
    private val inReplyTo: String? = null,
    private val references: List<String> = emptyList(),
) {
    private val initialTo = to
    private val initialCc = cc
    private val initialSubject = subject
    private val initialFiles = attachments.size

    var to by mutableStateOf(to)
    var cc by mutableStateOf(cc)
    var subject by mutableStateOf(subject)
    var body by mutableStateOf(initialBody)
    var attachments by mutableStateOf(attachments)
    var error by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
    var askingToSave by mutableStateOf(false)

    /** 发出去没有说不准：不让再点一次发送，免得对方收到两封。 */
    var uncertain by mutableStateOf(false)

    private val touched get() = to != initialTo || cc != initialCc || subject != initialSubject || body != initialBody || attachments.size != initialFiles

    /** 能直接离开返回 true；写了东西的先问要不要存草稿。 */
    fun requestLeave(): Boolean {
        if (busy) return false
        if (!touched || uncertain) return true
        askingToSave = true
        return false
    }

    /** [sending] 时要求收件人齐全，存草稿不要求。填得不对返回 null，原因写进 [error]。 */
    fun draft(from: String, sending: Boolean): MailDraft? {
        val strings = MailStrings.current
        val (toList, badTo) = splitRecipients(to, ::isValidMailAddress)
        val (ccList, badCc) = splitRecipients(cc, ::isValidMailAddress)
        val bad = (badTo + badCc).firstOrNull()
        error = when {
            bad != null -> strings.addressInvalid(bad)
            sending && toList.isEmpty() && ccList.isEmpty() -> strings.recipientMissing
            attachments.sumOf { it.content.size.toLong() } > MAX_ATTACHMENT_BYTES -> strings.attachmentsTooLarge(sizeText(MAX_ATTACHMENT_BYTES))
            else -> null
        }
        if (error != null) return null
        return MailDraft(
            from = MailAddress(from), to = toList, cc = ccList, subject = subject.replace('\n', ' ').trim(), text = body,
            attachments = attachments, inReplyTo = inReplyTo, references = references,
        )
    }
}

internal fun replyTo(message: MailMessage, self: String, all: Boolean): MailComposeState {
    val strings = MailStrings.current
    val reply = message.reply(self = listOf(self), all = all)
    val head = strings.quoteHeading(mailFullTime(message.date), message.from.joinToString { it.full }).trim()
    val quote = message.readableText.trimEnd().lines().joinToString("\n") { "> $it" }
    return MailComposeState(
        to = reply.to.joinToString(", ") { it.address }, cc = reply.cc.joinToString(", ") { it.address }, subject = reply.subject,
        initialBody = "\n\n$head\n$quote", inReplyTo = reply.inReplyTo, references = reply.references,
    )
}

internal fun forwardOf(message: MailMessage): MailComposeState {
    val strings = MailStrings.current
    val head = listOf(
        strings.forwardHeading,
        strings.fromLine(message.from.joinToString { it.full }),
        strings.timeLine(mailFullTime(message.date)),
        strings.subjectLine(message.subject),
    ).joinToString("\n")
    return MailComposeState(
        subject = message.forwardSubject(), initialBody = "\n\n$head\n\n${message.readableText}", attachments = message.attachments,
    )
}

@Composable
internal fun MailComposePage(vm: MailViewModel, state: MailComposeState, onBack: () -> Unit, onClose: () -> Unit) {
    val strings = MailStrings.current
    val common = CommonStrings.current
    val pickImage = rememberHeroImagePicker { bytes ->
        val type = imageType(bytes)
        if (type == null) showFailure(strings.imageUnknown)
        else state.attachments += MailAttachment(strings.imageName(state.attachments.size + 1) + "." + type.first, type.second, null, false, bytes)
    }

    fun send() {
        if (state.busy || state.uncertain) return
        val draft = state.draft(vm.address, sending = true) ?: return
        state.busy = true
        vm.send(draft) { outcome ->
            state.busy = false
            when (outcome) {
                null -> Unit
                MailSendOutcome.Sent -> { showBriefMessage(strings.sent); onClose() }
                MailSendOutcome.SentWithoutCopy, MailSendOutcome.SentCopyUnknown -> { showBriefMessage(strings.sentNoCopy); onClose() }
                MailSendOutcome.Unknown -> state.uncertain = true
            }
        }
    }

    fun saveDraft() {
        if (state.busy) return
        val draft = state.draft(vm.address, sending = false) ?: return
        state.busy = true
        vm.saveDraft(draft) { saved ->
            state.busy = false
            if (saved != null) { showBriefMessage(strings.draftSaved); onClose() }
        }
    }

    val scrollBehavior = rememberGlassTopAppBarScrollBehavior()
    PageScaffold(
        title = strings.compose,
        onBack = onBack,
        scrollBehavior = scrollBehavior,
        actions = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                GlassToolbarActionButton(onClick = pickImage, enabled = !state.busy) { Icon(SoftIcons.Photo.outline, contentDescription = strings.addImage) }
                PillButton(
                    strings.send, ::send, small = true, primary = true, enabled = !state.uncertain,
                    phase = if (state.busy) ButtonPhase.Busy else ButtonPhase.Idle, busyText = strings.sending,
                )
            }
        },
    ) { page ->
        PageList(
            Modifier.fillMaxSize(), PaddingValues(start = 16.dp, end = 16.dp, top = page.top + 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "notice") {
                NoticeBar(strings.sendUnknown, visible = state.uncertain, tone = NoticeTone.Warning)
                NoticeBar(state.error.orEmpty(), visible = state.error != null, tone = NoticeTone.Danger)
            }
            val email = KeyboardOptions(keyboardType = KeyboardType.Email, autoCorrectEnabled = false)
            item(key = "to") { TextField(state.to, { state.to = it }, Modifier.fillMaxWidth(), label = strings.to, enabled = !state.busy, keyboardOptions = email) }
            item(key = "cc") { TextField(state.cc, { state.cc = it }, Modifier.fillMaxWidth(), label = strings.cc, enabled = !state.busy, keyboardOptions = email) }
            item(key = "subject") { TextField(state.subject, { state.subject = it }, Modifier.fillMaxWidth(), label = strings.subject, singleLine = true, enabled = !state.busy) }
            state.attachments.forEachIndexed { index, file ->
                item(key = "file$index") {
                    ClosableChip(
                        (file.fileName ?: strings.attachmentName(index + 1)) + " · " + sizeText(file.content.size.toLong()),
                        onClose = { if (!state.busy) state.attachments = state.attachments.filterIndexed { i, _ -> i != index } },
                    )
                }
            }
            item(key = "body") { TextField(state.body, { state.body = it }, Modifier.fillMaxWidth(), label = strings.body, minLines = 10, enabled = !state.busy) }
        }
    }

    RoundDialog(state.askingToSave, { state.askingToSave = false }, title = strings.leaveTitle, summary = strings.leaveSummary) {
        DialogButtons(
            strings.saveDraft, { state.askingToSave = false; saveDraft() },
            cancel = strings.discard, onCancel = { state.askingToSave = false; onClose() },
        )
    }
}
