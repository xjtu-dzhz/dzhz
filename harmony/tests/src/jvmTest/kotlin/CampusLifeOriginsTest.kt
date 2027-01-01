package com.xjtu.toolbox.auth

import com.xjtu.toolbox.coupon.CouponProtocol
import com.xjtu.toolbox.fitness.FitnessEndpoint
import com.xjtu.toolbox.fitness.FitnessLoginFlow
import com.xjtu.toolbox.fitness.FitnessWire
import com.xjtu.toolbox.pay.PaymentEndpoint
import com.xjtu.toolbox.webvpn.CampusWebVpnCodec
import io.ktor.client.engine.mock.*
import io.ktor.http.*
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.CancellationException
import kotlin.test.*

class CampusLifeOriginsTest {
    private val vpn = CampusWebVpnCodec { key, bytes, decrypt ->
        Cipher.getInstance("AES/CFB/NoPadding").apply {
            init(if (decrypt) Cipher.DECRYPT_MODE else Cipher.ENCRYPT_MODE,
                SecretKeySpec(key, "AES"), IvParameterSpec(key))
        }.doFinal(bytes)
    }

    @Test fun sportsGatewayUsesTheExactUrlsBuiltByTheSharedFormTransport() {
        val policy = CampusLifeOrigins(LoginType.FITNESS, vpn)
        val fallback = setOf(FitnessEndpoint.YEARS, FitnessEndpoint.SCORE)
        val writes = setOf(FitnessEndpoint.ENROLL, FitnessEndpoint.FAVORITE)
        for (endpoint in FitnessEndpoint.entries) {
            assertEquals(endpoint in writes, FitnessEndpoint.isWrite(endpoint.path))
            for (legacy in listOf(false, true)) {
                val request = FitnessWire.formRequest(endpoint.path, emptyList(), legacy)
                val logical = Url(request.url)
                val valid = legacy == endpoint.legacy || endpoint in fallback
                assertEquals(valid, policy.canPost(logical))
                if (valid) assertEquals(logical, policy.logical(assertNotNull(policy.wire(logical))))
                else assertNull(policy.wire(logical))
                assertNull(policy.wire(Url(request.url + "/other")))
            }
        }
    }

    @Test fun tokenExchangesRejectRedirectsEvenToAnotherApprovedPath() {
        for ((type, source, destination) in listOf(
            Triple(LoginType.CAMPUS_CARD, CampusCardLogin.TOKEN_URL, PaymentEndpoint.SELECTION.url),
            Triple(LoginType.CAMPUS_CARD, CampusCardLogin.USER_URL, CampusCardLogin.LOGIN_URL),
            Triple(LoginType.COUPON, "${CouponProtocol.TOKEN_URL}?code=fixture&userType=&employeeNo=", CouponProtocol.LIST_URL),
        )) {
            val policy = CampusLifeOrigins(type, vpn)
            val url = Url(source)
            val wire = assertNotNull(policy.wire(url))
            assertFailsWith<CasOriginRejected> {
                policy.redirectHeaders(url, wire, headersOf(HttpHeaders.Location, vpn.toVpnUrl(destination)))
            }
        }
    }

    @Test fun sportsLandingDoesNotAcceptOtherH5ModulesOrForwardTheToken() {
        val policy = CampusLifeOrigins(LoginType.FITNESS, vpn)
        val launch = FitnessWire.H5_HOME_URL + "?uid=fixture&school_id=s&term_id=t&student_num=n&card_id=c&user_type=2&token=test"
        assertNotNull(FitnessWire.launchOrNull(launch))
        assertNull(FitnessWire.launchOrNull(FitnessWire.H5_HOME_URL))
        assertNotNull(policy.wire(Url(launch)))
        assertEquals(vpn.toVpnUrl(launch.substringBefore('#')), policy.header("Referer", launch))
        assertNotNull(policy.wire(Url(launch.replace("/pages/index/index", "/pages/other"))), "带着完整登录参数的，落在哪一页都算启动入口")
        assertNull(policy.wire(Url(launch.replace("/h5xajt/", "/other/"))))
        assertNull(policy.header("X-Requested-With", "other"))
        assertNull(policy.header("Origin", "https://other.xjtu.edu.cn"))

        val landing = CasResponse(Url(launch), 200, byteArrayOf(), Headers.Empty)
        var calls = 0
        val flow = FitnessLoginFlow { request ->
            calls++
            if (request.url != FitnessWire.USER_INFO_URL) throw CancellationException("account closed")
            CasResponse(Url(request.url), 200, """{"status":1,"data":{"number":"fixture"}}""".encodeToByteArray(), Headers.Empty)
        }
        assertFailsWith<CancellationException> { flow.finish(landing) }
        assertEquals(2, calls)
    }

}
