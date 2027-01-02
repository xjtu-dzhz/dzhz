package com.xjtu.toolbox.auth

import com.xjtu.toolbox.account.Account
import com.xjtu.toolbox.lms.LmsLogin
import com.xjtu.toolbox.settings.SettingsStore
import com.xjtu.toolbox.webvpn.CampusWebVpnCodec
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.http.headersOf
import java.security.KeyPairGenerator
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.job
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SubmitFreshEngineTest {
    private val vpn = CampusWebVpnCodec { key, bytes, decrypt ->
        Cipher.getInstance("AES/CFB/NoPadding").apply {
            init(
                if (decrypt) Cipher.DECRYPT_MODE else Cipher.ENCRYPT_MODE,
                SecretKeySpec(key, "AES"),
                IvParameterSpec(key),
            )
        }.doFinal(bytes)
    }
    private val publicKey by lazy {
        val key = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        Base64.getEncoder().encodeToString(key.public.encoded)
    }

    @Test
    fun originAllowlistsPreserveOnlyConnectionClose() {
        val learning = LearningOrigins(LoginType.LMS, vpn)
        val qms = QmsOrigins(vpn)
        val ss = SsOrigins(vpn)
        val academic = AcademicOrigins(LoginType.JWXT, vpn)
        val attendance = AttendanceOrigins(vpn)
        val campusLife = CampusLifeOrigins(LoginType.COUPON, vpn)

        for (origin in listOf(learning, qms, ss, academic, attendance, campusLife)) {
            assertEquals("close", origin.header(HttpHeaders.Connection, "close"))
            assertEquals("close", origin.header(HttpHeaders.Connection, "CLOSE"))
            assertNull(origin.header(HttpHeaders.Connection, "keep-alive"))
            assertNull(origin.header(HttpHeaders.Connection, "upgrade"))
        }
    }

    @Test
    fun submitUsesFreshSingleUseEngineWithoutReusingPooledEngineOrClosingSessionCookies() = runTest {
        val pooledHits = AtomicInteger(0)
        val freshCreated = AtomicInteger(0)
        val freshHits = AtomicInteger(0)
        val freshClosed = AtomicInteger(0)
        val freshFinished = CompletableDeferred<Unit>()
        val rollcallUrl = "${LmsLogin.BASE_URL}/api/rollcall/31/answer_number_rollcall"

        val sawAckCookieOnGet = AtomicInteger(0)
        val sawSessionOnPut = AtomicInteger(0)
        val sawSessionOnGetAfterPut = AtomicInteger(0)
        var putCompleted = false

        val baseHandler: suspend io.ktor.client.engine.mock.MockRequestHandleScope.(
            io.ktor.client.request.HttpRequestData,
        ) -> io.ktor.client.request.HttpResponseData = { request ->
            val url = request.url.toString()
            val cookieHeader = request.headers[HttpHeaders.Cookie].orEmpty()
            when {
                request.url == Url(CampusNetworkCheck.URL) -> respond("""{"code":0,"data":false}""")
                url == "https://login.xjtu.edu.cn/cas/jwt/publicKey" -> respond(publicKey)
                url.startsWith(LmsLogin.AUTH_URL) -> respond(
                    "",
                    HttpStatusCode.Found,
                    headersOf(
                        HttpHeaders.Location,
                        "${LmsLogin.REDIRECT_URI}?code=test-code&state=${request.url.parameters["state"].orEmpty()}",
                    ),
                )
                url == LmsLogin.TOKEN_URL -> respond(
                    """{"access_token":"test-token"}""",
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
                url == LmsLogin.SESSION_URL -> respond(
                    """{}""",
                    headers = headersOf(
                        HttpHeaders.ContentType to listOf("application/json"),
                        LmsLogin.SESSION_HEADER to listOf("test-session"),
                    ),
                )
                url == "${LmsLogin.BASE_URL}/api/profile" -> {
                    assertEquals(true, "session=test-session" in cookieHeader, "expected session cookie on profile GET, got: $cookieHeader")
                    if (putCompleted) {
                        sawSessionOnGetAfterPut.incrementAndGet()
                        if ("rollcall_ack=ok" in cookieHeader) sawAckCookieOnGet.incrementAndGet()
                    }
                    respond(
                        """{"id":72}""",
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
                request.method == HttpMethod.Put && url == rollcallUrl -> {
                    assertEquals("close", request.headers[HttpHeaders.Connection])
                    assertEquals(true, "session=test-session" in cookieHeader, "expected session cookie on PUT, got: $cookieHeader")
                    assertEquals(0, freshClosed.get(), "fresh engine must still be open during PUT")
                    sawSessionOnPut.incrementAndGet()
                    putCompleted = true
                    respond(
                        """{"success":true}""",
                        HttpStatusCode.OK,
                        headersOf(
                            HttpHeaders.ContentType to listOf("application/json"),
                            HttpHeaders.SetCookie to listOf("rollcall_ack=ok; Path=/; Secure"),
                        ),
                    )
                }
                else -> respond("""{}""", headers = headersOf(HttpHeaders.ContentType, "application/json"))
            }
        }

        val client = CasClient.create(
            engine = MockEngine { request ->
                pooledHits.incrementAndGet()
                baseHandler(this, request)
            },
            freshEngine = {
                freshCreated.incrementAndGet()
                MockEngine { request ->
                    freshHits.incrementAndGet()
                    baseHandler(this, request)
                }.also { engine ->
                    engine.coroutineContext.job.invokeOnCompletion {
                        freshClosed.incrementAndGet()
                        freshFinished.complete(Unit)
                    }
                }
            },
        )
        val session = CampusSession(
            Account("fixture", "synthetic", rsaPublicKey = publicKey, rsaKeyTime = System.currentTimeMillis()),
            MfaCoordinator(),
            client,
            networkMode = { SettingsStore.NETWORK_DIRECT },
            allSitesViaWebVpn = false,
            gatewayCodec = vpn,
        )

        val lms = session.channel(LoginType.LMS, interactive = true)
        val reply = lms.send(
            CasRequest(rollcallUrl, LmsLogin.API_HEADERS, json = "{}"),
            SiteCall.SUBMIT,
            method = "PUT",
        )
        assertEquals(200, reply.code)
        assertEquals(1, freshCreated.get())
        assertEquals(1, freshHits.get())
        // close() 只是开始关闭：请求的超时计时协程在 IO 线程上取消完，引擎的 Job 才结束
        freshFinished.await()
        assertEquals(1, freshClosed.get())
        assertEquals(1, sawSessionOnPut.get())
        assertEquals(true, pooledHits.get() > 0)

        // Session cookies AND Set-Cookie written by PUT persist for subsequent GET after the one-shot client closes.
        val readReply = lms.send(
            CasRequest("${LmsLogin.BASE_URL}/api/profile", LmsLogin.API_HEADERS),
            SiteCall.READ,
        )
        assertEquals(200, readReply.code)
        assertEquals(1, freshCreated.get())
        assertEquals(1, freshClosed.get())
        assertEquals(true, sawSessionOnGetAfterPut.get() >= 1)
        assertEquals(true, sawAckCookieOnGet.get() >= 1)
    }
}
