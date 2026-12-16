package com.xjtu.toolbox.ios

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.xjtu.toolbox.account.Account
import com.xjtu.toolbox.account.AccountManagerScreen
import com.xjtu.toolbox.account.AccountsController
import com.xjtu.toolbox.auth.AccountType
import com.xjtu.toolbox.core.net.CampusAccountsApi
import com.xjtu.toolbox.core.net.ServeAccounts
import com.xjtu.toolbox.core.net.ServeAccountsWrite
import com.xjtu.toolbox.error.FriendlyError
import com.xjtu.toolbox.error.UserFacingFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 多账号：账号表在 `:server` 那边（`/api/accounts`），本端只是遥控。
 * 逐条照 `:web` 的 `WebAccountsController`：读写共用一把锁；明文 HTTP 下服务端只读，本端不发写请求。
 */
internal class IosAccounts(
    private val auth: IosAuth,
    private val api: CampusAccountsApi,
) : AccountsController {

    var loading by mutableStateOf(true)
        private set

    var errorMessage by mutableStateOf<String?>(null)
        private set

    /** 服务端答的能力开关；加载完成前按只读。 */
    var readOnly by mutableStateOf(true)
        private set

    private var loggedOutAfterDelete by mutableStateOf(false)

    private val requests = Mutex()

    private var rows by mutableStateOf<List<Account>>(emptyList())

    /** `GET /api/accounts`。幂等，重试时反复调。 */
    suspend fun load() = requests.withLock {
        loading = true
        errorMessage = null
        try {
            val previous = auth.activeAccountId
            applySnapshot(api.accounts())
            if (previous != null && previous != auth.activeAccountId) clearServeScheduleCache()
            loggedOutAfterDelete = false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            errorMessage = FriendlyError.of(e, "加载账号表")
            rows = emptyList()
        } finally {
            loading = false
        }
    }

    override fun accountList(): List<Account> = rows

    override suspend fun switchTo(accountId: String): Account? = requests.withLock {
        loggedOutAfterDelete = false
        val previous = auth.activeAccountId
        if (readOnly) {
            applySnapshot(api.accounts())
            if (previous == null || auth.activeAccountId != previous) clearServeScheduleCache()
            if (readOnly) {
                if (accountId != auth.activeAccountId) ensureWritable()
                return@withLock rows.firstOrNull { it.accountId == accountId }
            }
        }
        val result = requireOk(api.switchAccount(accountId), "切换账号")
        val snapshot = result.snapshot
        if (result.changed || previous != accountId || snapshot == null) clearServeScheduleCache()
        applySnapshot(snapshot ?: api.accounts())
        if (auth.activeAccountId != accountId) {
            clearServeScheduleCache()
            throw AccountsNotWritable("当前账号已变化，请重试切换")
        }
        rows.firstOrNull { it.accountId == accountId }
    }

    override suspend fun addAccount(
        username: String,
        password: String,
        accountType: AccountType,
    ): Result<Account> = requests.withLock {
        try {
            ensureWritable()
            loggedOutAfterDelete = false
            // activate = true：与安卓、桌面「添加后切过去」一致。服务端不探活
            val result = requireOk(api.addAccount(username, password, accountType, activate = true), "添加账号")
            result.snapshot?.let(::applySnapshot)
            clearServeScheduleCache()
            // 投影里没有密码：Account.password 保持空串
            val added = rows.firstOrNull { it.accountId == auth.activeAccountId } ?: rows.lastOrNull()
                ?: Account(accountId = "", accountType = accountType)
            Result.success(added)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(if (e is AccountsNotWritable) e else AccountsNotWritable(FriendlyError.of(e, "添加账号")))
        }
    }

    override suspend fun updatePassword(accountId: String, newPassword: String): Unit = requests.withLock {
        ensureWritable()
        requireOk(api.updatePassword(accountId, newPassword), "更新密码").snapshot?.let(::applySnapshot)
    }

    override suspend fun removeAccount(accountId: String, deleteCache: Boolean): Boolean = requests.withLock {
        ensureWritable()
        val wasActive = accountId == auth.activeAccountId
        requireOk(api.deleteAccount(accountId, confirm = true), "删除账号").snapshot?.let(::applySnapshot)
        // 与 serve 一致：删的是当前账号 ⇒ 服务端退出登录，不自动切到下一条
        loggedOutAfterDelete = wasActive && auth.activeAccountId == null
        if (wasActive) {
            clearServeScheduleCache()
            if (auth.activeAccountId == null) auth.onUnauthorized()
        }
        true
    }

    /** 页顶那一行说明；可写且没刚退出时不显示。 */
    fun notice(): String? = when {
        errorMessage != null -> errorMessage
        loading -> "正在加载账号…"
        readOnly -> HTTPS_REQUIRED_HINT
        loggedOutAfterDelete -> "当前账号已删除，已退出登录。请切换到其他账号。"
        else -> null
    }

    private fun applySnapshot(snapshot: ServeAccounts) {
        readOnly = snapshot.readOnly
        rows = snapshot.accounts.map {
            Account(accountId = it.id, accountType = it.accountType, lastUsedAt = it.lastUsedAt ?: 0L)
        }
        val active = snapshot.accounts.firstOrNull { it.active }
        auth.applyActiveAccount(active?.id, active?.accountType)
    }

    /** 明文形态下不发写请求，免得密码走在 HTTP 上。 */
    private fun ensureWritable() {
        if (readOnly) throw AccountsNotWritable(HTTPS_REQUIRED_HINT)
    }

    private fun requireOk(result: ServeAccountsWrite, action: String): ServeAccountsWrite {
        if (!result.ok) throw AccountsNotWritable(result.message.trim().ifBlank { "${action}失败" })
        return result
    }
}

/** 实现 [UserFacingFailure]：`FriendlyError` 把文案原样交给提示条。 */
private class AccountsNotWritable(message: String) : IllegalStateException(message), UserFacingFailure

private const val HTTPS_REQUIRED_HINT = "服务器是明文 HTTP，账号改动需要先开启 HTTPS（启动 serve 时加 --https）。"

/** 账号管理屏：进屏先拉一次账号表。 */
@Composable
internal fun IosAccountsScreen(auth: IosAuth, onOpenSettings: (() -> Unit)?, onBack: () -> Unit) {
    val accounts = auth.accounts
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(accounts, attempt) { if (auth.loggedIn) accounts.load() }
    val writable = auth.loggedIn && !accounts.readOnly && accounts.errorMessage == null
    val retryNotice: () -> Unit = { attempt++ }
    AccountManagerScreen(
        accounts,
        auth.activeAccountId,
        canAddAccount = writable,
        canManageRealAccounts = writable,
        onOpenSettings = onOpenSettings,
        accountsRevision = accounts.accountList(),
        notice = if (auth.loggedIn) accounts.notice() else "请先登录",
        onRetryNotice = if (accounts.errorMessage != null) retryNotice else null,
        onBack = onBack,
    )
}
