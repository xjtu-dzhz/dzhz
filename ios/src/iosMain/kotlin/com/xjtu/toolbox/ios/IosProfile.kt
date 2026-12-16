package com.xjtu.toolbox.ios

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.account.AccountProfileContent
import com.xjtu.toolbox.account.ProfileMenuGroup
import com.xjtu.toolbox.account.profilePressOverlay
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.ui.components.CouiPreferenceSpec
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** iOS 的「我的」：组件与桌面、手机上的「我的」是同一份；账号信息来自服务端的账号表（打码学号）。 */
@Composable
internal fun IosProfileScreen(
    auth: IosAuth,
    bottomPadding: Dp,
    onNavigate: (AppRoute) -> Unit,
    onLogout: () -> Unit,
    onLogin: () -> Unit,
) {
    val loggedIn = auth.loggedIn
    val accountId = auth.activeAccountId.orEmpty()
    val accountCount = auth.accounts.accountList().size
    var confirmingLogout by remember { mutableStateOf(false) }

    AccountProfileContent(
        name = if (loggedIn) accountId else "未登录",
        accountId = accountId,
        subtitle = AccountContext.activeAccountType.displayName,
        accountCount = accountCount,
        bottomPadding = bottomPadding,
        onNavigate = onNavigate,
    ) {
        // 登录 / 退出登录单独一张：没登录时这一格是登录入口（主界面不拦，登录页只从这里进）；
        // 登录后是退出登录，危险操作不和日常入口挤在一组里
        ProfileMenuGroup {
            Box(
                Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = CouiPreferenceSpec.rowMinHeight)
                    .profilePressOverlay { if (loggedIn) confirmingLogout = true else onLogin() },
                contentAlignment = Alignment.Center,
            ) {
                val tint = if (loggedIn) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.primary
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (loggedIn) Icons.AutoMirrored.Filled.Logout else Icons.AutoMirrored.Filled.Login, null,
                        Modifier.size(CouiPreferenceSpec.iconSize),
                        tint = tint,
                    )
                    Spacer(Modifier.width(CouiPreferenceSpec.iconSpacing))
                    Text(
                        if (loggedIn) "退出登录" else "连接服务器并登录",
                        fontSize = CouiPreferenceSpec.titleSize,
                        fontWeight = FontWeight.Medium,
                        color = tint,
                    )
                }
            }
        }
    }

    if (confirmingLogout) {
        OverlayDialog(
            show = true,
            title = "退出登录？",
            summary = "服务器上保存的密码和登录状态会被删除。",
            onDismissRequest = { confirmingLogout = false },
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton(text = "取消", onClick = { confirmingLogout = false }, modifier = Modifier.weight(1f))
                TextButton(
                    text = "退出",
                    onClick = {
                        confirmingLogout = false
                        onLogout()
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                )
            }
        }
    }
}
