package com.xjtu.toolbox.dev

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.ui.components.AppPageScaffold
import com.xjtu.toolbox.ui.components.ArrowPreference
import com.xjtu.toolbox.ui.components.CouiSettingsCard
import com.xjtu.toolbox.ui.components.SwitchPreference
import com.xjtu.toolbox.ui.glass.GlassTopAppBar
import com.xjtu.toolbox.ui.glass.rememberCouiTopAppBarScrollBehavior
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog

@Composable
internal fun DeveloperOptionsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var master by remember { mutableStateOf(DemoOptions.enabled) }
    var confirming by remember { mutableStateOf(false) }
    val scroll = rememberCouiTopAppBarScrollBehavior()
    fun failure() = Toast.makeText(context, "保存失败，请重试", Toast.LENGTH_SHORT).show()
    fun close() {
        if (master || DemoOptions.disable(context)) onBack() else failure()
    }
    BackHandler { close() }
    AppPageScaffold(topBar = { GlassTopAppBar("开发者选项", null, scroll, ::close) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(16.dp)) {
            CouiSettingsCard {
                SwitchPreference(
                    title = "开发者选项",
                    summary = "关闭并返回后，重置本页选项",
                    checked = master,
                    onCheckedChange = { master = it },
                )
                if (master) ArrowPreference(
                    title = "添加演示用假账号「小岱」",
                    summary = if (DemoOptions.demo) "演示账号已启用" else "用虚构数据体验课表、考试和教材",
                    onClick = { if (!DemoOptions.demo) confirming = true },
                )
            }
        }
    }
    if (confirming) OverlayDialog(
        show = true,
        title = "进入小岱演示？",
        summary = "演示课表使用本地样例。退出演示后可返回盒子继续使用原账号。",
        onDismissRequest = { confirming = false },
    ) {
        TextButton(text = "取消", onClick = { confirming = false })
        TextButton(text = "进入演示", onClick = {
            if (DemoOptions.enter(context)) confirming = false else failure()
        })
    }
}
