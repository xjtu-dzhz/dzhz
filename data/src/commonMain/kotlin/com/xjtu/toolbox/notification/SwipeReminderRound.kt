package com.xjtu.toolbox.notification

import com.xjtu.toolbox.attendance.AttendanceApi
import com.xjtu.toolbox.attendance.AttendanceStream
import com.xjtu.toolbox.platform.Log
import com.xjtu.toolbox.util.campusEpochMsOf
import com.xjtu.toolbox.util.nowOnCampus
import com.xjtu.toolbox.widget.smart.SwipeReminderRules
import com.xjtu.toolbox.widget.smart.SwipeReminderRules.Block
import com.xjtu.toolbox.widget.smart.SwipeReminderRules.Verdict
import kotlinx.coroutines.CancellationException
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.minus
import kotlinx.datetime.plus

/**
 * [account] 下课前还没查到刷卡记录就提醒一声（#1227）。哪些课要看、答了之后怎么判在 [SwipeReminderRules]；
 * 这里记着哪些课问过、提醒过，排下一次、问学校。唤醒、登录和发通知由各端做。
 */
class SwipeReminderRound(
    private val account: String,
    private val state: ReminderState = ReminderState(),
    /** 晚多久去问：大家同一时刻下课，按账号和课错开，别一起压到考勤系统上。同一门课每次算出来一样。 */
    private val spreadMs: (Block) -> Long = { "$account|${it.id}".hashCode().mod(SPREAD_MS).toLong() },
    private val now: () -> LocalDateTime = ::nowOnCampus,
) {
    private fun seenKey(block: Block) = "$account|${block.id}"
    private fun triedKey(block: Block) = "try|$account|${block.id}"

    private fun isDone(block: Block) = state.hasSeen(ReminderKind.SWIPE, seenKey(block))
    private fun isTried(block: Block) = state.hasSeen(ReminderKind.SWIPE, triedKey(block))

    fun markDone(block: Block) = state.markSeen(ReminderKind.SWIPE, listOf(seenKey(block)))

    /** 下一次该醒的时刻：今天下一门课下课前；今天没有了就是明天零点过后。[sending] 是正在发、还没记下的那门。 */
    fun nextAskAt(blocks: List<Block>, sending: Block? = null): Long {
        val time = now()
        return blocks
            .filter { it.endMinute > time.minuteOfDay && it.id != sending?.id && !isDone(it) }
            .minOfOrNull {
                val minute = it.askMinute(isTried(it))
                campusEpochMsOf(LocalDateTime(time.date, LocalTime(minute / 60, minute % 60))) + spreadMs(it)
            }
            ?: campusEpochMsOf(LocalDateTime(time.date.plus(1, DateTimeUnit.DAY), LocalTime(0, 5)))
    }

    /**
     * 到点的课逐门去问。没问到的记一次，下课前 5 分钟再试最后一次，还是没有就算了。
     * [remind] 返回 true 表示已经发出去；要等系统回执的返回 false，收到后自己 [markDone]。
     */
    suspend fun check(
        blocks: List<Block>,
        isCurrent: () -> Boolean,
        ask: suspend (Block) -> Verdict,
        remind: suspend (Block) -> Boolean,
    ) {
        val minute = now().minuteOfDay
        val due = blocks.filter { minute in it.askMinute(isTried(it)) until it.endMinute && !isDone(it) }
        for (block in due) {
            val verdict = try {
                ask(block)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.w(TAG, "没问到：${failure.message}") // l10n-ignore
                Verdict.UNKNOWN
            }
            // 问学校要几秒到几十秒，中间可能切了账号或关了开关
            if (!isCurrent()) return
            when {
                verdict == Verdict.UNKNOWN && !isTried(block) -> state.markSeen(ReminderKind.SWIPE, listOf(triedKey(block)))
                verdict == Verdict.REMIND && inClass(block) -> if (remind(block)) markDone(block)
                else -> markDone(block)
            }
        }
    }

    private fun inClass(block: Block): Boolean = now().let { it.date.toString() == block.date && it.minuteOfDay < block.endMinute }

    /** 不用问学校就能定的；null = 得去问。[swipedAt] 是本机已知的今天那次刷卡，[holidays] 是假期表。 */
    suspend fun knownVerdict(block: Block, swipedAt: Int?, holidays: suspend () -> Set<LocalDate>): Verdict? {
        if (swipedAt != null && block.covers(swipedAt)) return Verdict.SWIPED
        val today = LocalDate.parse(block.date)
        // 假期表拿不到、或者只有去年的，分不清今天是不是放假
        val days = holidays()
        return when {
            !SwipeReminderRules.coversYear(days, today) -> Verdict.UNKNOWN
            today in days -> Verdict.NOT_TRACKED
            else -> null
        }
    }

    /** [today] 是刚问到的今天的刷卡流水，没问到为 null。今天没刷的，再拿近四周的记录看这门课平时是不是刷卡的。 */
    suspend fun schoolVerdict(block: Block, api: AttendanceApi, today: List<AttendanceStream>?): Verdict {
        val first = SwipeReminderRules.judge(block, now().minuteOfDay, today, records = null)
        if (first == Verdict.SWIPED || first == Verdict.TOO_LATE || today == null) return first
        val since = LocalDate.parse(block.date).minus(SwipeReminderRules.EVIDENCE_DAYS, DateTimeUnit.DAY).toString()
        val records = api.getWaterRecords(startDate = since, endDate = block.date)
        val streams = api.getStreams(since, block.date)
        return SwipeReminderRules.judge(block, now().minuteOfDay, streams, records)
    }

    private val LocalDateTime.minuteOfDay: Int get() = hour * 60 + minute

    companion object {
        private const val TAG = "SwipeReminder"
        internal const val SPREAD_MS = 90_000

        /** 删除账号时把它的记录一起删掉。 */
        fun clearAccount(account: String, state: ReminderState = ReminderState()) = state.forget(
            ReminderKind.SWIPE,
            state.seen(ReminderKind.SWIPE).filter { it.startsWith("$account|") || it.startsWith("try|$account|") },
        )
    }
}
