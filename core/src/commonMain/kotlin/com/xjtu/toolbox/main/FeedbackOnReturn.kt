package com.xjtu.toolbox.main

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.xjtu.toolbox.feedback.FeedbackPromptSheet
import com.xjtu.toolbox.feedback.FeedbackSource
import com.xjtu.toolbox.feedback.FeedbackStore
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.nav.awaitHomeSettled
import com.xjtu.toolbox.shell.LocalShellCover
import com.xjtu.toolbox.util.singletonState
import io.github.dzhz.ui.overlay.LocalOverlayHost
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.withContext

/** 刚从哪一页回到主界面，用过一次就清掉。栈里的返回由主导航记，安卓关掉独立窗口时由那边记。 */
object HomeReturn {
    internal var from: AppRoute? by singletonState { mutableStateOf<AppRoute?>(null) }

    fun note(route: AppRoute) {
        from = route
    }
}

/** 从这些页（也可能放在底栏上）回来不问：付款码是赶着用的，设置和反馈不算用功能。 */
private val QUIET = setOf(AppRoute.PaymentCode.id, AppRoute.Settings.id, AppRoute.Feedback.id)

internal fun asksAfter(pageId: String): Boolean = pageId !in QUIET

/** 底栏从 [before] 换到 [now]：切回首页时是从哪一格来的，别的换法是 null。刚打开就停在首页的没有 [before]。 */
internal fun tabLeftForHome(before: String?, now: String): String? = before?.takeIf { now == BottomTab.HOME.name && it != now }

/**
 * 用完一个功能、回到首页时，问一次用得怎么样：从功能页退回来，或者从底栏别的页签切回来。
 * 不在刚打开时问：那会儿多半赶着付款、看教室，只会顺手划掉。
 * 放在主界面的弹层里；首页没露全、又切走了、开着别的面板或对话框、启动时的公告和更新还没查完（[launchSettled]）就不问，等下次回来。
 */
@Composable
fun FeedbackOnReturn(source: FeedbackSource, versionCode: Int, versionName: String, tabs: MainTabState, launchSettled: () -> Boolean) {
    var ask by remember { mutableStateOf(false) }
    val overlay = LocalOverlayHost.current
    val settled by rememberUpdatedState(launchSettled)
    val cover by rememberUpdatedState(LocalShellCover.current)
    LaunchedEffect(versionCode) {
        withContext(Dispatchers.Default) { FeedbackStore.versionSeen(versionCode) }
        val fromPage = snapshotFlow { HomeReturn.from }.filterNotNull().map { page ->
            HomeReturn.from = null
            page.id
        }
        var tab: String? = null
        val fromTab = snapshotFlow { tabs.selectedId }.mapNotNull { now -> tabLeftForHome(tab, now).also { tab = now } }
        merge(fromPage, fromTab).collect { from ->
            if (ask || !asksAfter(from)) return@collect
            val due = withContext(Dispatchers.Default) { FeedbackStore.shouldPrompt(versionCode, source.isConfigured) }
            if (!due) return@collect
            awaitHomeSettled()
            ask = tabs.selectedId == BottomTab.HOME.name && !cover.covered() && settled() &&
                overlay?.blocking != true && overlay?.sheets?.anyOpen != true
        }
    }
    if (ask) FeedbackPromptSheet(source, versionCode, versionName)
}
