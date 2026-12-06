package com.xjtu.toolbox.dev

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.community.ConfirmDialog
import com.xjtu.toolbox.settings.SettingsSubPage
import com.xjtu.toolbox.ui.components.ArrowPreference
import com.xjtu.toolbox.ui.components.CouiSettingsCard
import com.xjtu.toolbox.ui.components.SwitchPreference

@Composable
internal fun DeveloperOptionsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var master by remember { mutableStateOf(DemoOptions.enabled) }
    var confirming by remember { mutableStateOf(false) }
    fun failure() = Toast.makeText(context, "保存失败，请重试", Toast.LENGTH_SHORT).show()
    fun close() {
        if (master || DemoOptions.disable(context)) onBack() else failure()
    }
    BackHandler { if (confirming) confirming = false else close() }
    SettingsSubPage(title = "开发者选项", onBack = ::close) {
        CouiSettingsCard {
            SwitchPreference(
                title = "开发者选项",
                checked = master,
                onCheckedChange = { master = it },
            )
        }
        if (master) {
            Spacer(Modifier.height(12.dp))
            CouiSettingsCard {
                ArrowPreference(
                    title = "添加演示账号",
                    enabled = !DemoOptions.demo,
                    onClick = { confirming = true },
                )
            }
        }
        if (confirming) {
            ConfirmDialog(
                title = "进入小岱演示？",
                summary = "演示课表使用本地样例。退出演示后可继续使用原账号。",
                confirm = "进入演示",
                onDismiss = { confirming = false },
                onConfirm = {
                    if (DemoOptions.enter(context)) confirming = false else failure()
                },
            )
        }
    }
}
