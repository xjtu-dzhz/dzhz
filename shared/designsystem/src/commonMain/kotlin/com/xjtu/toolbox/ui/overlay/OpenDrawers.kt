package com.xjtu.toolbox.ui.overlay

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import com.xjtu.toolbox.ui.components.LocalPageVisible
import com.xjtu.toolbox.util.singletonState
import top.yukonga.miuix.kmp.layout.BottomSheetDefaults
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet as MiuixOverlayBottomSheet

/**
 * 此刻开着的底部抽屉（MIUIX 的 OverlayBottomSheet / WindowBottomSheet、同窗口的 MorphSheet 这些）有几个。
 *
 * 底栏小岱球和它头顶的气泡都画在抽屉下面：抽屉一出来，气泡冒在那颗球上就被盖住、看不见了。
 * 主界面据此让气泡让位：剪贴板提醒先压着，等抽屉收起再冒；主动提醒这一轮跳过，抽屉关了下一轮再说。
 * 以前只认「主页设置」一个抽屉，别的抽屉（通知来源、通知规则、收纳设置……）开着时照样冒泡，所以这里统一登记。
 *
 * 只在抽屉所属的页面真显示着时才计数（见 [TrackOpenDrawer]）：底栏别的页在后台提前落地、
 * 抽屉状态还留着时，不该拦住主界面上的气泡。
 */
object OpenDrawers {
    private var count by singletonState { mutableIntStateOf(0) }

    /** 此刻至少开着一个抽屉。在组合里读会跟着开关重组。 */
    val anyOpen: Boolean get() = count > 0

    internal fun opened() {
        count++
    }

    internal fun closed() {
        count = (count - 1).coerceAtLeast(0)
    }
}

/**
 * 让 [show] 为真的这段时间算作「开着一个抽屉」。
 *
 * 页面被切走（`LocalPageVisible` 为假）时[OpenDrawers] 不再计数：抽屉本身也可能还挂着，
 * 但那不是主界面该让位的理由。重新切回来、抽屉还开着时会再登记一次。
 */
@Composable
fun TrackOpenDrawer(show: Boolean) {
    val pageVisible = LocalPageVisible.current.value
    val tracked = show && pageVisible
    DisposableEffect(tracked) {
        if (tracked) OpenDrawers.opened()
        onDispose { if (tracked) OpenDrawers.closed() }
    }
}

/**
 * 底部抽屉的统一入口：参数和 MIUIX 的 `OverlayBottomSheet` 一一对应（只列调用处用到的那些），
 * 只多做一件事——在 [OpenDrawers] 里登记「开着一个抽屉」，让主界面的小岱气泡让位。
 * 用法与直接调 MIUIX 完全一样：
 *
 * ```
 * OverlayBottomSheet(show = show, title = "通知来源", onDismissRequest = onDismiss) { … }
 * ```
 *
 * 名字沿用 MIUIX 的，调用处只换 import（`top.yukonga.miuix.kmp.overlay.OverlayBottomSheet`
 * → `com.xjtu.toolbox.ui.overlay.OverlayBottomSheet`），门槛最低、也最不容易漏掉新加的抽屉。
 */
@Composable
fun OverlayBottomSheet(
    show: Boolean,
    onDismissRequest: (() -> Unit)? = null,
    title: String? = null,
    modifier: Modifier = Modifier,
    backgroundColor: Color? = null,
    insideMargin: DpSize? = null,
    enableWindowDim: Boolean = true,
    allowDismiss: Boolean = true,
    content: @Composable () -> Unit,
) {
    TrackOpenDrawer(show)
    MiuixOverlayBottomSheet(
        show = show,
        modifier = modifier,
        title = title,
        backgroundColor = backgroundColor ?: BottomSheetDefaults.backgroundColor(),
        enableWindowDim = enableWindowDim,
        insideMargin = insideMargin ?: BottomSheetDefaults.insideMargin,
        onDismissRequest = onDismissRequest,
        allowDismiss = allowDismiss,
        content = content,
    )
}