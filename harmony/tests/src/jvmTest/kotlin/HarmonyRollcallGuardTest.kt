package com.xjtu.toolbox.harmony

import com.xjtu.toolbox.account.Account
import com.xjtu.toolbox.auth.AccountSwitchedException
import com.xjtu.toolbox.auth.AuthExpiredException
import com.xjtu.toolbox.auth.CampusNetworkCheck
import com.xjtu.toolbox.auth.CampusSession
import com.xjtu.toolbox.auth.CasClient
import com.xjtu.toolbox.auth.CasRequest
import com.xjtu.toolbox.auth.LoginType
import com.xjtu.toolbox.auth.MfaCoordinator
import com.xjtu.toolbox.auth.SiteCall
import com.xjtu.toolbox.auth.channel
import com.xjtu.toolbox.lms.AppLmsSource
import com.xjtu.toolbox.lms.LmsClassroomApi
import com.xjtu.toolbox.lms.LmsDownloadJob
import com.xjtu.toolbox.lms.LmsDownloadResult
import com.xjtu.toolbox.lms.LmsFiles
import com.xjtu.toolbox.lms.LmsLogin
import com.xjtu.toolbox.lms.LmsNumberRollcall
import com.xjtu.toolbox.lms.LmsReplayVideo
import com.xjtu.toolbox.lms.LmsRollcallResult
import com.xjtu.toolbox.lms.LmsUpload
import com.xjtu.toolbox.lms.sendRollcallAnswer
import com.xjtu.toolbox.settings.SettingsStore
import com.xjtu.toolbox.webvpn.CampusWebVpnCodec
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpRequestTimeoutException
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
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class HarmonyRollcallGuardTest {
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
    private val target = LmsNumberRollcall(courseId = 12, id = 31, studentId = 72)
    private val rollcallUrl = "${LmsLogin.BASE_URL}/api/rollcall/31/answer_number_rollcall"
    private val ongoingDetailJson = """
        {"id":31,"course_id":12,"is_number":true,"is_expired":false,"status":"in_progress",
         "student_rollcalls":[{"student_id":72,"status":"absent"}]}
    """.trimIndent()

    private val unsupportedFiles = object : LmsFiles {
        override suspend fun image(url: String): ByteArray? = null
        override suspend fun upload(upload: LmsUpload): ByteArray? = null
        override val canSave: Boolean = false
        override suspend fun save(job: LmsDownloadJob): LmsDownloadResult =
            error("unsupported")
        override fun publicPathLabel(): String = ""
        override val supportsVideoQueue: Boolean = false
        override suspend fun queueReplayVideos(
            courseName: String,
            activityTitle: String,
            activityId: Int,
            videos: List<LmsReplayVideo>,
        ): Int = 0
        override suspend fun replayDownloadStates(activityId: Int): Map<String, String> = emptyMap()
    }

    private fun newSession(
        onPut: suspend io.ktor.client.engine.mock.MockRequestHandleScope.(io.ktor.client.request.HttpRequestData) -> io.ktor.client.request.HttpResponseData,
    ): Pair<CampusSession, AtomicInteger> {
        val putCount = AtomicInteger(0)
        val session = CampusSession(
            Account("fixture", "synthetic", rsaPublicKey = publicKey, rsaKeyTime = System.currentTimeMillis()),
            MfaCoordinator(),
            CasClient.create(
                engine = MockEngine { request ->
                    val url = request.url.toString()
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
                        url.startsWith("${LmsLogin.BASE_URL}/user/index") -> respond("<html>ok</html>")
                        url == "${LmsLogin.BASE_URL}/api/profile" -> respond(
                            """{"id":72}""",
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                        url == "${LmsLogin.BASE_URL}/api/rollcall/31" -> respond(
                            ongoingDetailJson,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                        request.method == HttpMethod.Put && url == rollcallUrl -> {
                            putCount.incrementAndGet()
                            assertEquals("close", request.headers[HttpHeaders.Connection])
                            onPut(this, request)
                        }
                        else -> respond(
                            """{}""",
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    }
                },
            ),
            networkMode = { SettingsStore.NETWORK_DIRECT },
            allSitesViaWebVpn = false,
            gatewayCodec = vpn,
        )
        return session to putCount
    }

    @Test
    fun submitSendsSinglePutWithConnectionCloseOnSuccessAndErrors() = runTest {
        // 200 OK
        run {
            val (session, puts) = newSession {
                respond("""{"success":true}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            }
            val reply = session.channel(LoginType.LMS, interactive = true)
                .send(CasRequest(rollcallUrl, LmsLogin.API_HEADERS, json = "{}"), SiteCall.SUBMIT, method = "PUT")
            assertEquals(200, reply.code)
            assertEquals(1, puts.get())
        }

        // 401 auth expired -> throws, never replays PUT
        run {
            val (session, puts) = newSession {
                respond("""{"message":"unauthorized"}""", HttpStatusCode.Unauthorized, headersOf(HttpHeaders.ContentType, "application/json"))
            }
            assertFailsWith<AuthExpiredException> {
                session.channel(LoginType.LMS, interactive = true)
                    .send(CasRequest(rollcallUrl, LmsLogin.API_HEADERS, json = "{}"), SiteCall.SUBMIT, method = "PUT")
            }
            assertEquals(1, puts.get())
        }

        // 302 redirect to login -> does not follow redirect, never replays PUT
        run {
            val (session, puts) = newSession {
                respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, "https://login.xjtu.edu.cn/cas/login"))
            }
            assertFailsWith<AuthExpiredException> {
                session.channel(LoginType.LMS, interactive = true)
                    .send(CasRequest(rollcallUrl, LmsLogin.API_HEADERS, json = "{}"), SiteCall.SUBMIT, method = "PUT")
            }
            assertEquals(1, puts.get())
        }

        // 307 non-login redirect -> does not follow redirect, maps to UNKNOWN
        run {
            val (session, puts) = newSession {
                respond("", HttpStatusCode.TemporaryRedirect, headersOf(HttpHeaders.Location, "${LmsLogin.BASE_URL}/user/index"))
            }
            val result = sendRollcallAnswer(31, "0123", "dev-1") { id, json ->
                val url = "${LmsLogin.BASE_URL}/api/rollcall/$id/answer_number_rollcall"
                session.channel(LoginType.LMS, interactive = true)
                    .send(CasRequest(url, LmsLogin.API_HEADERS, json = json), SiteCall.SUBMIT, method = "PUT")
                    .let { it.code to it.text }
            }
            assertEquals(LmsRollcallResult.UNKNOWN, result)
            assertEquals(1, puts.get())
        }

        // 500 server error -> maps to UNKNOWN, single PUT
        run {
            val (session, puts) = newSession {
                respond("""{"error":"server_error"}""", HttpStatusCode.InternalServerError, headersOf(HttpHeaders.ContentType, "application/json"))
            }
            val result = sendRollcallAnswer(31, "0123", "dev-1") { id, json ->
                val url = "${LmsLogin.BASE_URL}/api/rollcall/$id/answer_number_rollcall"
                session.channel(LoginType.LMS, interactive = true)
                    .send(CasRequest(url, LmsLogin.API_HEADERS, json = json), SiteCall.SUBMIT, method = "PUT")
                    .let { it.code to it.text }
            }
            assertEquals(LmsRollcallResult.UNKNOWN, result)
            assertEquals(1, puts.get())
        }

        // Timeout -> propagates once without retry
        run {
            val (session, puts) = newSession {
                throw HttpRequestTimeoutException(rollcallUrl, 30_000L)
            }
            assertFailsWith<HttpRequestTimeoutException> {
                session.channel(LoginType.LMS, interactive = true)
                    .send(CasRequest(rollcallUrl, LmsLogin.API_HEADERS, json = "{}"), SiteCall.SUBMIT, method = "PUT")
            }
            assertEquals(1, puts.get())
        }

        // IOException -> propagates once without retry
        run {
            val (session, puts) = newSession {
                throw IOException("connection reset")
            }
            assertFailsWith<IOException> {
                session.channel(LoginType.LMS, interactive = true)
                    .send(CasRequest(rollcallUrl, LmsLogin.API_HEADERS, json = "{}"), SiteCall.SUBMIT, method = "PUT")
            }
            assertEquals(1, puts.get())
        }

        // Malformed JSON -> maps to UNKNOWN, single PUT
        run {
            val (session, puts) = newSession {
                respond("{broken", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            }
            val result = sendRollcallAnswer(31, "0123", "dev-1") { id, json ->
                val url = "${LmsLogin.BASE_URL}/api/rollcall/$id/answer_number_rollcall"
                session.channel(LoginType.LMS, interactive = true)
                    .send(CasRequest(url, LmsLogin.API_HEADERS, json = json), SiteCall.SUBMIT, method = "PUT")
                    .let { it.code to it.text }
            }
            assertEquals(LmsRollcallResult.UNKNOWN, result)
            assertEquals(1, puts.get())
        }
    }

    @Test
    fun concurrentDoubleSubmitOnClassroomApiAndAppLmsSourceSendsAtMostOnePut() = runTest {
        // Direct LmsClassroomApi guard
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val directPuts = AtomicInteger(0)
        val api = LmsClassroomApi(
            get = { Json.parseToJsonElement(ongoingDetailJson) },
            userId = { 72 },
            putAnswer = { _, _ ->
                directPuts.incrementAndGet()
                entered.complete(Unit)
                release.await()
                200 to """{"success":true}"""
            },
            deviceId = { "dev-1" },
        )
        val first = async { api.answerNumberRollcall(target, "0123") }
        entered.await()
        val second = async { api.answerNumberRollcall(target, "0123") }
        assertEquals(LmsRollcallResult.UNKNOWN, second.await())
        release.complete(Unit)
        assertEquals(LmsRollcallResult.SUCCESS, first.await())
        assertEquals(1, directPuts.get())

        // AppLmsSource guard over MockEngine
        val sourceEntered = CompletableDeferred<Unit>()
        val sourceRelease = CompletableDeferred<Unit>()
        val (session, sourcePuts) = newSession {
            sourceEntered.complete(Unit)
            sourceRelease.await()
            respond("""{"success":true}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val source = AppLmsSource(
            siteProvider = { session.channel(LoginType.LMS, interactive = true) },
            files = unsupportedFiles,
            canAnswerRollcall = true,
        )
        val submit = requireNotNull(source.classroom.submitNumberRollcall)
        val run1 = async { submit(target, "0123") }
        sourceEntered.await()
        val run2 = async { submit(target, "0123") }
        assertEquals(LmsRollcallResult.UNKNOWN, run2.await())
        sourceRelease.complete(Unit)
        assertEquals(LmsRollcallResult.SUCCESS, run1.await())
        assertEquals(1, sourcePuts.get())
        assertTrue(source.classroom.submitNumberRollcall != null)
    }

    @Test
    fun disabledCanAnswerRollcallKeepsSubmitNullForIos() = runTest {
        val (session, puts) = newSession {
            respond("""{"success":true}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val source = AppLmsSource(
            siteProvider = { session.channel(LoginType.LMS, interactive = true) },
            files = unsupportedFiles,
            canAnswerRollcall = false,
        )
        assertEquals(null, source.classroom.submitNumberRollcall)
        assertEquals(0, puts.get())
    }
}
