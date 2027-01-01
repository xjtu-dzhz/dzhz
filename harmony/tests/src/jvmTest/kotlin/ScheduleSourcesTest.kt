package com.xjtu.toolbox.auth

import com.xjtu.toolbox.emptyroom.NoDataException
import com.xjtu.toolbox.settings.SettingsStore
import io.ktor.client.engine.mock.*
import io.ktor.http.*
import kotlinx.coroutines.runBlocking
import kotlinx.io.IOException
import kotlin.test.*

class ScheduleSourcesTest {

    @Test fun liveRoomsNeverFollowOrReplayExpiredRequestsAndRenewOnTheNextRead() = runBlocking {
        for (status in listOf(HttpStatusCode.Found, HttpStatusCode.Unauthorized, HttpStatusCode.Forbidden, HttpStatusCode.OK)) {
            with(Classroom(SettingsStore.NETWORK_VPN)) {
                try {
                    liveStatus = status
                    expired = status == HttpStatusCode.OK
                    assertFailsWith<AuthExpiredException> { live() }
                    assertEquals(listOf("fixture-1"), liveTokens.toList())
                    assertEquals(1, grants.size)
                    assertEquals(0, followedRedirects.get())
                    expired = false
                    liveStatus = HttpStatusCode.OK
                    assertEquals(1, live().freeCount)
                    assertEquals(listOf("fixture-1", "fixture-2"), liveTokens.toList())
                } finally { owner.close() }
            }
        }
    }

    @Test fun liveRoomsNeverTreatHttpBusinessOrTransportFailureAsAnEmptySnapshot() = runBlocking {
        with(Classroom(SettingsStore.NETWORK_DIRECT)) {
            try {
                liveStatus = HttpStatusCode.BadGateway
                assertFailsWith<IOException> { live() }
                liveStatus = HttpStatusCode.OK
                liveBody = """{"code":400,"message":"fixture"}"""
                assertFailsWith<IOException> { live() }
                liveBody = """{"code":0,"data":{"classroomStatusData":{}}}"""
                assertFailsWith<NoDataException> { live() }
                disconnected = true
                assertFailsWith<IOException> { live() }
                assertEquals(4, liveTokens.size)
            } finally { owner.close() }
        }
    }

    @Test fun classroomSelectsAnIsolatedClientAndCachesItsGrant() = runBlocking {
        data class Case(val mode: String, val viaVpn: Boolean, val verdict: String? = null)
        for (case in listOf(
            Case(SettingsStore.NETWORK_DIRECT, false),
            Case(SettingsStore.NETWORK_VPN, true),
            Case(SettingsStore.NETWORK_AUTO, false, """{"code":0,"data":true}"""),
            Case(SettingsStore.NETWORK_AUTO, true, """{"code":0,"data":false}"""),
            Case(SettingsStore.NETWORK_AUTO, true, """{"code":-1}"""),
        )) with(Classroom(case.mode, case.verdict)) {
            try {
                repeat(2) { assertTrue(read().isEmpty()) }
                assertEquals(if (case.verdict == null) 0 else 1, probes.get())
                assertEquals(if (case.viaVpn) 1 else 0, gateways.get())
                assertEquals(listOf(case.viaVpn), clients.toList())
                assertEquals(listOf(case.viaVpn), grants.toList())
                assertEquals(40, weeks.get())
            } finally { owner.close() }
        }
    }

    @Test fun classroomRefreshesNearExpiryAndDiscardsRejectedTokens() = runBlocking {
        with(Classroom(SettingsStore.NETWORK_DIRECT)) {
            try {
                timeoutSeconds = 600
                assertTrue(read().isEmpty())
                timeoutSeconds = 36000
                assertTrue(read().isEmpty())
                assertEquals(listOf(false, false), grants.toList())
                expired = true
                assertFailsWith<AuthExpiredException> { read() }
                assertEquals(2, grants.size)
                expired = false
                assertTrue(read().isEmpty())
                assertEquals(listOf(false, false, false), grants.toList())
                assertEquals(0, gateways.get())
                assertEquals(0, probes.get())
            } finally { owner.close() }
        }
    }

    @Test fun automaticClassroomChecksTheNetworkBeforeRenewal() = runBlocking {
        for (initiallyOnCampus in listOf(true, false)) {
            with(Classroom(SettingsStore.NETWORK_AUTO, """{"code":0,"data":$initiallyOnCampus}""")) {
                try {
                    timeoutSeconds = 600
                    assertTrue(read().isEmpty())
                    verdict = """{"code":0,"data":${!initiallyOnCampus}}"""
                    timeoutSeconds = 36000
                    repeat(2) { assertTrue(read().isEmpty()) }
                    assertEquals(2, probes.get())
                    assertEquals(listOf(!initiallyOnCampus, initiallyOnCampus), grants.toList())
                    assertEquals(1, gateways.get())
                } finally { owner.close() }
            }
        }
    }

    @Test fun automaticClassroomRechecksNetworkOnlyOnTheNextReadAfterTransportFailure() = runBlocking {
        for (initiallyOnCampus in listOf(true, false)) {
            with(Classroom(SettingsStore.NETWORK_AUTO, """{"code":0,"data":$initiallyOnCampus}""")) {
                try {
                    assertTrue(read().isEmpty())
                    verdict = """{"code":0,"data":${!initiallyOnCampus}}"""
                    disconnected = true
                    assertFailsWith<IOException> { read() }
                    assertEquals(1, probes.get())
                    assertEquals(listOf(!initiallyOnCampus), grants.toList())
                    disconnected = false
                    repeat(2) { assertTrue(read().isEmpty()) }
                    assertEquals(2, probes.get())
                    assertEquals(listOf(!initiallyOnCampus, initiallyOnCampus), grants.toList())
                    assertEquals(1, gateways.get())
                } finally { owner.close() }
            }
        }
    }

    private fun reply(url: String, body: String) = CasResponse(Url(url), 200, body.encodeToByteArray(), Headers.Empty)

    @Test fun classroomValidatesServiceAndExpiry() {
        assertEquals("ST-demo", JsLogin.findTicket(reply(JsLogin.SERVICE_URL + "?ticket=ST-demo", "")))
        assertNull(JsLogin.findTicket(reply("https://example.org/?ticket=ST-demo", "")))
        assertNull(JsLogin.findTicket(reply("http://js.xjtu.edu.cn/?ticket=ST-demo", "")))
        assertTrue(JsLogin.validUntil(600001, 0))
        assertFalse(JsLogin.validUntil(600000, 0))
        assertTrue(JsLogin.expiredBody("""{"code":401}"""))
    }

}
