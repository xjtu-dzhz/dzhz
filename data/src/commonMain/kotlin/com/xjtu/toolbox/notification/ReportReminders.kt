package com.xjtu.toolbox.notification

import com.xjtu.toolbox.jwapp.TermScore
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.schedule.JwxtScheduleSource
import com.xjtu.toolbox.schedule.ScheduleCacheStore
import com.xjtu.toolbox.termreport.ReportReminder
import com.xjtu.toolbox.termreport.TermReportGrades
import com.xjtu.toolbox.termreport.YearReportReminder
import com.xjtu.toolbox.util.JournalClock
import com.xjtu.toolbox.util.campusDateTimeOf
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.datetime.LocalDate

/**
 * 札记提醒：学期札记写好了、成绩出齐了、年度札记写好了。什么时候发、发过没有都在这里，各端只管取成绩和送达。
 *
 * [deliver] 真的送出去了才返回 true；没送出去（没授权、中途换了账号）就不记，下一轮再试。
 * 系统代发、送没送到要过会儿才知道的端不传它，用 [dueAfterGrades]、[dueYear] 取出来自己发。
 */
class ReportReminders(
    private val account: String?,
    private val cache: () -> ScheduleCacheStore,
    private val isCurrent: () -> Boolean,
    private val clock: () -> Instant = { Clock.System.now() },
    private val deliver: suspend (ReminderMessage) -> Boolean = { false },
) {
    private val today: LocalDate get() = campusDateTimeOf(JournalClock.nowMs(clock().toEpochMilliseconds())).date

    /**
     * 后台查完成绩后调：记下各学期哪些课已出分（只记出没出，不存分数），再看学期札记该不该提醒。
     *
     * [timetable] 只在要补查学分时才取。[skipEnded] 见 [TermReportGrades.notificationAfterGrades]。
     */
    suspend fun afterGrades(
        terms: List<TermScore>,
        skipEnded: Boolean = false,
        timetable: suspend () -> JwxtScheduleSource?,
    ) = send(dueAfterGrades(terms, skipEnded, timetable))

    /** 年度札记：只读本机、不联网，与成绩提醒开没开无关。每个账号每年一次。 */
    suspend fun year() = send(dueYear())

    /** 判好了、等着送出去的一条。真送到了才 [commit]。 */
    class Due internal constructor(val message: ReminderMessage, val commit: () -> Unit)

    /** 同 [afterGrades]，只判不发。 */
    suspend fun dueAfterGrades(
        terms: List<TermScore>,
        skipEnded: Boolean = false,
        timetable: suspend () -> JwxtScheduleSource?,
    ): Due? {
        if (!isCurrent()) return null
        TermReportGrades.recordGraded(terms, account)
        return due(ReminderMessage.TERM_REPORT) {
            TermReportGrades.notificationAfterGrades(cache(), account, timetable, today, skipEnded)
        }
    }

    /** 同 [year]，只判不发。 */
    suspend fun dueYear(): Due? = due(ReminderMessage.YEAR_REPORT) { YearReportReminder.notificationIfDue(account, today) }

    private suspend fun send(due: Due?) {
        if (due != null && isCurrent() && deliver(due.message)) due.commit()
    }

    private suspend fun due(tag: String, find: suspend () -> ReportReminder?): Due? {
        if (!isCurrent()) return null
        val reminder = try {
            find()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        } ?: return null
        return Due(ReminderMessage(tag, reminder.title, reminder.text, AppRoute.TermReport, spot = reminder.spot), reminder.commit)
    }
}
