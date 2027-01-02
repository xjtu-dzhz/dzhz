package com.xjtu.toolbox.shell

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.agent.AgentPendingPrompt
import com.xjtu.toolbox.home.HomeHost
import com.xjtu.toolbox.home.HomeScreen
import com.xjtu.toolbox.main.HomeSearchResults
import com.xjtu.toolbox.main.HomeTopActions
import com.xjtu.toolbox.main.MainHomeSearchBar
import com.xjtu.toolbox.main.MobileSearchHost
import com.xjtu.toolbox.main.rememberHomeSearch
import com.xjtu.toolbox.nav.AppRoute
import io.github.dzhz.ui.page.LocalPageVisible
import io.github.dzhz.ui.platform.BackHandler

/** 桌面和网页的首页：页面、顶栏、搜索和手机同一份。手机的搜索还牵着底栏和小岱球，由它的主界面自己管。 */
@Composable
fun ShellHomeScreen(
    host: HomeHost,
    search: MobileSearchHost,
    /** 搜索框里输了网址时怎么打开。 */
    onOpenUrl: (String) -> Unit,
    extraBottomPadding: Dp = 0.dp,
    contentTopPadding: Dp = 0.dp,
) {
    val state = rememberHomeSearch()
    BackHandler(enabled = state.expanded && LocalPageVisible.current.value, onBack = state::cancel)
    HomeScreen(
        host = host,
        extraBottomPadding = extraBottomPadding,
        contentTopPadding = contentTopPadding,
        topActions = {
            HomeTopActions(
                onInbox = { host.onRoute(AppRoute.Inbox) },
                searchState = state.state,
                searchStyle = state.style,
                onSearchExpand = state::open,
                searching = state.expanded,
                showInboxBadge = true,
            )
        },
        topBarSearch = {
            MainHomeSearchBar(
                state.state, state.style, state.query, { state.query = it },
                expanded = state.expanded, onSearch = { state.keyboard?.hide() }, onClose = state::cancel,
            )
        },
        searching = state.expanded,
        searchContent = { top ->
            HomeSearchResults(
                top, state, search, host,
                onRoute = host::onRoute,
                onAskAgent = { prompt ->
                    AgentPendingPrompt.set(prompt)
                    host.onRoute(AppRoute.Agent)
                },
                onOpenUrl = onOpenUrl,
            )
        },
    )
}
