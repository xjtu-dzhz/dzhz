package com.xjtu.toolbox.harmony

import com.xjtu.toolbox.auth.casSha256
import com.xjtu.toolbox.schedule.ExamItem
import com.xjtu.toolbox.util.campusEpochMsOf
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ScheduleProxyReminderPlanTest {
    private val nowMs = 1_800_000_000_000L
    private fun hexDigest(input: String): String =
        casSha256(input.encodeToByteArray()).toHexString().lowercase()

    @Test fun enforcesWindowLeadFloorSortDedupCapAndDeterministicIds() {
        val events = mutableListOf(
            // Below 60s lead floor
            ScheduleProxyReminderPlan.ScheduleProxyEvent(nowMs + 59_999L, "TooSoon", "", hexDigest("soon")),
            // Beyond 72h horizon
            ScheduleProxyReminderPlan.ScheduleProxyEvent(nowMs + ScheduleProxyReminderPlan.HORIZON_MS + 1L, "TooFar", "", hexDigest("far")),
            // Invalid clickUri
            ScheduleProxyReminderPlan.ScheduleProxyEvent(nowMs + 120_000L, "BadUri", "", hexDigest("baduri"), "https://example.com"),
            // Duplicate key (later should be dropped in favor of earlier)
            ScheduleProxyReminderPlan.ScheduleProxyEvent(nowMs + 300_000L, "DupLate", "", hexDigest("dup")),
            ScheduleProxyReminderPlan.ScheduleProxyEvent(nowMs + 180_000L, "DupEarly", "", hexDigest("dup")),
        )
        // Add 15 valid events at staggered times
        for (i in 0 until 15) {
            val trigger = nowMs + ScheduleProxyReminderPlan.MIN_LEAD_MS + (15 - i) * 10 * 60_000L
            events.add(ScheduleProxyReminderPlan.ScheduleProxyEvent(trigger, "Event $i", "Room $i", hexDigest("ev-$i")))
        }

        val planned = ScheduleProxyReminderPlan.planProxyReminders(events, nowMs)
        assertEquals(12, planned.size)
        assertEquals((0x810000..0x81000b).toList(), planned.map { it.id })
        assertTrue(planned.all { it.id in ScheduleProxyReminderPlan.PROXY_BASE..ScheduleProxyReminderPlan.PROXY_MAX })
        assertTrue(planned.zipWithNext().all { (a, b) -> a.deadlineMs <= b.deadlineMs })
        assertEquals("DupEarly", planned.first { it.key == hexDigest("dup") }.title)
        assertTrue(planned.none { it.title == "TooSoon" || it.title == "TooFar" || it.title == "BadUri" || it.title == "DupLate" })

        val decoded = Json.parseToJsonElement(ScheduleProxyReminderPlan.encodeProxyReminders(planned)).jsonArray
        assertEquals(12, decoded.size)
        assertEquals(0x810000, decoded[0].jsonObject.getValue("id").jsonPrimitive.int)
        assertEquals(planned[0].deadlineMs, decoded[0].jsonObject.getValue("deadlineMs").jsonPrimitive.long)
    }

    @Test fun emptyInputEncodesEmptyArrayAndExactBoundariesAreIncluded() {
        assertEquals("[]", ScheduleProxyReminderPlan.encodeProxyReminders(ScheduleProxyReminderPlan.planProxyReminders(emptyList(), nowMs)))
        val exact = listOf(
            ScheduleProxyReminderPlan.ScheduleProxyEvent(nowMs + ScheduleProxyReminderPlan.MIN_LEAD_MS, "Floor", "", hexDigest("floor")),
            ScheduleProxyReminderPlan.ScheduleProxyEvent(nowMs + ScheduleProxyReminderPlan.HORIZON_MS, "Ceil", "", hexDigest("ceil")),
        )
        val planned = ScheduleProxyReminderPlan.planProxyReminders(exact, nowMs)
        assertEquals(listOf("Floor", "Ceil"), planned.map { it.title })
        assertEquals(listOf(0x810000, 0x810001), planned.map { it.id })
    }

    @Test fun convertsUpcomingExamsSkippingPastOnes() {
        val now = campusEpochMsOf(LocalDateTime(LocalDate(2026, 9, 7), LocalTime(7, 0)))
        val exams = listOf(
            ExamItem(
                courseName = "线性代数",
                courseCode = "LIN101",
                examDate = "2026-09-09",
                examTime = "14:00-16:00",
                location = "东二101",
                seatNumber = "12",
            ),
            // Past exam
            ExamItem(
                courseName = "已考完",
                courseCode = "OLD",
                examDate = "2026-09-06",
                examTime = "09:00-11:00",
            ),
        )
        val events = ScheduleProxyReminderPlan.examEvents(exams, now, ::hexDigest)
        val planned = ScheduleProxyReminderPlan.planProxyReminders(events, now)
        assertTrue(planned.all { it.key.matches(Regex("^[a-f0-9]{64}$")) })
        val date = LocalDate(2026, 9, 9)
        assertEquals(listOf(
            campusEpochMsOf(LocalDateTime(LocalDate(2026, 9, 8), LocalTime(20, 0))),
            campusEpochMsOf(LocalDateTime(date, LocalTime(13, 0))),
        ), planned.map { it.deadlineMs })
        assertTrue(planned.all { it.title.contains("线性代数") && it.text.contains("12") })
        val early = campusEpochMsOf(LocalDateTime(LocalDate(2026, 9, 6), LocalTime(8, 0)))
        val rings = ScheduleProxyReminderPlan.examEvents(exams.take(1), early, ::hexDigest)
        // At 08:00 three days out, the one-hour alert is still 77 hours away.
        val firstAlert = early + 3_600_000L
        assertEquals(listOf(firstAlert, planned.first().deadlineMs), rings.map { it.triggerAtMs })
        assertTrue(rings.all { it.triggerAtMs <= early + ScheduleProxyReminderPlan.HORIZON_MS })
        val acrossRefreshes = (rings.map { it.triggerAtMs } + planned.map { it.deadlineMs }).distinct()
        assertEquals(listOf(firstAlert) + planned.map { it.deadlineMs }, acrossRefreshes)
    }

    @Test fun onlyDeadlinesLiveInTheSystemCountAsHandedOver() {
        assertEquals(setOf(1_800_000_060_000L), ScheduleProxyReminderPlan.liveDeadlines(
            """{"scheduled":1,"cancelled":0,"limited":true,"retry":false,"live":[1800000060000]}""",
        ))
        assertEquals(emptySet(), ScheduleProxyReminderPlan.liveDeadlines(
            """{"scheduled":0,"cancelled":1,"limited":true,"retry":false,"live":[]}""",
        ))
        for (reply in listOf("", "unsupported", "{}", """{"scheduled":0,"cancelled":0,"limited":false,"retry":true}"""))
            assertNull(ScheduleProxyReminderPlan.liveDeadlines(reply), reply)
    }
}
