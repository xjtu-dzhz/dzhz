package com.xjtu.toolbox.bus

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BusRulesTest {
    private fun run(line: String, vararg stops: String, time: String = "07:30", used: Int = 0, seats: Int = 49) = BusRun(
        lineName = line, time = time, category = "创新港班车", seats = seats, usedSeats = used, plate = "陕A00000",
        from = stops.first(), to = stops.last(), stops = stops.map { BusStop(it) },
    )

    private val toPort = run("3号线（思源中心-创新港）", "思源中心", "北池头公交站", "创新港")
    private val toCity = run("3号线（创新港-思源中心）", "创新港", "北池头公交站", "思源中心")
    private val yanta = run("兴庆B2线", "医学行政楼", "思源南广场")

    @Test fun directionMatters() {
        assertTrue(BusRules.runsBetween(toPort, "思源中心", "创新港"))
        assertFalse(BusRules.runsBetween(toCity, "思源中心", "创新港"))
    }

    @Test fun campusNamesResolveToStops() {
        assertTrue(BusRules.runsBetween(toPort, "兴庆校区", "创新港"))
        assertTrue(BusRules.runsBetween(yanta, "雁塔", "兴庆"))
        assertFalse(BusRules.runsBetween(yanta, "兴庆", "雁塔"))
    }

    @Test fun lastRunIsPickedPerDirection() {
        val early = run("3号线", "创新港", "思源中心", time = "17:30")
        val late = run("3号线", "创新港", "思源中心", time = "22:10")
        // 经停兴庆的也算兴庆到创新港，按到兴庆的时刻比
        val passing = run("B2线", "医学行政楼", "思源南广场", "创新港", time = "21:00")
            .let { it.copy(stops = listOf(it.stops[0], BusStop("思源南广场", "22:00"), it.stops[2])) }
        val outbound = run("3号线", "思源中心", "创新港", time = "21:30")
        assertEquals(
            listOf(
                LastRun("创新港", "兴庆", "22:10", late), LastRun("兴庆", "创新港", "22:00", passing),
                LastRun("雁塔", "创新港", "21:00", passing), LastRun("雁塔", "兴庆", "21:00", passing),
            ),
            BusRules.lastRuns(listOf(late, early, passing, outbound)),
        )
    }

    @Test fun lastIsJudgedByTheRouteTheRunShows() {
        val passing = run("B2线", "医学行政楼", "思源南广场", "创新港", time = "21:00")
        val direct = run("B3线", "医学行政楼", "创新港", time = "22:00")
        val sameTime = run("B4线", "医学行政楼", "创新港", time = "22:00", seats = 20)
        val all = listOf(passing, sameTime, direct)
        // 它是兴庆到创新港的最后一班，但雁塔到创新港后面还有车
        assertFalse(BusRules.isLast(passing, all))
        assertTrue(BusRules.isLast(direct, all))
        assertTrue(BusRules.isLast(sameTime, all))
        assertFalse(BusRules.isLast(run("校内线", "某地", "创新港"), all))
    }

    @Test fun missingStopNeverMatches() {
        assertFalse(BusRules.runsBetween(toPort, "不存在", null))
        assertFalse(BusRules.runsBetween(toPort, null, "不存在"))
        assertTrue(BusRules.runsBetween(toPort, null, null))
    }

    @Test fun searchUnderstandsRoutesAndSingleWords() {
        val all = listOf(toPort, toCity, yanta)
        assertEquals(listOf(toPort), BusRules.search(all, "思源中心到创新港"))
        assertEquals(listOf(toCity), BusRules.search(all, "创新港 思源中心"))
        assertEquals(listOf(toPort, toCity), BusRules.search(all, "北池头"))
        assertEquals(all, BusRules.search(all, "  "))
    }

    @Test fun searchUnderstandsPinyin() {
        val all = listOf(toPort, toCity, yanta)
        assertEquals(listOf(toPort), BusRules.search(all, "sy cxg"))
        assertEquals(listOf(toPort), BusRules.search(all, "xq chuangxingang"))
        assertEquals(listOf(toPort, toCity), BusRules.search(all, "bct"))
        // 按音节打空格的全拼是一个词，不是起终点
        assertEquals(all, BusRules.search(all, "si yuan"))
        assertEquals(listOf(toPort, toCity), BusRules.search(all, "xin gang"))
        assertEquals(listOf(toPort, toCity, yanta), BusRules.search(all, "xingqingxiaoqu"))
    }

    @Test fun seatsLeftAndTightness() {
        assertEquals(0, run("a", "x", "y", used = 60).seatsLeft)
        assertTrue(run("a", "x", "y", used = 49).isFull)
        assertTrue(run("a", "x", "y", used = 40).isTight)
        assertFalse(run("a", "x", "y", used = 30).isTight)
    }

    @Test fun shortNameDropsTheRouteInBrackets() {
        assertEquals("1号线", BusRules.shortLineName("1号线(三村西门-创新港)"))
        assertEquals("兴庆B2线", BusRules.shortLineName("兴庆B2线（雁塔-兴庆直达）"))
        assertEquals("（怪名字）", BusRules.shortLineName("（怪名字）"))
        assertTrue(BusRules.isDirect(run("1号线(三村西门直通车)", "x", "y")))
        assertFalse(BusRules.isDirect(run("3号线（思源中心-创新港）", "x", "y")))
    }

    @Test fun periodsFollowTheClock() {
        assertEquals("上午", BusRules.periodOf("06:20"))
        assertEquals("下午", BusRules.periodOf("12:00"))
        assertEquals("晚上", BusRules.periodOf("18:00"))
    }

    @Test fun aRunLeavingThisMinuteHasNotDeparted() {
        assertFalse(BusRules.hasDeparted(toPort, "07:30"))
        assertTrue(BusRules.hasDeparted(toPort, "07:31"))
    }
}
