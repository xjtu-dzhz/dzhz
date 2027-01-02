package com.xjtu.toolbox.auth

import io.github.dzhz.ui.theme.DzhzTheme
import io.github.dzhz.ui.controls.Text
import io.github.dzhz.ui.controls.TextLinkDefaults
import io.github.dzhz.ui.controls.TextLink
import io.github.dzhz.ui.glass.tabContentBottomPadding
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.ui.components.JiaoxiaoxiAvatar
import com.xjtu.toolbox.account.ProfileInlineLoginState
import androidx.compose.foundation.layout.size
import com.xjtu.toolbox.account.l10n.AccountStrings
import com.xjtu.toolbox.ui.l10n.CommonStrings

/**
 * 整页的登录屏：登录前没有别的可看的端用（桌面、网页）。上方是应用图标和名称，中间是和手机同一张 [LoginCard]。
 * 空着账号或密码也能点登录，由 [onSubmit] 说明缺什么。
 */
@Composable
fun LoginScreen(
    title: String,
    username: String,
    onUsernameChange: (String) -> Unit,
    password: String,
    onPasswordChange: (String) -> Unit,
    state: LoginUiState,
    onSubmit: () -> Unit,
    /** 卡片底部说明密码存在哪儿。 */
    passwordHint: String,
    /** 身份（本科 / 研究生）：给了 [onAccountTypeChange] 才画选择条。 */
    accountType: AccountType = AccountType.UNDERGRADUATE,
    onAccountTypeChange: ((AccountType) -> Unit)? = null,
    onOpenSettings: (() -> Unit)? = null,
    onOpenAccounts: (() -> Unit)? = null,
) {
    val strings = AccountStrings.current
    val busy = state is LoginUiState.Submitting
    Box(
        modifier = Modifier.fillMaxSize().background(DzhzTheme.colors.page).imePadding(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .tabContentBottomPadding()
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            JiaoxiaoxiAvatar(Modifier.size(72.dp))
            Spacer(Modifier.height(12.dp))
            Text(title, style = DzhzTheme.type.large, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(24.dp))
            LoginCard(
                state = ProfileInlineLoginState(
                    username = username,
                    onUsernameChange = onUsernameChange,
                    password = password,
                    onPasswordChange = onPasswordChange,
                    isBusy = busy,
                    error = (state as? LoginUiState.Failed)?.message,
                    localHint = passwordHint,
                    onSubmit = onSubmit,
                ),
                // 窗口比手机宽得多，不限宽输入框会拉成一条线
                modifier = Modifier.widthIn(max = LoginCardMaxWidth),
                accountType = accountType,
                onAccountTypeChange = onAccountTypeChange,
            )
            if (onOpenSettings != null || onOpenAccounts != null) Row(Modifier.padding(top = 8.dp)) {
                onOpenSettings?.let { TextLink(text = CommonStrings.current.settings, onClick = it, enabled = !busy, contentPadding = TextLinkDefaults.TouchPadding) }
                onOpenAccounts?.let { TextLink(text = strings.title, onClick = it, enabled = !busy, contentPadding = TextLinkDefaults.TouchPadding) }
            }
        }
    }
}

/** 登录屏的状态。 */
sealed interface LoginUiState {
    /** 尚未提交（首次进入、或用户改过输入）。 */
    data object Idle : LoginUiState

    /** 正在提交（含 CAS 往返、可能的短信二验等待）。 */
    data object Submitting : LoginUiState

    /** 上一次提交失败。[message] 是给用户看的中文短句，不得含学号/姓名。 */
    data class Failed(val message: String) : LoginUiState
}
