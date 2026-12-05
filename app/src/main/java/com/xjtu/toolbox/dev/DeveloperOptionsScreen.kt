package com.xjtu.toolbox.dev

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Face
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.settings.SettingsColors
import com.xjtu.toolbox.settings.SettingsIcon
import com.xjtu.toolbox.ui.components.AppPageScaffold
import com.xjtu.toolbox.ui.components.ArrowPreference
import com.xjtu.toolbox.ui.components.CouiSettingsCard
import com.xjtu.toolbox.ui.components.SmallTitle
import com.xjtu.toolbox.ui.components.SwitchPreference
import com.xjtu.toolbox.ui.glass.GlassTopAppBar
import com.xjtu.toolbox.ui.glass.glassTop
import com.xjtu.toolbox.ui.glass.rememberPageGlass
import com.xjtu.toolbox.ui.glass.rememberCouiTopAppBarScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical

/**
 * 开发者选项页（#843）。
 *
 * 主开关语义：
 * - 页内关掉 → 下方选项立即隐藏但**值保留**（防误触再打开不用重配）；
 * - 关着正常退出（[exit]）→ 落盘 false 并重置全部子开关；
 * - 异常退出（进程被杀，不触发 [exit]）→ 主开关保持原值（"忽略开关的更改"）。
 * - 下方具体选项不受影响，始终即时落盘生效。
 */
@Composable
fun DeveloperOptionsScreen(
    store: DemoModeStore,
    onBack: () -> Unit,
) {
    // 主开关的工作副本：进页时从落盘值拷贝。**不用 rememberSaveable**——进程被杀后
    // 恢复页内未提交的 false 会违背「异常退出忽略开关更改」的语义，必须回读落盘值；
    // 配置变更（旋转）同理，回到落盘值是可接受的一致行为（#843 CodeRabbit）
    var masterOn by remember { mutableStateOf(store.masterEnabled) }
    var showDemoDialog by remember { mutableStateOf(false) }

    val context = LocalContext.current
    fun showCleanupError() {
        android.widget.Toast.makeText(context, "未能保存校园卡缓存清理结果，请重试", android.widget.Toast.LENGTH_SHORT).show()
    }
    fun exit() {
        if (store.commitMasterOnExit(masterOn)) onBack()
        else showCleanupError()
    }

    // 系统返回键/返回手势与顶栏返回走同一条提交语义（#843 CodeRabbit）
    androidx.activity.compose.BackHandler { exit() }

    val glass = rememberPageGlass()
    val scroll = rememberCouiTopAppBarScrollBehavior()
    AppPageScaffold(topBar = { GlassTopAppBar("开发者选项", glass = glass, scrollBehavior = scroll, onBack = { exit() }) }) { padding ->
        LazyColumn(
            Modifier
                .fillMaxSize()
                .overScrollVertical(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp, padding.glassTop(glass) + 12.dp, 16.dp, 24.dp),
        ) {
            item {
                SmallTitle("调试")
                CouiSettingsCard {
                    SwitchPreference(
                        title = "开发者选项",
                        summary = "关闭并退出本页会隐藏本组并重置内部所有开关",
                        checked = masterOn,
                        startAction = { SettingsIcon(Icons.Default.Build, SettingsColors.Teal) },
                        onCheckedChange = { on -> masterOn = on },
                    )
                    if (masterOn) {
                        ArrowPreference(
                            title = "添加演示用假账号「小岱」",
                            summary = if (store.demoAccountEnabled) "已激活：相关页面显示演示数据（学号 8073686573）"
                            else "一套自洽的假信息，用于真机演示与测试",
                            startAction = { SettingsIcon(Icons.Default.Face, SettingsColors.Orange) },
                            onClick = { showDemoDialog = true },
                        )
                        Text(
                            "具体选项即时落盘生效；关闭主开关后本页隐藏它们但保留值，关着退出才整体重置。",
                            style = MiuixTheme.textStyles.footnote2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                    }
                }
            }
        }
    }

    if (showDemoDialog) {
        OverlayDialog(
            show = true,
            title = "添加演示用假账号「小岱」？",
            summary = "激活后，学籍卡、成长支持资料、校园卡余额与流水、成绩、课表、考试安排等页面将显示演示账号「小岱」（学号 8073686573）的一套假信息，真实数据不再出现在界面上。\n\n" +
                "假数据只在演示期间生效：不发请求、不写真实缓存，关闭开关即恢复；关闭后重新显示原有缓存。\n\n" +
                "注意：演示期间请勿进行会产生真实记录的操作（如借书、缴费）。",
            onDismissRequest = { showDemoDialog = false },
        ) {
            Row(Modifier.fillMaxWidth()) {
                TextButton(
                    text = "取消",
                    onClick = { showDemoDialog = false },
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(20.dp))
                TextButton(
                    text = "激活演示",
                    onClick = {
                        if (store.setDemoAccount(true)) {
                            showDemoDialog = false
                            android.widget.Toast.makeText(context, "演示账号「小岱」已激活", android.widget.Toast.LENGTH_SHORT).show()
                        } else showCleanupError()
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
