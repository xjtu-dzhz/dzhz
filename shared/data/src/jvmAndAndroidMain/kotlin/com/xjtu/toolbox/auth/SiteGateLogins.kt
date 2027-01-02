package com.xjtu.toolbox.auth

import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.error.FriendlyError
import com.xjtu.toolbox.network.cancellingCalls
import com.xjtu.toolbox.platform.Log
import com.xjtu.toolbox.shared.data.l10n.SharedDataStrings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow

/** 页面等着进站点时的登录任务，安卓和桌面共用。同一站点已经有一份在跑就接上它，一次最多跑一分钟。 */
class SiteGateLogins(private val accountId: () -> String) {
    private val tasks = SiteLoginTasks<SiteLoginGateResult>()

    fun start(type: LoginType, manager: SessionManager?): Deferred<SiteLoginGateResult> = tasks.start(
        type,
        account = accountId,
        epoch = { AccountContext.switchEpoch },
        waiting = { manager?.awaitingMfaInput ?: MutableStateFlow(false) },
        timeout = { SiteLoginGateResult(SharedDataStrings.current.authSiteTimeout(type.label)) },
    ) { account, epoch ->
        // 到点连同正在阻塞读的请求一起取消，登录任务和站点锁才放得开
        cancellingCalls { run(type, manager, account, epoch) }
    }

    fun clear(detach: () -> Unit = {}) = tasks.clear(detach)

    /**
     * 登到 [type] 的站点真有登录态为止。切网换绑会让 `ensureSite` 正常返回、却把这轮登录作废，
     * 这时按换绑后的那一边再登。登录途中切了账号则整次作废：会话守卫按发起时的切号代数 [epoch]
     * 拦住后续每一步，旧凭据不会落到新账号的后端上。重试与首次共用一个截止时间。
     */
    private suspend fun run(type: LoginType, manager: SessionManager?, account: String, epoch: Long): SiteLoginGateResult {
        val strings = SharedDataStrings.current
        manager ?: return SiteLoginGateResult(strings.authSiteNotReady(type.label))
        fun current() = AccountContext.switchEpoch == epoch && accountId() == account
        var expiredRetried = false
        while (true) {
            if (accountId() != account) return SiteLoginGateResult(strings.commonAccountSwitched)
            try {
                // 用户点开了这一页，算前台等待：豁免站点失败冷却
                val site = withSessionGuard(::current) { manager.ensureSite(type, userInitiated = true) }
                if (accountId() != account) return SiteLoginGateResult(strings.commonAccountSwitched)
                if (site.hasLogin) return SiteLoginGateResult(null)
                delay(REBIND_RETRY_MS)
            } catch (_: StaleSessionOperation) {
                return SiteLoginGateResult(strings.commonAccountSwitched)
            } catch (e: CancellationException) {
                throw e
            } catch (_: AuthExpiredException) {
                if (expiredRetried) return SiteLoginGateResult(strings.authSiteNotReady(type.label))
                expiredRetried = true
                // 登录态失效：清站点会话再完整登一次
                Log.w(TAG, "AuthExpired for $type, retrying full SiteSession login")
                manager.getSiteOrNull(type.siteKey())?.invalidateLogin()
            } catch (e: Exception) {
                Log.w(TAG, "ensureSite($type) failed", e)
                return SiteLoginGateResult(
                    FriendlyError.of(e, strings.authConnectAction(type.label)),
                    (e as? LoginCooldownException)?.retryAfterSeconds ?: 0L,
                )
            }
        }
    }

    private companion object {
        const val TAG = "SiteGateLogins"
        const val REBIND_RETRY_MS = 500L
    }
}
