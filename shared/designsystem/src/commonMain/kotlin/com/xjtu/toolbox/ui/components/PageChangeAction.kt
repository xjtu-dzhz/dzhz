package com.xjtu.toolbox.ui.components

import androidx.compose.runtime.Composable
import com.xjtu.toolbox.error.SchoolPage
import com.xjtu.toolbox.nav.LocalReportPageChange
import com.xjtu.toolbox.ui.l10n.CommonStrings
import io.github.dzhz.ui.controls.TextLink

/** 出错提示 [message] 说的是「学校页面可能已改版」时，给一个去反馈的链接；别的错误、没接反馈页的端为 null。 */
@Composable
fun pageChangeAction(message: String?): (@Composable () -> Unit)? {
    val page = SchoolPage.ofMessage(message) ?: return null
    val report = LocalReportPageChange.current ?: return null
    return { TextLink(CommonStrings.current.reportPageChange, { report(page, "") }) }
}
