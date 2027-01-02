package com.xjtu.toolbox.venue

import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.platform.keyValueStoreRootOverride
import com.xjtu.toolbox.util.UsageLog
import com.xjtu.toolbox.util.todayOnCampus
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

class VenueLogTest {
    private val previous = keyValueStoreRootOverride

    @BeforeTest fun setUp() { keyValueStoreRootOverride = Files.createTempDirectory("venue-log-").toFile() }
    @AfterTest fun tearDown() { keyValueStoreRootOverride = previous }

    private fun order(id: String, status: Int) = OrderInfo(
        id, status, "", 20.0, listOf(OrderDetail(todayOnCampus().toString(), "19:00-20:00", "1 号场", 20.0, "1", "文体中心羽毛球馆")),
    )

    @Test
    fun `只记订成的，后来取消的去掉，第二页之后的也留得住`() {
        VenueLog.record("a", listOf(order("1", 1), order("2", 0), order("3", 1)))
        VenueLog.record("a", listOf(order("4", 1), order("3", 2)))
        assertEquals(2, VenueLog.all("a").size)
        assertEquals(VenueVisit(todayOnCampus().toString(), "19:00-20:00", "文体中心羽毛球馆", "1 号场"), VenueLog.all("a").first())
        assertEquals(emptyList(), VenueLog.all("b"))
    }

    @Test
    fun `清空札记记录后，再看到那些订单也不记回来`() {
        VenueLog.record("a", listOf(order("1", 1)))
        UsageLog.clear("a")
        VenueLog.record("a", listOf(order("1", 1)))
        assertEquals(emptyList(), VenueLog.all("a"))
    }

    @Test
    fun `别的设备清空过的，同步回来也不算`() {
        VenueLog.record("a", listOf(order("1", 1)))
        keyValueStore("usage_log_a").putString("cleared|pad", todayOnCampus().toString())
        assertEquals(emptyList(), VenueLog.all("a"))
    }
}
