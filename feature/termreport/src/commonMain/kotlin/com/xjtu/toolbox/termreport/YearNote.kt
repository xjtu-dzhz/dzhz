package com.xjtu.toolbox.termreport

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.platform.keyValueStore
import io.github.dzhz.ui.fields.TextField
import io.github.dzhz.ui.overlay.DialogButtons
import io.github.dzhz.ui.overlay.RoundDialog

/** 留给年底的自己的一句话：一年一句，写好后到 12 月 26 日在年度札记里才看得到。跟着账号走，随存档和同步带走。 */
internal object YearNote {
    const val MAX_LENGTH = 200

    private fun store(account: String?) = keyValueStore("year_note" + AccountContext.suffixFor(account))

    fun of(account: String?, year: Int): String? = store(account).getString(year.toString())

    fun save(account: String?, year: Int, text: String) = store(account).putStringDurably(year.toString(), text.trim())
}

@Composable
internal fun YearNoteDialog(show: Boolean, year: Int, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by rememberSaveable(year) { mutableStateOf("") }
    RoundDialog(
        show = show,
        title = "给年底的自己留句话",
        summary = "存好后先收起来，12 月 26 日在 $year 年度札记里打开。会随存档和同步一起保存，存档没有加密",
        onDismissRequest = onDismiss,
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            TextField(text, { text = it }, Modifier.fillMaxWidth(), label = "写点什么", minLines = 3, maxLines = 6, maxCount = YearNote.MAX_LENGTH)
            DialogButtons("存好", { onSave(text) }, cancel = "取消", onCancel = onDismiss, enabled = text.isNotBlank())
        }
    }
}
