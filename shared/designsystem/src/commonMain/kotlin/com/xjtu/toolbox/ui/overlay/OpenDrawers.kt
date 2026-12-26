package com.xjtu.toolbox.ui.overlay

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.ui.components.LayerColors
import com.xjtu.toolbox.ui.components.LocalPageVisible
import com.xjtu.toolbox.util.singletonState

/**
 * 此刻开着的半屏抽屉（[RoundSheet]、[MorphSheet]）有几个。
 *
 * 底栏小岱球和它头顶的气泡都画在抽屉下面：抽屉一出来，气泡冒在那颗球上就被盖住、看不见了。
 * 所以有抽屉开着时，剪贴板校园链接不再走小岱气泡，改走底部消息条（画在抽屉上面，见 [AboveOverlays]）；
 * 主动提醒（升学提醒这类）只有气泡这一种形态，抽屉开着时先不冒（`autoSuppressed`），关了下一轮再冒。
 *
 * 只在抽屉所属的页面真显示着时才计数（见 [TrackOpenDrawer]）：底栏别的页在后台提前落地、
 * 抽屉状态还留着时，不该影响主界面上的提醒。
 *
 * 窗口里没有覆盖层宿主时，抽屉只能 **另开一个窗口**，主窗口里的消息条会被它整个挡住。这类单独记在 [anyWindowOpen]，
 * 让监听器把提醒先留着不显示，等抽屉关了再提醒——宁可晚一拍，也不要把提醒记成「已提醒」却没人看见。
 */
object OpenDrawers {
    private var count by singletonState { mutableIntStateOf(0) }
    private var windowCount by singletonState { mutableIntStateOf(0) }

    /** 此刻至少开着一个抽屉。在组合里读会跟着开关重组。 */
    val anyOpen: Boolean get() = count > 0

    /** 此刻有自带独立窗口的抽屉开着（主窗口里的东西都画在它下面）。 */
    val anyWindowOpen: Boolean get() = windowCount > 0

    internal fun opened(separateWindow: Boolean) {
        count++
        if (separateWindow) windowCount++
    }

    internal fun closed(separateWindow: Boolean) {
        count = (count - 1).coerceAtLeast(0)
        if (separateWindow) windowCount = (windowCount - 1).coerceAtLeast(0)
    }
}

/**
 * 让 [show] 为真的这段时间算作「开着一个抽屉」。
 *
 * 页面被切走（`LocalPageVisible` 为假）时[OpenDrawers] 不再计数：抽屉本身也可能还挂着，
 * 但那不是主界面该让位的理由。重新切回来、抽屉还开着时会再登记一次。
 *
 * @param separateWindow 这个抽屉是不是另开了一个窗口：是的话主窗口里的底部消息条
 *   也会被它挡住，监听器会把提醒留到它关了再显示。
 */
@Composable
fun TrackOpenDrawer(show: Boolean, separateWindow: Boolean = false) {
    val pageVisible = LocalPageVisible.current.value
    val tracked = show && pageVisible
    DisposableEffect(tracked, separateWindow) {
        if (tracked) OpenDrawers.opened(separateWindow)
        onDispose { if (tracked) OpenDrawers.closed(separateWindow) }
    }
}

/**
 * 底部抽屉的统一入口，画的是 [RoundSheet]：调用处沿用 MIUIX `OverlayBottomSheet` 的参数名，换个 import 就行。
 * 在 [OpenDrawers] 里登记也由它带着。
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
    halfFirst: Boolean = true,
    content: @Composable () -> Unit,
) = RoundSheet(
    show = show,
    onDismissRequest = onDismissRequest ?: {},
    title = title,
    modifier = modifier,
    allowDismiss = allowDismiss && onDismissRequest != null,
    halfFirst = halfFirst,
    backgroundColor = backgroundColor ?: LayerColors.sheet,
    sideMargin = insideMargin?.width ?: 20.dp,
    dim = enableWindowDim,
    content = content,
)
