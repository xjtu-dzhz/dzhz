package com.xjtu.toolbox.ios

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.xjtu.toolbox.ios.l10n.IosStrings
import com.xjtu.toolbox.platform.showBriefMessage
import com.xjtu.toolbox.settings.SettingsColors
import com.xjtu.toolbox.settings.SettingsIcon
import io.github.dzhz.ui.lists.SettingsCard
import io.github.dzhz.ui.overlay.AppDropdownPreference
import kotlinx.coroutines.launch

/** iOS 本地课前提醒选项，嵌入 `KtorNoticeSection` 的动态提醒槽位。 */
@Composable
internal fun IosClassAheadPreference(usable: Boolean, onChanged: () -> Unit) {
    val scope = rememberCoroutineScope()
    var ahead by remember { mutableStateOf(IosReminderOptions.classAheadMinutes) }
    SettingsCard {
        AppDropdownPreference(
            title = IosStrings.current.noticeClassAheadTitle,
            items = IosReminderOptions.CLASS_AHEAD_CHOICES.map {
                if (it == 0) IosStrings.current.noticeOff else IosStrings.current.noticeMinutesAhead(it)
            },
            selectedIndex = IosReminderOptions.CLASS_AHEAD_CHOICES.indexOf(ahead).coerceAtLeast(0),
            onSelectedIndexChange = { index ->
                val minutes = IosReminderOptions.CLASS_AHEAD_CHOICES[index]
                ahead = minutes
                scope.launch {
                    if (minutes > 0 && !IosNotify.request()) {
                        showBriefMessage(IosStrings.current.noticePermissionDisabledToast)
                    }
                    IosReminderOptions.classAheadMinutes = minutes
                    onChanged()
                }
            },
            summary = IosStrings.current.noticeHolidaySkipSummary,
            enabled = usable,
            startAction = { SettingsIcon(Icons.Default.Alarm, SettingsColors.Green) },
        )
    }
}
