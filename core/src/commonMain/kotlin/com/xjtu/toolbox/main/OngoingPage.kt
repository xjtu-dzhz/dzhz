package com.xjtu.toolbox.main

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.xjtu.toolbox.core.l10n.CoreStrings
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.platform.showBriefMessage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

private class Ongoing(val isActive: suspend () -> Boolean)

private var pages by mutableStateOf(emptyList<Ongoing>())

/** 多久再问一次页面结束了没有。 */
private const val ASK_AGAIN_MS = 1000L

/**
 * 页面自己声明「正在做的事一离开就断」：实时乐跑、人脸核验这类。这段时间里从应用外面来的跳转先等着，见 [awaitOngoingPage]。
 * 页开着但还没开始、或者已经做完的，[isActive] 返回 false。
 */
@Composable
fun OngoingPage(isActive: suspend () -> Boolean = { true }) {
    val latest by rememberUpdatedState(isActive)
    val page = remember { Ongoing { latest() } }
    DisposableEffect(Unit) { pages += page; onDispose { pages -= page } }
}

/** 从应用外面（通知、链接、小组件）打开页面之前调：有 [OngoingPage] 正在进行时说一声，等它结束或离开了再往下走。 */
suspend fun awaitOngoingPage() {
    var told = false
    while (true) {
        val open = pages
        if (open.none { it.isActive() }) return
        if (!told) showBriefMessage(CoreStrings.current.launchAfterOngoing)
        told = true
        withTimeoutOrNull(ASK_AGAIN_MS) { snapshotFlow { pages }.first { it != open } }
    }
}

/**
 * 会用到 [OngoingPage] 的页，或者从它能走到那些页的。安卓上只在主界面里开：主界面是 singleTask，一点通知，
 * 叠在上面的独立窗口就被系统关掉，来不及等它们结束。
 */
val ongoingRoutes: Set<AppRoute> = setOf(AppRoute.Attendance, AppRoute.FaceCheckIn, AppRoute.Fitness)
