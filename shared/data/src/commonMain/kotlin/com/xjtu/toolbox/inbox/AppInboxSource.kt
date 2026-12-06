package com.xjtu.toolbox.inbox

import com.xjtu.toolbox.auth.LoginType
import com.xjtu.toolbox.auth.SessionManager
import com.xjtu.toolbox.auth.ensureSite

/** `:core` 的 [InboxSource] 的实现（Android 与桌面侧共用）—— 包住 [SchoolInbox]。 */
class AppInboxSource(
    private val sessionManager: SessionManager?,
    /** 本端独有的图书馆座位补拉；`null` = 本端没有那一路（桌面端）。见类 KDoc。 */
    private val requeryLibraryBooking: (suspend () -> Unit)? = null,
    /** 首页后台刷新复用此源，禁止在后台触发验证码交互。 */
    private val silent: Boolean = false,
    private val isCurrent: () -> Boolean = { true },
) : InboxSource {

    override suspend fun refresh(account: String?) {
        val manager = sessionManager ?: return
        val session = com.xjtu.toolbox.demo.DemoFlag.session
        fun canRefresh() = !session.active && com.xjtu.toolbox.demo.DemoFlag.session == session && isCurrent()
        if (canRefresh() && (!silent || SchoolInbox.isDue(account))) {
            val site = manager.ensureSite(LoginType.YWTB, userInitiated = !silent, silent = silent)
            if (canRefresh()) SchoolInbox.refresh(site, account, ::canRefresh)
        }
    }

    /** 用户没主动要刷新，登录要静默。 */
    override suspend fun refreshSchoolTodos(account: String?) {
        val manager = sessionManager ?: return
        val session = com.xjtu.toolbox.demo.DemoFlag.session
        fun canRefresh() = !session.active && com.xjtu.toolbox.demo.DemoFlag.session == session && isCurrent()
        if (!canRefresh()) return
        val site = manager.ensureSite(LoginType.YWTB, silent = true)
        if (canRefresh()) SchoolInbox.refreshTodos(site, account, ::canRefresh)
    }

    override fun isDue(account: String?, now: Long): Boolean = SchoolInbox.isDue(account, now)

    override suspend fun afterRefresh(data: InboxData) {
        // 有座位待办时顺带现查一次，签过到的马上消失
        if (data.todos[InboxCategories.LIBRARY].isNullOrEmpty()) return
        requeryLibraryBooking?.invoke()
    }
}
