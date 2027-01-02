package com.xjtu.toolbox.mail

import com.xjtu.toolbox.cache.DemoData
import io.github.xjtudzhz.email.coremail.CoremailClient
import io.github.xjtudzhz.email.coremail.CoremailServer
import io.github.xjtudzhz.email.coremail.MailContent
import io.github.xjtudzhz.email.coremail.MailCredentials
import io.github.xjtudzhz.email.coremail.MailFolder
import io.github.xjtudzhz.email.coremail.MailFolderRole
import io.github.xjtudzhz.email.coremail.MailMoveOutcome
import io.github.xjtudzhz.email.coremail.MailPage
import io.github.xjtudzhz.email.coremail.MailQuery
import io.github.xjtudzhz.email.coremail.MailRef
import io.github.xjtudzhz.email.coremail.MailSendOutcome
import io.github.xjtudzhz.email.coremail.MailSummary
import io.github.xjtudzhz.email.mime.MailAddress
import io.github.xjtudzhz.email.mime.MailAttachment
import io.github.xjtudzhz.email.mime.MailDraft
import io.github.xjtudzhz.email.mime.MailParser
import io.github.xjtudzhz.email.mime.encode
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

const val SCHOOL_MAIL_DOMAIN = "stu.xjtu.edu.cn"
const val SCHOOL_WEBMAIL_URL = "https://stu.xjtu.edu.cn/"

/** 证书只签到 `*.xjtu.edu.cn`，`imap.stu.…` 这类多一级的域名过不了校验，收信、发信都用这一个。 */
private val schoolMailServer = CoremailServer(imapHost = SCHOOL_MAIL_DOMAIN, smtpHost = SCHOOL_MAIL_DOMAIN)

/** 绑定的邮箱。[password] 是在网页邮箱里生成的客户端专用密码，不是统一认证密码。 */
class MailAccount(val address: String, val password: String)

/** 绑定信息存在哪：各端给当前盒子账号自己的一份加密存储。 */
interface MailAccountStore {
    fun load(): MailAccount?
    fun save(account: MailAccount)
    fun clear()
}

/** 一个已绑定的邮箱能做的事。 */
interface SchoolMail {
    suspend fun verify()
    suspend fun folders(): List<MailFolder>
    suspend fun page(query: MailQuery): MailPage
    suspend fun read(ref: MailRef): MailContent
    suspend fun setSeen(ref: MailRef, seen: Boolean)
    suspend fun setFlagged(ref: MailRef, flagged: Boolean)
    suspend fun moveToTrash(ref: MailRef): MailMoveOutcome
    suspend fun saveDraft(draft: MailDraft)
    suspend fun send(draft: MailDraft): MailSendOutcome
}

fun schoolMail(account: MailAccount): SchoolMail =
    CoremailSchoolMail(CoremailClient(schoolMailServer, MailCredentials(account.address, account.password)))

private class CoremailSchoolMail(private val client: CoremailClient) : SchoolMail {
    override suspend fun verify() = client.verify()
    override suspend fun folders() = client.folders()
    override suspend fun page(query: MailQuery) = client.page(query)
    override suspend fun read(ref: MailRef) = client.read(ref)
    override suspend fun setSeen(ref: MailRef, seen: Boolean) = client.setSeen(ref, seen)
    override suspend fun setFlagged(ref: MailRef, flagged: Boolean) = client.setFlagged(ref, flagged)
    override suspend fun moveToTrash(ref: MailRef) = client.moveToTrash(ref)
    override suspend fun saveDraft(draft: MailDraft) = client.saveDraft(draft, Clock.System.now())
    override suspend fun send(draft: MailDraft) = client.send(draft, Clock.System.now())
}

/** 用户填的可能只有 @ 前面那段，补成完整地址；别的域名不支持，返回 null。 */
fun schoolMailAddress(input: String): String? {
    val text = input.trim()
    val local = text.substringBefore('@')
    val domain = text.substringAfter('@', SCHOOL_MAIL_DOMAIN)
    if (local.isEmpty() || local.any { it.isWhitespace() } || !domain.equals(SCHOOL_MAIL_DOMAIN, ignoreCase = true)) return null
    return "$local@$SCHOOL_MAIL_DOMAIN"
}

