package com.xjtu.toolbox.main

import com.xjtu.toolbox.core.l10n.CoreStrings
import io.github.dzhz.ui.overlay.DialogButtons
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import io.github.dzhz.ui.platform.BackHandler
import io.github.dzhz.ui.overlay.RoundDialog
import kotlinx.coroutines.flow.StateFlow

/** 某个站点登录失败、疑似密码已改：暂停其他系统的自动登录，提示去更新密码。什么时候弹由各端决定。 */
@Composable
fun PasswordInvalidatedDialog(
    /** 触发的那个站点。 */
    siteName: String,
    onDismiss: () -> Unit,
    onUpdatePassword: () -> Unit,
) {
    val strings = CoreStrings.current
    BackHandler(onBack = onDismiss)
    RoundDialog(
        show = true,
        title = strings.passwordInvalidatedTitle,
        summary = strings.passwordInvalidatedSummary(siteName),
        onDismissRequest = onDismiss,
    ) {
        DialogButtons(
            strings.passwordInvalidatedUpdate,
            {
                onDismiss()
                onUpdatePassword()
            },
            cancel = strings.passwordInvalidatedLater,
            onCancel = onDismiss,
        )
    }
}

/** [rejectedBy] 是触发熔断的站点名，没有熔断时为 null 或空串。新亮起一次弹一次，点了「稍后」不再弹。 */
@Composable
fun PasswordInvalidatedHost(rejectedBy: StateFlow<String?>, onUpdatePassword: () -> Unit) {
    var site by remember(rejectedBy) { mutableStateOf<String?>(null) }
    LaunchedEffect(rejectedBy) { rejectedBy.collect { site = it?.ifEmpty { null } } }
    site?.let { PasswordInvalidatedDialog(it, onDismiss = { site = null }, onUpdatePassword = onUpdatePassword) }
}
