package com.xjtu.toolbox.main

import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.xjtu.toolbox.agent.ProactiveBubbleHost
import com.xjtu.toolbox.browser.ClipboardLinkHit
import com.xjtu.toolbox.browser.ClipboardSchoolLink
import com.xjtu.toolbox.browser.clipboardLinkMessage
import com.xjtu.toolbox.ui.overlay.OpenDrawers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * 剪贴板里的校园链接 → 提示用户（开关与判定见 [ClipboardSchoolLink]）。
 *
 * 挂在整个会话最外层而不是主界面里：主界面被压栈页盖住时会退出组合，挂在里面就收不到「切回盒子」那一下。
 * 检查永远在首帧之后、协程里做，不占启动路径；只在 App 在前台且窗口有焦点时读剪贴板。
 *
 * 提示分两种落点：
 * - **主界面露着**（底栏在、不在小岱页、大半屏小岱也没开）：小岱球头顶冒泡，点气泡进内置浏览器；
 *   别的气泡正在冒时先让位，等它冒完再冒；
 * - **有底部抽屉盖着**（主页设置、通知来源、收纳设置这些，见 [OpenDrawers]）：气泡和底部消息条都可能
 *   被抽屉盖住，这次提醒先压着，抽屉收起再走上面两条路；
 * - **不在主界面**（压栈子页、小岱页、大半屏小岱开着）：不用悬浮球冒泡，改在底部显示一条可点的消息条
 *   （见 [ClipboardLinkBarHost]），点消息条直接进内置浏览器。
 *
 * 真正显示出去那一刻才标记「已提醒」（按剪贴板时间戳记这一次复制）：被挡下、或关掉开关的那次不算提醒过；
 * 同一次复制不会因为来回切前后台而反复提醒，重新复制一条才再提醒。
 *
 * @param bubbleSlotReady 主界面此刻露着且不在小岱页（有小岱球头顶的气泡位）
 * @param focused 窗口此刻有焦点（默认读窗口信息；单测可直接传）
 * @param drawerOpen 此刻有底部抽屉盖着（正常由 `AppRoot` 读全局登记传进来；单测可直接传）
 */
@Composable
internal fun ClipboardLinkWatcher(
    bubbleSlotReady: Boolean,
    focused: Boolean = LocalWindowInfo.current.isWindowFocused,
    drawerOpen: Boolean = false,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(Unit) { ClipboardSchoolLink.load(context) }
    val enabled = ClipboardSchoolLink.enabled
    var pending by remember { mutableStateOf<ClipboardLinkHit?>(null) }

    // 开关关掉：已经冒出来的气泡、正在显示的底部消息条一并收回，待显示的也作废
    LaunchedEffect(enabled) {
        if (!enabled) {
            pending = null
            if (ProactiveBubbleHost.message?.id == ClipboardSchoolLink.MESSAGE_ID) ProactiveBubbleHost.clear()
            if (ClipboardLinkBar.target != null) ClipboardLinkBar.clear()
        }
    }

    // 每次回到前台（RESUMED）且窗口有焦点读一次；开关一打开也立刻读一次。
    // 离开前台时 repeatOnLifecycle 把里面的协程取消，下次回前台再从头执行——这期间不读剪贴板。
    LaunchedEffect(enabled, focused, lifecycle) {
        if (!enabled || !focused) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            try {
                // 等这一帧画完再读：剪贴板检查不抢启动
                withFrameNanos { }
                val hit = withContext(Dispatchers.IO) { ClipboardSchoolLink.findNew(context) }
                if (hit != null) pending = hit
                // 留在 RESUMED 里；下一次回前台由 repeatOnLifecycle 重新执行本块
                awaitCancellation()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 读剪贴板失败（厂商限制等）不影响盒子，也不记成「提醒过」
                Log.w("ClipboardLink", "检查剪贴板失败", e)
            }
        }
    }

    LaunchedEffect(pending, enabled, focused, bubbleSlotReady, drawerOpen) {
        val hit = pending ?: return@LaunchedEffect
        if (!enabled) {
            pending = null
            return@LaunchedEffect
        }
        if (!focused) return@LaunchedEffect
        // 抽屉盖着底栏：气泡会被抽屉盖住，底部消息条也可能被独立窗口的抽屉挡住。先压着，抽屉收起再提醒
        if (drawerOpen) return@LaunchedEffect
        if (!bubbleSlotReady) {
            // 不在主界面（压栈子页 / 小岱页 / 大半屏小岱）：底部消息条，不等气泡位
            ClipboardSchoolLink.markAlerted(context, hit)
            ClipboardLinkBar.show(hit.target)
            pending = null
            return@LaunchedEffect
        }
        // 主界面：小岱球头顶冒泡；别的气泡在冒时先让位，等它冒完
        // 这里不盯 lifecycle 状态（读它会让本层随前后台重组）；回到前台时上面的读剪贴板协程会重新跑。
        snapshotFlow {
            focused && ProactiveBubbleHost.message == null && !ProactiveBubbleHost.autoSuppressed
        }.first { it }
        if (!enabled || ProactiveBubbleHost.message != null) return@LaunchedEffect
        ClipboardSchoolLink.markAlerted(context, hit)
        ProactiveBubbleHost.message = clipboardLinkMessage(hit.target)
        pending = null
    }
}
