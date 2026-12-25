package com.xjtu.toolbox.ios

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xjtu.toolbox.agent.AgentConfig
import com.xjtu.toolbox.agent.AgentScreen
import com.xjtu.toolbox.agent.AgentSettingsStandalone
import com.xjtu.toolbox.agent.LocalAgentPanel
import com.xjtu.toolbox.agent.PidaiHero
import com.xjtu.toolbox.agent.PokeWhisper
import com.xjtu.toolbox.agent.agentWelcomePlainHero
import com.xjtu.toolbox.shell.ShellPidaiSettings
import com.xjtu.toolbox.ui.glass.LocalContainerTopInset
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 小岱。整页与小岱踩出来的卡片共用：画在卡片里时只剩输入栏就不要标题行，首屏也不再画一只小岱。 */
@Composable
internal fun IosAgentPage(context: IosPageContext) {
    val host = context.workspace.agent as IosAgentHost
    val panel = LocalAgentPanel.current
    // 对话页把标题和两侧按钮送上来，标题跟着当前对话走
    var title by remember(host) { mutableStateOf(AgentConfig.DEFAULT_ASSISTANT_NAME) }
    var actions by remember(host) { mutableStateOf<(@Composable RowScope.() -> Unit)?>(null) }
    var navIcon by remember(host) { mutableStateOf<(@Composable () -> Unit)?>(null) }

    Column(Modifier.fillMaxSize()) {
        // 整页时让开状态栏；在卡片里外壳传的是 0，让开的是卡片把手那一截
        if (panel?.collapsed != true) Row(
            Modifier.fillMaxWidth().padding(top = context.topPadding + LocalContainerTopInset.current, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            navIcon?.invoke()
            Text(
                title,
                color = MiuixTheme.colorScheme.onSurface,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 12.dp),
            )
            Spacer(Modifier.weight(1f))
            actions?.invoke(this)
        }
        AgentScreen(
            host = host,
            imagePicker = rememberIosAgentImagePicker(host),
            voiceInput = rememberIosAgentVoice(host),
            extraBottomPadding = context.bottomPadding,
            onNavigate = context.open,
            onTitleChange = { title = it },
            onActionsChange = { actions = it },
            onNavIconChange = { navIcon = it },
            hero = { heading, facts, now ->
                if (panel != null) agentWelcomePlainHero(heading, facts, now) else PidaiHero(heading, facts, now)
            },
            pokeWhisper = { if (panel == null) PokeWhisper(it) },
            appearanceSection = if (context.demo != null) null else ({ ShellPidaiSettings() }),
        )
    }
}

/** 设置里的「小岱」一页。形象是整台设备一份，演示账号不显示。 */
@Composable
internal fun IosAgentSettings(workspace: IosWorkspace, onBack: () -> Unit) {
    AgentSettingsStandalone(
        host = workspace.agent,
        onBack = onBack,
        appearanceSection = if (workspace.demo != null) null else ({ ShellPidaiSettings() }),
    )
}
