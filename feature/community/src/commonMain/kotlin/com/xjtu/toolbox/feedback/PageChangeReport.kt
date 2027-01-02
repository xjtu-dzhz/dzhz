package com.xjtu.toolbox.feedback

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.xjtu.toolbox.error.SchoolPage
import com.xjtu.toolbox.util.singletonState

/** 从「学校页面可能已改版」的提示去反馈：先 [request] 再打开反馈页，反馈页 [take] 后填进正文，由用户看过再发。 */
object PageChangeReport {
    var pending by singletonState { mutableStateOf<String?>(null) }
        private set

    /** [detail] 补充是哪几个来源，没有就留空。 */
    fun request(page: SchoolPage, detail: String = "") {
        pending = describe(page, detail)
    }

    fun take(): String? = pending.also { pending = null }

    /** 写给开发者看的，不随界面语言变。 */
    internal fun describe(page: SchoolPage, detail: String): String = listOfNotNull(
        "学校页面可能已改版，无法识别。", // l10n-ignore
        "功能：${page.feature}", // l10n-ignore
        "步骤：${page.step}", // l10n-ignore
        detail.takeIf { it.isNotBlank() }?.let { "来源：$it" }, // l10n-ignore
    ).joinToString("\n")
}
