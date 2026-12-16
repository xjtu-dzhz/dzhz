package com.xjtu.toolbox.ios

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.auth.AccountType
import com.xjtu.toolbox.core.net.CampusAccountsApi
import com.xjtu.toolbox.platform.keyValueStore

/**
 * iOS 骨架的登录状态：serve 模式下本端不登录学校，只回答两件事——
 * 连没连上 `:server`（地址 + 令牌），以及 `:server` 那边有没有校园会话。
 * 学校的统一认证、短信二验、站点会话全在 `:server` 进程里（与 `:web` 同一条分工）。
 */
internal class IosAuth(internal val session: IosServeSession = IosServeSession()) {

    /** `:server` 那边有校园会话。 */
    var loggedIn by mutableStateOf(false)
        private set

    /** 冷启动正在问 `GET /api/session`。 */
    var checking by mutableStateOf(true)
        private set

    /** 服务端当前账号（打码学号，如 `2023****0001`）；账号表加载后才有。 */
    var activeAccountId by mutableStateOf<String?>(null)
        private set

    /** 账号管理（`/api/accounts`）；换了服务器地址要重建，见 [rebindServer]。 */
    internal var accounts by mutableStateOf(newAccounts())
        private set

    /** 冷启动：填过地址和令牌就问一次服务端有没有会话（它会从落盘凭据静默恢复）。 */
    suspend fun restore() {
        checking = true
        try {
            if (!IosServeConfig.configured) return
            session.sessionState().onSuccess { loggedIn = it }
            if (loggedIn) accounts.load()
        } finally {
            checking = false
        }
    }

    /** 登录页那一发 `POST /api/session/login` 成功后调。 */
    suspend fun onLoginSucceeded() {
        loggedIn = true
        clearServeScheduleCache()
        accounts.load()
    }

    /** 业务接口回 401：会话在服务端过期了，回登录页。 */
    fun onUnauthorized() {
        loggedIn = false
    }

    /** 退出：服务端那一侧的凭据与会话一起删；本端只清课表缓存（它不分账号）。 */
    suspend fun logout(): Result<Unit> = session.logout().onSuccess {
        loggedIn = false
        applyActiveAccount(null, null)
        clearServeScheduleCache()
    }

    /** 登录页改了服务器地址：账号接口的基址跟着换。 */
    fun rebindServer() {
        accounts = newAccounts()
    }

    /** 账号表快照落地后由 [IosAccounts] 回写；[AccountContext] 给共享屏读（首页称呼、底栏按身份过滤等）。 */
    internal fun applyActiveAccount(id: String?, type: AccountType?) {
        activeAccountId = id
        AccountContext.activeAccountId = id
        if (type != null) AccountContext.activeAccountType = type
    }

    private fun newAccounts() = IosAccounts(
        auth = this,
        api = CampusAccountsApi(iosServeClient, IosServeConfig.apiBase, IOS_API_MODE),
    )
}

/** 课表族缓存不分账号（服务端只有一个当前账号）：换账号、退出、换服务器时整份清掉，免得显示上一个人的课表。 */
internal fun clearServeScheduleCache() {
    runCatching { keyValueStore(IosScheduleHost.SCHEDULE_CACHE_STORE).clear() }
}
