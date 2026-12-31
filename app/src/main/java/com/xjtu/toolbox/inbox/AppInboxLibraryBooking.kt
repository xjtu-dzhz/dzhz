package com.xjtu.toolbox.inbox

import android.content.Context
import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.auth.LoginType
import com.xjtu.toolbox.auth.SessionManager
import com.xjtu.toolbox.auth.ensureSite
import com.xjtu.toolbox.home.HomeStats
import com.xjtu.toolbox.library.AppLibrarySession
import com.xjtu.toolbox.library.LibraryApi
import com.xjtu.toolbox.library.LibraryStatus
import com.xjtu.toolbox.lms.LmsDueCollector
import com.xjtu.toolbox.nav.AppRoute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.time.Duration

/** `:app` 侧那条「图书馆座位补拉」—— `:data` 的 [AppInboxSource] 收的那条构造参数就是它。 */
fun appInboxLibraryBooking(context: Context, sessionManager: SessionManager?): suspend () -> Unit = booking@{
    val manager = sessionManager ?: return@booking
    runCatching {
        LibraryApi(AppLibrarySession(manager.ensureSite(LoginType.LIBRARY, userInitiated = true))).fetchMyBooking().getOrThrow()
    }.onSuccess { LibraryStatus.publish(context, it) }
}

/** 待办页下拉时现查一次还没交的作业。待交的变了，首页「思源」那张卡下一轮也重取。 */
fun appInboxHomework(context: Context, sessionManager: SessionManager?, account: String): suspend () -> Unit = requery@{
    val manager = sessionManager ?: return@requery
    withContext(Dispatchers.IO) {
        val changed = LmsDueCollector.requeryPending(
            account, Duration.ZERO, site = { manager.ensureSite(LoginType.LMS, userInitiated = true) },
            isCurrent = { AccountContext.activeAccountId == account },
        )
        if (changed) HomeStats.invalidate(context, AppRoute.Lms(), account)
    }
}
