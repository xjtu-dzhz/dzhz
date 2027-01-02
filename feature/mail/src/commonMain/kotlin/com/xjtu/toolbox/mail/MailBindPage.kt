package com.xjtu.toolbox.mail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.mail.l10n.MailStrings
import io.github.dzhz.ui.controls.ButtonPhase
import io.github.dzhz.ui.controls.PillButton
import io.github.dzhz.ui.controls.Text
import io.github.dzhz.ui.feedback.NoticeBar
import io.github.dzhz.ui.feedback.NoticeTone
import io.github.dzhz.ui.fields.TextField
import io.github.dzhz.ui.glass.PageScaffold
import io.github.dzhz.ui.glass.rememberGlassTopAppBarScrollBehavior
import io.github.dzhz.ui.lists.PageList
import io.github.dzhz.ui.surface.SolidCard
import io.github.dzhz.ui.theme.DzhzTheme

/** 用网页邮箱里生成的专用密码绑定。这里不接触统一认证密码和邮箱主密码。 */
@Composable
internal fun MailBindPage(vm: MailViewModel, onOpenUrl: (String) -> Unit, onBack: () -> Unit) {
    val strings = MailStrings.current
    var address by rememberSaveable { mutableStateOf("") }
    // 密码不进 saved state，那会落盘
    var password by remember { mutableStateOf("") }
    val ready = address.isNotBlank() && password.isNotBlank() && !vm.binding
    fun submit() { if (ready) vm.bind(address, password) }

    val scrollBehavior = rememberGlassTopAppBarScrollBehavior()
    PageScaffold(title = strings.title, onBack = onBack, scrollBehavior = scrollBehavior) { page ->
        PageList(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = page.top + 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "steps") {
                SolidCard(Modifier.fillMaxWidth(), padding = PaddingValues(16.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(strings.bindHeading, style = DzhzTheme.type.title)
                        listOf(strings.bindStep1, strings.bindStep2, strings.bindStep3).forEachIndexed { index, step ->
                            Text("${index + 1}. $step", style = DzhzTheme.type.small, color = DzhzTheme.colors.muted)
                        }
                        PillButton(strings.bindOpenWebmail, { onOpenUrl(SCHOOL_WEBMAIL_URL) }, Modifier.padding(top = 4.dp), tonal = true, small = true)
                    }
                }
            }
            item(key = "form") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    TextField(
                        address, { address = it }, Modifier.fillMaxWidth(), label = strings.bindAddress, singleLine = true, enabled = !vm.binding,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next, autoCorrectEnabled = false),
                    )
                    TextField(
                        password, { password = it }, Modifier.fillMaxWidth(), label = strings.bindPassword, singleLine = true, enabled = !vm.binding,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done, autoCorrectEnabled = false),
                        keyboardActions = KeyboardActions(onDone = { submit() }),
                    )
                    NoticeBar(vm.bindError.orEmpty(), visible = vm.bindError != null, tone = NoticeTone.Danger)
                    PillButton(
                        strings.bindSubmit, ::submit, Modifier.fillMaxWidth(), primary = true, enabled = ready || vm.binding,
                        phase = if (vm.binding) ButtonPhase.Busy else ButtonPhase.Idle, busyText = strings.bindBusy,
                    )
                    Text(strings.bindPrivacy, Modifier.padding(horizontal = 4.dp), DzhzTheme.colors.muted, style = DzhzTheme.type.note)
                }
            }
        }
    }
}
