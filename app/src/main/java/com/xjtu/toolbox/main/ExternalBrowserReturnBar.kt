package com.xjtu.toolbox.main

import android.content.ComponentName
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.browser.launchExternalBrowser
import com.xjtu.toolbox.platform.showBriefMessage
import com.xjtu.toolbox.ui.components.BottomDock
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

/**
 * 外部浏览器登录重定向回弹触发熔断后的底部回跳提示条（#1275 方案 A）。
 *
 * 只展示目标浏览器名称与规范化域名（绝不展示路径、参数或一次性 `ticket`），
 * 点击后不重新建立外放租约、直接原样显式回跳原浏览器；支持 × 关闭、横滑关闭与超时自动收起。
 */
@Stable
internal object ExternalBrowserReturnBar {
    internal data class Pending(
        val url: String,
        val component: ComponentName,
        val browserLabel: String,
        val host: String,
    )

    var pending by mutableStateOf<Pending?>(null)
        private set

    var serial by mutableIntStateOf(0)
        private set

    fun show(url: String, component: ComponentName, browserLabel: String) {
        val host = url.toHttpUrlOrNull()?.host.orEmpty()
        pending = Pending(url = url, component = component, browserLabel = browserLabel, host = host)
        serial++
    }

    fun clear() {
        pending = null
        serial++
    }
}

internal const val EXTERNAL_BROWSER_RETURN_BAR_MS = 12_000L

@Composable
internal fun ExternalBrowserReturnBarHost(window: Any? = LocalWindowInfo.current) {
    if (!LocalWindowInfo.current.isWindowFocused) return
    val item = ExternalBrowserReturnBar.pending ?: return
    val displaySerial = ExternalBrowserReturnBar.serial
    ExternalBrowserReturnBarContent(item = item, displaySerial = displaySerial, dockTopPx = BottomDock.topIn(window))
}

@Composable
private fun ExternalBrowserReturnBarContent(
    item: ExternalBrowserReturnBar.Pending,
    displaySerial: Int,
    dockTopPx: Int?,
) {
    val context = LocalContext.current
    var visible by remember(displaySerial) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val dismissDistance = with(density) { SWIPE_DISMISS_DP.dp.toPx() }
    val flingVelocity = with(density) { SWIPE_FLING_VELOCITY_DP.dp.toPx() }
    val dockGapPx = with(density) { DOCK_GAP_DP.dp.toPx() }
    var areaBottomPx by remember { mutableFloatStateOf(0f) }

    val labelText = if (item.host.isNotBlank()) {
        "继续在 ${item.browserLabel} 打开 ${item.host}"
    } else {
        "继续在 ${item.browserLabel} 打开"
    }

    LaunchedEffect(displaySerial) {
        visible = true
        delay(EXTERNAL_BROWSER_RETURN_BAR_MS)
        visible = false
        delay(180)
        if (ExternalBrowserReturnBar.serial == displaySerial) ExternalBrowserReturnBar.clear()
    }

    val close: () -> Unit = {
        scope.launch {
            visible = false
            delay(180)
            if (ExternalBrowserReturnBar.serial == displaySerial) ExternalBrowserReturnBar.clear()
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .imePadding()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .onGloballyPositioned { areaBottomPx = it.boundsInWindow().bottom },
        ) {
            AnimatedVisibility(
                visible = visible,
                enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { it / 2 },
                exit = fadeOut(tween(140)) + slideOutVertically(tween(160)) { it / 2 },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .offset {
                        val lift = if (dockTopPx != null && areaBottomPx > 0f) {
                            (areaBottomPx - dockTopPx + dockGapPx).coerceAtLeast(0f)
                        } else 0f
                        IntOffset(0, -lift.roundToInt())
                    },
            ) {
                val shape = RoundedCornerShape(18.dp)
                val dark = MiuixTheme.colorScheme.background.luminance() < 0.5f
                var dragX by remember(displaySerial) { mutableFloatStateOf(0f) }
                var barWidth by remember { mutableIntStateOf(0) }
                val dragState = rememberDraggableState { delta ->
                    val max = barWidth.coerceAtLeast(1).toFloat()
                    dragX = (dragX + delta).coerceIn(-max, max)
                }
                Row(
                    Modifier
                        .widthIn(max = 480.dp)
                        .fillMaxWidth()
                        .onSizeChanged { barWidth = it.width }
                        .graphicsLayer {
                            translationX = dragX
                            val fraction = abs(dragX) / barWidth.coerceAtLeast(1).toFloat()
                            alpha = 1f - fraction.coerceIn(0f, 0.6f)
                        }
                        .shadow(12.dp, shape)
                        .clip(shape)
                        .background(if (dark) MiuixTheme.colorScheme.surfaceContainerHighest else MiuixTheme.colorScheme.surfaceContainerHigh)
                        .draggable(
                            state = dragState,
                            orientation = Orientation.Horizontal,
                            onDragStopped = { velocity ->
                                val width = barWidth.coerceAtLeast(1).toFloat()
                                val x = dragX
                                if (abs(x) >= dismissDistance || abs(velocity) >= flingVelocity) {
                                    val dir = when {
                                        abs(x) > 1f -> sign(x)
                                        velocity != 0f -> sign(velocity)
                                        else -> 1f
                                    }
                                    animate(initialValue = x, targetValue = dir * width, animationSpec = tween(160)) { value, _ -> dragX = value }
                                    close()
                                } else {
                                    animate(initialValue = x, targetValue = 0f, animationSpec = tween(180)) { value, _ -> dragX = value }
                                }
                            },
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        Modifier
                            .weight(1f)
                            .clickable(role = Role.Button) {
                                ExternalBrowserReturnBar.clear()
                                if (!launchExternalBrowser(context, item.url, item.component, recordLease = false, newTask = true)) {
                                    showBriefMessage("没有可用的浏览器")
                                }
                            }
                            .semantics { contentDescription = labelText }
                            .padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = null,
                            tint = MiuixTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            labelText,
                            style = MiuixTheme.textStyles.body2,
                            fontWeight = FontWeight.Medium,
                            color = MiuixTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Box(
                        Modifier
                            .size(48.dp)
                            .clickable(role = Role.Button, onClick = close)
                            .semantics { contentDescription = RETURN_BAR_CLOSE_DESC },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = null,
                            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

private const val SWIPE_DISMISS_DP = 72f
private const val SWIPE_FLING_VELOCITY_DP = 700f
private const val DOCK_GAP_DP = 12f
internal const val RETURN_BAR_CLOSE_DESC = "关闭回跳提示"
