package com.xjtu.toolbox.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.account.l10n.AccountStrings
import com.xjtu.toolbox.ui.components.BuildNotice
import com.xjtu.toolbox.ui.components.LocalBuildNotices
import io.github.dzhz.ui.controls.ButtonPhase
import io.github.dzhz.ui.controls.Icon
import io.github.dzhz.ui.controls.PillButton
import io.github.dzhz.ui.controls.Text
import io.github.dzhz.ui.fields.TextField
import io.github.dzhz.ui.platform.sensitive
import io.github.dzhz.ui.surface.SolidCard
import io.github.dzhz.ui.theme.DzhzTheme
import io.github.dzhz.ui.controls.AppSegmentedTabs
import io.github.dzhz.ui.surface.bleed
import com.xjtu.toolbox.account.ProfileInlineLoginState

/** 整页登录时卡片的最大宽度。 */
val LoginCardMaxWidth = 420.dp

/** 统一身份认证的登录卡片，各端共用。 */
@Composable
fun LoginCard(
    state: ProfileInlineLoginState,
    modifier: Modifier = Modifier,
    accountType: AccountType = AccountType.UNDERGRADUATE,
    /** 给了才画「本科生 / 研究生」。 */
    onAccountTypeChange: ((AccountType) -> Unit)? = null,
) {
    val strings = AccountStrings.current
    SolidCard(modifier.fillMaxWidth(), padding = PaddingValues(20.dp)) {
        Text(
            state.title ?: strings.profileUnifiedLoginTitle,
            style = DzhzTheme.type.title,
            fontWeight = FontWeight.Bold,
        )
        Text(
            state.subtitle ?: strings.profileUnifiedLoginSubtitle,
            style = DzhzTheme.type.note,
            color = DzhzTheme.colors.muted,
        )
        BuildNotice(LocalBuildNotices.current.login, Modifier.padding(top = 12.dp))
        Spacer(Modifier.height(18.dp))
        onAccountTypeChange?.let { onChange ->
            val types = listOf(AccountType.UNDERGRADUATE, AccountType.POSTGRADUATE)
            AppSegmentedTabs(
                tabs = listOf(strings.accountTypeUndergraduate, strings.accountTypePostgraduate),
                selectedTabIndex = types.indexOf(accountType).coerceAtLeast(0),
                onTabSelected = { if (!state.isBusy) onChange(types[it]) },
                modifier = Modifier.bleed(16.dp),
            )
            Spacer(Modifier.height(12.dp))
        }
        TextField(
            value = state.username,
            onValueChange = state.onUsernameChange,
            label = strings.fieldUsernameLabel,
            singleLine = true,
            enabled = !state.isBusy,
            modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
        )
        Spacer(Modifier.height(12.dp))
        TextField(
            value = state.password,
            onValueChange = state.onPasswordChange,
            label = strings.fieldPasswordLabel,
            singleLine = true,
            enabled = !state.isBusy,
            modifier = Modifier.fillMaxWidth().sensitive(),
            password = true,
        )
        state.error?.let { msg ->
            Spacer(Modifier.height(6.dp))
            Text(
                msg,
                color = DzhzTheme.colors.danger,
                style = DzhzTheme.type.note,
                modifier = Modifier.padding(start = 4.dp),
            )
        }
        Spacer(Modifier.height(18.dp))
        PillButton(
            text = state.buttonLabel ?: strings.loginButton,
            onClick = state.onSubmit,
            modifier = Modifier.fillMaxWidth(),
            primary = true,
            phase = if (state.isBusy) ButtonPhase.Busy else ButtonPhase.Idle,
            progress = state.progress,
            busyText = state.busyText ?: strings.loginBusy,
        )
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Default.Lock,
                null,
                Modifier.size(12.dp),
                tint = DzhzTheme.colors.muted.copy(alpha = 0.6f),
            )
            Spacer(Modifier.width(4.dp))
            Text(
                state.localHint ?: strings.profileUnifiedPasswordLocalHint,
                style = DzhzTheme.type.note,
                color = DzhzTheme.colors.muted.copy(alpha = 0.6f),
                textAlign = TextAlign.Center,
            )
        }
    }
}
