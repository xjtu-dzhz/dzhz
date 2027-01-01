package com.xjtu.toolbox.auth

import com.xjtu.toolbox.qrlogin.CasQrLogin
import com.xjtu.toolbox.library.LibraryRequests
import com.xjtu.toolbox.library.focusTarget
import com.xjtu.toolbox.library.parseLibrarySeatQr
import com.xjtu.toolbox.account.Account
import com.xjtu.toolbox.judge.*
import com.xjtu.toolbox.iclassface.*
import com.xjtu.toolbox.profile.*
import com.xjtu.toolbox.schedule.ScheduleCacheStore
import com.xjtu.toolbox.ss.SsProfileApi
import com.xjtu.toolbox.lms.LmsLogin
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.*
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.*
import io.ktor.http.content.OutgoingContent
import java.net.URLDecoder
import java.security.KeyPairGenerator
import java.util.Base64
import kotlin.test.*
import com.xjtu.toolbox.home.HomeSessionWarmup
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.io.IOException

class CampusSessionTest {
    @Test fun warmupKeepsTheRankedCutoffAndDoesNotSubstituteOtherSites() {
        val ranked = listOf("unknown", "new_attendance", "ss", "jwxt", "dzpz")
        assertEquals(listOf(LoginType.ATTENDANCE, LoginType.SS, LoginType.JWXT), HomeSessionWarmup.rankedSites(ranked))
        assertEquals(10 * 60_000L, HomeSessionWarmup.FOREGROUND_INTERVAL_MS)
    }

    @Test
    fun getReauthenticatesAfterACasRedirect() = runBlocking {
        var signIns = 0
        var requests = 0
        withSession(handler = { request ->
            when (request.url) {
                Url(JWXT_URL) -> {
                    signIns++
                    respond("synthetic site")
                }
                Url(JWXT_QUERY) -> {
                    assertEquals(HttpMethod.Get, request.method)
                    if (++requests == 1) redirect(CAS_LOGIN) else respond("renewed")
                }
                Url(CAS_LOGIN) -> respond("synthetic CAS response without a form")
                else -> error("Unexpected fixture request")
            }
        }) { session ->
            assertEquals("renewed", session.requestJwxt(CasRequest(JWXT_QUERY), false))
            assertEquals(2, signIns)
            assertEquals(2, requests)
        }
    }

    @Test
    fun aSecondExpiredResponseEvictsTheSiteWithoutAnotherReplay() = runBlocking {
        var signIns = 0
        var requests = 0
        withSession(handler = { request ->
            when (request.url) {
                Url(JWXT_URL) -> {
                    signIns++
                    respond("synthetic site")
                }
                Url(JWXT_QUERY) -> {
                    if (++requests <= 2) respond(CAS_FORM) else respond("renewed")
                }
                else -> error("Unexpected fixture request")
            }
        }) { session ->
            assertFailsWith<AuthExpiredException> { session.requestJwxt(CasRequest(JWXT_QUERY), false) }
            assertFalse(LoginType.JWXT in session.readySites.value)
            assertEquals(2, requests)
            assertEquals(2, signIns)
            assertEquals("renewed", session.requestJwxt(CasRequest(JWXT_QUERY), false))
            assertEquals(3, signIns)
            assertEquals(setOf(LoginType.JWXT), session.readySites.value)
            session.close()
            assertTrue(session.readySites.value.isEmpty())
        }
    }

    @Test
    fun expiredFormPostIsNeverReplayedAndPreservesSpacesAndLiteralPluses() = runBlocking {
        var signIns = 0
        var posts = 0
        withSession(handler = { request ->
            when (request.url) {
                Url(JWXT_URL) -> {
                    signIns++
                    respond("synthetic site")
                }
                Url(JWXT_QUERY) -> if (request.method == HttpMethod.Post) {
                    posts++
                    val fields = request.bodyText().split('&').map { field ->
                        URLDecoder.decode(field.substringBefore('='), Charsets.UTF_8) to
                            URLDecoder.decode(field.substringAfter('='), Charsets.UTF_8)
                    }
                    assertEquals(listOf("name" to " a b ", "name" to "a+b", "empty" to ""), fields)
                    respond("", HttpStatusCode.Unauthorized)
                } else respond("renewed")
                else -> error("Unexpected fixture request")
            }
        }) { session ->
            assertFailsWith<AuthExpiredException> {
                session.requestJwxt(
                    CasRequest(JWXT_QUERY, form = listOf("name" to " a b ", "name" to "a+b", "empty" to "")),
                    false,
                )
            }
            assertEquals(1, posts)
            assertEquals(1, signIns)
            assertEquals("renewed", session.requestJwxt(CasRequest(JWXT_QUERY), false))
            assertEquals(2, signIns)
        }
    }

    @Test
    fun unrelatedRedirectAndForbiddenDoNotReauthenticate() = runBlocking {
        var signIns = 0
        var requests = 0
        val unrelated = "https://fixture.xjtu.edu.cn/other"
        withSession(handler = { request ->
            when (request.url) {
                Url(JWXT_URL) -> {
                    signIns++
                    respond("synthetic site")
                }
                Url(JWXT_QUERY) -> if (++requests == 1) redirect(unrelated)
                    else respond("synthetic denial", HttpStatusCode.Forbidden)
                Url(unrelated) -> respond("", HttpStatusCode.Unauthorized)
                else -> error("Unexpected fixture request")
            }
        }) { session ->
            assertEquals("校园请求跳转到非预期站点",
                assertFailsWith<IOException> { session.requestJwxt(CasRequest(JWXT_QUERY), false) }.message)
            assertEquals("服务返回 HTTP 403",
                assertFailsWith<IOException> { session.requestJwxt(CasRequest(JWXT_QUERY), false) }.message)
            assertEquals(1, signIns)
            assertEquals(2, requests)
        }
    }

