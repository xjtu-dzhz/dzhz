package com.xjtu.toolbox.account

import com.xjtu.toolbox.auth.CampusSession
import com.xjtu.toolbox.auth.LoginType
import com.xjtu.toolbox.auth.alternateSchedules
import com.xjtu.toolbox.auth.channel
import com.xjtu.toolbox.card.CampusCardApi
import com.xjtu.toolbox.card.CardInfo
import com.xjtu.toolbox.card.Transaction
import com.xjtu.toolbox.jwapp.JwappApi
import com.xjtu.toolbox.jwapp.TermScore
import com.xjtu.toolbox.lms.LmsApi
import com.xjtu.toolbox.lms.LmsNotification
import com.xjtu.toolbox.lms.LmsTodo
import com.xjtu.toolbox.notification.CampusWatch
import com.xjtu.toolbox.schedule.JwxtScheduleApi
import com.xjtu.toolbox.schedule.JwxtScheduleSource
import com.xjtu.toolbox.schedule.MobileScheduleRouter
import com.xjtu.toolbox.schedule.ServedSchedule

// 后台提醒的取数，iPhone 和鸿蒙共用：都走静默通道，不弹验证码，不写前台的来源、备注和展示缓存。

fun CampusSession.reminderTimetable(): JwxtScheduleSource =
    JwxtScheduleApi(channel(LoginType.JWXT, interactive = false))

suspend fun CampusSession.readReminderSchedule(
    owner: String,
    source: JwxtScheduleSource,
    term: String,
): ServedSchedule = MobileScheduleRouter.fetch(
    source, term, alternateSchedules(allowPrompt = false),
    userInitiated = false, isCurrent = { false }, readOnlyOwner = owner,
)

suspend fun CampusSession.reminderLmsTodos(): List<LmsTodo> =
    LmsApi(channel(LoginType.LMS, interactive = false)).getTodos()

suspend fun CampusSession.reminderLmsNotifications(offset: Int, enabled: () -> Boolean): List<LmsNotification> =
    LmsApi(channel(LoginType.LMS, interactive = false)).getNotifications(offset, enabled = enabled)

suspend fun CampusSession.reminderCompletedHomework(courseId: Int): Set<Int> =
    LmsApi(channel(LoginType.LMS, interactive = false)).completedHomework(courseId)

suspend fun CampusSession.reminderGrades(): List<TermScore> =
    JwappApi(channel(LoginType.JWAPP, interactive = false)).getGrade()

suspend fun CampusSession.reminderBalance(): Pair<CardInfo, List<Transaction>> {
    val api = CampusCardApi(channel(LoginType.CAMPUS_CARD, interactive = false))
    return api.getCardInfo() to api.getTransactions(page = 1, pageSize = CampusWatch.BALANCE_SAMPLE_SIZE).second
}
