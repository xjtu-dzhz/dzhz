package com.xjtu.toolbox.ios

import androidx.compose.runtime.Stable
import com.xjtu.toolbox.account.DEMO_ACCOUNT_ID
import com.xjtu.toolbox.auth.AccountType
import com.xjtu.toolbox.campus.IosAccounts
import com.xjtu.toolbox.campus.IosCampusSession
import com.xjtu.toolbox.campus.iosHolidays
import com.xjtu.toolbox.demo.DemoAccountSettings
import com.xjtu.toolbox.demo.DemoScheduleHost
import com.xjtu.toolbox.schedule.KeyValueScheduleCacheStore
import com.xjtu.toolbox.schedule.ScheduleCacheStore
import com.xjtu.toolbox.schedule.CustomCourseStore
import com.xjtu.toolbox.schedule.HolidaySource
import kotlinx.coroutines.CoroutineScope

/**
 * 跟着一个账号走的东西，换账号、换连接方式时整个重建，旧的那份连同没跑完的取数一起取消。
 * 演示账号也是一份：[demo] 不为空、[session] 为空，绝不联网。没登录时两个都为空，只能看公开的内容。
 */
@Stable
internal class IosWorkspace(
    val accounts: IosAccounts,
    val options: DemoAccountSettings,
    /** 学校会话；演示账号、没登录是 null。 */
    val session: IosCampusSession?,
    /** 演示数据；真实账号是 null。 */
    val demo: DemoScheduleHost?,
    /** 活到换账号为止，跨页面的作业（下载、静默刷新）放这里。主线程作用域。 */
    val scope: CoroutineScope,
    /** 设置里改了外观、底栏之后调用。 */
    val refreshAppearance: () -> Unit,
) {
    /** 没登录是空串。 */
    val accountId: String get() = if (demo != null) DEMO_ACCOUNT_ID else session?.accountId.orEmpty()

    /** 真实账号或演示账号，不是访客。 */
    val hasAccount: Boolean get() = demo != null || session != null
    val accountType: AccountType get() = session?.accountType ?: AccountType.UNDERGRADUATE

    /** 学校登记的姓名，只读本机已有的。 */
    val fullName: String
        get() = demo?.student?.name ?: session?.cachedProfile()?.name?.ifBlank { null } ?: nickname.orEmpty()

    /** 一网通办里的姓名，没取到过就是 null。 */
    val nickname: String? get() = accounts.current().active?.takeIf { it.accountId == accountId }?.nickname?.ifBlank { null }

    /** 写本机数据、更新界面之前先看一眼：账号换了就别写了。 */
    fun isCurrent(): Boolean = when {
        demo != null -> true
        session != null -> session.isCurrent()
        else -> accounts.current().active == null
    }

    fun publishIfCurrent(block: () -> Unit) {
        if (session != null) session.publishIfCurrent(block) else if (isCurrent()) block()
    }

    /** 课表、成绩等按账号分开的缓存。 */
    val cache: ScheduleCacheStore by lazy { demo?.cache(null) ?: iosAccountCache(accountId) }

    // 日程页用公共外壳里的 KtorScheduleHost；小组件、提醒和小岱只读本机，要的就是下面这几样
    val customCourses: CustomCourseStore get() = demo?.customCourses ?: iosCustomCourses
    val holidays: HolidaySource get() = demo?.holidays ?: iosHolidays
    fun isOnline(): Boolean = demo?.isOnline() ?: IosNetwork.isOnline()

    /** 小岱的宿主。 */
    val agent: IosAgentHost by lazy { IosAgentHost(this) }
}

/** 文件名与桌面一致，数据存档按这个名字认。 */
internal const val IOS_SCHEDULE_CACHE_STORE = "schedule_cache"

internal fun iosAccountCache(accountId: String): ScheduleCacheStore =
    KeyValueScheduleCacheStore(iosAccountStore(IOS_SCHEDULE_CACHE_STORE, accountId))
