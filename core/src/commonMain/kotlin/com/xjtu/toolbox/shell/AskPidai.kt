package com.xjtu.toolbox.shell

import com.xjtu.toolbox.agent.AgentForward
import com.xjtu.toolbox.agent.AgentPendingPrompt
import com.xjtu.toolbox.inbox.InboxItem
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.settings.SettingsStore

/** 「问小岱」：把这份内容填进小岱的输入框，由用户自己发。设置里关了小岱就是 null，页面不显示入口。 */
fun forwardToPidai(open: (AppRoute) -> Unit): ((AgentForward) -> Unit)? {
    if (!SettingsStore().agentEnabled) return null
    return { forward ->
        AgentPendingPrompt.set(forward.text, snapshot = forward.snapshot, draftOnly = true, label = forward.label)
        open(AppRoute.Agent)
    }
}

/** 消息收纳里小岱发来的那条「接着问」：把这条消息带进对话。 */
fun askPidaiAbout(open: (AppRoute) -> Unit): ((InboxItem) -> Unit)? {
    if (!SettingsStore().agentEnabled) return null
    return { item ->
        AgentPendingPrompt.set(
            "展开说说「${item.title}」", // l10n-ignore
            snapshot = "用户从消息收纳里你发的这条消息点进来：\n${item.title}\n${item.body}", // l10n-ignore
        )
        open(AppRoute.Agent)
    }
}
