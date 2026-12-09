package com.xjtu.toolbox.jiaocai1

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.agent.AgentPendingPrompt
import com.xjtu.toolbox.agent.attachTextbookPageImage
import com.xjtu.toolbox.auth.AppLoginState
import com.xjtu.toolbox.dev.DemoOptions
import com.xjtu.toolbox.main.AgentRoutePage
import com.xjtu.toolbox.main.AppRouter
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.platform.showBriefMessage
import com.xjtu.toolbox.plugin.PluginReaderAssistant
import com.xjtu.toolbox.plugin.PluginReaderPresentation
import com.xjtu.toolbox.ui.LocalIsWideLayout
import com.xjtu.toolbox.ui.isWideLayout
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun AndroidTextbookAgentLayout(
    assistant: PluginReaderAssistant?,
    loginState: AppLoginState,
    router: AppRouter,
    reader: @Composable (Jiaocai1AskAgent?) -> Unit,
) {
    val context = LocalContext.current
    val epoch = AccountContext.switchEpoch
    val inbox = remember(epoch) { AgentPendingPrompt.LocalInbox() }
    val savedPane = rememberSaveableStateHolder()
    var sidebarOpen by rememberSaveable(epoch) { mutableStateOf(false) }
    val currentAssistant by rememberUpdatedState(assistant)
    DisposableEffect(inbox) { onDispose { inbox.clear() } }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = isWideLayout() && maxWidth >= 840.dp
        val wideNow by rememberUpdatedState(wide)
        val showSidebar = assistant != null && wide && sidebarOpen
        val sidebarWidth = (maxWidth * 0.42f).coerceIn(340.dp, 520.dp)
        BackHandler(enabled = showSidebar) { sidebarOpen = false }

        val ask: Jiaocai1AskAgent? = if (assistant != null) ask@{ label, loadPage ->
            val account = AccountContext.activeAccountId
            val generation = DemoOptions.generation
            val current = {
                assistant == currentAssistant && epoch == AccountContext.switchEpoch && account == AccountContext.activeAccountId &&
                    generation == DemoOptions.generation && !DemoOptions.isActive()
            }
            if (!current() || !router.canOpen(AppRoute.Agent)) return@ask
            var staged: String? = null
            var handedOff = false
            try {
                val bytes = loadPage()
                currentCoroutineContext().ensureActive()
                if (!current()) return@ask
                if (bytes != null) withContext(Dispatchers.IO) {
                    staged = attachTextbookPageImage(context, bytes, account, current)
                }
                currentCoroutineContext().ensureActive()
                if (!current() || !router.canOpen(AppRoute.Agent)) return@ask
                val path = staged
                if (path == null) {
                    showBriefMessage("当前页图读取失败，请稍后重试")
                    return@ask
                }
                val useSidebar = wideNow && assistant.presentation == PluginReaderPresentation.SidebarOnWide
                val draft = textbookPageDraft(label, path, useSidebar, assistant.prompt, current)
                if (useSidebar) {
                    inbox.offer(draft)
                    sidebarOpen = true
                } else {
                    AgentPendingPrompt.offer(draft)
                    router.open(AppRoute.Agent)
                }
                handedOff = true
            } finally {
                if (!handedOff) staged?.let { File(it).delete() }
            }
        } else null

        Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxHeight()) { reader(ask) }
            if (showSidebar) {
                Box(Modifier.width(1.dp).fillMaxHeight().background(MiuixTheme.colorScheme.outline))
                Box(Modifier.width(sidebarWidth).fillMaxHeight()) {
                    savedPane.SaveableStateProvider(epoch) {
                        CompositionLocalProvider(LocalIsWideLayout provides false) {
                            AgentRoutePage(
                                loginState = loginState,
                                onNavigate = router::open,
                                onBack = { sidebarOpen = false },
                                localPromptInbox = inbox,
                            )
                        }
                    }
                }
            }
        }
    }
}

internal fun textbookPageDraft(
    pageLabel: String,
    path: String,
    keepSession: Boolean,
    prompt: String = PluginReaderAssistant().prompt,
    isCurrent: () -> Boolean,
): AgentPendingPrompt.Pending = AgentPendingPrompt.Pending(
    text = prompt.replace("{page}", pageLabel),
    draftOnly = true,
    images = listOf(path),
    label = "教材页图",
    keepSession = keepSession,
    isCurrent = isCurrent,
    abandon = { File(path).delete() },
)
