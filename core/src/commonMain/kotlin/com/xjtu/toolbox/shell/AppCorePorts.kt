package com.xjtu.toolbox.shell

import androidx.compose.runtime.Composable
import com.xjtu.toolbox.auth.AccountType
import com.xjtu.toolbox.bus.BusSource
import com.xjtu.toolbox.calendar.SchoolCalendarSource
import com.xjtu.toolbox.community.GithubDeviceAuthRepository
import com.xjtu.toolbox.community.GithubSession
import com.xjtu.toolbox.core.l10n.CoreStrings
import com.xjtu.toolbox.emptyroom.EmptyRoomSource
import com.xjtu.toolbox.faculty.FacultySource
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.notification.NoticeSource
import com.xjtu.toolbox.platform.KeyValueStore
import com.xjtu.toolbox.social.MatchHost
import com.xjtu.toolbox.social.MatchScanner
import com.xjtu.toolbox.ui.l10n.CommonStrings
import com.xjtu.toolbox.webvpn.WebVpnAsyncCodec
import com.xjtu.toolbox.yellowpage.YellowPageSource
import com.xjtu.toolbox.agent.AgentForward
import io.github.dzhz.ui.controls.PillButton

data class YellowPagePortConfig(
    val api: YellowPageSource,
    val errorText: (Throwable) -> String,
)

data class EmptyRoomPortConfig(
    val source: EmptyRoomSource,
    val accountType: AccountType?,
    val showCdnTip: Boolean,
    val onCdnTipRead: () -> Unit,
)

data class NotificationPortConfig(
    val source: NoticeSource,
    val preferences: KeyValueStore? = null,
    val onNavigate: (AppRoute) -> Unit,
    val onAskAgent: ((AgentForward) -> Unit)? = null,
)

data class CommunityPortConfig(
    val session: GithubSession,
    val deviceAuth: GithubDeviceAuthRepository,
)

data class MatchPortConfig(
    val host: MatchHost,
    val scanner: MatchScanner? = null,
    val gapNote: String? = null,
)

data class WebVpnPortConfig(
    val codec: WebVpnAsyncCodec,
    val onOpenWithWebVpn: (String) -> Unit,
    val onOpenApply: (() -> Unit)? = null,
)

/**
 * Host port interface consumed by [AppCoreRouteContent].
 *
 * Uses non-`@Composable` config factories for shared screens and keeps only two
 * `@Composable` entry points ([unavailable] and [renderHostRoute]) so platform
 * shells stay thin and WasmJs-pure.
 */
interface AppCorePorts {
    val onBack: () -> Unit
    val onNavigate: (AppRoute) -> Unit
    val onGoHome: () -> Unit get() = { onNavigate(AppRoute.Main) }
    val supportsOnlineGames: Boolean get() = false
    fun canOpenGame(route: AppRoute): Boolean = true

    fun openExternalUrl(url: String) {}
    fun openNoticeUrl(url: String) = openExternalUrl(url)

    fun schoolCalendarSource(): SchoolCalendarSource? = null
    fun facultySource(): FacultySource? = null
    fun yellowPageConfig(): YellowPagePortConfig? = null
    fun busSource(): BusSource? = null

    /** 地图底图缓存放在哪个目录下；没有就不在本机缓存。 */
    val mapCacheRoot: (suspend () -> String)? get() = null
    fun emptyRoomConfig(): EmptyRoomPortConfig? = null
    fun notificationConfig(): NotificationPortConfig? = null
    fun communityConfig(): CommunityPortConfig? = null
    fun matchConfig(): MatchPortConfig? = null
    fun webVpnConfig(): WebVpnPortConfig? = null

    @Composable
    fun unavailable(route: AppRoute) {
        val strings = CoreStrings.current
        ShellUnavailableScreen(
            title = strings.shellNotPortedTitle,
            lines = listOf(strings.shellNotPortedBody),
        ) {
            PillButton(text = CommonStrings.current.back, onClick = onGoHome, primary = true)
        }
    }

    @Composable
    fun renderHostRoute(route: AppRoute, insets: ShellPageInsets) {
        unavailable(route)
    }
}