/** 演示账号看的几封信，不联网，发信也只是假装成功。 */
class DemoSchoolMail(private val now: Instant = Clock.System.now()) : SchoolMail, DemoData {
    private val inbox = "INBOX"
    private val me = MailAddress("demo@$SCHOOL_MAIL_DOMAIN", "演示同学") // l10n-ignore
    private val mails = mutableListOf(
        demo(3, 1, "图书馆", "预约的图书已到馆", "你预约的《信号与系统》已到馆，请在三天内到总服务台领取。", seen = false), // l10n-ignore
        demo(
            2, 20, "教务处", "关于期末考试安排的通知", "", seen = true, // l10n-ignore
            html = "<h3>考试安排</h3><p>各位同学：</p><p>期末考试安排已公布，请登录<a href=\"https://example.edu/exam\">教务系统</a>查看。</p>" + // l10n-ignore
                "<ul><li>提前 15 分钟到达考场</li><li>携带校园卡</li></ul><p><img src=\"https://example.edu/banner.png\"></p>", // l10n-ignore
            files = listOf(MailAttachment("考试安排.csv", "text/csv", content = "课程,时间,地点\n".encodeToByteArray())), // l10n-ignore
        ),
        demo(1, 50, "课程助教", "第八次作业反馈", "作业已批改，第三题的推导请再看一下讲义第 42 页。", seen = true, flagged = true), // l10n-ignore
    )

    private class DemoMail(val summary: MailSummary, val content: MailContent)

    private fun demo(
        uid: Long, hoursAgo: Int, name: String, subject: String, text: String, seen: Boolean, flagged: Boolean = false,
        html: String? = null, files: List<MailAttachment> = emptyList(),
    ): DemoMail {
        val from = MailAddress("noreply@example.edu", name)
        val date = now - hoursAgo.hours
        val raw = MailDraft(from = from, to = listOf(me), subject = subject, text = text, html = html, attachments = files).encode(date)
        val ref = MailRef(inbox, 1, uid)
        return DemoMail(
            summary(ref, subject, from, date, seen, flagged, raw.bytes.size.toLong(), raw.messageId, files.isNotEmpty()),
            MailContent(ref, MailParser.parse(raw.bytes), raw.bytes.size.toLong()),
        )
    }

    private fun summary(
        ref: MailRef, subject: String, from: MailAddress, date: Instant?, seen: Boolean, flagged: Boolean, size: Long, id: String?, files: Boolean,
    ) =
        MailSummary(
            ref = ref, subject = subject, from = listOf(from), to = listOf(me), date = date, seen = seen, flagged = flagged,
            answered = false, hasAttachments = files, size = size, messageId = id,
        )

    private fun change(ref: MailRef, seen: Boolean? = null, flagged: Boolean? = null) {
        val at = mails.indexOfFirst { it.summary.ref == ref }.takeIf { it >= 0 } ?: return
        val old = mails[at].summary
        mails[at] = DemoMail(
            summary(ref, old.subject, old.from.first(), old.date, seen ?: old.seen, flagged ?: old.flagged, old.size, old.messageId, old.hasAttachments),
            mails[at].content,
        )
    }

    override suspend fun verify() = Unit
    override suspend fun folders() = listOf(MailFolder(inbox, inbox, MailFolderRole.Inbox, mails.size, mails.count { !it.summary.seen }))

    override suspend fun page(query: MailQuery): MailPage {
        val word = query.keyword.orEmpty()
        val items = mails.map { it.summary }.filter { mail ->
            (!query.unreadOnly || !mail.seen) && (!query.flaggedOnly || mail.flagged) &&
                (word.isEmpty() || mail.subject.contains(word, ignoreCase = true))
        }
        return MailPage(query.folderId, 1, mails.size, mails.count { !it.summary.seen }, items, null)
    }

    override suspend fun read(ref: MailRef) = mails.first { it.summary.ref == ref }.content
    override suspend fun setSeen(ref: MailRef, seen: Boolean) = change(ref, seen = seen)
    override suspend fun setFlagged(ref: MailRef, flagged: Boolean) = change(ref, flagged = flagged)
    override suspend fun moveToTrash(ref: MailRef): MailMoveOutcome {
        mails.removeAll { it.summary.ref == ref }
        return MailMoveOutcome.Moved
    }
    override suspend fun saveDraft(draft: MailDraft) = Unit
    override suspend fun send(draft: MailDraft) = MailSendOutcome.Sent
}
