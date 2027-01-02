package com.xjtu.toolbox.notification

import com.xjtu.toolbox.data.l10n.DataStrings
import com.xjtu.toolbox.util.minuteOfDayText

/** 系统通知栏里「今天接下来 / 正在进行」那一条的内容；倒计时由系统画，到 [expiresAt] 该撤下。 */
data class DynamicScheduleNotice(
    val title: String,
    val detail: String,
    val expandedText: String,
    val countdownLabel: String,
    val targetAt: Long,
    val expiresAt: Long,
)

/** 没有下一项、或已经过了该更新的时刻时为 null。[walkHint] 到了该出发的时候才有，顶替时间地点。 */
fun DynamicSchedulePlan.noticeAt(nowMs: Long, walkHint: String? = null, rainHint: String? = null): DynamicScheduleNotice? {
    val item = current ?: return null
    if (nextRefreshAt <= nowMs) return null
    val s = DataStrings.current
    val kind = if (item.isAgenda) s.dynamicScheduleKindAgenda else s.dynamicScheduleKindCourse
    val state = if (ongoing) s.dynamicScheduleStateOngoing else s.dynamicScheduleStateNext
    val time = "${minuteOfDayText(item.startMinute)}–${minuteOfDayText(item.endMinute)}"
    val placeAndTime = listOfNotNull(time, item.course.location.takeIf { it.isNotBlank() }).joinToString(" · ")
    val detail = listOfNotNull(walkHint ?: placeAndTime, rainHint).joinToString(" · ")
    return DynamicScheduleNotice(
        title = s.dynamicScheduleTitle(state, kind, item.course.courseName),
        detail = detail,
        expandedText = "$detail\n${s.dynamicScheduleRemaining(coursesLeft, agendasLeft)}",
        countdownLabel = if (ongoing) s.dynamicScheduleUntilEnd else s.dynamicScheduleUntilStart,
        targetAt = if (ongoing) item.endAt else item.startAt,
        expiresAt = nextRefreshAt,
    )
}
