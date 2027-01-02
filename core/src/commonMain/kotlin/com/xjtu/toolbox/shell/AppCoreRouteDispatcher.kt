package com.xjtu.toolbox.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.xjtu.toolbox.bulletin.NoticeDetailScreen
import com.xjtu.toolbox.bus.BusScreen
import com.xjtu.toolbox.calendar.SchoolCalendarScreen
import com.xjtu.toolbox.campusmap.CampusMapScreen
import com.xjtu.toolbox.community.CommunityScreen
import com.xjtu.toolbox.emptyroom.EmptyRoomScreen
import com.xjtu.toolbox.faculty.FacultyScreen
import com.xjtu.toolbox.game.GamesScreen
import com.xjtu.toolbox.game.blocks.BlocksScreen
import com.xjtu.toolbox.game.g2048.Gpa2048Screen
import com.xjtu.toolbox.game.go.GoScreen
import com.xjtu.toolbox.game.gomoku.GomokuScreen
import com.xjtu.toolbox.game.xiangqi.XiangqiScreen
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.notification.NotificationScreen
import com.xjtu.toolbox.social.MatchScreen
import com.xjtu.toolbox.webvpn.WebVpnConverterScreen
import com.xjtu.toolbox.yellowpage.YellowPageScreen

/**
 * Exhaustive route dispatcher shared by Desktop and Web.
 *
 * Intentionally has no `else` branch so adding a new [AppRoute] fails compilation
 * here until wired.
 */
