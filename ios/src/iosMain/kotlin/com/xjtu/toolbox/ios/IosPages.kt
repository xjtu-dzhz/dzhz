package com.xjtu.toolbox.ios

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.Dp
import com.xjtu.toolbox.card.CampusCardScreen
import com.xjtu.toolbox.core.net.CampusCardNetApi
import com.xjtu.toolbox.core.net.CampusEmptyRoomApi
import com.xjtu.toolbox.core.net.CampusJwappScoreApi
import com.xjtu.toolbox.emptyroom.EmptyRoomScreen
import com.xjtu.toolbox.jwapp.JwappScoreScreen
import com.xjtu.toolbox.jwapp.StoreJwappScoreCache
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.schedule.ScheduleScreen
import com.xjtu.toolbox.settings.SettingsScreen
import kotlinx.coroutines.Dispatchers

/**
 * 路由表：第一版接入的几屏，其余一律落到「iOS 暂不支持」。
 * 取数全走 `:server`（serve 模式），各屏用 `:shared:network` 的 `Campus*Api`，与 `:web` 同一套。
 * 学校站点的登录在服务端：本端没有「进屏前先建站点会话」那一层，会话失效由 401 统一回登录页。
 */
@Composable
internal fun IosPage(
    auth: IosAuth,
    route: AppRoute,
    /** 浮着的底栏占掉多少。只有首页和课表当参数收，其余的页由 `ProvideBottomPadding` 让开。 */
    bottomPadding: Dp,
    onAppearanceChanged: () -> Unit,
    onBack: () -> Unit,
    onNavigate: (IosTarget) -> Unit,
) {
    val backHome = { onNavigate(IosTarget.App(AppRoute.Main)) }
    val base = IosServeConfig.apiBase
    when (route) {
        AppRoute.Main -> IosHomeScreen(bottomPadding, onNavigate)

        AppRoute.Settings -> SettingsScreen(
            store = iosSettings,
            host = remember { IosSettingsHost(notifyAppearanceChanged = onAppearanceChanged) },
            onBack = onBack,
        )

        AppRoute.Accounts -> IosAccountsScreen(auth, onOpenSettings = null, onBack = onBack)

        // 课表，含考试那一栏
        AppRoute.Schedule -> ScheduleScreen(
            host = remember(base) { IosScheduleHost() },
            onBack = onBack,
            contentBottomPadding = bottomPadding,
            onNavigate = { r ->
                when (r) {
                    is AppRoute.Browser -> r.url.takeIf { it.isNotBlank() }?.let(::openInSafari)
                    else -> onNavigate(IosTarget.App(r))
                }
            },
        )

        // 移动教务粗分 + 教务精确成绩：同一个实例把两个端口都实现了（与 `:web` 一致）
        AppRoute.JwappScore -> {
            val source = remember(base) { CampusJwappScoreApi(iosServeClient, base, IOS_API_MODE) }
            JwappScoreScreen(
                source = source,
                onBack = onBack,
                // 电子成绩单 iOS 第一版没接，不给入口
                onOpenTranscript = null,
                jwxt = source,
                cache = remember(auth.activeAccountId) { StoreJwappScoreCache(iosScheduleCache(), Dispatchers.Default) },
            )
        }

        AppRoute.EmptyRoom -> {
            val prefs = remember { keyValueStore("empty_room") }
            EmptyRoomScreen(
                source = remember(base) { CampusEmptyRoomApi(iosServeClient, base, IOS_API_MODE) },
                // 身份在服务端：与 `:web` 一样不传
                accountType = null,
                onBack = onBack,
                showCdnTip = !prefs.getBoolean("empty_room_cdn_tip", false),
                onCdnTipRead = { prefs.putBoolean("empty_room_cdn_tip", true) },
            )
        }

        AppRoute.CampusCard -> CampusCardScreen(
            source = remember(base) { CampusCardNetApi(iosServeClient, base, IOS_API_MODE) },
            onBack = onBack,
        )

        else -> IosUnsupportedScreen(route, backHome)
    }
}
