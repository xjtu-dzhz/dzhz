package com.xjtu.toolbox.agent

import io.github.dzhz.ui.controls.ChoiceTile
import io.github.dzhz.ui.theme.DzhzTheme
import io.github.dzhz.ui.controls.Text
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.xjtu.toolbox.platform.Log
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * 小岱主动提醒：定时用本地缓存算一条提醒塞进 [ProactiveBubbleHost]，不发请求。
 * 节流由 [ProactiveRules.pick] 的冷却负责。[account] 变了（换号、登录状态变了）就从头来。
 */
@Composable
fun ProactiveReminderLoop(source: ProactiveSource, account: Any?) {
    val current by rememberUpdatedState(source)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(account, lifecycle) {
        // 首屏那句是按上一个账号的档案挑的（可能是生日、年级）：换了账号就作废，让新账号的首屏自己挑
        ProactiveBubbleHost.heroLine = null
        // 只在前台时评估：退到后台还在跑的话，「这个时段第一次打开」那句会冒在没人看的时候，
        // 回到前台再弹出一句早已过时的话。每次回到前台从头等 FIRST_DELAY_MS 再评估。
        lifecycle.currentStateFlow.map { it.isAtLeast(Lifecycle.State.RESUMED) }.distinctUntilChanged().collectLatest { front ->
            if (!front) return@collectLatest
            delay(ProactiveRules.FIRST_DELAY_MS)
            while (true) {
                evaluate(current)
                delay(ProactiveRules.EVAL_INTERVAL_MS)
            }
        }
    }
}

private suspend fun evaluate(source: ProactiveSource) {
    val message = ProactiveRules.pick(source)
    Log.d("Proactive", "evaluate -> ${message?.id ?: "无"}")
    if (message == null || ProactiveBubbleHost.message != null || ProactiveBubbleHost.autoSuppressed) return
    ProactiveRules.markShown(message)
    source.consumed(message.id)
    ProactiveBubbleHost.message = message
}

/** 设置里的「主动提醒」三选一。[summary] 写这一端每一档实际管什么；选了之后调 [onPicked]。 */
@Composable
fun ProactiveLevelPicker(summary: (ProactiveLevel) -> String, onPicked: () -> Unit = {}) {
    val current = ProactiveRules.proactiveLevel
    LaunchedEffect(Unit) { ProactiveRules.loadProactiveLevel() }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            "主动提醒",
            style = DzhzTheme.type.small,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(top = 4.dp),
        )
        // 三选一，不给用户填分钟数——普通人不会去算冷却时长该设多少。
        for ((level, title) in listOf(ProactiveLevel.OFF to "关", ProactiveLevel.LOW to "少", ProactiveLevel.STANDARD to "标准")) {
            ChoiceTile(title, current == level, multiple = false, onClick = {
                ProactiveRules.setProactiveLevel(level)
                onPicked()
            }, modifier = Modifier.semantics { contentDescription = "主动提醒：$title" }, note = summary(level))
        }
    }
}
