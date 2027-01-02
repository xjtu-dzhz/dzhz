package com.xjtu.toolbox.notification

import com.xjtu.toolbox.schedule.ExamCountdown
import com.xjtu.toolbox.schedule.ExamItem
import com.xjtu.toolbox.schedule.ScheduleCache
import com.xjtu.toolbox.schedule.ScheduleCacheStore
import kotlinx.serialization.Serializable

/** 一个账号的考试提醒依据。[rung] 是响过的编号；[handed] 是已交给系统、到点由它响的编号和时刻；[withdrawn] 是教务切过去又退回来的学期，页面缓存里可能还留着它的空表。 */
@Serializable
internal data class ExamPlanRecord(
    val term: String = "",
    val exams: List<ExamItem> = emptyList(),
    val rung: Set<String> = emptySet(),
    val withdrawn: String = "",
    val handed: Map<String, Long> = emptyMap(),
) {
    /**
     * 教务刚给的 [newTerm] 考试表。学校接口偶尔返回空表，同学期的空表不顶掉已有的：宁可多提醒，不能漏。
     * 确认换了学期（[confirmed]）才清掉旧学期的；确认退回较早的学期、又有考试时恢复那个学期的。
     */
    fun observed(newTerm: String, newExams: List<ExamItem>, confirmed: Boolean): ExamPlanRecord = when {
        newTerm < term -> if (confirmed && newExams.isNotEmpty()) copy(term = newTerm, exams = newExams, withdrawn = term) else this
        newTerm == term -> if (newExams.isNotEmpty()) copy(exams = newExams) else this
        newExams.isNotEmpty() || confirmed -> copy(term = newTerm, exams = newExams, withdrawn = "")
        else -> this
    }

    /**
     * 页面缓存里的考试表可能是旧的：不退回较早的学期。教务已经退出的学期，等本学期考完、那边又有了考试才切过去，
     * 免得缓存里留着的考试顶掉本学期还没考的。
     */
    fun cached(newTerm: String, newExams: List<ExamItem>, confirmed: Boolean, now: Long): ExamPlanRecord = when {
        newTerm < term -> this
        newTerm == withdrawn && (newExams.isEmpty() || ExamReminderPlan.anyLeft(exams, now)) -> this
        // 页面也回到本学期了，以后再切过去就是真的
        newTerm == term -> observed(newTerm, newExams, confirmed).copy(withdrawn = "")
        else -> observed(newTerm, newExams, confirmed)
    }
}

/**
 * [account] 的考试提醒：记着最近一份考试表和响过哪几次，时刻和文字由 [ExamReminderPlan] 现算，
 * 所以改期、换考场、取消之后不用另外撤。叫醒和发通知归各端。
 *
 * 自己留一份考试表：页面缓存被清、这次没取到时，照原来的提醒。
 */
class ExamReminders(private val account: String, private val state: ReminderState = ReminderState()) {

    /** 后台刚取到的考试表。 */
    fun observe(term: String, exams: List<ExamItem>, confirmed: Boolean, now: Long) =
        update(now) { it.observed(term, exams, confirmed) }

    /** 并入日程页等处写下的考试表。 */
    fun refresh(cache: ScheduleCacheStore, now: Long) {
        val term = ScheduleCache.readCurrentTerm(cache) ?: return
        val confirmed = ScheduleCache.readConfirmedCurrentTerm(cache) == term
        val exams = ScheduleCache.readExams(cache, term).orEmpty()
        update(now) { it.cached(term, exams, confirmed, now) }
    }

    /** 提醒所依据的考试表。 */
    val exams: List<ExamItem> get() = state.examPlan(account).exams

    fun notices(now: Long): List<ExamReminderPlan.Notice> =
        state.examPlan(account).let { ExamReminderPlan.notices(it.exams, it.rung + it.handed.keys, now) }

    /** 下次该醒的时刻；到点没发出去的隔 [retryMs] 再试。 */
    fun nextAt(now: Long, retryMs: Long = ExamReminderPlan.RETRY_MS): Long? =
        state.examPlan(account).let { ExamReminderPlan.nextAt(it.exams, it.rung, now, retryMs) }

    /** 系统收下了才记成响过。 */
    fun delivered(notice: ExamReminderPlan.Notice, now: Long) = update(now) { it.copy(rung = it.rung + notice.due) }

    /** 到点没响过的合成一条；只能在后台醒来时补发的端用。 */
    class Due internal constructor(val message: ReminderMessage, internal val keys: Set<String>)

    fun due(now: Long): Due? {
        val due = notices(now).filter { it.due.isNotEmpty() }
        if (due.isEmpty()) return null
        val days = due.mapTo(HashSet()) { it.date }
        val message = due.singleOrNull()?.message
            ?: ExamReminderPlan.message(exams.filter { ExamCountdown.parseDate(it.examDate) in days }, now) ?: return null
        return Due(message, due.flatMapTo(HashSet()) { it.due })
    }

    fun delivered(due: Due, now: Long) = update(now) { it.copy(rung = it.rung + due.keys) }

    /**
     * 系统里现在排着的只有 [rings] 这几个时刻，到点它自己响，后台不再补发；没收下、被撤掉的传空，留给后台补。
     * [exams] 是排这些提醒时用的那份考试表：等系统答复期间新加的考试不在里面，不能算交出去了。
     * 上次交出去、时刻已过的算响过。
     */
    fun handedOver(rings: Set<Long>, exams: List<ExamItem>, now: Long) = update(now) { plan ->
        plan.copy(
            rung = plan.rung + plan.handed.filterValues { it <= now }.keys,
            handed = ExamReminderPlan.rings(exams).filter { it.at in rings }.flatMap { ring -> ring.keys.map { it to ring.at } }.toMap(),
        )
    }

    private fun update(now: Long, change: (ExamPlanRecord) -> ExamPlanRecord) = state.updateExamPlan(account) { old, seen ->
        val next = change(old)
        next.copy(rung = (next.rung + ExamReminderPlan.rungBefore(next.exams, seen, now)).filterNot { ExamReminderPlan.isPast(it, now) }.toSet())
    }
}
