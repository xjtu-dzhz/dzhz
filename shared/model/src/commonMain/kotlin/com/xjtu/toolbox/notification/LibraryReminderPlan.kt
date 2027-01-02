package com.xjtu.toolbox.notification

import com.xjtu.toolbox.library.LibraryCountdownRules
import com.xjtu.toolbox.library.MyBookingInfo
import com.xjtu.toolbox.util.nowOnCampus
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Schedule from the first observation. Hosts keep outstanding checks across page refreshes. */
object LibraryReminderPlan {
    const val CHECK_IN = "入馆签到"
    const val RETURN = "中途返回"
    const val RESTORE = "restore"
    const val MAX_RETURN_CHECKS = 12
    const val MAX_ERROR_RETRIES = 5
    const val BACKOFF_SECONDS = 10L
    const val RETURN_INTERVAL_MINUTES = 20L
    private const val FIRST_MINUTES = 15L
    private const val LAST_MINUTES = 25L

    data class Check(val action: String, val attempt: Int, val delayMinutes: Long)
    data class Decision(val booking: MyBookingInfo?, val action: String?, val next: Check?)

    fun isMealTime(minuteOfDay: Int) = LibraryCountdownRules.isMealTime(minuteOfDay)

    fun returnDelayMinutes(minuteOfDay: Int) =
        RETURN_INTERVAL_MINUTES + if (isMealTime(minuteOfDay)) 30L else 0L

    fun initial(
        booking: MyBookingInfo?,
        minuteOfDay: Int = nowOnCampus().let { it.hour * 60 + it.minute },
    ): List<Check> = buildList {
        val pending = booking?.actionUrls?.keys.orEmpty()
        if (CHECK_IN in pending) add(Check(CHECK_IN, 1, FIRST_MINUTES))
        if (RETURN in pending) add(Check(RETURN, 1, returnDelayMinutes(minuteOfDay)))
    }

    fun pendingAction(action: String, pending: Set<String>): String? = when (action) {
        RESTORE -> listOf(CHECK_IN, RETURN).firstOrNull { it in pending }
        CHECK_IN, RETURN -> action.takeIf { it in pending }
        else -> null
    }

    /** 这一次提醒之后仍没办，下一次什么时候再查。签到只提醒两次，返座隔一会儿查一次。 */
    fun followUp(action: String, attempt: Int): Check? = when {
        action == CHECK_IN && attempt == 1 -> Check(CHECK_IN, 2, LAST_MINUTES - FIRST_MINUTES)
        action == RETURN && attempt < MAX_RETURN_CHECKS -> Check(RETURN, attempt + 1, RETURN_INTERVAL_MINUTES)
        else -> null
    }

    /**
     * 到点不能先查一次预约的端，提前交给系统的全部时刻，从第一次的 [firstAt] 起。
     * 返座只排第一次：再隔 [RETURN_INTERVAL_MINUTES] 就过了暂离时限，座位已经放掉，不查就响只会误报。
     */
    fun ringsFrom(action: String, attempt: Int, firstAt: Long): List<Long> =
        listOfNotNull(firstAt, followUp(action, attempt)?.takeIf { action == CHECK_IN }?.let { firstAt + it.delayMinutes * 60_000 })

    /** A null result leaves existing notifications untouched. Only a confirmed empty booking or
     * completed action cancels one. Failed reads propagate so the host can apply its retry policy. */
    suspend fun check(
        action: String,
        attempt: Int,
        current: () -> Boolean,
        fetch: suspend () -> Result<MyBookingInfo?>?,
    ): Decision? {
        val valid = when (action) {
            CHECK_IN -> attempt in 1..2
            RETURN -> attempt in 1..MAX_RETURN_CHECKS
            RESTORE -> attempt == 1
            else -> false
        }
        currentCoroutineContext().ensureActive()
        if (!valid || !current()) return null
        val response = fetch() ?: return null
        currentCoroutineContext().ensureActive()
        if (!current()) return null
        val booking = response.getOrThrow()
        val pending = pendingAction(action, booking?.actionUrls?.keys.orEmpty())
        val next = if (pending == null) null else followUp(action, attempt)
        return Decision(booking, pending, next)
    }
}
