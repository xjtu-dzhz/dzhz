package com.xjtu.toolbox.main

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Language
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.browser.CLIPBOARD_LINK_PROMPT
import com.xjtu.toolbox.browser.clipboardLinkDisplay
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.ui.overlay.OverlayLayer
import com.xjtu.toolbox.ui.overlay.rememberOverlayHost
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.abs
import kotlin.math.sign

/**
 * 剪贴板校园链接的底部消息条：**不在主界面时**（压栈子页、小岱页、大半屏小岱开着），
 * 或**主界面有半屏抽屉盖着底栏时**（见 [com.xjtu.toolbox.ui.overlay.OpenDrawers]）用它，
 * 不用子页的悬浮小岱球冒泡——球是页面的助手，不是通知位；小岱页 / 输入时底部消息条也不会压住输入框。
 * 主界面开着半屏抽屉时气泡位就在小岱球头顶、已经被抽屉盖住，所以同样换成这条消息条；
 * 消息条画在根部覆盖层里、层级高于抽屉，抽屉开着也看得到、点得到。
 *
 * 一条消息条只说一件事：左边是链接图标，中间是「剪贴板校园链接：域名…」（只露域名，不露路径和参数），
 * 右边一个箭头表示可点。点文字区直接进内置浏览器（external，带统一认证登录态），和主界面小岱气泡同一去处；
 * 右边的 × 直接关掉，也可以左右横滑把它滑走（见 [ClipboardLinkBarHost]）。
 * 几秒后自己收起；关掉 / 滑走 / 超时都算这一次复制已经提醒过（去重记在 [ClipboardSchoolLink]）。
 */
@Stable
internal object ClipboardLinkBar {
    /** 正在显示的那条链接（解析后的目标地址）；null = 没显示。 */
    var target by mutableStateOf<String?>(null)
        private set

    /** 第几次显示：同一条链接再次触发时也能重新计时、重播进场动画。 */
    var serial by mutableStateOf(0)
        private set

    fun show(link: String) {
        target = link
        serial++
    }

    fun clear() {
        target = null
    }
}

/** 消息条在屏幕上停多久：比小岱气泡（8 秒）短一点，够看清域名并点一下。 */
internal const val CLIPBOARD_LINK_BAR_MS = 6_000L

/**
 * 底部消息条宿主：盖在所有页面之上、底部对齐（避开系统导航条与输入法）。
 * [onOpen] 收到点按的链接，由宿主交给路由打开内置浏览器。
 *
 * 关掉的方式有三种：到点自动收起、点右侧的 ×、左右横滑。
 * 横滑时条跟手平移并渐隐；松手时滑过阈值（[SWIPE_DISMISS_DP]）或甩得够快就顺势滑出屏幕再收起，
 * 没滑够就弹回原位、不误关。竖滑不拦，留给下面的页面滚动。
 */
@Composable
internal fun ClipboardLinkBarHost(onOpen: (String) -> Unit) {
    if (ClipboardLinkBar.target == null) return
    // 主窗口有根部覆盖层（OverlayHost）时，消息条画到覆盖层里、层级压在 MorphSheet / 菜单这些同窗口抽屉之上：
    // 它们在 AppRoot 之后绘制，直接放在 AppRoot 末尾的消息条会被它们盖住。没有宿主（单测、桌面）时就地画。
    // 这一层是非交互的（触摸穿透到页面），只有消息条自己那块可点区域收触摸。
    if (rememberOverlayHost() != null) {
        OverlayLayer(interactive = false, zIndex = CLIPBOARD_LINK_BAR_Z_INDEX) {
            ClipboardLinkBarContent(onOpen)
        }
    } else {
        ClipboardLinkBarContent(onOpen)
    }
}

/**
 * 点了底部消息条（或主界面小岱气泡）里的剪贴板校园链接：
 * 先收起半屏小岱，再进内置浏览器（external，带统一认证登录态）。
 *
 * 半屏小岱开着时底部消息条就画在它面板上面，不先收掉的话浏览器页会被半屏小岱压在后面；
 * 别处（压栈子页、小岱整页）点开时半屏小岱本来就没开，置 false 也无副作用。
 */
internal fun openClipboardLink(link: String, collapsePidai: () -> Unit, open: (AppRoute) -> Unit) {
    ClipboardLinkBar.clear()
    collapsePidai()
    open(AppRoute.Browser(link, external = true))
}