    @Test
    fun libraryRenewsTheGatewayAfterSameHostLoginLanding() = runBlocking {
        var seatLogins = 0
        var gatewayLogins = 0
        var requests = 0
        val library = CampusSession.LIBRARY_GATEWAY
        val page = LibraryRequests.page(LibraryRequests.MY, interactive = false)
        val query = library + LibraryRequests.MY
        withSession(handler = { request ->
            when (request.url) {
                Url("$library/seat/") -> {
                    seatLogins++
                    respond("synthetic seat page")
                }
                Url(query) -> {
                    assertEquals(HttpMethod.Get, request.method)
                    assertEquals("$library/seat/", request.headers[HttpHeaders.Referrer])
                    if (++requests == 1) redirect("/login/") else respond("renewed")
                }
                Url("$WEBVPN_ORIGIN/login/") -> respond("synthetic gateway before login")
                Url("$WEBVPN_ORIGIN/login?cas_login=true") -> {
                    gatewayLogins++
                    redirect("$library/seat/previous")
                }
                Url("$library/seat/previous") -> respond("synthetic seat denial", HttpStatusCode.Forbidden)
                else -> error("Unexpected fixture request")
            }
        }) { session ->
            assertEquals("renewed", session.libraryRequest(page).text)
            assertEquals(1, gatewayLogins)
            assertEquals(2, seatLogins)
            assertEquals(2, requests)
        }
    }

    @Test
    fun lmsBrowserWarmupUsesLmsPkceAndDoesNotExposeLmsCookieToIdentityOrigin() = runBlocking {
        var authorizeCalls = 0
        var probeCookie = ""
        withSession(handler = { request ->
            when {
                request.url.toString().substringBefore('?') == LmsLogin.AUTH_URL -> {
                    authorizeCalls++
                    val state = assertNotNull(request.url.parameters["state"])
                    if (authorizeCalls == 1) {
                        redirect("${LmsLogin.REDIRECT_URI}?code=synthetic&state=$state")
                    } else {
                        assertEquals("lms-web", request.url.parameters["client_id"])
                        assertEquals("S256", request.url.parameters["code_challenge_method"])
                        probeCookie = request.headers[HttpHeaders.Cookie].orEmpty()
                        redirect("${LmsLogin.BASE_URL}/")
                    }
                }
                request.url.encodedPath == "/auth/callback" -> respond("synthetic LMS callback")
                request.url == Url(LmsLogin.TOKEN_URL) -> respond("""{"access_token":"synthetic"}""")
                request.url.encodedPath == "/next/api/login" ->
                    respond("", headers = headersOf(LmsLogin.SESSION_HEADER, "synthetic-session"))
                request.url == Url("${LmsLogin.BASE_URL}/") -> respond("synthetic LMS landing")
                else -> error("Unexpected fixture request")
            }
        }) { session ->
            session.loginSite(LoginType.LMS, interactive = false)
            session.prepareLmsBrowserSso()
            assertEquals(2, authorizeCalls)
            assertTrue(session.isSiteReady(LoginType.LMS))
            assertFalse(probeCookie.contains("session=synthetic-session"))
        }
    }

    @Test
    fun lmsBrowserWarmupKeepsExistingSessionWhenProbeHasNetworkFailure() = runBlocking {
        var authorizeCalls = 0
        var apiReads = 0
        withSession(handler = { request ->
            when {
                request.url.toString().substringBefore('?') == LmsLogin.AUTH_URL -> {
                    authorizeCalls++
                    if (authorizeCalls == 2) throw IOException("synthetic probe outage")
                    val state = assertNotNull(request.url.parameters["state"])
                    redirect("${LmsLogin.REDIRECT_URI}?code=synthetic&state=$state")
                }
                request.url.encodedPath == "/auth/callback" -> respond("synthetic LMS callback")
                request.url == Url(LmsLogin.TOKEN_URL) -> respond("""{"access_token":"synthetic"}""")
                request.url.encodedPath == "/next/api/login" ->
                    respond("", headers = headersOf(LmsLogin.SESSION_HEADER, "synthetic-session"))
                request.url == Url(LmsLogin.BASE_URL + "/api/fixture") -> {
                    apiReads++
                    assertTrue(request.headers[HttpHeaders.Cookie].orEmpty().contains("session=synthetic-session"))
                    respond("synthetic API result")
                }
                else -> error("Unexpected fixture request")
            }
        }) { session ->
            session.loginSite(LoginType.LMS, interactive = false)
            session.prepareLmsBrowserSso()
            assertTrue(session.isSiteReady(LoginType.LMS))
            assertEquals("synthetic API result", session.requestLms(LmsLogin.BASE_URL + "/api/fixture", null, false))
            assertEquals(2, authorizeCalls)
            assertEquals(1, apiReads)
        }
    }

    @Test
    fun lmsBrowserWarmupCancelsWhenItsAccountSessionCloses() = runBlocking {
        var authorizeCalls = 0
        val probeStarted = CompletableDeferred<Unit>()
        val holdProbe = CompletableDeferred<Unit>()
        val client = CasClient.create(engine = MockEngine { request ->
            if (request.url == Url(PUBLIC_KEY_URL)) return@MockEngine respond(publicKey)
            when {
                request.url.toString().substringBefore('?') == LmsLogin.AUTH_URL -> {
                    authorizeCalls++
                    val state = assertNotNull(request.url.parameters["state"])
                    if (authorizeCalls == 1) redirect("${LmsLogin.REDIRECT_URI}?code=synthetic&state=$state")
                    else {
                        probeStarted.complete(Unit)
                        holdProbe.await()
                        redirect("${LmsLogin.BASE_URL}/")
                    }
                }
                request.url.encodedPath == "/auth/callback" -> respond("synthetic LMS callback")
                request.url == Url(LmsLogin.TOKEN_URL) -> respond("""{"access_token":"synthetic"}""")
                request.url.encodedPath == "/next/api/login" ->
                    respond("", headers = headersOf(LmsLogin.SESSION_HEADER, "synthetic-session"))
                request.url == Url("${LmsLogin.BASE_URL}/") -> respond("synthetic LMS landing")
                else -> error("Unexpected fixture request")
            }
        })
        val session = CampusSession(
            Account("fixture", "synthetic", fpVisitorId = "fixture"), MfaCoordinator(), client,
        )
        try {
            session.loginSite(LoginType.LMS, interactive = false)
            val warmup = async { runCatching { session.prepareLmsBrowserSso() } }
            withTimeout(5_000) { probeStarted.await() }
            session.close()
            assertIs<AccountSwitchedException>(withTimeout(5_000) { warmup.await() }.exceptionOrNull())
            Unit
        } finally {
            holdProbe.complete(Unit)
            session.close()
        }
    }