@Composable
fun AppCoreRouteContent(
    route: AppRoute,
    insets: ShellPageInsets,
    ports: AppCorePorts,
) {
    when (route) {
        AppRoute.Main -> ports.renderHostRoute(route, insets)
        AppRoute.Schedule -> ports.renderHostRoute(route, insets)
        AppRoute.Agent -> ports.renderHostRoute(route, insets)
        AppRoute.Zyxf -> ports.renderHostRoute(route, insets)
        AppRoute.Settings -> ports.renderHostRoute(route, insets)
        AppRoute.Accounts -> ports.renderHostRoute(route, insets)
        AppRoute.Tips -> ports.renderHostRoute(route, insets)
        AppRoute.SchoolCalendar -> {
            val source = remember(ports) { ports.schoolCalendarSource() }
            if (source != null) SchoolCalendarScreen(source = source, onBack = ports.onBack)
            else ports.renderHostRoute(route, insets)
        }
        AppRoute.Faculty -> {
            val source = remember(ports) { ports.facultySource() }
            if (source != null) FacultyScreen(source = source, onBack = ports.onBack, onOpenUrl = ports::openExternalUrl)
            else ports.renderHostRoute(route, insets)
        }
        AppRoute.YellowPage -> {
            val config = remember(ports) { ports.yellowPageConfig() }
            if (config != null) YellowPageScreen(api = config.api, onBack = ports.onBack, errorText = config.errorText)
            else ports.renderHostRoute(route, insets)
        }
        is AppRoute.CampusMap -> CampusMapScreen(initialPlace = route.place, onBack = ports.onBack, cacheRoot = ports.mapCacheRoot)
        AppRoute.CampusBus -> {
            val source = remember(ports) { ports.busSource() }
            if (source != null) BusScreen(source = source, onBack = ports.onBack)
            else ports.renderHostRoute(route, insets)
        }
        AppRoute.Library -> ports.renderHostRoute(route, insets)
        AppRoute.Fitness -> ports.renderHostRoute(route, insets)
        AppRoute.SchoolCourse -> ports.renderHostRoute(route, insets)
        AppRoute.Judge -> ports.renderHostRoute(route, insets)
        AppRoute.CampusCard -> ports.renderHostRoute(route, insets)
        AppRoute.PaymentCode -> ports.renderHostRoute(route, insets)
        AppRoute.EmptyRoom -> {
            val config = remember(ports) { ports.emptyRoomConfig() }
            if (config != null) EmptyRoomScreen(
                source = config.source,
                accountType = config.accountType,
                onBack = ports.onBack,
                showCdnTip = config.showCdnTip,
                onCdnTipRead = config.onCdnTipRead,
            ) else ports.renderHostRoute(route, insets)
        }
        AppRoute.Venue -> ports.renderHostRoute(route, insets)
        AppRoute.Inbox -> ports.renderHostRoute(route, insets)
        AppRoute.Notification -> {
            val config = remember(ports) { ports.notificationConfig() }
            if (config != null) NotificationScreen(
                source = config.source,
                preferences = config.preferences,
                onBack = ports.onBack,
                onNavigate = config.onNavigate,
            ) else ports.renderHostRoute(route, insets)
        }
        AppRoute.Coupon -> ports.renderHostRoute(route, insets)
        AppRoute.SchoolMail -> ports.renderHostRoute(route, insets)
        AppRoute.Transcript -> ports.renderHostRoute(route, insets)
        AppRoute.Certificates -> ports.renderHostRoute(route, insets)
        AppRoute.StudentInfo -> ports.renderHostRoute(route, insets)
        AppRoute.Attendance -> ports.renderHostRoute(route, insets)
        is AppRoute.Lms -> ports.renderHostRoute(route, insets)
        AppRoute.JwappScore -> ports.renderHostRoute(route, insets)
        AppRoute.Iclassface -> ports.renderHostRoute(route, insets)
        AppRoute.Community -> {
            val config = remember(ports) { ports.communityConfig() }
            if (config != null) CommunityScreen(session = config.session, deviceAuth = config.deviceAuth, onBack = ports.onBack)
            else ports.renderHostRoute(route, insets)
        }
        is AppRoute.CommunityPost -> {
            val config = remember(ports) { ports.communityConfig() }
            if (config != null) CommunityScreen(
                session = config.session,
                deviceAuth = config.deviceAuth,
                onBack = ports.onBack,
                discussionNumber = route.number,
            ) else ports.renderHostRoute(route, insets)
        }
        AppRoute.Feedback -> ports.renderHostRoute(route, insets)
        AppRoute.Jiaocai -> ports.renderHostRoute(route, insets)
        AppRoute.Jiaocai1 -> ports.renderHostRoute(route, insets)
        is AppRoute.Jiaocai1Reader -> ports.renderHostRoute(route, insets)
        is AppRoute.DownloadManager -> ports.renderHostRoute(route, insets)
        AppRoute.Games -> GamesScreen(
            onBack = ports.onBack,
            onNavigate = ports.onNavigate,
            supportsOnline = ports.supportsOnlineGames,
            canOpen = ports::canOpenGame,
        )
        AppRoute.Game2048 -> Gpa2048Screen(onBack = ports.onBack)
        AppRoute.GameBlocks -> BlocksScreen(onBack = ports.onBack)
        AppRoute.GameGomoku -> GomokuScreen(onBack = ports.onBack)
        AppRoute.GameGo -> GoScreen(onBack = ports.onBack)
        AppRoute.GameXiangqi -> XiangqiScreen(onBack = ports.onBack)
        AppRoute.GameHop -> ports.renderHostRoute(route, insets)
        AppRoute.GameMerge -> ports.renderHostRoute(route, insets)
        AppRoute.WebVpnConverter -> {
            val config = remember(ports) { ports.webVpnConfig() }
            if (config != null) WebVpnConverterScreen(
                codec = config.codec,
                onOpenWithWebVpn = config.onOpenWithWebVpn,
                onBack = ports.onBack,
                onOpenApply = config.onOpenApply,
            ) else ports.renderHostRoute(route, insets)
        }
        is AppRoute.Browser -> ports.renderHostRoute(route, insets)
        AppRoute.Match -> {
            val config = remember(ports) { ports.matchConfig() }
            if (config != null) MatchScreen(
                host = config.host,
                onBack = ports.onBack,
                scanner = config.scanner,
                gapNote = config.gapNote,
            ) else ports.renderHostRoute(route, insets)
        }
        AppRoute.DegreeProgress -> ports.renderHostRoute(route, insets)
        is AppRoute.NoticeDetail -> NoticeDetailScreen(
            notice = route,
            onBack = ports.onBack,
            onOpenUrl = ports::openNoticeUrl,
        )
        AppRoute.QrScan -> ports.renderHostRoute(route, insets)
        AppRoute.FaceCheckIn -> ports.renderHostRoute(route, insets)
        AppRoute.SsActivity -> ports.renderHostRoute(route, insets)
        AppRoute.TermReport -> ports.renderHostRoute(route, insets)
        is AppRoute.OfficialServices -> ports.renderHostRoute(route, insets)
        AppRoute.SchoolLinks -> ports.renderHostRoute(route, insets)
        AppRoute.Plugins -> ports.renderHostRoute(AppRoute.Plugins, insets)
        is AppRoute.PluginDetail -> ports.renderHostRoute(route, insets)
        is AppRoute.PluginTools -> ports.renderHostRoute(route, insets)
        is AppRoute.PluginWeb -> ports.renderHostRoute(route, insets)
        is AppRoute.Plugin -> ports.renderHostRoute(route, insets)
    }
}
