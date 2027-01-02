package com.xjtu.toolbox.notification

import com.xjtu.toolbox.data.l10n.DataStrings
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.platform.withFreshSnapshot
import com.xjtu.toolbox.util.minuteOfDayText
import kotlinx.datetime.plus
import kotlinx.serialization.Serializable

const val DYNAMIC_SCHEDULE_NOTIFICATION_ID = 3206

@Serializable
data class DynamicScheduleNotice(
    val title: String,
    val detail: String,
    val expandedText: String,
    val countdownLabel: String,
    val targetAt: Long,
    val expiresAt: Long,
    val courseCountdown: Boolean = false,
    /** Text shown by a native timer capsule when its first countdown reaches zero. */
    val countdownPresetTitle: String? = null,
    val countdownPresetContent: String? = null,
)

fun DynamicSchedulePlan.noticeAt(
    nowMs: Long,
    walkHint: String? = null,
    rainHint: String? = null,
    rainValidUntil: Long = Long.MAX_VALUE,
): DynamicScheduleNotice? {
    val item = current ?: return null
    if (nextRefreshAt <= nowMs) return null
    val s = DataStrings.current
    val kind = if (item.isAgenda) s.ktorDynKindAgenda else s.ktorDynKindCourse
    val state = if (ongoing) s.ktorDynStateOngoing else s.ktorDynStateNext
    val time = "${minuteOfDayText(item.startMinute)}–${minuteOfDayText(item.endMinute)}"
    val placeAndTime = listOfNotNull(time, item.course.location.takeIf { it.isNotBlank() }).joinToString(" · ")
    val rain = rainHint?.takeIf { !ongoing && rainValidUntil > nowMs && it.isNotBlank() }
    val detail = listOfNotNull(walkHint ?: placeAndTime, rain).joinToString(" · ")
    val left = s.ktorDynRemaining(coursesLeft, agendasLeft)
    val courseCountdown = !item.isAgenda
    val hasNextPhase = courseCountdown && !ongoing
    return DynamicScheduleNotice(
        title = s.ktorDynTitle(state, kind, item.course.courseName),
        detail = detail,
        expandedText = "$detail\n$left",
        countdownLabel = if (ongoing) s.ktorDynUntilEnd else s.ktorDynUntilStart,
        targetAt = if (ongoing) item.endAt else item.startAt,
        expiresAt = when {
            rain != null -> minOf(item.startAt, rainValidUntil, nextRefreshAt)
            courseCountdown -> item.endAt
            else -> nextRefreshAt
        },
        courseCountdown = courseCountdown,
        countdownPresetTitle = if (hasNextPhase) s.ktorDynCourseOngoing else null,
        countdownPresetContent = if (hasNextPhase) s.ktorDynUntilEnd else null,
    )
}

class DynamicSchedulePreferences {
    companion object {
        const val STORE_NAME = "dynamic_schedule_notification"
        const val ENABLED_KEY = "enabled"
        const val WALK_HINT_KEY = "walk_hint"
        const val DEFAULT_ENABLED = false
        const val DEFAULT_WALK_HINT = true
    }

    private val store = keyValueStore(STORE_NAME)

    var enabled: Boolean
        get() = store.getBoolean(ENABLED_KEY, DEFAULT_ENABLED)
        set(value) = store.putBoolean(ENABLED_KEY, value)

    var walkHint: Boolean
        get() = store.getBoolean(WALK_HINT_KEY, DEFAULT_WALK_HINT)
        set(value) = store.putBoolean(WALK_HINT_KEY, value)
}

class BulletinQuietPreferences {
    private val store = keyValueStore("bulletin_quiet")

    var enabled: Boolean
        get() = store.withFreshSnapshot { store.getBoolean("enabled", false) }
        set(value) = store.withFreshSnapshot { store.putBoolean("enabled", value) }
}
