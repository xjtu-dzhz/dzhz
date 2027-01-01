package com.xjtu.toolbox.main

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.xjtu.toolbox.core.l10n.CoreStrings
import com.xjtu.toolbox.platform.showBriefMessage
import kotlinx.coroutines.flow.first

private var ongoing by mutableIntStateOf(0)

/** 页面自己声明「正在做的事一离开就断」：实时乐跑、人脸核验这类。这段时间里从应用外面来的跳转先等着，见 [awaitOngoingPage]。 */
@Composable
fun OngoingPage() {
    DisposableEffect(Unit) { ongoing++; onDispose { ongoing-- } }
}

/** 从应用外面（通知、链接、小组件）打开页面之前调：有 [OngoingPage] 时说一声，等它结束了再往下走。 */
suspend fun awaitOngoingPage() {
    if (ongoing == 0) return
    showBriefMessage(CoreStrings.current.launchAfterOngoing)
    snapshotFlow { ongoing }.first { it == 0 }
}
