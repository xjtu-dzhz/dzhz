package com.xjtu.toolbox.venue

import com.xjtu.toolbox.notification.TimedReminder
import com.xjtu.toolbox.notification.TimedReminders
import com.xjtu.toolbox.util.campusEpochMsOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.datetime.LocalDateTime

class VenueBookingsTest {
    private fun slot(time: String, area: String = "3号场", date: String = "2026-12-28") = OrderDetail(date, time, area, 10.0, "1", "兴庆羽毛球馆")
    private fun order(id: String, status: Int, vararg details: OrderDetail) = OrderInfo(id, status, "", 0.0, details.toList())

    @Test
    fun `连着的时段合成一段，取消和待支付的不算`() {
        val found = listOf(
            order("a", 1, slot("20:00-21:00"), slot("19:00-20:00"), slot("19:00-20:00", "5号场")),
            order("b", 2, slot("08:00-09:00")),
            order("c", 0, slot("09:00-10:00")),
            order("d", 1, slot("认不出来")),
        ).bookings()
        assertEquals(listOf("3号场" to (1140 to 1260), "5号场" to (1140 to 1200)), found.map { it.area to (it.startMinute to it.endMinute) }.sortedBy { it.first })
    }

    @Test
    fun `开始前半小时提醒，点开去场馆页`() {
        val reminder = VenueReminders.reminderOf(listOf(order("a", 1, slot("19:00-20:00"))).bookings().single())
        assertEquals(campusEpochMsOf(LocalDateTime(2026, 12, 28, 18, 30)), reminder.at)
        assertEquals("19:00 兴庆羽毛球馆", reminder.title)
        assertEquals("venue", reminder.route)
    }

    @Test
    fun `到点只取得到一次，过时的不再给，整组替换不碰别的`() {
        val account = "timed_test"
        TimedReminders.clearAccount(account)
        fun item(id: String, at: Long, until: Long = at + 100) = TimedReminder(id, id, "", at, until, "venue")
        TimedReminders.replaceGroup(account, "venue:", listOf(item("venue:1", 2_000), item("venue:past", 500)), now = 1_000)
        TimedReminders.replaceGroup(account, "bus:", listOf(item("bus:1", 3_000)), now = 1_000)
        assertEquals(2_000, TimedReminders.nextAt(account))
        // 到点了还没弹就刷新了订单：这条不能丢
        TimedReminders.replaceGroup(account, "venue:", listOf(item("venue:1", 2_000)), now = 2_040)
        assertEquals(listOf("venue:1"), TimedReminders.claim(account, now = 2_050).map { it.id })
        // 弹过的，再刷新也不会回来
        TimedReminders.replaceGroup(account, "venue:", listOf(item("venue:1", 2_000)), now = 2_055)
        assertEquals(emptyList(), TimedReminders.claim(account, now = 2_060))
        TimedReminders.replaceGroup(account, "venue:", emptyList(), now = 2_100)
        assertEquals(3_000, TimedReminders.nextAt(account))
        // 睡过头了：发车以后才轮到，就不发了
        assertEquals(emptyList(), TimedReminders.claim(account, now = 9_000))
        assertNull(TimedReminders.nextAt(account))
    }
}
