package com.xjtu.toolbox.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.xjtu.toolbox.platform.showBriefMessage
import com.xjtu.toolbox.settings.SettingsStore
import com.xjtu.toolbox.ui.l10n.CommonStrings
import com.xjtu.toolbox.util.PhoneRest
import io.github.dzhz.ui.controls.Text
import io.github.dzhz.ui.overlay.DialogButtons
import io.github.dzhz.ui.overlay.ElementAnchor
import io.github.dzhz.ui.overlay.ElementSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 每晚几点放下手机正在记着没有；从系统设置里给了或收回权限，回来就会变。 */
@Composable
fun phoneRestOn(): Boolean {
    var resumed by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumed++ }
    return remember(SettingsStore().phoneRest, resumed) { PhoneRest.on }
}

/**
 * 问要不要记每晚几点放下手机：首页那句、札记页和设置里打开的是同一处。系统早先给过权限的，也要在这里点了才开始记。
 * 没给权限的去系统设置里打开，回来就取昨晚的那次。[lastAsk] 是首页最后一次问。
 */
@Composable
fun PhoneRestSheet(
    show: Boolean,
    account: String?,
    anchor: ElementAnchor? = null,
    lastAsk: Boolean = false,
    onLater: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val strings = CommonStrings.current
    val scope = rememberCoroutineScope()
    var waiting by rememberSaveable { mutableStateOf(false) }
    val turnOn: () -> Unit = {
        scope.launch {
            val (started, lastNight) = withContext(Dispatchers.Default) { PhoneRest.turnOn(account) to PhoneRest.lastNight(account) }
            if (started) {
                onDismiss()
                showBriefMessage(lastNight?.let { strings.phoneRestLastNight(it) } ?: strings.phoneRestStarted)
            }
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (waiting) {
            waiting = false
            turnOn()
        }
    }
    ElementSheet(show, onDismissRequest = onDismiss, onDismissed = {}, anchor = anchor, title = strings.phoneRestTitle) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Text(strings.phoneRestSummary)
            DialogButtons(
                strings.phoneRestOpen,
                {
                    val source = PhoneRest.source
                    if (source?.allowed() == true) turnOn() else {
                        waiting = true
                        source?.openSettings()
                    }
                },
                cancel = if (lastAsk) strings.phoneRestNever else strings.phoneRestLater,
                onCancel = {
                    onLater()
                    onDismiss()
                },
            )
        }
    }
}