    @Test
    fun emptyLmsPostUsesZeroBytesWithJsonMimeAndBusinessForbiddenKeepsTheSite() = runBlocking {
        var signIns = 0
        var posts = 0
        val query = LmsLogin.BASE_URL + "/api/fixture"
        withSession(handler = { request ->
            when {
                request.url.toString().substringBefore('?') == LmsLogin.AUTH_URL -> {
                    signIns++
                    val state = assertNotNull(request.url.parameters["state"])
                    redirect(LmsLogin.REDIRECT_URI + "?code=synthetic&state=$state")
                }
                request.url.encodedPath == "/auth/callback" -> respond("synthetic LMS callback")
                request.url == Url(LmsLogin.TOKEN_URL) -> respond("""{"access_token":"synthetic"}""")
                request.url.encodedPath == "/next/api/login" ->
                    respond("", headers = headersOf(LmsLogin.SESSION_HEADER, "synthetic-session"))
                request.url == Url(query) && request.method == HttpMethod.Post -> {
                    posts++
                    LmsLogin.API_HEADERS.forEach { (key, value) -> assertEquals(value, request.headers[key]) }
                    assertEquals(ContentType.Application.Json, request.body.contentType?.withoutParameters())
                    assertContentEquals(byteArrayOf(), assertIs<OutgoingContent.ByteArrayContent>(request.body).bytes())
                    respond("没有权限", HttpStatusCode.Forbidden)
                }
                request.url == Url(query) -> {
                    assertEquals(HttpMethod.Get, request.method)
                    respond("synthetic data")
                }
                else -> error("Unexpected fixture request")
            }
        }) { session ->
            assertEquals("服务返回 HTTP 403",
                assertFailsWith<IOException> { session.requestLms(query, "", false) }.message)
            assertEquals("synthetic data", session.requestLms(query, null, false))
            assertEquals(1, posts)
            assertEquals(1, signIns)
        }
    }

    @Test
    fun lmsAttachmentKeepsTheSchoolCookieInTheSessionAndFollowsTheOriginalSignedHop() = runBlocking {
        val lms = LmsLogin.BASE_URL
        val namedCookie = "synthetic_lms=fixture"
        val blob = "$lms/api/uploads/15/blob?old=private"
        val media = "https://media.xjtu.edu.cn/fixture.pdf?signature=sample"
        val payload = "%PDF-fixture".encodeToByteArray()
        var mediaReads = 0
        val anonymous = HttpClient(MockEngine { request ->
            mediaReads++
            assertEquals(Url(media), request.url)
            assertEquals(HttpMethod.Get, request.method)
            assertNull(request.headers[HttpHeaders.Cookie])
            assertNull(request.headers[HttpHeaders.Authorization])
            respond(payload, headers = headersOf(HttpHeaders.ContentType, "application/pdf"))
        }) { followRedirects = false }
        try {
            withSession(handler = { request ->
                when {
                    request.url.toString().substringBefore('?') == LmsLogin.AUTH_URL -> {
                        val state = assertNotNull(request.url.parameters["state"])
                        redirect(LmsLogin.REDIRECT_URI + "?code=synthetic&state=$state")
                    }
                    request.url.encodedPath == "/auth/callback" -> respond("synthetic LMS callback")
                    request.url == Url(LmsLogin.TOKEN_URL) -> respond("""{"access_token":"synthetic"}""")
                    request.url.encodedPath == "/next/api/login" -> respond("", headers = headersOf(
                        LmsLogin.SESSION_HEADER to listOf("synthetic-session"),
                        HttpHeaders.SetCookie to listOf("$namedCookie; Domain=xjtu.edu.cn; Path=/; Secure"),
                    ))
                    request.url == Url(blob) -> {
                        assertEquals(HttpMethod.Get, request.method)
                        assertTrue(request.headers[HttpHeaders.Cookie].orEmpty().contains(namedCookie))
                        redirect(media)
                    }
                    request.url.encodedPath == "/api/uploads/16/blob" -> respond("", HttpStatusCode.Forbidden)
                    else -> error("Unexpected synthetic request")
                }
            }) { session ->
                val attachment = session.lmsAttachment(blob, "document.pdf", "application/pdf", anonymous)
                assertContentEquals(payload, attachment.bytes)
                assertEquals(1, mediaReads)
                assertEquals(403, assertFailsWith<CampusHttpError> {
                    session.lmsAttachment("/api/uploads/16/blob", "document.pdf", "application/pdf", anonymous)
                }.status)
                assertEquals(1, mediaReads)
            }
        } finally {
            anonymous.close()
        }
    }

