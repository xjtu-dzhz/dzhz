package com.xjtu.toolbox.auth

import com.xjtu.toolbox.inbox.SchoolInboxEndpoint
import com.xjtu.toolbox.jwapp.JwappEndpoints
import com.xjtu.toolbox.officialservices.OfficialServicesQuery
import com.xjtu.toolbox.ywtb.YwtbProfile
import com.xjtu.toolbox.webvpn.CampusWebVpnCodec
import io.ktor.client.engine.mock.*
import io.ktor.http.*
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.test.*

class AcademicGatewayTest {
    private val vpn = CampusWebVpnCodec { key, bytes, decrypt ->
        Cipher.getInstance("AES/CFB/NoPadding").apply {
            init(if (decrypt) Cipher.DECRYPT_MODE else Cipher.ENCRYPT_MODE,
                SecretKeySpec(key, "AES"), IvParameterSpec(key))
        }.doFinal(bytes)
    }

    private val landing = "http://jwapp.xjtu.edu.cn/app/index?token=synthetic%2F1+2"
    private val term = "https://jwxt.xjtu.edu.cn/jwapp/sys/wdkb/modules/jshkcb/dqxnxq.do"
    private val qr = "https://login.xjtu.edu.cn/cas/qr"

    @Test fun allSharedTeachingEndpointsRoundTripWithTheirDeclaredBodyRules() {
        val teaching = AcademicOrigins(LoginType.JWXT, vpn, CampusLifeSiteHooks)
        for (endpoint in JwxtEndpoint.entries) {
            val url = Url(endpoint.url)
            assertSame(endpoint, JwxtEndpoint.resolve(endpoint.url))
            assertEquals(url, teaching.logical(assertNotNull(teaching.wire(url))))
            assertEquals(endpoint.post, teaching.canPost(url))
            assertEquals(endpoint == JwxtEndpoint.REPORT, teaching.wire(Url("$url?sessionID=1")) != null)
        }
    }

    @Test fun logicalSiteAndBodyChecksAlsoApplyToWrappedAddresses() {
        val mobile = AcademicOrigins(LoginType.JWAPP, vpn, CampusLifeSiteHooks)
        val teaching = AcademicOrigins(LoginType.JWXT, vpn, CampusLifeSiteHooks)
        val portal = AcademicOrigins(LoginType.YWTB, vpn, CampusLifeSiteHooks)
        for ((policy, allowed) in listOf(teaching to term, mobile to JwappEndpoints.TERM_SCORE, portal to OfficialServicesQuery.URL)) {
            for (url in listOf(term, JwappEndpoints.TERM_SCORE, OfficialServicesQuery.URL)) {
                assertEquals(url == allowed, policy.canPost(Url(url)))
                assertEquals(url == allowed, policy.logical(Url(vpn.toVpnUrl(url))) != null)
            }
            assertNull(policy.header(HttpHeaders.Cookie, "fixture"))
            if (policy !== mobile) assertNull(policy.wire(Url(landing)))
            assertNull(policy.wire(Url("$qr/auth/a%2fb")))
            assertFalse(policy.canPost(Url("$qr/scan/example?locale=zh")))
            assertEquals(policy === portal, policy.canPost(Url("$qr/auth/example")))
        }
        assertFalse(mobile.canPost(Url(JwappEndpoints.SCHOOL_TIME)))
        assertNull(mobile.wire(Url(JwappEndpoints.SCORE_DETAIL + "?extra=1")))
        assertNull(teaching.wire(Url(term.replace("dqxnxq", "unrelated"))))
        assertFalse(teaching.canPost(Url(XJTULogin.JWXT_URL)))
        for (page in SchoolInboxEndpoint.entries.map { it.url } + YwtbProfile.URL) {
            assertEquals(Url(page), portal.logical(assertNotNull(portal.wire(Url(page)))), page)
            assertFalse(portal.canPost(Url(page)))
            assertNull(teaching.wire(Url(page)))
        }
        assertNull(portal.wire(Url(OfficialServicesQuery.headers().getValue("Referer"))))
        val login = Url(YwtbLogin.YWTB_LOGIN_URL)
        assertFailsWith<CasOriginRejected> {
            portal.redirectHeaders(login, assertNotNull(portal.wire(login)),
                headersOf(HttpHeaders.Location, vpn.toVpnUrl("$qr/auth/example")))
        }
        assertNull(portal.header(HttpHeaders.Authorization, "fixture"))
        assertNull(mobile.header("x-id-token", "fixture"))
    }

    @Test fun fixedRequestHeadersSurviveTheGateway() {
        val portal = AcademicOrigins(LoginType.YWTB, vpn, CampusLifeSiteHooks)
        val mobile = AcademicOrigins(LoginType.JWAPP, vpn, CampusLifeSiteHooks)
        val teaching = AcademicOrigins(LoginType.JWXT, vpn, CampusLifeSiteHooks)
        for (headers in listOf(YwtbProfile.headers, OfficialServicesQuery.headers("fixture"))) {
            for ((name, value) in headers) {
                // 来源地址换成网关里的，与安卓一致
                val expected = when (name) {
                    "Origin" -> "https://webvpn.xjtu.edu.cn"
                    "Referer" -> vpn.toVpnUrl(value)
                    else -> value
                }
                assertEquals(expected, portal.header(name.uppercase(), value), name)
                if (name == "Referer") assertNull(teaching.header(name, value))
            }
        }
        for (field in listOf("x-terminal-info", "x-device-info", "User-Agent", "X-Requested-With", "Origin")) {
            assertNull(portal.header(field, "unexpected"))
        }
        val (key, value) = CasRequest.AJAX_HEADER
        assertEquals(value, teaching.header(key.lowercase(), value))
        assertNull(teaching.header(key, "unexpected"))
        assertNull(mobile.header(key, value))
        assertEquals("synthetic", mobile.header("authorization", "synthetic"))
        assertNull(teaching.header("authorization", "synthetic"))
        assertNull(teaching.header("x-id-token", "synthetic"))
    }

}
