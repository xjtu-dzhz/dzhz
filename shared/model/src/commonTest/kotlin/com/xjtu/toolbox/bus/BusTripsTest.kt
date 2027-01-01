package com.xjtu.toolbox.bus

import com.xjtu.toolbox.notification.TimedReminders
import com.xjtu.toolbox.schedule.CalendarEventOrigin
import com.xjtu.toolbox.util.campusEpochMsOf
import com.xjtu.toolbox.util.todayOnCampus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.plus

class BusTripsTest {
    private val tomorrow = todayOnCampus().plus(DatePeriod(days = 1))

    private fun run(time: String, arrives: String? = null) = BusRun(
        "1号线(思源-创新港)", time, "创新港班车", 45, 30, "陕A", "思源", "创新港", listOf(BusStop("思源", time), BusStop("创新港", arrives)),
    )

    private fun at(date: LocalDate, hour: Int, minute: Int) = campusEpochMsOf(LocalDateTime(date, LocalTime(hour, minute)))

    @Test
    fun `进日程的时段到末站为止，不知道几点到只标发车`() {
        val known = BusTrip(tomorrow, run("08:00", arrives = "08:50")).toCalendarEvent()!!
        assertEquals(at(tomorrow, 8, 0), known.begin.toEpochMilliseconds())
        assertEquals(at(tomorrow, 8, 50), known.end.toEpochMilliseconds())
        assertEquals("思源 → 创新港", known.location)
        assertEquals(CalendarEventOrigin.BUS, known.origin)

        val unknown = BusTrip(tomorrow, run("08:00")).toCalendarEvent()!!
        assertEquals(unknown.begin, unknown.end)
        assertNull(BusTrip(tomorrow, run("待定")).toCalendarEvent())
    }

    @Test
    fun `提醒跟着提前量改，移出日程一起撤`() {
        val account = "bus_trip_reminder"
        val trip = BusTrip(tomorrow, run("08:00"), aheadMinutes = 30)
        BusTrips.put(account, trip)
        assertEquals(listOf(at(tomorrow, 7, 30)), TimedReminders.all(account).map { it.at })

        BusTrips.put(account, trip.copy(aheadMinutes = 45))
        assertEquals(listOf(at(tomorrow, 7, 15)), TimedReminders.all(account).map { it.at })
        assertEquals(listOf(45), BusTrips.all(account).map { it.aheadMinutes })

        BusTrips.put(account, trip.copy(aheadMinutes = null))
        assertEquals(emptyList(), TimedReminders.all(account))
        assertEquals(1, BusTrips.all(account).size)

        BusTrips.put(account, trip)
        BusTrips.cancel(account, trip)
        assertEquals(emptyList(), TimedReminders.all(account))
        assertEquals(emptyList(), BusTrips.all(account))
    }

    @Test
    fun `提醒写明发车时刻，晚到也不会说错还剩几分钟`() {
        val texts = BusTrip.AHEAD_CHOICES.map { ahead ->
            BusTrip(tomorrow, run("08:00"), ahead).reminder()!!.let { "${it.title} ${it.text}" }
        }
        assertEquals(1, texts.distinct().size)
        assertTrue("08:00" in texts.first())
    }

    @Test
    fun `各账号分开存，太久以前的不留`() {
        BusTrips.put("bus_trip_a", BusTrip(todayOnCampus().minus(DatePeriod(days = 31)), run("08:00")))
        BusTrips.put("bus_trip_a", BusTrip(tomorrow, run("09:00")))
        assertEquals(listOf("09:00"), BusTrips.all("bus_trip_a").map { it.run.time })
        assertEquals(emptyList(), BusTrips.all("bus_trip_b"))
    }

    private fun after(days: Int) = todayOnCampus().plus(DatePeriod(days = days))

    /** 明天那班设成每周 [days] 重复，返回它。 */
    private fun repeated(account: String, days: List<Int> = (1..7).toList(), ahead: Int? = null): BusTrip {
        val trip = BusTrip(tomorrow, run("08:00"), ahead)
        BusTrips.put(account, trip)
        return BusTrips.setDays(account, trip, days)
    }

    private fun times(account: String, from: Int, to: Int = from) = BusTrips.between(account, after(from), after(to)).map { it.run.time }

    @Test
    fun `每周重复的只在所选的几天，往后几周也算，避开节假日`() {
        val account = "bus_repeat_days"
        val weekday = tomorrow.dayOfWeek.isoDayNumber
        repeated(account, listOf(weekday))
        assertEquals(listOf(1, 8, 15), (0..20).filter { times(account, it).isNotEmpty() })
        assertEquals(listOf(after(1), after(15)), BusTrips.between(account, after(0), after(20), holidays = setOf(after(8))).map { it.date })
    }

    @Test
    fun `选的几天不含打开的那天，那天也照坐`() {
        val account = "bus_repeat_other_day"
        val next = after(2).dayOfWeek.isoDayNumber
        repeated(account, listOf(next))
        assertEquals(listOf(1, 2, 9), (0..14).filter { times(account, it).isNotEmpty() })
    }

    @Test
    fun `换班次和取消只影响当天，换回来、加回来就恢复`() {
        val account = "bus_repeat_one_day"
        val trip = repeated(account, ahead = 30)
        assertEquals(7, TimedReminders.all(account).size)

        BusTrips.change(account, trip, run("09:00"))
        assertEquals(listOf("09:00", "08:00"), times(account, 1, 2))
        assertEquals(at(tomorrow, 8, 30), TimedReminders.all(account).first().at)
        val changed = BusTrips.taking(account, tomorrow, run("09:00"))!!
        BusTrips.change(account, changed, run("08:00"))
        assertEquals(listOf("08:00", "08:00"), times(account, 1, 2))

        BusTrips.cancel(account, trip)
        assertEquals(listOf("08:00"), times(account, 1, 2))
        assertEquals(6, TimedReminders.all(account).size)
        BusTrips.put(account, BusTrip(tomorrow, run("08:00")))
        assertEquals(listOf("08:00", "08:00"), times(account, 1, 2))
    }

    @Test
    fun `全部日子去掉后变回单次，提醒只剩那一天`() {
        val account = "bus_repeat_stop"
        val trip = repeated(account, ahead = 30)
        val single = BusTrips.setDays(account, trip, emptyList())
        assertNull(single.repeatId)
        assertEquals(listOf("08:00"), times(account, 0, 14))
        assertEquals(1, TimedReminders.all(account).size)
        assertEquals(emptyList(), BusTrips.repeats(account))
    }

    @Test
    fun `时刻表没有这班车就不算，停开通知一次，放假不通知`() {
        val supported = TimedReminders.supported
        TimedReminders.supported = true
        try {
            val account = "bus_repeat_check"
            repeated(account)
            fun notices() = TimedReminders.all(account).filter { it.id.startsWith("bus_gone:") }

            BusTrips.check(account, after(2), emptyList())
            assertEquals(emptyList(), times(account, 2))
            assertEquals(emptyList(), notices())

            repeat(2) { BusTrips.check(account, tomorrow, listOf(run("07:00"), run("09:00"))) }
            assertEquals(emptyList(), times(account, 1))
            assertTrue("07:00、09:00" in notices().single().text)
            assertEquals(listOf("08:00"), times(account, 3))

            BusTrips.check(account, tomorrow, listOf(run("08:00")))
            assertEquals(listOf("08:00"), times(account, 1))
        } finally {
            TimedReminders.supported = supported
        }
    }
}
