package com.xjtu.toolbox.auth

import com.xjtu.toolbox.jiaocai.JiaocaiLogin
import com.xjtu.toolbox.jiaocai1.Jiaocai1PageDisk
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.nio.file.Files
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlinx.io.files.Path
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull

class TextbookTransportTest {
    private val loginUrl = "https://login.xjtu.edu.cn/cas/login?service=fake"
    private val portal = "https://portal.chaoxing.com/sso?nonce=test"
    private val callback = "${JiaocaiLogin.BASE}/entry/sso-login/cookie/sync"
    private val form = listOf("username" to "test-account", "password" to "synthetic-credential")

    @Test
    fun casRedirectsToTheApprovedPortalAsAGetWithoutSchoolHeadersOrCookies() = runTest {
        val origins = TextbookOrigins()
        val client = CasClient.create(isolatedOrigins = origins, engine = MockEngine { request ->
            when (request.url.toString()) {
                loginUrl -> {
                    assertEquals(HttpMethod.Post, request.method)
                    respond("", HttpStatusCode.Found,
                        headersOf(
                            HttpHeaders.Location to listOf(portal),
                            HttpHeaders.SetCookie to listOf("TGC=fake; Domain=xjtu.edu.cn; Path=/; Secure"),
                        ))
                }
                portal -> {
                    assertEquals(HttpMethod.Get, request.method)
                    assertNull(request.headers[HttpHeaders.Referrer])
                    assertNull(request.headers[HttpHeaders.Authorization])
                    assertNull(request.headers[HttpHeaders.Cookie])
                    respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, callback))
                }
                callback -> {
                    assertEquals(HttpMethod.Get, request.method)
                    assertFalse("nonce" in request.url.parameters)
                    respond("ok")
                }
                else -> error("unexpected request")
            }
        })
        try {
            val request = CasRequest(loginUrl, mapOf("Authorization" to "test-value", "Referer" to loginUrl), form)
            assertEquals("ok", client.exchange(request).casText())
        } finally {
            client.close()
        }
    }

    @Test
    fun redirectsCannotReplayCredentialFormsOrEscapeTheTextbookSession() = runTest {
        for ((status, destination) in listOf(
            HttpStatusCode.TemporaryRedirect to portal,
            HttpStatusCode.PermanentRedirect to portal,
            HttpStatusCode.Found to "https://elsewhere.xjtu.edu.cn/",
            HttpStatusCode.Found to "https://portal.chaoxing.com.example.test/",
            HttpStatusCode.Found to "http://portal.chaoxing.com/",
        )) {
            var requests = 0
            val client = CasClient.create(isolatedOrigins = TextbookOrigins(), engine = MockEngine {
                requests++
                respond("", status, headersOf(HttpHeaders.Location, destination))
            })
            try {
                assertFailsWith<IOException> { client.exchange(CasRequest(loginUrl, form = form)) }
                assertFailsWith<IOException> { client.exchange(CasRequest(portal, form = form)) }
                assertEquals(1, requests)
            } finally {
                client.close()
            }
        }
        val ordinary = CasClient.create(engine = MockEngine { error("An ordinary account client cannot visit the portal") })
        try {
            assertFailsWith<CasOriginRejected> { ordinary.exchange(CasRequest(portal)) }
        } finally {
            ordinary.close()
        }
    }

    @Test
    fun removingAnAccountClearsOnlyItsOnlineBooksAndPropagatesCancellation() = runTest {
        val home = Files.createTempDirectory("textbook-partitions").toFile()
        try {
            fun disk(id: String) = Jiaocai1PageDisk({ Path(home.absolutePath, id) }) { 0 }
            val first = disk("a")
            val second = disk("b")
            first.write("42", "cover", byteArrayOf(1), true)
            second.write("42", "cover", byteArrayOf(2), true)
            assertEquals("cover", first.firstPageName("42"))
            first.clearPartition()
            first.clearPartition()
            assertFalse(home.resolve("a").exists())
            assertContentEquals(byteArrayOf(2), second.read("42", "cover"))
            val cancelled = Jiaocai1PageDisk({ throw kotlinx.coroutines.CancellationException() }) { 0 }
            assertFailsWith<kotlinx.coroutines.CancellationException> { cancelled.read("42", "cover") }
        } finally {
            home.deleteRecursively()
        }
    }

}
