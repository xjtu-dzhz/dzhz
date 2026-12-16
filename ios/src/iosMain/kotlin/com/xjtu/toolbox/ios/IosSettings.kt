package com.xjtu.toolbox.ios

import com.xjtu.toolbox.home.BottomBarRules
import com.xjtu.toolbox.home.HomeIcons
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.settings.ChangelogEntry
import com.xjtu.toolbox.settings.ScheduleSourceOption
import com.xjtu.toolbox.settings.SettingsHost
import com.xjtu.toolbox.settings.SettingsRow
import com.xjtu.toolbox.settings.SettingsStore

/** iOS 的设置偏好存储（进程一份）。 */
internal val iosSettings: SettingsStore by lazy {
    SettingsStore(keyValueStore(SettingsStore.APP_SETTINGS_FILE))
}

/** 版本号：骨架阶段先写死，之后从 NSBundle.mainBundle.infoDictionary 读 Info.plist 的 CFBundleShortVersionString。 */
internal const val IOS_VERSION_TEXT = "iOS 骨架版"

/**
 * iOS 设置页宿主：只声明这一端真会照着办的行。
 * serve 模式下连接方式（直连 / WebVPN）与课表来源都由服务端决定，这两行不显示；通知 / 数据存档 / 更新第一版不接。
 */
internal class IosSettingsHost(
    private val notifyAppearanceChanged: () -> Unit,
) : SettingsHost {

    override val versionText: String = IOS_VERSION_TEXT

    override val honoredRows: Set<SettingsRow> = setOf(
        SettingsRow.DARK_MODE,
        SettingsRow.DYNAMIC_COLOR,
        SettingsRow.NAV_STYLE,
        SettingsRow.QUICK_ACTIONS,
        SettingsRow.HOME_HERO,
        SettingsRow.HOME_SETTINGS,
        SettingsRow.HOME_TIPS,
        SettingsRow.DEFAULT_TAB,
        SettingsRow.BOTTOM_TABS,
    )

    override val gapNote: String =
        "iOS 骨架版通过开发机上的服务器取数，目前只接入首页、课表、成绩、空教室和校园卡，其余设置之后补齐。"

    override val changelog: List<ChangelogEntry> = emptyList()

    override val scheduleSourceOptions: List<ScheduleSourceOption> = emptyList()

    override val bottomBarRules: BottomBarRules = IOS_BAR_RULES

    override val serviceIcon: (AppRoute) -> androidx.compose.ui.graphics.vector.ImageVector = HomeIcons::of

    override val noticeSection: (@androidx.compose.runtime.Composable () -> Unit)? = null
    override val dataPrivacySection: (@androidx.compose.runtime.Composable () -> Unit)? = null
    override val updateSection: (@androidx.compose.runtime.Composable () -> Unit)? = null

    override val onNetworkModeChanged: (() -> Unit)? = null

    override fun onAppearanceChanged() = notifyAppearanceChanged()

    override val onOpenUrl: (String) -> Unit = { openInSafari(it) }
}
