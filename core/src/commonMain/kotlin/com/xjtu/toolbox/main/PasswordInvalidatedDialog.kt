package com.xjtu.toolbox.main

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.platform.BackHandler
import com.xjtu.toolbox.ui.components.PillButton
import com.xjtu.toolbox.ui.overlay.RoundDialog

/** 某个站点登录失败、疑似密码已改：暂停其他系统的自动登录，提示去更新密码。什么时候弹由各端决定。 */
@Composable
fun PasswordInvalidatedDialog(
    /** 触发的那个站点。 */
    siteName: String,
    onDismiss: () -> Unit,
    onUpdatePassword: () -> Unit,
) {
    BackHandler(onBack = onDismiss)
    RoundDialog(
        show = true,
        title = "登录密码可能已变更",
        summary = "「$siteName」登录失败，已暂停自动登录以免账号被锁，请更新密码。",
        onDismissRequest = onDismiss,
    ) {
        Row(Modifier.fillMaxWidth()) {
            PillButton(text = "稍后", onClick = onDismiss, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(20.dp))
            PillButton(
                text = "去更新密码",
                onClick = {
                    onDismiss()
                    onUpdatePassword()
                },
                modifier = Modifier.weight(1f),
                primary = true,
            )
        }
    }
}
