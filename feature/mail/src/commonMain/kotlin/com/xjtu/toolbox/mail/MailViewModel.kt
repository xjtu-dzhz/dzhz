package com.xjtu.toolbox.mail

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.xjtu.toolbox.mail.l10n.MailStrings
import com.xjtu.toolbox.platform.showBriefMessage
import com.xjtu.toolbox.platform.showFailure
import io.github.xjtudzhz.email.client.MailException
import io.github.xjtudzhz.email.coremail.MailContent
import io.github.xjtudzhz.email.coremail.MailFolder
import io.github.xjtudzhz.email.coremail.MailFolderRole
import io.github.xjtudzhz.email.coremail.MailMoveOutcome
import io.github.xjtudzhz.email.coremail.MailQuery
import io.github.xjtudzhz.email.coremail.MailRef
import io.github.xjtudzhz.email.coremail.MailSendOutcome
import io.github.xjtudzhz.email.coremail.MailSummary
import io.github.xjtudzhz.email.mime.MailDraft
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal enum class MailFilter { All, Unread, Flagged }

/** 绑定、目录、列表和对单封信的操作。写信的草稿在 [MailComposeState]。 */
internal class MailViewModel(
    private val accounts: MailAccountStore?,
    private val connect: (MailAccount) -> SchoolMail,
    demo: SchoolMail? = null,
) : ViewModel() {
    private var mail by mutableStateOf(demo)
    val bound: Boolean get() = mail != null
    val isDemo = demo != null
    var address by mutableStateOf(""); private set

    var binding by mutableStateOf(false); private set
    var bindError by mutableStateOf<String?>(null); private set

    var folders by mutableStateOf<List<MailFolder>>(emptyList()); private set
    var folderId by mutableStateOf("INBOX"); private set
    val folder: MailFolder? get() = folders.firstOrNull { it.id == folderId }
    val inTrash: Boolean get() = folder?.role == MailFolderRole.Trash
    var filter by mutableStateOf(MailFilter.All); private set
    var keyword by mutableStateOf(""); private set

    var items by mutableStateOf<List<MailSummary>>(emptyList()); private set
    var unread by mutableStateOf(0); private set
    var loaded by mutableStateOf(false); private set
    var loading by mutableStateOf(false); private set
    var refreshing by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var passwordRejected by mutableStateOf(false); private set
    private var nextBefore: Long? = null
    val hasMore: Boolean get() = nextBefore != null
    var loadingMore by mutableStateOf(false); private set
    var moreError by mutableStateOf<String?>(null); private set

    var opened by mutableStateOf<MailSummary?>(null); private set
    var content by mutableStateOf<MailContent?>(null); private set
    var contentError by mutableStateOf<String?>(null); private set

    private var listJob: Job? = null
    private var readJob: Job? = null

    init {
        if (mail == null) accounts?.load()?.let(::use)
        if (mail != null) start()
    }

    private fun use(account: MailAccount) {
        address = account.address
        mail = connect(account)
    }

    private fun start() {
        loadFolders()
        load()
    }

    /** 先真的登录一次，能收能发才保存。 */
    fun bind(address: String, password: String) {
        if (binding) return
        val strings = MailStrings.current
        val full = schoolMailAddress(address)
        if (full == null) {
            bindError = strings.bindAddressInvalid(SCHOOL_MAIL_DOMAIN)
            return
        }
        val account = MailAccount(full, password.trim())
        binding = true
        bindError = null
        viewModelScope.launch {
            try {
                connect(account).verify()
                accounts?.save(account)
                use(account)
                passwordRejected = false
                start()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                bindError = mailError(e, strings.actionBind)
            } finally {
                binding = false
            }
        }
    }

    fun unbind() {
        listJob?.cancel()
        readJob?.cancel()
        accounts?.clear()
        mail = null
        address = ""
        folders = emptyList()
        folderId = "INBOX"
        filter = MailFilter.All
        keyword = ""
        resetList()
        close()
    }

    private fun resetList() {
        items = emptyList()
        unread = 0
        nextBefore = null
        loaded = false
        error = null
        moreError = null
    }

    private fun loadFolders() {
        val source = mail ?: return
        // 目录取不到不影响看收件箱，列表那边会报错
        launchQuietly { folders = source.folders() }
    }

    fun selectFolder(id: String) {
        if (id == folderId) return
        folderId = id
        resetList()
        load()
    }

    fun selectFilter(value: MailFilter) {
        if (value == filter) return
        filter = value
        resetList()
        load()
    }

    /** 服务器搜索，停手半秒再发。 */
    fun search(value: String) {
        if (value == keyword) return
        val same = value.trim() == keyword.trim()
        keyword = value
        if (same) return
        resetList()
        load(wait = 500)
    }

    fun refresh() {
        refreshing = true
        loadFolders()
        load()
    }

    fun load(wait: Long = 0) {
        val source = mail ?: return
        listJob?.cancel()
        loading = true
        loadingMore = false
        error = null
        val query = query(before = null)
        listJob = viewModelScope.launch {
            try {
                delay(wait)
                val page = source.page(query)
                items = page.items
                unread = page.unread
                nextBefore = page.nextBeforeUid
                moreError = null
                loaded = true
                passwordRejected = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                passwordRejected = e is MailException.Authentication
                val message = mailError(e, MailStrings.current.actionLoad)
                if (loaded) showFailure(message) else error = message
            }
            // 被新请求顶掉的走不到这里，加载状态由新请求收尾
            loading = false
            refreshing = false
        }
    }

    fun loadMore() {
        val source = mail ?: return
        val before = nextBefore ?: return
        if (loading || loadingMore) return
        loadingMore = true
        moreError = null
        listJob = viewModelScope.launch {
            try {
                val page = source.page(query(before))
                items = (items + page.items).distinctBy { it.ref }
                nextBefore = page.nextBeforeUid
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                moreError = mailError(e, MailStrings.current.actionLoad)
            }
            loadingMore = false
        }
    }

    private fun query(before: Long?) = MailQuery(
        folderId = folderId,
        keyword = keyword.trim().ifEmpty { null },
        unreadOnly = filter == MailFilter.Unread,
        flaggedOnly = filter == MailFilter.Flagged,
        beforeUid = before,
    )

    fun open(item: MailSummary) {
        opened = item
        content = null
        read(item)
    }

    fun retryRead() { opened?.let(::read) }

    private fun read(item: MailSummary) {
        val source = mail ?: return
        readJob?.cancel()
        contentError = null
        readJob = viewModelScope.launch {
            try {
                content = source.read(item.ref)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                contentError = mailError(e, MailStrings.current.actionRead)
                return@launch
            }
            // 正文已经看到了，标已读失败不打扰，下次打开再标
            if (!item.seen) try {
                source.setSeen(item.ref, true)
                markSeen(item.ref, true)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    fun close() {
        opened = null
    }

    fun toggleSeen(item: MailSummary) = change(MailStrings.current.actionMark) { source ->
        source.setSeen(item.ref, !item.seen)
        markSeen(item.ref, !item.seen)
    }

    fun toggleFlag(item: MailSummary) = change(MailStrings.current.actionMark) { source ->
        source.setFlagged(item.ref, !item.flagged)
        replace(item.ref) { it.with(flagged = !item.flagged) }
    }

    fun trash(item: MailSummary) = change(MailStrings.current.actionTrash) { source ->
        val strings = MailStrings.current
        when (source.moveToTrash(item.ref)) {
            MailMoveOutcome.Moved -> {
                items = items.filter { it.ref != item.ref }
                if (opened?.ref == item.ref) close()
                showBriefMessage(strings.trashed)
            }
            MailMoveOutcome.NotMoved -> showFailure(strings.trashFailed)
            MailMoveOutcome.Unknown -> {
                showFailure(strings.trashUnknown)
                load()
            }
        }
    }

    private fun change(action: String, block: suspend (SchoolMail) -> Unit) {
        val source = mail ?: return
        viewModelScope.launch {
            try {
                block(source)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showFailure(mailError(e, action))
            }
        }
    }

    private fun launchQuietly(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    private fun markSeen(ref: MailRef, seen: Boolean) {
        if (items.any { it.ref == ref && it.seen != seen }) unread = (unread + if (seen) -1 else 1).coerceAtLeast(0)
        replace(ref) { it.with(seen = seen) }
    }

    private fun replace(ref: MailRef, change: (MailSummary) -> MailSummary) {
        items = items.map { if (it.ref == ref) change(it) else it }
        opened?.takeIf { it.ref == ref }?.let { opened = change(it) }
    }

    /** 发信在这里做而不在写信页：页面关掉也要等到结果。结果不明时绝不自动重发。 */
    fun send(draft: MailDraft, onResult: (MailSendOutcome?) -> Unit) = submit(MailStrings.current.actionSend, onResult) { it.send(draft) }

    fun saveDraft(draft: MailDraft, onResult: (Unit?) -> Unit) = submit(MailStrings.current.actionSaveDraft, onResult) { it.saveDraft(draft) }

    private fun <T : Any> submit(action: String, onResult: (T?) -> Unit, block: suspend (SchoolMail) -> T) {
        val source = mail ?: return onResult(null)
        viewModelScope.launch {
            val result = try {
                block(source)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showFailure(mailError(e, action))
                null
            }
            onResult(result)
        }
    }
}

private fun MailSummary.with(seen: Boolean = this.seen, flagged: Boolean = this.flagged) = MailSummary(
    ref = ref, subject = subject, from = from, to = to, date = date, seen = seen, flagged = flagged,
    answered = answered, hasAttachments = hasAttachments, size = size, messageId = messageId,
)
