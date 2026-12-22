package com.xjtu.toolbox.venue

import com.xjtu.toolbox.auth.SessionManager
import com.xjtu.toolbox.auth.VenueSession
import com.xjtu.toolbox.auth.withSiteLogins
import com.xjtu.toolbox.venue.VenueFakeUpstream.Companion.VENUE_A_NAME
import com.xjtu.toolbox.util.todayOnCampus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.plus

class AppVenueAgentToolsJvmTest {

    @Test
    fun `登录后经真实接口层查到明天的空场，不碰验证码`() = withSiteLogins(VenueSession()) { manager, _, fake ->
        val tomorrow = todayOnCampus().plus(DatePeriod(days = 1))
        val reply = runBlocking {
            venueAgentTools(manager).execute("get_venue_slots", """{"venue":"$VENUE_A_NAME","date":"$tomorrow"}""")
        }
        assertTrue(VENUE_A_NAME in reply, reply)
        assertTrue("空 3 个：场地1、场地2、场地3" in reply, reply)
        assertTrue("full: ${VenueFakeUpstream.SLOT_OCCUPIED}" in reply, reply)
        assertEquals(0, fake.venue.captchaCalls.get())
    }

    @Test
    fun `没有保存凭据时说明登录不了`() {
        val manager = SessionManager().apply { register(VenueSession()) }
        val reply = runBlocking { venueAgentTools(manager).execute("get_venue_slots", """{"venue":"羽毛球"}""") }
        assertTrue(reply.startsWith("error: login_failed") && "no_saved_credentials" in reply, reply)
    }
}
