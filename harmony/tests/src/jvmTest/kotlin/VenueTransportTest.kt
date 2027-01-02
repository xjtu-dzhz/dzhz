package com.xjtu.toolbox.auth

import com.xjtu.toolbox.venue.*
import com.xjtu.toolbox.webvpn.CampusWebVpnCodec
import com.xjtu.toolbox.webvpn.WebVpnUrl
import io.ktor.client.engine.mock.*
import io.ktor.http.*
import java.security.KeyPairGenerator
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class VenueTransportTest {
    private val vpn = CampusWebVpnCodec { key, bytes, decrypt ->
        Cipher.getInstance("AES/CFB/NoPadding").apply {
            init(if (decrypt) Cipher.DECRYPT_MODE else Cipher.ENCRYPT_MODE,
                SecretKeySpec(key, "AES"), IvParameterSpec(key))
        }.doFinal(bytes)
    }
    private val policy = VenueOrigins(vpn)
    private val root = VenueLogin.BASE_URL
    private val list = "$root/web/product/productData.html"
    private val cancel = "$root/web/order/delorder.html"

    @Test fun venueAndTextbookUseTheLoginFlowsActualEndpoints() {
        val textbook = TextbookOrigins()
        val sessions = listOf(policy, textbook, QmsOrigins(vpn))
        for (session in sessions) {
            for (endpoint in CasEndpoint.entries) {
                val url = Url(endpoint.url)
                assertNotNull(session.wire(url))
                assertEquals(endpoint.acceptsBody, session.canPost(url))
            }
            for (flow in MFAFlow.entries) {
                val phone = Url("https://${XJTULogin.CAS_HOST}${flow.phonePath}?state=fixture")
                assertNotNull(session.wire(phone))
                assertFalse(session.canPost(phone))
            }
            assertNull(session.wire(Url("https://login.xjtu.edu.cn/cas/unrelated")))
            assertFalse(session.canPost(Url("https://login.xjtu.edu.cn/cas/jwt/publicKey")))
        }
    }

    @Test fun replayRequiresAKnownReadEndpointAndNoBody() {
        assertTrue(VenueEndpoint.canReplay(CasRequest(VenueEndpoint.products(2))))
        assertFalse(VenueEndpoint.canReplay(CasRequest(cancel)))
        assertFalse(VenueEndpoint.canReplay(CasRequest(list, form = emptyList())))
        assertFalse(VenueEndpoint.canReplay(CasRequest(list, json = "{}")))
        assertFalse(VenueEndpoint.canReplay(CasRequest("$root/unknown")))
    }

    @Test fun orderTransportUsesGatewayHeadersAndNeverFollowsAWriteRedirect() = runTest {
        var count = 0
        val client = CasClient.create(isolatedOrigins = policy, engine = MockEngine { request ->
            count++
            assertEquals("https://" + WebVpnUrl.INSTITUTION, request.headers[HttpHeaders.Origin])
            assertEquals(vpn.toVpnUrl("$root/web/product/show.html?id=1"), request.headers[HttpHeaders.Referrer])
            assertEquals(vpn.toVpnUrl("$root/web/order/tobook.html"), request.url.toString())
            respond("", HttpStatusCode.TemporaryRedirect, headersOf(HttpHeaders.Location, VenueLogin.VENUE_OAUTH_URL))
        })
        try {
            assertFailsWith<kotlinx.io.IOException> {
                client.exchange(CasRequest("$root/web/order/tobook.html",
                    mapOf("Referer" to "$root/web/product/show.html?id=1", "Origin" to root),
                    form = listOf("param" to "{}")))
            }
            assertEquals(1, count)
        } finally { client.close() }
    }

    private val publicKey by lazy {
        val key = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        Base64.getEncoder().encodeToString(key.public.encoded)
    }

    @Test fun relativeVenueRedirectNeverLeavesTheHttpsGateway() = runTest {
        val seen = mutableListOf<String>()
        val client = CasClient.create(isolatedOrigins = policy, engine = MockEngine { req ->
            assertTrue(req.url.isHttps)
            assertEquals(WebVpnUrl.INSTITUTION, req.url.host)
            val target = assertNotNull(vpn.fromVpnUrl(req.url.toString()))
            seen += target
            when (target) {
                list -> respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, "/web/index.html"))
                "$root/web/index.html" -> respond("ok")
                else -> error("Unexpected request")
            }
        })
        try {
            assertEquals("ok", client.exchange(CasRequest(list)).casText())
            assertEquals(listOf(list, "$root/web/index.html"), seen)
        } finally { client.close() }
    }

}
