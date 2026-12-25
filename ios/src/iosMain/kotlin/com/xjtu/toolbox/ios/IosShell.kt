package com.xjtu.toolbox.ios

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.auth.AccountType
import com.xjtu.toolbox.home.AppServices
import com.xjtu.toolbox.home.BottomBarRules
import com.xjtu.toolbox.home.BottomBarTabs
import com.xjtu.toolbox.home.HomeIcons
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.nav.appRouteOf
import com.xjtu.toolbox.settings.SettingsStore
import com.xjtu.toolbox.shell.ShellTab
import com.xjtu.toolbox.shell.ShellTabs
import com.xjtu.toolbox.shell.ShellTarget
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

private val profileTarget = ShellTarget.Custom("profile")

/**
 * iOS 真能打开的页（与 [IosPage] 的分支一一对应）。其余入口首页不画，从别处跳进来落到「暂不支持」。
 *
 * 没列的：插件要在手机上加载安卓代码，iOS 不允许；学期总结、学籍信息、校园链接还在安卓外壳里（#1186）。
 */
internal val IOS_OPENABLE_ROUTE_IDS: Set<String> = listOf(
    AppRoute.Main, AppRoute.Schedule, AppRoute.Agent, AppRoute.Zyxf, AppRoute.PaymentCode,
    AppRoute.JwappScore, AppRoute.Transcript, AppRoute.DegreeProgress, AppRoute.SchoolCourse, AppRoute.Judge,
    AppRoute.Attendance, AppRoute.Iclassface, AppRoute.SchoolCalendar, AppRoute.Fitness, AppRoute.Certificates,
    AppRoute.CampusCard, AppRoute.Coupon, AppRoute.Library, AppRoute.Venue, AppRoute.EmptyRoom, AppRoute.CampusBus,
    AppRoute.YellowPage, AppRoute.Faculty, AppRoute.Notification, AppRoute.Inbox, AppRoute.SsActivity,
    AppRoute.Lms(), AppRoute.Jiaocai, AppRoute.Jiaocai1, AppRoute.DownloadManager(),
    AppRoute.OfficialServices, AppRoute.WebVpnConverter, AppServices.XJTU_LINKS,
    AppRoute.Community, AppRoute.Feedback, AppRoute.Match, AppRoute.QrScan, AppRoute.Tips,
    AppRoute.Games, AppRoute.Game2048, AppRoute.GameMerge, AppRoute.GameBlocks, AppRoute.GameHop,
    AppRoute.GameGomoku, AppRoute.GameGo, AppRoute.GameXiangqi,
    AppRoute.Settings, AppRoute.Accounts,
).map { it.id }.toSet()

/** 小岱站在栏上，不占一格；能放进底栏的功能 = 这一端打得开的页。 */
internal val IOS_BAR_RULES = BottomBarRules(openableRouteIds = IOS_OPENABLE_ROUTE_IDS, agentTab = false)

internal fun iosTabs(bottomBar: String? = null, accountType: AccountType = AccountType.UNDERGRADUATE): ShellTabs =
    ShellTabs(BottomBarTabs.barIds(bottomBar, accountType, IOS_BAR_RULES).mapNotNull(::shellTabOf))

internal fun ShellTabs.has(target: IosTarget): Boolean = target.toShell().let { shell -> tabs.any { it.target == shell } }

private fun shellTabOf(id: String): ShellTab? = when (id) {
    SettingsStore.TAB_HOME -> ShellTab(id, "首页", Icons.Filled.Home, ShellTarget.App(AppRoute.Main), iconSize = 24.dp)
    SettingsStore.TAB_COURSES -> ShellTab(id, "日程", Icons.Filled.CalendarMonth, ShellTarget.App(AppRoute.Schedule), iconSize = 23.dp)
    SettingsStore.TAB_PROFILE -> ShellTab(id, "我的", Icons.Filled.Person, profileTarget, iconSize = 27.dp)
    SettingsStore.TAB_TOOLS -> tabOf(id, AppRoute.Zyxf)
    else -> appRouteOf(id)?.let { tabOf(id, it) }
}

private fun tabOf(id: String, route: AppRoute) =
    ShellTab(id, BottomBarTabs.label(route), HomeIcons.of(route), ShellTarget.App(route), iconSize = 24.dp)

internal sealed interface IosTarget {
    data class App(val route: AppRoute) : IosTarget
    data object Profile : IosTarget
}

internal fun IosTarget.toShell(): ShellTarget = when (this) {
    is IosTarget.App -> ShellTarget.App(route)
    IosTarget.Profile -> profileTarget
}

internal fun ShellTarget.toIos(): IosTarget? = when (this) {
    is ShellTarget.App -> IosTarget.App(route)
    profileTarget -> IosTarget.Profile
    else -> null
}

/** 设置里的「默认启动 Tab」→ 开场那一页；不在当前底栏上回首页。逻辑同桌面的 `desktopStartTarget`。 */
internal fun iosStartTarget(defaultTab: String, tabs: ShellTabs = iosTabs()): IosTarget {
    val legacy = appRouteOf(defaultTab.trim())?.let(BottomBarTabs::tabId)?.takeIf { it in tabs.ids }
    val raw = when {
        defaultTab in tabs.ids -> defaultTab
        legacy != null -> legacy
        else -> SettingsStore.normalizeDefaultTab(defaultTab)
    }
    val id = BottomBarTabs.defaultTab(raw, tabs.ids)
    return tabs.byId(id)?.target?.toIos() ?: IosTarget.App(AppRoute.Main)
}

/** 跨页面的信号。 */
internal object IosSignals {
    private val schedule = MutableStateFlow(0)

    /** 课表、考试、自建日程、待办变了就加一：首页重读缓存，提醒和小组件重排。 */
    val scheduleRevision: StateFlow<Int> = schedule.asStateFlow()

    fun scheduleChanged() = schedule.update { it + 1 }
}