    @Test
    fun closeCancelsMfaInputAndTheOperationWaitingForItsLock() = runBlocking {
        val mfa = MfaCoordinator()
        val detach = mfa.attachMfaHost()
        try {
            withSession(mfa, handler = { request ->
                when (request.url) {
                    Url(JWXT_URL) -> redirect(CAS_LOGIN)
                    Url(CAS_LOGIN) -> respond(SAFETY_FORM)
                    else -> error("Unexpected fixture request")
                }
            }) { session ->
                withContext(Dispatchers.IO) {
                    withTimeout(5_000) {
                        val verifying = async { runCatching { session.verify(includeYwtb = false) } }
                        mfa.awaitingMfaInput.first { it }
                        // The same dispatcher lets this operation enter the mutex before async returns.
                        val waiting = async(start = CoroutineStart.UNDISPATCHED) {
                            runCatching { session.requestJwxt(CasRequest(JWXT_QUERY), false) }
                        }
                        assertFalse(waiting.isCompleted)
                        session.close()
                        assertIs<AccountSwitchedException>(verifying.await().exceptionOrNull())
                        assertIs<AccountSwitchedException>(waiting.await().exceptionOrNull())
                        assertNull(mfa.activeMfaRequest.value)
                        assertFalse(mfa.awaitingMfaInput.value)
                        assertFailsWith<AccountSwitchedException> { session.requestJwxt(CasRequest(JWXT_QUERY), false) }
                    }
                }
            }
        } finally {
            detach()
        }
    }

