package com.xjtu.toolbox.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.xjtu.toolbox.platform.showFailure
import com.xjtu.toolbox.settings.l10n.SettingsStrings
import com.xjtu.toolbox.ui.components.PhoneRestSheet
import com.xjtu.toolbox.ui.components.phoneRestOn
import com.xjtu.toolbox.ui.l10n.CommonStrings
import com.xjtu.toolbox.util.AppSession
import com.xjtu.toolbox.util.PhoneRest
import com.xjtu.toolbox.util.UsageLog
import com.xjtu.toolbox.util.JournalClock
import io.github.dzhz.ui.lists.ArrowPreference
import io.github.dzhz.ui.lists.SettingsCard
import io.github.dzhz.ui.lists.SmallTitle
import io.github.dzhz.ui.lists.SwitchPreference
import io.github.dzhz.ui.overlay.DialogButtons
import io.github.dzhz.ui.overlay.RoundDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate

/** 年度札记要用的使用记录：默认开着，能关能清。 */
@Composable
internal fun YearRecordsSection(account: String, store: SettingsStore) {
    val strings = SettingsStrings.current
    var closing by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    var askingPhone by remember { mutableStateOf(false) }
    var cleared by remember { mutableIntStateOf(0) }
    // 今年有记录的天数，和前台总分钟数；桌面不记时长
    val recorded by produceState(0 to 0L, account, cleared) {
        value = withContext(Dispatchers.Default) {
            val today = JournalClock.today()
            val from = LocalDate(today.year, 1, 1)
            UsageLog.recordedDays(from, today, account) to AppSession.days(from, today, account).sumOf { it.seconds } / 60
        }
    }

    SmallTitle(strings.yearRecordsSection)
    SettingsCard {
        SwitchPreference(
            title = strings.yearRecordsTitle,
            summary = strings.yearRecordsSummary,
            checked = store.yearRecords,
            startAction = { SettingsIcon(Icons.Default.EditNote, SettingsColors.Indigo) },
            onCheckedChange = { if (it) store.yearRecords = true else closing = true },
        )
        // 只有安卓取得到
        if (PhoneRest.source != null && store.yearRecords) SwitchPreference(
            title = strings.yearRecordsPhoneRestTitle,
            summary = strings.yearRecordsPhoneRestSummary,
            checked = phoneRestOn(),
            startAction = { SettingsIcon(Icons.Default.DarkMode, SettingsColors.Purple) },
            onCheckedChange = { if (it) askingPhone = true else PhoneRest.turnOff() },
        )
        ArrowPreference(
            title = strings.yearRecordsClearTitle,
            summary = recorded.let { (days, minutes) ->
                when {
                    days == 0 -> strings.yearRecordsClearNone
                    minutes == 0L -> strings.yearRecordsClearDays(days)
                    else -> strings.yearRecordsClearSummary(days, minutes / 60, minutes % 60)
                }
            },
            startAction = { SettingsIcon(Icons.Default.DeleteSweep, SettingsColors.BlueGray) },
            onClick = { clearing = true },
        )
    }
    PhoneRestSheet(askingPhone, account) { askingPhone = false }
    ConfirmDialog(closing, strings.yearRecordsOffTitle, strings.yearRecordsOffSummary, strings.yearRecordsOffConfirm, { closing = false }) {
        store.yearRecords = false
    }
    ConfirmDialog(clearing, strings.yearRecordsClearDialogTitle, strings.yearRecordsClearDialogSummary, strings.yearRecordsClearConfirm, { clearing = false }) {
        runCatching { UsageLog.clear(account) }.onFailure { showFailure(strings.yearRecordsClearFailed) }
        cleared++
    }
}

@Composable
private fun ConfirmDialog(show: Boolean, title: String, summary: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) =
    RoundDialog(show = show, title = title, summary = summary, onDismissRequest = onDismiss) {
        DialogButtons(confirm, { onDismiss(); onConfirm() }, cancel = CommonStrings.current.cancel, onCancel = onDismiss, danger = true)
    }
