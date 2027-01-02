package com.xjtu.toolbox.harmony

import com.xjtu.toolbox.account.DEMO_ACCOUNT_ID
import com.xjtu.toolbox.auth.casSha256
import com.xjtu.toolbox.notification.TimedReminder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

class TimedReminderPlanTest {
    private val bus = TimedReminder("bus:1", "校车快发车了", "兴庆 → 创新港", at = 1_000, until = 2_000, route = "campus_bus")
    private val venue = TimedReminder("venue:1", "场馆快开始了", "羽毛球 3 号场", at = 3_000, until = 4_000, route = "venue")
    private val todo = """[{"id":${0x7ffe00},"key":"todo","deadlineMs":5}]"""

    private fun digest(text: String) = casSha256(text.encodeToByteArray()).toHexString()
    private fun append(items: List<TimedReminder>, delivered: Set<String> = emptySet(), account: String = "a") =
        TimedReminderPlan.append(todo, account, items, delivered, ::digest)

    @Test fun remindersJoinTheSnapshotWithoutTakingATodoSlot() {
        val rows = Json.parseToJsonElement(append(listOf(bus, venue)).payload).jsonArray.map { it.jsonObject }
        assertEquals(3, rows.size)
        assertEquals(3, rows.map { it.getValue("id").jsonPrimitive.int }.toSet().size)
        assertEquals(listOf("xjtu://campus_bus", "xjtu://venue"), rows.drop(1).map { it.getValue("clickUri").jsonPrimitive.content })
        assertEquals(listOf(1_000L, 3_000L), rows.drop(1).map { it.getValue("deadlineMs").jsonPrimitive.long })
        assertEquals(todo, append(listOf(bus), account = DEMO_ACCOUNT_ID).payload.replace(" ", ""))
    }

    @Test fun deliveredOnesStayMarkedAndLeaveTheTodoReceiptsAlone() {
        val batch = append(listOf(bus, venue))
        val busSlot = batch.slots.keys.first()
        var saved: Set<String>? = null
        val rest = TimedReminderPlan.strip("""{"delivered":[${0x7ffe00},$busSlot],"retry":false}""", batch) { saved = it }
        assertEquals(listOf(0x7ffe00), Json.parseToJsonElement(rest).jsonObject.getValue("delivered").jsonArray.map { it.jsonPrimitive.int })
        assertEquals(setOf(batch.slots.getValue(busSlot)), saved)

        val next = append(listOf(bus, venue), saved.orEmpty())
        val flags = Json.parseToJsonElement(next.payload).jsonArray.drop(1).map { it.jsonObject.getValue("delivered").jsonPrimitive.boolean }
        assertEquals(listOf(true, false), flags)
        saved = null
        TimedReminderPlan.strip("""{"delivered":[$busSlot],"retry":false}""", next) { saved = it }
        assertNull(saved, "没有新弹的就不用再写")
    }

    @Test fun anIdStaysWhenAnEarlierReminderExpires() {
        val key = append(listOf(venue)).slots.values.single()
        assertEquals(append(listOf(venue)).slots.keys.single(), append(listOf(bus, venue)).slots.entries.single { it.value == key }.key)
    }

    @Test fun wakesAtTheNextDeadlineThenAtExpiry() {
        assertEquals(1_000L, TimedReminderPlan.nextWakeMs(listOf(venue, bus), 500))
        assertEquals(2_000L, TimedReminderPlan.nextWakeMs(listOf(venue, bus), 1_500))
        assertNull(TimedReminderPlan.nextWakeMs(emptyList(), 0))
    }
}
