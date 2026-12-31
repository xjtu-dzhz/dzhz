package com.xjtu.toolbox.bus

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.xjtu.toolbox.campus.l10n.CampusStrings
import com.xjtu.toolbox.emptyroom.SeatReminderRequest
import com.xjtu.toolbox.platform.showBriefMessage
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlinx.datetime.LocalDate

/** 一班车能怎么安排。[choices] 是还来得及的提前量，发不了提醒的端是空的。 */
internal class BusTripState(val joined: Boolean, val aheadMinutes: Int?, val choices: List<Int>)

/**
 * 展开一班车时的「坐这班车」：加进日程，再选提前多久提醒。
 * [request] 向系统要通知权限；发不了通知的端是 null，只进日程。
 */
@Stable
internal class BusTripUi(private val account: String, private val request: SeatReminderRequest?) {
    private var revision by mutableIntStateOf(0)

    /** 已经发车、或发车时间认不出来的是 null，不给入口。 */
    fun stateOf(date: LocalDate, run: BusRun): BusTripState? {
        revision
        val now = Clock.System.now()
        val departs = BusTrip(date, run).departure?.takeIf { it > now } ?: return null
        val trip = BusTrips.find(account, BusTrip.idOf(date, run))
        val inTime = if (request == null) emptyList() else BusTrip.AHEAD_CHOICES.filter { departs - it.minutes > now }
        return BusTripState(trip != null, trip?.aheadMinutes, inTime)
    }

    /** 加入日程，提醒照上次选的；来不及那么早的，用还来得及的里面最早的。 */
    fun join(date: LocalDate, run: BusRun) {
        val choices = stateOf(date, run)?.choices ?: return
        val ahead = BusTrips.preferredAhead(account)?.let { wanted -> choices.lastOrNull { it <= wanted } }
        schedule(BusTrip(date, run, ahead)) { showBriefMessage(CampusStrings.current.busTripAdded) }
    }

    fun setAhead(date: LocalDate, run: BusRun, minutes: Int?) {
        BusTrips.preferAhead(account, minutes)
        schedule(BusTrip(date, run, minutes)) {}
    }

    fun leave(date: LocalDate, run: BusRun) {
        BusTrips.remove(account, BusTrip.idOf(date, run))
        revision++
    }

    /** 要提醒的先要通知权限。没给或弹窗开着时过了点，照样进日程，只是不提醒。 */
    private fun schedule(trip: BusTrip, onDone: () -> Unit) {
        fun save(saved: BusTrip) {
            BusTrips.put(account, saved)
            revision++
        }
        val ahead = trip.aheadMinutes
        if (ahead == null || request == null) {
            save(trip.copy(aheadMinutes = null))
            return onDone()
        }
        request { granted ->
            val inTime = trip.departure?.let { it - ahead.minutes > Clock.System.now() } == true
            save(if (granted && inTime) trip else trip.copy(aheadMinutes = null))
            when {
                !granted -> showBriefMessage(CampusStrings.current.busRemindNoPermission)
                !inTime -> showBriefMessage(CampusStrings.current.busRemindTooLate)
                else -> onDone()
            }
        }
    }
}

/** 让桌面校车卡片跟着这页的筛选走。只有桌面上摆了校车卡片时才给。 */
@Stable
class BusCardPin(private val onChanged: () -> Unit) {
    var filter by mutableStateOf(BusCardStore.filter)
        private set

    fun pin(value: BusCardFilter) {
        BusCardStore.filter = value
        filter = value
        onChanged()
    }
}
