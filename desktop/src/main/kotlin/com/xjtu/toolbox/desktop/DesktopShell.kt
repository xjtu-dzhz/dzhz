package com.xjtu.toolbox.desktop

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.auth.AccountType
import com.xjtu.toolbox.home.BottomBarRules
import com.xjtu.toolbox.home.BottomBarTabs
import com.xjtu.toolbox.home.HomeIcons
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.nav.appRouteOf
import com.xjtu.toolbox.settings.SettingsStore
import com.xjtu.toolbox.shell.ShellTab
import com.xjtu.toolbox.shell.ShellTabs
import com.xjtu.toolbox.shell.ShellTarget

private val servicesTarget = ShellTarget.Custom("services")
private val profileTarget = ShellTarget.Custom("profile")

/**
 * 底栏的约束：能放的功能 = 这一端打得开的路由（学辅暂时指服务列表，所以也算）；
 * 没有悬浮球，小岱固定占一格。
 */
internal val DESKTOP_BAR_RULES = BottomBarRules(
    openableRouteIds = DESKTOP_OPENABLE_ROUTE_IDS + AppRoute.Zyxf.id,
    agentTab = true,
)

/** 按设置里存的底栏（[bottomBar]，null = 没改过）排出这一端的格子。 */
internal fun desktopTabs(
    bottomBar: String? = null,
    accountType: AccountType = AccountType.UNDERGRADUATE,
): ShellTabs = ShellTabs(
    BottomBarTabs.barIds(bottomBar, accountType, DESKTOP_BAR_RULES).mapNotNull(::shellTabOf),
)

/** 格子 id → 这一格；认不得（路由已不存在）返回 null。 */
private fun shellTabOf(id: String): ShellTab? = when (id) {
    SettingsStore.TAB_HOME -> ShellTab(id, "首页", Icons.Filled.Home, ShellTarget.App(AppRoute.Main), iconSize = 24.dp)
    SettingsStore.TAB_COURSES -> ShellTab(id, "日程", Icons.Filled.CalendarMonth, ShellTarget.App(AppRoute.Schedule), iconSize = 23.dp)
    SettingsStore.TAB_PIDAI -> ShellTab(id, "小岱", Icons.Filled.SmartToy, ShellTarget.App(AppRoute.Agent), iconSize = 27.dp)
    SettingsStore.TAB_TOOLS -> ShellTab(id, "学辅", Icons.AutoMirrored.Filled.MenuBook, servicesTarget, iconSize = 22.dp)
    SettingsStore.TAB_PROFILE -> ShellTab(id, "我的", Icons.Filled.Person, profileTarget, iconSize = 27.dp)
    else -> appRouteOf(id)?.let { route ->
        ShellTab(id, BottomBarTabs.label(route), HomeIcons.of(route), ShellTarget.App(route), iconSize = 24.dp)
    }
}

internal sealed interface DesktopTarget {
    data class App(val route: AppRoute) : DesktopTarget
    data object Services : DesktopTarget
    data object Profile : DesktopTarget
}

internal fun DesktopTarget.toShell(): ShellTarget = when (this) {
    is DesktopTarget.App -> ShellTarget.App(route)
    DesktopTarget.Services -> servicesTarget
    DesktopTarget.Profile -> profileTarget
}

internal fun ShellTarget.toDesktop(): DesktopTarget? = when (this) {
    is ShellTarget.App -> DesktopTarget.App(route)
    servicesTarget -> DesktopTarget.Services
    profileTarget -> DesktopTarget.Profile
    else -> null
}

/**
 * 设置里的「默认启动 Tab」→ 开场那一页。存的可以是格子 id、规范化值或某个功能的路由 id；
 * 不在当前底栏上（被换掉了）回首页，认不出的值回日程。
 */
internal fun desktopStartTarget(defaultTab: String, tabs: ShellTabs = desktopTabs()): DesktopTarget {
    val raw = if (defaultTab in tabs.ids) defaultTab else SettingsStore.normalizeDefaultTab(defaultTab)
    val id = BottomBarTabs.defaultTab(raw, tabs.ids)
    return tabs.byId(id)?.target?.toDesktop() ?: DesktopTarget.App(AppRoute.Main)
}
