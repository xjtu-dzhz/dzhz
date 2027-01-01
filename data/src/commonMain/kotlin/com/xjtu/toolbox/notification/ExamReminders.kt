package com.xjtu.toolbox.notification

import com.xjtu.toolbox.schedule.ExamItem
import com.xjtu.toolbox.schedule.ScheduleCache
import com.xjtu.toolbox.schedule.ScheduleCacheStore
import kotlinx.serialization.Serializable

/** 一个账号的考试提醒依据。[confirmed]：[term] 是教务确认过的当前学期；[rung] 是响过的编号。 */
@Serializable
internal data class ExamPlanRecord(
    val term: String = "",
    val confirmed: Boolean = false,
    val exams: List<ExamItem> = emptyList(),
    val rung: Set<String> = emptySet(),
)

/**
 * [account] 的考试提醒：记着最近一份考试表和响过哪几次，时刻和文字由 [ExamReminderPlan] 现算，
 * 所以改期、换考场、取消之后不用另外撤。叫醒和发通知归各端。
 *
 * 自己留一份考试表：页面缓存被清、这次没取到时，照原来的提醒。
 */
class ExamReminders(private val account: String, private val state: ReminderState = ReminderState()) {

    /** 后台刚取到的考试表。空表和按日期推出来的学期不可信，不顶掉已有的。 */
    fun observe(term: String, exams: List<ExamItem>, confirmed: Boolean, now: Long) {
        update(now) { old ->
            val sameTerm = term == old.term
            when {
                sameTerm && exams.isEmpty() -> old
                !sameTerm && !confirmed && old.term.isNotEmpty() -> old
                else -> old.copy(term = term, confirmed = confirmed || sameTerm && old.confirmed, exams = exams)
            }
        }
    }

    /** 并入日程页写下的考试表；换了学期、那边还没有考试表的，旧学期的清掉。 */
    fun refresh(cache: ScheduleCacheStore, now: Long) {
        update(now) { old ->
            val confirmed = ScheduleCache.readConfirmedCurrentTerm(cache)
            val term = when {
                confirmed == null -> old.term.ifEmpty { ScheduleCache.readCurrentTerm(cache) ?: return@update old }
                // 后台先查到换了学期、日程页还没打开过：以新的为准
                old.confirmed -> maxOf(old.term, confirmed)
                else -> confirmed
            }
            val exams = ScheduleCache.readExams(cache, term) ?: if (term == old.term) old.exams else emptyList<ExamItem>()
            old.copy(term = term, confirmed = confirmed != null || old.confirmed, exams = exams)
        }
    }

    fun notices(now: Long): List<ExamReminderPlan.Notice> =
        state.examPlan(account).let { ExamReminderPlan.notices(it.exams, it.rung, now) }

    fun nextAt(now: Long): Long? = state.examPlan(account).let { ExamReminderPlan.nextAt(it.exams, it.rung, now) }

    /** 系统收下了才记成响过。 */
    fun delivered(notice: ExamReminderPlan.Notice, now: Long) = update(now) { it.copy(rung = it.rung + notice.due) }

    private fun update(now: Long, change: (ExamPlanRecord) -> ExamPlanRecord) = state.updateExamPlan(account) { old, seen ->
        val next = change(old)
        next.copy(rung = (next.rung + ExamReminderPlan.rungBefore(next.exams, seen, now)).filterNot { ExamReminderPlan.isPast(it, now) }.toSet())
    }
}
