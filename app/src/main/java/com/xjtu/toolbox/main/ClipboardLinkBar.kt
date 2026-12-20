package com.xjtu.toolbox.main

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.Language
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.browser.CLIPBOARD_LINK_PROMPT
import com.xjtu.toolbox.browser.clipboardLinkDisplay
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 剪贴板校园链接的底部消息条：**不在主界面时**（压栈子页、小岱页、大半屏小岱开着）用它，
 * 不用子页的悬浮小岱球冒泡——球是页面的助手，不是通知位；小岱页 / 输入时底部消息条也不会压住输入框。
 *
 * 一条消息条只说一件事：左边是链接图标，中间是「剪贴板校园链接：域名…」（只露域名，不露路径和参数），
 * 右边一个箭头表示可点。点它直接进内置浏览器（external，带统一认证登录态），和主界面小岱气泡同一去处。
 * 几秒后自己收起；收起后不再为同一条链接显示（去重记在 [ClipboardSchoolLink]）。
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
 */
@Composable
internal fun ClipboardLinkBarHost(onOpen: (String) -> Unit) {
    val link = ClipboardLinkBar.target ?: return
    val serial = ClipboardLinkBar.serial
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(link, serial) {
        visible = true
        delay(CLIPBOARD_LINK_BAR_MS)
        visible = false
        delay(180)
        // 到点收起：只收自己这条（期间换了新链接就不动它）
        if (ClipboardLinkBar.target == link && ClipboardLinkBar.serial == serial) ClipboardLinkBar.clear()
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
            Row(
                Modifier
                    .widthIn(max = 480.dp)
                    .fillMaxWidth()
                    .shadow(12.dp, shape)
                    .clip(shape)
                    .background(if (dark) MiuixTheme.colorScheme.surfaceContainerHighest else MiuixTheme.colorScheme.surfaceContainerHigh)
                    .clickable(role = Role.Button) { onOpen(link) }
                    .semantics { contentDescription = "打开剪贴板里的校园链接：$CLIPBOARD_LINK_PROMPT：${clipboardLinkDisplay(link)}" }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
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
        }
    }
}
