package com.xjtu.toolbox.bus

import com.xjtu.toolbox.campus.l10n.CampusStrings
import com.xjtu.toolbox.emptyroom.SeatReminderRequest
import com.xjtu.toolbox.platform.BriefMessages
import com.xjtu.toolbox.util.CampusTimeZone
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.toLocalDateTime

class BusTripUiTest {
    // 每条测试一个账号，不用清上一条留下的
    private val account = "bus_trip_ui_${Random.nextLong()}"
    private val briefs = mutableListOf<String>()

    @BeforeTest
    fun start() {
        BusTrips.preferAhead(account, 15)
        BriefMessages.sink = { briefs += it.text }
    }

    @AfterTest
    fun stop() {
        BriefMessages.sink = null
    }

    /** 过 [after] 发车的一班。 */
    private fun busIn(after: Duration): Pair<LocalDate, BusRun> {
        val departs = (Clock.System.now() + after).toLocalDateTime(CampusTimeZone)
        val run = BusRun("1号线", departs.time.toString().take(5), "创新港班车", 45, 30, "陕A", "思源", "创新港", emptyList())
        return departs.date to run
    }

    private fun aheads() = BusTrips.all(account).map { it.aheadMinutes }

    @Test
    fun `授权结果没有回来，车也已在日程里`() {
        val (date, run) = busIn(1.days)
        BusTripUi(account, request = {}).join(date, run)
        assertEquals(listOf<Int?>(null), aheads())
    }

    @Test
    fun `授权后补上提醒，等授权时已移出的不再放回`() {
        val (date, run) = busIn(1.days)
        val answers = mutableListOf<(Boolean) -> Unit>()
        val request: SeatReminderRequest = { answers += it }
        val ui = BusTripUi(account, request)

        ui.join(date, run)
        answers.single()(true)
        assertEquals(listOf<Int?>(15), aheads())

        ui.setAhead(date, run, 30)
        ui.leave(date, run)
        answers.last()(true)
        assertEquals(emptyList(), aheads())
    }

    @Test
    fun `要坐的车先发的在前，发走的不列`() {
        val ui = BusTripUi(account, request = null)
        val (tomorrow, late) = busIn(1.days)
        val (soonDate, soon) = busIn(90.minutes)
        val (goneDate, gone) = busIn((-90).minutes)
        ui.join(tomorrow, late)
        ui.join(soonDate, soon)
        BusTrips.put(account, BusTrip(goneDate, gone))
        assertEquals(listOf(BusTrip.idOf(soonDate, soon), BusTrip.idOf(tomorrow, late)), ui.upcoming().map { it.id })
    }

    @Test
    fun `来不及提醒时加入日程要说明`() {
        val (date, run) = busIn(5.minutes)
        BusTripUi(account, request = { it(true) }).join(date, run)
        assertEquals(listOf<Int?>(null), aheads())
        assertEquals(listOf(CampusStrings.current.busRemindTooLate), briefs)
    }

    @Test
    fun `平时选的是不提醒，在末班车上点提醒我照样提醒`() {
        BusTrips.preferAhead(account, null)
        val (date, run) = busIn(1.days)
        val ui = BusTripUi(account, request = { it(true) })
        ui.join(date, run)
        assertEquals(listOf<Int?>(null), aheads())
        ui.leave(date, run)
        ui.join(date, run, mustRemind = true)
        assertEquals(listOf<Int?>(15), aheads())
    }

    @Test
    fun `取消过的重复班次，点提醒我加回来也会提醒`() {
        BusTrips.preferAhead(account, null)
        val (date, run) = busIn(1.days)
        val ui = BusTripUi(account, request = { it(true) })
        ui.join(date, run)
        ui.setDays(BusTrips.taking(account, date, run)!!, listOf(date.dayOfWeek.isoDayNumber))
        ui.leave(date, run)
        ui.join(date, run, mustRemind = true)
        val back = BusTrips.taking(account, date, run)
        assertEquals(15, back?.aheadMinutes)
        assertEquals(listOf(date.dayOfWeek.isoDayNumber), back?.let(ui::repeat)?.days)
    }

    @Test
    fun `末班车发走了或已在日程里就不列`() {
        val ui = BusTripUi(account, request = null)
        val (date, departing) = busIn(1.days)
        val run = departing.copy(from = "思源中心", to = "创新港", stops = listOf(BusStop("思源中心"), BusStop("创新港")))
        assertEquals(listOf(run), lastRunsToCatch(listOf(run), date, "00:00", ui).map { it.run })
        assertEquals(emptyList(), lastRunsToCatch(listOf(run), date, "24:00", ui))
        ui.join(date, run)
        assertEquals(emptyList(), lastRunsToCatch(listOf(run), date, "00:00", ui))
    }
}
