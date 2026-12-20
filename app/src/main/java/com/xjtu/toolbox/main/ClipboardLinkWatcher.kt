package com.xjtu.toolbox.main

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
import com.xjtu.toolbox.browser.ClipboardSchoolLink
import com.xjtu.toolbox.browser.clipboardLinkMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * 剪贴板里的校园链接 → 小岱冒泡（开关与判定见 [ClipboardSchoolLink]）。
 *
 * 挂在整个会话最外层而不是主界面里：主界面被子页盖住时会退出组合，挂在里面就收不到「切回盒子」那一下。
 * 检查永远在首帧之后、协程里做，不占启动路径；只在 App 在前台且窗口有焦点时读剪贴板。
 *
 * 气泡只在主界面露着时才有地方画（底栏小岱头顶 / 宽侧栏小岱旁边），所以：
 * - 在小岱页、大半屏开着、或有别的气泡正在冒时先记着这条链接，等位置空出来再冒；
 * - 气泡真挂上去那一刻才标记「已提醒」，被挡下、或关掉开关的那次不算提醒过。
 *
 * @param canShow 主界面此刻露着且不在小岱页（有地方画气泡）
 * @param focused 窗口此刻有焦点（默认读窗口信息；单测可直接传）
 */
@Composable
internal fun ClipboardLinkWatcher(canShow: Boolean, focused: Boolean = LocalWindowInfo.current.isWindowFocused) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(Unit) { ClipboardSchoolLink.load(context) }
    val enabled = ClipboardSchoolLink.enabled
    var pending by remember { mutableStateOf<String?>(null) }

    // 每次回到前台（RESUMED）且窗口有焦点读一次；开关一打开也立刻读一次。
    // 离开前台时 repeatOnLifecycle 把里面的协程取消，下次回前台再从头执行——这期间不读剪贴板。
    LaunchedEffect(enabled, focused, lifecycle) {
        if (!enabled || !focused) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            try {
                // 等这一帧画完再读：剪贴板检查不抢启动
                withFrameNanos { }
                val target = withContext(Dispatchers.IO) { ClipboardSchoolLink.findNew(context) }
                if (target != null) pending = target
                // 留在 RESUMED 里；下一次回前台由 repeatOnLifecycle 重新执行本块
                awaitCancellation()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 读剪贴板失败（厂商限制等）不影响盒子，也不记成「提醒过」
                android.util.Log.w("ClipboardLink", "检查剪贴板失败", e)
            }
        }
    }

    LaunchedEffect(pending, enabled, focused, canShow) {
        val target = pending ?: return@LaunchedEffect
        if (!enabled) {
            pending = null
            return@LaunchedEffect
        }
        if (!focused || !canShow) return@LaunchedEffect
        // 等气泡位空出来：别的气泡冒完、小岱页 / 大半屏收起、回到主界面。
        // 这里不盯 lifecycle 状态（读它会让本层随前后台重组）；回到前台时上面的读剪贴板协程会重新跑。
        snapshotFlow {
            focused && canShow && ProactiveBubbleHost.message == null && !ProactiveBubbleHost.autoSuppressed
        }.first { it }
        if (!enabled || ProactiveBubbleHost.message != null) return@LaunchedEffect
        ClipboardSchoolLink.markBubbled(context, target)
        ProactiveBubbleHost.message = clipboardLinkMessage(target)
        pending = null
    }
}
