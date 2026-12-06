package com.xjtu.toolbox.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Settings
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
import com.xjtu.toolbox.account.PROFILE_GAP
import com.xjtu.toolbox.account.ProfileAccountsRow
import com.xjtu.toolbox.account.ProfileDownloadsRow
import com.xjtu.toolbox.account.ProfileFeedbackRow
import com.xjtu.toolbox.account.ProfileHeroCard
import com.xjtu.toolbox.account.ProfileMenuGroup
import com.xjtu.toolbox.account.ProfileMenuRow
import com.xjtu.toolbox.account.ProfileTipsRow
import com.xjtu.toolbox.account.profilePressOverlay
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.settings.SettingsColors
import com.xjtu.toolbox.ui.adaptive.readableWidth
import com.xjtu.toolbox.ui.components.CouiPreferenceSpec
import com.xjtu.toolbox.ui.components.CouiSectionDivider
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 桌面端的「我的」：当前账号、账号管理、常用入口、设置与退出。组件与手机上的「我的」是同一份。 */
@Composable
internal fun DesktopProfileScreen(
    auth: DesktopAuth,
    bottomPadding: Dp,
    onNavigate: (AppRoute) -> Unit,
    onLogout: () -> Unit,
    onOpenDemo: (() -> Unit)? = null,
) {
    val accountId = auth.activeAccountId.orEmpty()
    val account = remember(accountId) { auth.accountStore.get(accountId) }
    val accountCount = remember(accountId) { auth.accountStore.list().size }
    val name = account?.nickname?.takeIf { it.isNotBlank() } ?: accountId
    var confirmingLogout by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier
                .readableWidth()
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = bottomPadding + 12.dp),
            verticalArrangement = Arrangement.spacedBy(PROFILE_GAP),
        ) {
            ProfileHeroCard(
                isLoggedIn = accountId.isNotEmpty(),
                name = name,
                subtitle = listOfNotNull(accountId.takeIf { it != name }, account?.accountType?.displayName).joinToString("\n"),
                tags = emptyList(),
                avatar = null,
                avatarVersion = 0,
                onClick = { onNavigate(AppRoute.Accounts) },
            )
            ProfileMenuGroup {
                ProfileAccountsRow(SettingsColors.Indigo, accountCount, onNavigate)
                CouiSectionDivider()
                ProfileDownloadsRow(SettingsColors.Orange, null, onNavigate)
                CouiSectionDivider()
                ProfileTipsRow(SettingsColors.Orange, onNavigate)
            }
            ProfileMenuGroup {
                ProfileFeedbackRow(SettingsColors.Blue, onNavigate)
                CouiSectionDivider()
                ProfileMenuRow(
                    Icons.Default.Forum, SettingsColors.Teal, "社区", subtitle = "提建议 · 报问题",
                    onClick = { onNavigate(AppRoute.Community) }, route = AppRoute.Community,
                )
            }
            ProfileMenuGroup {
                ProfileMenuRow(
                    Icons.Default.Settings, SettingsColors.Purple, "设置", subtitle = "外观、连接、课表来源、数据存档",
                    onClick = { onNavigate(AppRoute.Settings) }, route = AppRoute.Settings,
                )
            }
            onOpenDemo?.let { TextButton(text = "体验演示账号", onClick = it) }
            // 退出登录单独一张：危险操作不和日常入口挤在一组里
            ProfileMenuGroup {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = CouiPreferenceSpec.rowMinHeight)
                        .profilePressOverlay { confirmingLogout = true },
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.AutoMirrored.Filled.Logout, null,
                            Modifier.size(CouiPreferenceSpec.iconSize),
                            tint = MiuixTheme.colorScheme.error,
                        )
                        Spacer(Modifier.width(CouiPreferenceSpec.iconSpacing))
                        Text(
                            "退出当前账号",
                            fontSize = CouiPreferenceSpec.titleSize,
                            fontWeight = FontWeight.Medium,
                            color = MiuixTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
    }

    if (confirmingLogout) {
        OverlayDialog(
            show = true,
            title = "退出当前账号？",
            summary = "本机保存的密码和登录状态会被删除；还有其他账号时会自动切换过去。",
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