    @Test
    fun closeCancelsAnInFlightBusinessRequest() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        withSession(handler = { request ->
            when (request.url) {
                Url(JWXT_URL) -> respond("synthetic site")
                Url(JWXT_QUERY) -> try {
                    started.complete(Unit)
                    awaitCancellation()
                } finally {
                    stopped.complete(Unit)
                }
                else -> error("Unexpected fixture request")
            }
        }) { session ->
            withTimeout(5_000) {
                val request = async { runCatching { session.requestJwxt(CasRequest(JWXT_QUERY), false) } }
                started.await()
                session.close()
                assertIs<AccountSwitchedException>(request.await().exceptionOrNull())
                stopped.await()
            }
        }
    }

    @Test
    fun callerCancellationKeepsItsCauseAndDoesNotCloseTheSession() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        var requests = 0
        withSession(handler = { request ->
            when (request.url) {
                Url(JWXT_URL) -> respond("synthetic site")
                Url(JWXT_QUERY) -> if (++requests == 1) {
                    try {
                        started.complete(Unit)
                        awaitCancellation()
                    } finally {
                        stopped.complete(Unit)
                    }
                } else respond("still available")
                else -> error("Unexpected fixture request")
            }
        }) { session ->
            withTimeout(5_000) {
                val request = async { session.requestJwxt(CasRequest(JWXT_QUERY), false) }
                started.await()
                request.cancel(CancellationException("synthetic caller cancellation"))
                assertEquals("synthetic caller cancellation",
                    assertFailsWith<CancellationException> { request.await() }.message)
                stopped.await()
                assertEquals("still available", session.requestJwxt(CasRequest(JWXT_QUERY), false))
            }
        }
    }

    @Test fun publicProfileStoresDoNotCollideOnPunctuationOrSurviveRemoval() {
        val one = StudentInfoCache.publicStore("fixture-a")
        val other = StudentInfoCache.publicStore("fixture_a")
        try {
            one.putString("fixture", "first")
            other.putString("fixture", "second")
            assertEquals("first", StudentInfoCache.publicStore("fixture-a").getString("fixture"))
            one.clear()
            assertNull(StudentInfoCache.publicStore("fixture-a").getString("fixture"))
            assertEquals("second", other.getString("fixture"))
            assertFailsWith<IllegalArgumentException> { StudentInfoCache.publicStore("") }
        } finally {
            one.clear()
            other.clear()
        }
    }

    @Test fun profileOnlyCachesPublicBaseFieldsAndRejectsUnknownCaptions() {
        var stored: String? = null
        val cache = object : ScheduleCacheStore {
            override fun readJson(key: String, ttlMs: Long) = stored
            override fun readJsonStale(key: String) = stored
            override fun writeJson(key: String, json: String) { stored = json }
            override fun dropJson(key: String) { stored = null }
            override fun ageMsOfJson(key: String) = null
        }
        val base = listOf(
            SsProfileApi.Field("school", "学院", "public_fixture"),
            SsProfileApi.Field("mobile", "手机号", "personal_fixture"),
            SsProfileApi.Field("unknown", "新字段", "unknown_fixture"),
        )
        val doc = assertNotNull(studentInfoDoc(mapOf(
            SsProfileApi.Part.BASE to listOf(base),
            SsProfileApi.Part.FAMILY to listOf(listOf(SsProfileApi.Field("name", "姓名", "family_fixture"))),
        )))
        assertEquals(listOf(StudentFieldLevel.PUBLIC, StudentFieldLevel.PERSONAL, StudentFieldLevel.SENSITIVE),
            doc.parts.first().rows.single().map { it.level })
        assertEquals(StudentFieldLevel.SENSITIVE, doc.parts.last().rows.single().single().level)
        StudentInfoCache.savePublic(cache, doc)
        assertTrue("public_fixture" in stored.orEmpty())
        for (prefix in listOf("family", "personal", "unknown")) assertFalse("${prefix}_fixture" in stored.orEmpty())
        assertEquals("学院", StudentInfoCache.cachedPublic(cache)?.parts?.single()?.rows?.single()?.single()?.caption)
        stored = """[{"caption":"家庭住址","code":"address","value":"private_fixture"}]"""
        assertNull(StudentInfoCache.cachedPublic(cache))
    }

    @Test fun helloReadsOncePerSessionAndNeverFollowsProfileRedirect() = runBlocking {
        var actual = 0
        withSession(handler = { request ->
            when {
                request.url.host == "org.xjtu.edu.cn" -> redirect("https://hello.xjtu.edu.cn/yingxin-pc/?token=fixture")
                request.url.encodedPath == "/yingxin-pc/" -> respond("landing")
                request.url.encodedPath == "/yingxin/user/afterLogin" -> {
                    assertEquals(URLProtocol.HTTPS, request.url.protocol)
                    assertTrue(request.headers["access-token"] == "fixture" && request.headers["access_token"] == "fixture")
                    ++actual
                    respond("""{"state":200,"data":{"studentBean":{"sno":"synthetic-account","professionName":"1234 示例专业","idNumber":"not_retained"}}}""")
                }
                else -> error("unexpected request")
            }
        }) { session ->
            assertNull(session.cachedHello.value)
            repeat(2) {
                val profile = session.helloProfile()
                assertSame(profile, session.cachedHello.value)
                assertTrue(profile.isFreshAt(profile.fetchedAt + 12 * 60 * 60 * 1000L - 1))
                assertFalse(profile.isFreshAt(profile.fetchedAt + 12 * 60 * 60 * 1000L))
                assertFalse(profile.isFreshAt(profile.fetchedAt - 1))
                assertEquals("示例专业", profile.professionName)
                assertFalse(profile.toString().contains("not_retained"))
            }
            assertEquals(1, actual)
            session.close()
            assertNull(session.cachedHello.value)
        }
        withSession(handler = { request ->
            when {
                request.url.host == "org.xjtu.edu.cn" -> redirect("https://hello.xjtu.edu.cn/yingxin-pc/?token=fixture")
                request.url.encodedPath == "/yingxin-pc/" -> respond("landing")
                request.url.encodedPath == "/yingxin/user/afterLogin" -> redirect("/unrelated")
                else -> error("credential sent to another endpoint")
            }
        }) { session -> assertFailsWith<AuthExpiredException> { session.helloProfile() } }
    }

    @Test fun schoolPortraitReadsOnlyTheAuthenticatedSameOriginUrlAndDoesNotFollowRedirects() = runBlocking {
        val portrait = "https://hello.xjtu.edu.cn/portrait/fixture"
        val bytes = byteArrayOf(1, 2, 3)
        for (url in listOf(portrait, "http://hello.xjtu.edu.cn/portrait/fixture", "https://external.invalid/photo")) {
            var actual = 0
            withSession(handler = { request ->
                when {
                    request.url.host == "org.xjtu.edu.cn" -> redirect("https://hello.xjtu.edu.cn/yingxin-pc/?token=fixture")
                    request.url.encodedPath == "/yingxin-pc/" -> respond("landing")
                    request.url.encodedPath == "/yingxin/user/afterLogin" ->
                        respond("""{"state":200,"data":{"studentPictureUrl":"$url","studentBean":{"sno":"synthetic-account"}}}""")
                    request.url.toString() == portrait -> {
                        assertEquals(HttpMethod.Get, request.method)
                        assertNull(request.headers["access-token"])
                        ++actual
                        if (actual == 1) respond(bytes) else redirect("https://external.invalid/redirected")
                    }
                    else -> error("portrait request escaped the trusted origin")
                }
            }) { session ->
                assertNull(session.helloPortrait(portrait))
                assertEquals(url, session.helloProfile().pictureUrl)
                assertNull(session.helloPortrait("https://hello.xjtu.edu.cn/unrelated"))
                if (url == portrait) {
                    assertContentEquals(bytes, session.helloPortrait(url))
                    assertNull(session.helloPortrait(url))
                    assertEquals(2, actual)
                } else {
                    assertNull(session.helloPortrait(url))
                    assertEquals(0, actual)
                }
            }
        }
    }

    @Test fun profileAvatarFilesSeparateAccountKeysAndSchoolPortraits() {
        val account = "fixture/../A"
        val other = "fixture____A"
        val chosen = profileAvatarFileName(account, custom = true)
        val school = profileAvatarFileName(account, custom = false)
        assertNotEquals(chosen, school)
        assertNotEquals(chosen, profileAvatarFileName(other, custom = true))
        assertNotEquals(profilePortraitCacheName(account), profilePortraitCacheName(other))
        assertTrue(listOf(chosen, school).all { it.matches(Regex("[a-zA-Z0-9_-]+[.]jpg")) })
        assertFailsWith<IllegalArgumentException> { profileAvatarFileName("", custom = true) }
    }

    @Test fun directRoleFormsNeverReplayOnSameSiteRedirects() = runBlocking {
        for (status in listOf(HttpStatusCode.TemporaryRedirect, HttpStatusCode.PermanentRedirect)) {
            for (target in listOf(SsLogin.ROLE_CONFIG, SsLogin.MENU_INFO)) {
                val posts = mutableListOf<String>()
                withSession(handler = { request ->
                    if (request.url == Url(SsLogin.APP_INDEX)) respond("synthetic landing")
                    else {
                        assertEquals(HttpMethod.Post, request.method)
                        posts += request.url.toString()
                        if (request.url == Url(target)) {
                            respond("", status, headersOf(HttpHeaders.Location, SsLogin.APP_BASE + "/other.do"))
                        } else respond("""{"code":0}""")
                    }
                }) { session ->
                    assertFailsWith<IOException> { session.loginSite(LoginType.SS) }
                    assertFalse(session.isSiteReady(LoginType.SS))
                    assertEquals(if (target == SsLogin.ROLE_CONFIG) listOf(target)
                        else listOf(SsLogin.ROLE_CONFIG, target), posts)
                }
            }
        }
    }

    @Test
    fun qrCodesOnlyRecognizeTheTwoExpectedTargets() = runBlocking {
        val forbidden = CasQrLogin.Transport { error("must not contact the server") }
        for (scan in listOf(
            "http://login.xjtu.edu.cn/cas/qr/scan/test", "https://other.example/cas/qr/scan/test",
            "https://login.xjtu.edu.cn@other.example/cas/qr/scan/test", "https://login.xjtu.edu.cn/cas/qr/auth/test",
            "https://login.xjtu.edu.cn/cas/qr/scan/..", "https://login.xjtu.edu.cn/cas/qr/scan/a%2fb",
            "https://login.xjtu.edu.cn/cas/qr/scan/test/next", "https://login.xjtu.edu.cn/cas/qr/scan/",
        )) assertIs<CasQrLogin.Result.Invalid>(CasQrLogin.markScanned(forbidden, scan))
        val seat = "http://rg.lib.xjtu.edu.cn:8086/qavail/?seat=056&sp=north4southwest"
        assertFalse(CasQrLogin.isXjtuQrLogin(seat))
        assertEquals("056", parseLibrarySeatQr(seat)?.focusTarget()?.seatId)
        assertNull(parseLibrarySeatQr(seat.replace("056", "056%26next%3D1")))
    }

    private val ywtbLanding = "https://ywtb.xjtu.edu.cn/?ticket=fixture." +
        Base64.getUrlEncoder().withoutPadding().encodeToString("""{"idToken":"synthetic"}""".toByteArray())

    @Test
    fun directoryClickAndQrShareOneBrowserProbeForTheCurrentLogin() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var visits = 0
        withSession(handler = { req ->
            when {
                req.url == Url(YwtbLogin.YWTB_LOGIN_URL) -> {
                    if (++visits == 2) {
                        started.complete(Unit)
                        release.await()
                    }
                    redirect(ywtbLanding)
                }
                req.url.host == "ywtb.xjtu.edu.cn" -> respond("fixture")
                req.url.encodedPath.startsWith("/cas/qr/") -> {
                    assertEquals("synthetic", req.headers["x-id-token"])
                    respond("")
                }
                else -> error("unexpected destination")
            }
        }) { session ->
            val opening = async { session.prepareBrowserSso() }
            withTimeout(5_000) { started.await() }
            val qr = async(start = CoroutineStart.UNDISPATCHED) {
                CasQrLogin.markScanned(session::qrCall, "https://login.xjtu.edu.cn/cas/qr/scan/fixture")
            }
            release.complete(Unit)
            opening.await()
            assertIs<CasQrLogin.Result.Scanned>(qr.await())
            session.prepareBrowserSso()
            assertEquals(2, visits)
        }
    }

    @Test
    fun browserProbeRetriesAfterNetworkFailureAndRenewsOnlyOnCasLanding() = runBlocking {
        var visits = 0
        withSession(handler = { req ->
            when {
                req.url == Url(YwtbLogin.YWTB_LOGIN_URL) -> when (++visits) {
                    1, 5 -> redirect(ywtbLanding)
                    2 -> throw IOException("offline")
                    3 -> respond("", HttpStatusCode.ServiceUnavailable)
                    4 -> respond(CAS_FORM)
                    else -> error("unexpected login or probe")
                }
                req.url.host == "ywtb.xjtu.edu.cn" -> respond("fixture")
                else -> error("unexpected destination")
            }
        }) { session ->
            session.prepareBrowserSso()
            assertEquals(2, visits)
            session.prepareBrowserSso()
            assertEquals(3, visits)
            session.prepareBrowserSso()
            assertEquals(5, visits)
            session.prepareBrowserSso()
            assertEquals(5, visits)
        }
    }

    @Test
    fun closingAccountCancelsBrowserProbeAndQueuedClick() = runBlocking {
        val started = CompletableDeferred<Unit>()
        var visits = 0
        withSession(handler = { req ->
            when {
                req.url == Url(YwtbLogin.YWTB_LOGIN_URL) -> {
                    if (++visits == 1) redirect(ywtbLanding)
                    else {
                        started.complete(Unit)
                        awaitCancellation()
                    }
                }
                req.url.host == "ywtb.xjtu.edu.cn" -> respond("fixture")
                else -> error("unexpected destination")
            }
        }) { session ->
            val opening = async { runCatching { session.prepareBrowserSso() } }
            withTimeout(5_000) { started.await() }
            val queued = async(start = CoroutineStart.UNDISPATCHED) { runCatching { session.prepareBrowserSso() } }
            session.close()
            assertIs<AccountSwitchedException>(opening.await().exceptionOrNull())
            assertIs<AccountSwitchedException>(queued.await().exceptionOrNull())
            assertEquals(2, visits)
        }
    }

    @Test
    fun qrAuthorizationRequiresConfirmationAndDoesNotRetryRedirects() = runBlocking {
        for (redirectPost in listOf(false, true)) {
            val paths = mutableListOf<String>()
            val link = "https://login.xjtu.edu.cn/cas/qr/scan/example-1"
            val encoded = Base64.getUrlEncoder().withoutPadding().encodeToString("""{"idToken":"synthetic"}""".toByteArray())
            withSession(handler = { req ->
                when {
                    req.url == Url(YwtbLogin.YWTB_LOGIN_URL) ->
                        redirect("https://ywtb.xjtu.edu.cn/?ticket=fixture.$encoded")
                    req.url.host == "ywtb.xjtu.edu.cn" -> respond("fixture")
                    req.url.encodedPath.startsWith("/cas/qr/") -> {
                        assertEquals("login.xjtu.edu.cn", req.url.host)
                        assertEquals("synthetic", req.headers["x-id-token"])
                        assertTrue(req.headers.getAll(HttpHeaders.UserAgent)!!.single().endsWith(" SuperApp"))
                        paths += req.url.encodedPath
                        if (req.method == HttpMethod.Post) {
                            assertEquals("", req.bodyText())
                            if (redirectPost) redirect(CAS_LOGIN) else respond("""{"code":0}""")
                        } else respond("")
                    }
                    else -> error("unexpected destination")
                }
            }) { session ->
                val pending = assertIs<CasQrLogin.Result.Scanned>(
                    CasQrLogin.markScanned(session::qrCall, link + "?locale=ignored"))
                assertEquals(listOf("/cas/qr/scan/example-1", "/cas/qr/authorize/example-1"), paths)
                if (redirectPost) assertIs<CasQrLogin.Result.Failed>(pending.confirm())
                else assertEquals(CasQrLogin.Result.Success, pending.confirm())
                assertIs<CasQrLogin.Result.Failed>(pending.confirm())
                assertEquals(3, paths.size)
                assertEquals("/cas/qr/auth/example-1", paths.last())
            }
        }
    }

    @Test
    fun qrStopsOnExpiredCodeCancellationOrClosedAccount() = runBlocking {
        val link = "https://login.xjtu.edu.cn/cas/qr/scan/fixture"
        var requests = 0
        assertIs<CasQrLogin.Result.Expired>(CasQrLogin.markScanned({
            requests++
            CasQrLogin.Response(410)
        }, link))
        assertEquals(1, requests)
        assertFailsWith<CancellationException> {
            CasQrLogin.markScanned({ throw CancellationException("cancelled") }, link)
        }
        withSession(handler = { error("closed session cannot post") }) { session ->
            val pending = assertIs<CasQrLogin.Result.Scanned>(CasQrLogin.markScanned({
                if (it.confirm) session.qrCall(it) else CasQrLogin.Response(200)
            }, link))
            session.close()
            assertFailsWith<CancellationException> { pending.confirm() }
            Unit
        }
    }

    @Test
    fun libraryReadsRecoverOnceButBookingDoesNotReplay() = runBlocking {
        val gateway = CampusSession.LIBRARY_GATEWAY
        val origin = com.xjtu.toolbox.library.LibraryPages.BASE_URL
        val read = com.xjtu.toolbox.library.LibraryRequest("$origin/my/")
        val write = com.xjtu.toolbox.library.LibraryRequest(
            "$origin/seat/?kid=A01&sp=north2east",
            mapOf("Referer" to "$origin/seat/"),
            mode = com.xjtu.toolbox.library.LibraryRequest.Mode.CHANGE,
        )
        var logins = 0
        var reads = 0
        var writes = 0
        withSession(handler = { request ->
            when (request.url.toString()) {
                com.xjtu.toolbox.webvpn.WebVpnUrl.LOGIN_URL -> redirect("$gateway/seat/")
                "$gateway/seat/" -> { logins++; respond("fixture 座位") }
                "$gateway/my/" -> if (++reads == 1) redirect(CAS_LOGIN) else respond("synthetic booking")
                "$gateway/seat/?kid=A01&sp=north2east" -> {
                    writes++
                    assertEquals(HttpMethod.Get, request.method)
                    assertEquals("$gateway/seat/", request.headers["Referer"])
                    redirect(CAS_LOGIN)
                }
                else -> error("Unexpected fixture request: ${request.url.encodedPath}")
            }
        }) { session ->
            assertEquals("synthetic booking", session.libraryRequest(read).text)
            assertEquals(2, reads)
            assertTrue(logins >= 2)
            val beforeWrite = logins
            assertFailsWith<AuthExpiredException> { session.libraryRequest(write) }
            assertEquals(1, writes)
            assertEquals(beforeWrite, logins)
            assertFailsWith<IllegalArgumentException> { session.libraryRequest(write.copy(mode = read.mode)) }
        }
    }

    @Test
    fun libraryGatewayRejectsForeignRefererAndNormalizesTheBookingLanding() {
        val base = CampusSession.LIBRARY_GATEWAY
        val proxy = LibraryGateway(base, "webvpn.xjtu.edu.cn")
        val origin = com.xjtu.toolbox.library.LibraryPages.BASE_URL
        val read = com.xjtu.toolbox.library.LibraryRequest("$origin/my/")
        assertEquals("$base/my/", proxy.request(read).url)
        assertFailsWith<IllegalArgumentException> { proxy.request(read.copy(headers = mapOf("Referer" to "https://example.invalid/"))) }
        val response = CasResponse(Url("$base/seat/"), 302, byteArrayOf(), Headers.build { append("Location", "/my/") })
        val destination = proxy.resolve(response, "/my/")
        val parsed = proxy.response(response, destination, read.mode)
        assertEquals("$origin/seat/", parsed.url)
        assertEquals("$origin/my/", parsed.header("Location"))
        assertNull(proxy.libraryUrl(Url("https://example.invalid/my/")))
    }

    @Test
    fun fitnessReadRecoveryRebuildsTheSignedRequestButWriteDoesNotReplay() = runBlocking {
        val wire = com.xjtu.toolbox.fitness.FitnessWire
        val launchBase = wire.H5_HOME_URL
        var starts = 0
        val tokensSeen = mutableListOf<String>()
        var writes = 0
        withSession(handler = { request ->
            val url = request.url.toString()
            when (url) {
                wire.LOGIN_URL -> {
                    starts++
                    redirect("$launchBase?uid=fixture&school_id=school&term_id=term&student_num=fixture&card_id=card&nonce=111111&user_type=2&token=token-$starts")
                }
                wire.USER_INFO_URL -> respond("""{"status":1,"data":{"number":"fixture"}}""")
                "${wire.LEGACY_API_ROOT}/Index/checkLogin" -> respond("""{"status":1}""")
                "${wire.API_V3}/WpCourse/myCourse" -> {
                    assertEquals(HttpMethod.Post, request.method)
                    assertEquals(wire.ORIGIN, request.headers["Origin"])
                    val encrypted = request.bodyText().split('&').single { it.startsWith("data=") }.substringAfter('=')
                    val clear = assertIs<kotlinx.serialization.json.JsonObject>(
                        wire.decryptPayload(URLDecoder.decode(encrypted, Charsets.UTF_8)),
                    )
                    tokensSeen += clear["token"].toString()
                    if (tokensSeen.size == 1) redirect(CAS_LOGIN) else respond("""{"status":1,"data":[]}""")
                }
                "${wire.API_V3}/WpCourse/taskCourse" -> {
                    writes++
                    assertEquals(HttpMethod.Post, request.method)
                    redirect(CAS_LOGIN)
                }
                else -> error("Unexpected fixture request: ${request.url.encodedPath}")
            }
        }) { session ->
            assertEquals("[]", session.sportsCall("WpCourse/myCourse", mapOf("term_id" to "term"), false, false).toString())
            assertEquals(listOf("\"token-1\"", "\"token-2\""), tokensSeen)
            assertEquals(2, starts)
            assertFailsWith<AuthExpiredException> {
                session.sportsCall("WpCourse/taskCourse", mapOf("course_id" to "fixture"), false, true)
            }
            assertFailsWith<IllegalArgumentException> {
                session.sportsCall("WpCourse/taskCourse", mapOf("course_id" to "fixture"), false, false)
            }
            assertEquals(1, writes)
            assertEquals(2, starts)
        }
    }

    @Test fun directoryCheckNeedsAnExplicitServerVerdict() {
        assertEquals(true, CampusNetworkCheck.onCampus("""{"code":0,"data":true}"""))
        assertEquals(true, CampusNetworkCheck.onCampus("""{"code":"0","data":1}"""))
        assertEquals(false, CampusNetworkCheck.onCampus("""{"code":0,"data":false}"""))
        assertEquals(false, CampusNetworkCheck.onCampus("""{"code":0,"data":"0"}"""))
        for (body in listOf("", "<html>", "{}", """{"code":401,"data":false}""",
            """{"code":0,"data":null}""", """{"code":0,"data":{}}""")) {
            assertNull(CampusNetworkCheck.onCampus(body))
        }
    }

    @Test fun directoryOfflineAndExplicitModesDoNotProbe() = runBlocking {
        var calls = 0
        withSession(handler = { calls++; respond("unexpected") }) { session ->
            assertEquals(false, session.directoryOffCampus("direct") { error("explicit") })
            assertEquals(true, session.directoryOffCampus("vpn") { error("explicit") })
            assertNull(session.directoryOffCampus("auto") { false })
            assertEquals(0, calls)
        }
    }

    @Test fun directoryCheckFollowsNoRedirectAndNeverStartsLogin() = runBlocking {
        var calls = 0
        withSession(handler = { req ->
            assertEquals(HttpMethod.Get, req.method)
            assertEquals(Url("https://ywtb.xjtu.edu.cn/portal-api/v2/service/networkCheck"), req.url)
            assertNull(req.headers["x-id-token"])
            when (++calls) {
                1 -> redirect("https://outside.invalid/")
                2 -> respond("""{"code":0,"data":true}""", HttpStatusCode.Unauthorized)
                3 -> respond("""{"code":0,"data":false}""")
                4 -> respond("""{"code":0,"data":true}""")
                else -> throw java.io.IOException("offline")
            }
        }) { session ->
            assertNull(session.directoryOffCampus("auto") { true })
            assertNull(session.directoryOffCampus("auto") { true })
            assertEquals(true, session.directoryOffCampus("auto") { null })
            assertEquals(false, session.directoryOffCampus("auto") { true })
            assertNull(session.directoryOffCampus("auto") { true })
            assertEquals(5, calls)
        }
    }

    @Test fun directoryTimeoutIsUnknownAndDoesNotRetry() = runBlocking {
        var requests = 0
        withSession(handler = {
            requests++
            awaitCancellation()
        }) { session ->
            withTimeout(8000) {
                assertNull(session.directoryOffCampus("auto") { true })
            }
            assertEquals(1, requests)
        }
    }

    @Test fun cancellingDirectoryCallerLeavesSessionUsable() = runBlocking {
        var requests = 0
        val started = CompletableDeferred<Unit>()
        withSession(handler = {
            if (++requests == 1) {
                started.complete(Unit)
                awaitCancellation()
            }
            respond("""{"code":0,"data":true}""")
        }) { session ->
            val check = async { session.directoryOffCampus("auto") { true } }
            withTimeout(2000) { started.await() }
            check.cancelAndJoin()
            assertTrue(check.isCancelled)
            assertEquals(false, session.directoryOffCampus("auto") { true })
            assertEquals(2, requests)
        }
    }

    @Test fun closingAccountCancelsPendingDirectoryCheck() = runBlocking {
        val started = CompletableDeferred<Unit>()
        withSession(handler = {
            started.complete(Unit)
            awaitCancellation()
        }) { session ->
            val waiting = async { runCatching { session.directoryOffCampus("auto") { true } } }
            withTimeout(2000) { started.await() }
            session.close()
            assertIs<AccountSwitchedException>(waiting.await().exceptionOrNull())
        }
        Unit
    }

    private suspend fun withSession(
        mfa: MfaCoordinator = MfaCoordinator(),
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
        test: suspend (CampusSession) -> Unit,
    ) {
        val client = CasClient.create(engine = MockEngine { request ->
            if (request.url == Url(PUBLIC_KEY_URL)) respond(publicKey) else handler(request)
        })
        val session = CampusSession(Account("synthetic-account", "synthetic-password", fpVisitorId = "synthetic-visitor"), mfa, client)
        try {
            test(session)
        } finally {
            session.close()
        }
    }

    private fun HttpRequestData.bodyText(): String =
        assertIs<OutgoingContent.ByteArrayContent>(body).bytes().decodeToString()

    private fun MockRequestHandleScope.redirect(url: String) =
        respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, url))

    private companion object {
        const val JWXT_URL = XJTULogin.JWXT_URL
        const val JWXT_QUERY = "https://jwxt.xjtu.edu.cn/jwapp/fixture"
        const val CAS_LOGIN = "https://login.xjtu.edu.cn/cas/login?service=synthetic"
        const val PUBLIC_KEY_URL = "https://login.xjtu.edu.cn/cas/jwt/publicKey"
        const val CARD_ORIGIN = CampusCardLogin.BASE_URL
        const val WEBVPN_ORIGIN = "https://webvpn.xjtu.edu.cn"
        const val CAS_FORM = """<form id="fm1" action="/cas/login"><input name="execution" value="synthetic"></form>"""
        const val SAFETY_FORM = """<title>Safety Verify</title><form id="fm1">
            <input name="execution" value="synthetic">
            <input name="secState" value="synthetic">
            <input name="_eventId" value="submit">
            </form>"""

        val publicKey by lazy {
            val key = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
            Base64.getEncoder().encodeToString(key.public.encoded)
        }
    }
}
