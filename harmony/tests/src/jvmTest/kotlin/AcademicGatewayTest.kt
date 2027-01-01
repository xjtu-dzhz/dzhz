package com.xjtu.toolbox.auth

import com.xjtu.toolbox.jwapp.JwappEndpoints
import com.xjtu.toolbox.officialservices.OfficialServicesQuery
import com.xjtu.toolbox.ywtb.YwtbProfile
import com.xjtu.toolbox.webvpn.CampusWebVpnCodec
import com.xjtu.toolbox.webvpn.WebVpnUrl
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
            assertNull(policy.wire(Url(landing)))
            assertNull(policy.wire(Url(vpn.toVpnUrl(landing))))
            assertNull(policy.wire(Url("$qr/auth/a%2fb")))
            assertFalse(policy.canPost(Url("$qr/scan/example?locale=zh")))
            assertEquals(policy === portal, policy.canPost(Url("$qr/auth/example")))
        }
        assertFalse(mobile.canPost(Url(JwappEndpoints.SCHOOL_TIME)))
        assertNull(mobile.wire(Url(JwappEndpoints.SCORE_DETAIL + "?extra=1")))
        assertNull(teaching.wire(Url(term.replace("dqxnxq", "unrelated"))))
        assertFalse(teaching.canPost(Url(XJTULogin.JWXT_URL)))
        assertFalse(portal.canPost(Url(YwtbProfile.URL)))
        assertNull(portal.wire(Url(OfficialServicesQuery.headers().getValue("Referer"))))
        val login = Url(YwtbLogin.YWTB_LOGIN_URL)
        assertFailsWith<CasOriginRejected> {
            portal.redirectHeaders(login, assertNotNull(portal.wire(login)),
                headersOf(HttpHeaders.Location, vpn.toVpnUrl("$qr/auth/example")))
        }
        assertNull(portal.header(HttpHeaders.Authorization, "fixture"))
        assertNull(mobile.header("x-id-token", "fixture"))
    }

    @Test fun sharedLoginChecksAgreeWithGatewayOnTicketAndTokenDestinations() {
        val portal = AcademicOrigins(LoginType.YWTB, vpn, CampusLifeSiteHooks)
        val service = assertNotNull(Url(YwtbLogin.YWTB_LOGIN_URL).parameters["service"])
        val valid = "$service&ticket=fixture"
        assertEquals("fixture", YwtbLogin.landingTicket(Url(valid)))
        assertEquals(Url(valid), portal.logical(Url(vpn.toVpnUrl(valid))))
        val flagged = "$service&redirect=true&ticket=fixture"
        assertEquals("fixture", YwtbLogin.landingTicket(Url(flagged)))
        assertEquals(Url(flagged), portal.logical(Url(vpn.toVpnUrl(flagged))))
        for (bad in listOf(
            "$flagged&redirect=true", "$flagged&path=other", "$flagged&ticket=again",
            flagged.replace("redirect=true", "redirect=https%3A%2F%2Fexample.org"),
            flagged.replace("redirect=true", "redirect=false"),
            flagged.replace("main.html", "other.html"),
            "https://ywtb.xjtu.edu.cn/?redirect=true&ticket=fixture",
            valid.replace("ywtb.", "other."), valid.replace("/?", "/other?"),
            "$valid&ticket=second", "$valid&extra=unknown", "$valid#fragment",
            valid.replace("https:", "http:"), valid.replace("cn/?", "cn:444/?"),
        )) {
            assertNull(YwtbLogin.landingTicket(Url(bad)))
            if (!bad.startsWith("http:")) assertNull(portal.logical(Url(vpn.toVpnUrl(bad))))
        }

        val mobile = AcademicOrigins(LoginType.JWAPP, vpn, CampusLifeSiteHooks)
        val secure = landing.replace("http:", "https:")
        assertEquals("synthetic%2F1+2", JwappLogin.landingToken(Url(secure)))
        assertEquals(Url(secure), mobile.logical(Url(vpn.toVpnUrl(secure))))
        for (bad in listOf(secure.replace("/app/", "/other/app/"), "$secure&token=second", "$secure#fragment")) {
            assertNull(JwappLogin.landingToken(Url(bad)))
            assertNull(mobile.logical(Url(vpn.toVpnUrl(bad))))
        }
        assertFalse(JwxtLogin.atSite(Url("https://other.xjtu.edu.cn/?next=${XJTULogin.JWXT_URL}")))
    }

    @Test fun headerValuesComeFromTheSameRequestsAsTheApk() {
        val portal = AcademicOrigins(LoginType.YWTB, vpn, CampusLifeSiteHooks)
        val mobile = AcademicOrigins(LoginType.JWAPP, vpn, CampusLifeSiteHooks)
        val teaching = AcademicOrigins(LoginType.JWXT, vpn, CampusLifeSiteHooks)
        for (headers in listOf(YwtbProfile.headers, OfficialServicesQuery.headers("fixture"))) {
            for ((name, value) in headers) {
                val expected = when (name) {
                    "Origin" -> "https://${WebVpnUrl.INSTITUTION}"
                    "Referer" -> vpn.toVpnUrl(value)
                    else -> value
                }
                assertEquals(expected, portal.header(name.uppercase(), value))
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
