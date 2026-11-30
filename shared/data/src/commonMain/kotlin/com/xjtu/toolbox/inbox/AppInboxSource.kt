package com.xjtu.toolbox.inbox

import com.xjtu.toolbox.auth.LoginType
import com.xjtu.toolbox.auth.SessionManager
import com.xjtu.toolbox.auth.ensureSite
import com.xjtu.toolbox.auth.siteKey
import kotlinx.coroutines.CancellationException

/** `:core` 的 [InboxSource] 的实现（Android 与桌面侧共用）—— 包住 [SchoolInbox]。 */
class AppInboxSource(
    private val sessionManager: SessionManager?,
    /** 本端独有的图书馆座位补拉；`null` = 本端没有那一路（桌面端）。见类 KDoc。 */
    private val requeryLibraryBooking: (suspend () -> Unit)? = null,
    /** 首页后台刷新复用此源，禁止在后台触发验证码交互。 */
    private val silent: Boolean = false,
) : InboxSource {

    override suspend fun refresh(account: String?) {
        val manager = sessionManager ?: return
        var failure: Exception? = null
        try {
            if (!silent || SchoolInbox.isDue(account)) {
                SchoolInbox.refresh(manager.ensureSite(LoginType.YWTB, userInitiated = !silent, silent = silent), account)
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            failure = e
        }
        // Android 注册门户会话后启用；没有注册该业务的平台仍使用原有学校消息源。
        if (manager.getSiteOrNull(LoginType.SS_GROWTH.siteKey()) != null && (!silent || GrowthInbox.isDue(account, System.currentTimeMillis()))) {
            try {
                GrowthInbox.refresh(manager.ensureSite(LoginType.SS_GROWTH, silent = true), account)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                failure = e
            }
        }
        failure?.let { throw it }
    }

    /** 用户没主动要刷新，登录要静默。 */
    override suspend fun refreshSchoolTodos(account: String?) {
        val manager = sessionManager ?: return
        SchoolInbox.refreshTodos(manager.ensureSite(LoginType.YWTB, silent = true), account)
    }

    override fun isDue(account: String?, now: Long): Boolean = SchoolInbox.isDue(account, now) ||
        (sessionManager?.getSiteOrNull(LoginType.SS_GROWTH.siteKey()) != null && GrowthInbox.isDue(account, now))

    override suspend fun afterRefresh(data: InboxData) {
        // 有座位待办时顺带现查一次，签过到的马上消失
        if (data.todos[InboxCategories.LIBRARY].isNullOrEmpty()) return
        requeryLibraryBooking?.invoke()
    }
}
