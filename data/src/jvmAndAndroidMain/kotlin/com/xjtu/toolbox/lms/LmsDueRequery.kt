package com.xjtu.toolbox.lms

import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.auth.LoginType
import com.xjtu.toolbox.auth.SessionManager
import com.xjtu.toolbox.auth.ensureSite
import kotlin.time.Duration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 用户在待办页下拉，或点开作业又回来：不看间隔马上查。[interactive] 是能不能弹登录。返回值同 [LmsDueCollector.requeryPending]。 */
suspend fun LmsDueCollector.requeryForUser(account: String, manager: SessionManager, interactive: Boolean): Boolean {
    val epoch = AccountContext.switchEpoch
    return withContext(Dispatchers.IO) {
        requeryPending(
            account,
            todos = { LmsApi(manager.ensureSite(LoginType.LMS, userInitiated = interactive, silent = !interactive)).getTodos() },
            ttl = Duration.ZERO,
            afterSubmit = !interactive,
            isCurrent = { AccountContext.activeAccountId == account && AccountContext.switchEpoch == epoch },
        )
    }
}
