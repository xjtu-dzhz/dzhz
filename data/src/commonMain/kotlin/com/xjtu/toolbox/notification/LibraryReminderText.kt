package com.xjtu.toolbox.notification

import com.xjtu.toolbox.data.l10n.DataStrings

/** 图书馆签到、返座提醒的标题和正文，各端同一份。[LibraryReminderPlan] 的动作名是学校页面上的按钮，不直接显示。 */
object LibraryReminderText {
    fun title(action: String): String =
        if (action == LibraryReminderPlan.CHECK_IN) DataStrings.current.libraryReminderCheckInTitle
        else DataStrings.current.libraryReminderReturnTitle

    fun text(action: String, seat: String?): String {
        val s = DataStrings.current
        val body = if (action == LibraryReminderPlan.CHECK_IN) s.libraryReminderCheckInText else s.libraryReminderReturnText
        return seat?.trim()?.takeIf { it.isNotEmpty() }?.let { s.libraryReminderSeat(it, body) } ?: body
    }
}
