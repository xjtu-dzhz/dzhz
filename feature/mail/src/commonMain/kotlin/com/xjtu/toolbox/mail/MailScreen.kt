package com.xjtu.toolbox.mail

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.dzhz.ui.page.AppPageScaffold
import io.github.dzhz.ui.page.PageLevelContent
import io.github.dzhz.ui.page.rememberPageLevel
import io.github.dzhz.ui.page.underPageLevel
import io.github.xjtudzhz.email.coremail.MailSummary

/** 学校邮箱：没绑定时是绑定页，绑定后是列表；正文和写信是页面里的下一级。 */
@Composable
fun MailScreen(
    /** 盒子账号，换账号后要换一份状态和绑定信息。 */
    accountId: String,
    isDemo: Boolean,
    /** 某个盒子账号的绑定信息存在哪；演示账号不会用到。 */
    accountStore: (accountId: String) -> MailAccountStore,
    onBack: () -> Unit,
    onOpenUrl: (String) -> Unit,
    /** 存一个附件，结果由各端自己提示。 */
    saveAttachment: suspend (name: String, mimeType: String, bytes: ByteArray) -> Unit,
) {
    val vm: MailViewModel = viewModel(key = if (isDemo) "mail_demo" else "mail_$accountId") {
        if (isDemo) MailViewModel(null, ::schoolMail, DemoSchoolMail()) else MailViewModel(accountStore(accountId), ::schoolMail)
    }
    var composing by remember { mutableStateOf<MailComposeState?>(null) }

    // 退场滑出时已经清掉，画的仍是刚才那一页
    var shownMail by remember { mutableStateOf<MailSummary?>(null) }
    vm.opened?.let { shownMail = it }
    var shownCompose by remember { mutableStateOf<MailComposeState?>(null) }
    composing?.let { shownCompose = it }
    val detail = rememberPageLevel(vm.opened != null)
    val compose = rememberPageLevel(composing != null)

    AppPageScaffold {
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().underPageLevel(detail, compose)) {
                if (vm.bound) MailListPage(vm, onCompose = { composing = MailComposeState() }, onBack = onBack)
                else MailBindPage(vm, onOpenUrl, onBack)
            }
            PageLevelContent(detail, onBack = vm::close) {
                Box(Modifier.fillMaxSize().underPageLevel(compose)) {
                    shownMail?.let { mail ->
                        key(mail.ref) {
                            MailDetailPage(vm, mail, onCompose = { composing = it }, onOpenUrl, saveAttachment, onBack = vm::close)
                        }
                    }
                }
            }
            val leave: () -> Unit = { if (composing?.requestLeave() != false) composing = null }
            PageLevelContent(compose, onBack = leave) {
                shownCompose?.let { state ->
                    key(state) { MailComposePage(vm, state, onBack = leave, onClose = { composing = null }) }
                }
            }
        }
    }
}
