package com.xjtu.toolbox.desktop

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.settings.SettingsStore
import com.xjtu.toolbox.shell.ShellTab
import com.xjtu.toolbox.shell.ShellTabs
import com.xjtu.toolbox.shell.ShellTarget

private val servicesTarget = ShellTarget.Custom("services")

internal fun desktopTabs(): ShellTabs = DESKTOP_SHELL_TABS

/** 与 Android / Web 的默认一级导航同序。 */
internal val DESKTOP_SHELL_TABS = ShellTabs(
    listOf(
        ShellTab("HOME", "首页", Icons.Filled.Home, ShellTarget.App(AppRoute.Main), iconSize = 24.dp),
        ShellTab("COURSES", "日程", Icons.Filled.CalendarMonth, ShellTarget.App(AppRoute.Schedule), iconSize = 23.dp),
        ShellTab("PIDAI", "小岱", Icons.Filled.SmartToy, ShellTarget.App(AppRoute.Agent), iconSize = 27.dp),
        ShellTab("TOOLS", "学辅", Icons.AutoMirrored.Filled.MenuBook, servicesTarget, iconSize = 22.dp),
        ShellTab("PROFILE", "我的", Icons.Filled.Person, ShellTarget.App(AppRoute.Settings), iconSize = 27.dp),
    ),
)

internal sealed interface DesktopTarget {
    data class App(val route: AppRoute) : DesktopTarget
    data object Services : DesktopTarget
}

internal fun DesktopTarget.toShell(): ShellTarget = when (this) {
    is DesktopTarget.App -> ShellTarget.App(route)
    DesktopTarget.Services -> servicesTarget
}

internal fun ShellTarget.toDesktop(): DesktopTarget? = when (this) {
    is ShellTarget.App -> DesktopTarget.App(route)
    servicesTarget -> DesktopTarget.Services
    else -> null
}

internal fun desktopStartTarget(defaultTab: String): DesktopTarget =
    when (SettingsStore.normalizeDefaultTab(defaultTab)) {
        SettingsStore.TAB_KEY_HOME -> DesktopTarget.App(AppRoute.Main)
        SettingsStore.TAB_KEY_AGENT -> DesktopTarget.App(AppRoute.Agent)
        SettingsStore.TAB_KEY_SERVICES -> DesktopTarget.Services
        SettingsStore.TAB_KEY_PROFILE -> DesktopTarget.App(AppRoute.Settings)
        else -> DesktopTarget.App(AppRoute.Schedule)
    }
