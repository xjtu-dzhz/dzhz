package com.xjtu.toolbox.venue

import com.xjtu.toolbox.auth.MfaRequiredException
import com.xjtu.toolbox.auth.SessionBackend
import com.xjtu.toolbox.auth.SessionManager
import com.xjtu.toolbox.auth.SiteSession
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
import okhttp3.Response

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

    /** 会话总是失效、重登总要短信验证的场馆站。 */
    private class ExpiredSite : SiteSession(VenueSession.SITE_KEY, "场馆预订") {
        val silentLogins = mutableListOf<Boolean>()
        override suspend fun runLogin(username: String, password: String, backendHint: SessionBackend?) {
            silentLogins += silentLogin
            if (silentLogins.size > 1) throw MfaRequiredException(siteName)
        }
        override fun isAuthFailureResponse(response: Response, bodyPreview: String?) = true
    }

    private fun reLoginSilence(interactive: Boolean): Pair<Boolean, String> {
        val site = ExpiredSite()
        var reply = ""
        withSiteLogins(site) { manager, _, _ ->
            reply = runBlocking { venueAgentTools(manager, interactive).execute("get_venue_slots", "{}") }
        }
        return site.silentLogins.last() to reply
    }

    @Test
    fun `后台查询途中会话失效，重登不发短信并说明原因`() {
        val (silent, reply) = reLoginSilence(interactive = false)
        assertTrue(silent)
        assertTrue("需要短信验证码" in reply, reply)
        assertEquals(false, reLoginSilence(interactive = true).first)
    }

    @Test
    fun `没有保存凭据时说明登录不了`() {
        val manager = SessionManager().apply { register(VenueSession()) }
        val reply = runBlocking { venueAgentTools(manager).execute("get_venue_slots", """{"venue":"羽毛球"}""") }
        assertTrue(reply.startsWith("error: login_failed") && "no_saved_credentials" in reply, reply)
    }
}
