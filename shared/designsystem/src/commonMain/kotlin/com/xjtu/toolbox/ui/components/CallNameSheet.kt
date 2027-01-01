package com.xjtu.toolbox.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.profile.CallNameMode
import com.xjtu.toolbox.profile.CallNames
import com.xjtu.toolbox.profile.callNameOf
import com.xjtu.toolbox.ui.l10n.CommonStrings
import io.github.dzhz.ui.controls.AppCheckRow
import io.github.dzhz.ui.controls.AppOptionGroup
import io.github.dzhz.ui.fields.TextField
import io.github.dzhz.ui.overlay.RoundSheet

/** 「怎么称呼你」：首页问候语和设置页打开的是同一处，点了就生效。[fullName] 是学校登记的姓名。 */
@Composable
fun CallNameSheet(show: Boolean, account: String?, fullName: String, onDismiss: () -> Unit) {
    val strings = CommonStrings.current
    RoundSheet(show = show, title = strings.callNameTitle, onDismissRequest = onDismiss, halfFirst = false) {
        val mode = CallNames.mode(account)
        val given = callNameOf(fullName)
        Column(Modifier.fillMaxWidth().padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            AppOptionGroup(Modifier.selectableGroup()) {
                // 认不准姓氏时两种叫法一样，只列全名
                val split = given != fullName.trim()
                if (split) AppCheckRow(given, mode == CallNameMode.GIVEN, note = strings.callNameGivenNote, multiple = false) {
                    CallNames.set(account, CallNameMode.GIVEN)
                }
                if (fullName.isNotBlank()) AppCheckRow(
                    fullName.trim(), mode == CallNameMode.FULL || !split && mode == CallNameMode.GIVEN, note = strings.callNameFullNote, multiple = false,
                ) { CallNames.set(account, CallNameMode.FULL) }
                AppCheckRow(strings.callNameCustom, mode == CallNameMode.CUSTOM, multiple = false) { CallNames.set(account, CallNameMode.CUSTOM) }
                AppCheckRow(strings.callNameHidden, mode == CallNameMode.HIDDEN, multiple = false) { CallNames.set(account, CallNameMode.HIDDEN) }
            }
            if (mode == CallNameMode.CUSTOM) {
                // 输入框里留着原样的字，存下的是去掉首尾空格的
                var text by remember(account) { mutableStateOf(CallNames.custom(account)) }
                TextField(
                    text,
                    {
                        text = it.take(CallNames.MAX_LENGTH)
                        CallNames.setCustom(account, text)
                    },
                    Modifier.fillMaxWidth(), label = strings.callNameCustomLabel, singleLine = true,
                )
            }
        }
    }
}