@Composable
private fun ClipboardLinkBarContent(onOpen: (String) -> Unit) {
    val link = ClipboardLinkBar.target ?: return
    val serial = ClipboardLinkBar.serial
    var visible by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val dismissDistance = with(density) { SWIPE_DISMISS_DP.dp.toPx() }
    val flingVelocity = with(density) { SWIPE_FLING_VELOCITY_DP.dp.toPx() }

    // 到点自动收起（只收自己这条：期间换了新链接就不动它）
    LaunchedEffect(link, serial) {
        visible = true
        delay(CLIPBOARD_LINK_BAR_MS)
        visible = false
        delay(180)
        if (ClipboardLinkBar.target == link && ClipboardLinkBar.serial == serial) ClipboardLinkBar.clear()
    }
    // 手动关掉（× 或横滑）：先播退场动画再清，和自动收起的节奏一致
    val close: () -> Unit = {
        scope.launch {
            visible = false
            delay(180)
            if (ClipboardLinkBar.target == link && ClipboardLinkBar.serial == serial) ClipboardLinkBar.clear()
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
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { it / 2 },
            exit = fadeOut(tween(140)) + slideOutVertically(tween(160)) { it / 2 },
        ) {
            val shape = RoundedCornerShape(18.dp)
            val dark = MiuixTheme.colorScheme.background.luminance() < 0.5f
            var dragX by remember(link, serial) { mutableFloatStateOf(0f) }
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
                    .shadow(12.dp, shape)
                    .clip(shape)
                    .background(if (dark) MiuixTheme.colorScheme.surfaceContainerHighest else MiuixTheme.colorScheme.surfaceContainerHigh)
                    .graphicsLayer {
                        translationX = dragX
                        // 越滑越淡，松手弹回时跟着回来
                        val fraction = abs(dragX) / barWidth.coerceAtLeast(1).toFloat()
                        alpha = 1f - fraction.coerceIn(0f, 0.6f)
                    }
                    .draggable(
                        state = dragState,
                        orientation = Orientation.Horizontal,
                        onDragStopped = { velocity ->
                            val width = barWidth.coerceAtLeast(1).toFloat()
                            val x = dragX
                            if (abs(x) >= dismissDistance || abs(velocity) >= flingVelocity) {
                                // 滑够了：顺着滑的方向（没位移就看甩的方向）滑出屏幕再收起
                                val dir = when {
                                    abs(x) > 1f -> sign(x)
                                    velocity != 0f -> sign(velocity)
                                    else -> 1f
                                }
                                animate(initialValue = x, targetValue = dir * width, animationSpec = tween(160)) { value, _ -> dragX = value }
                                close()
                            } else {
                                // 没滑够：弹回原位，不算关掉
                                animate(initialValue = x, targetValue = 0f, animationSpec = tween(180)) { value, _ -> dragX = value }
                            }
                        },
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 文字区整块可点：打开内置浏览器
                Row(
                    Modifier
                        .weight(1f)
                        .clickable(role = Role.Button) { onOpen(link) }
                        .semantics { contentDescription = "打开剪贴板里的校园链接：$CLIPBOARD_LINK_PROMPT：${clipboardLinkDisplay(link)}" }
                        .padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Default.Language,
                        contentDescription = null,
                        tint = MiuixTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "$CLIPBOARD_LINK_PROMPT：${clipboardLinkDisplay(link)}",
                        style = MiuixTheme.textStyles.body2,
                        fontWeight = FontWeight.Medium,
                        color = MiuixTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        Icons.Default.ChevronRight,
                        contentDescription = null,
                        tint = MiuixTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                }
                // 关闭的叉：独立于文字区，点了只关掉消息条，不会打开链接
                Box(
                    Modifier
                        .size(48.dp)
                        .clickable(role = Role.Button, onClick = close)
                        .semantics { contentDescription = CLIPBOARD_LINK_BAR_CLOSE_DESC },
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

/** 横滑多远才算要关掉（松手时条的位移超过它就滑出去，否则弹回）。 */
private const val SWIPE_DISMISS_DP = 72f

/** 横甩多快算要关掉（dp/s）：轻轻一甩即使没滑够距离也顺势关掉。 */
private const val SWIPE_FLING_VELOCITY_DP = 700f

/** 关闭按钮的无障碍描述（测试也按它找）。 */
internal const val CLIPBOARD_LINK_BAR_CLOSE_DESC = "关闭提醒"

/** 消息条在根部覆盖层里的层级：高于同窗口抽屉 / 菜单 / 普通对话框（0），低于两步验证（100）。 */
private const val CLIPBOARD_LINK_BAR_Z_INDEX = 50f
