package com.xjtu.toolbox.lms

import com.xjtu.toolbox.auth.CasRequest
import com.xjtu.toolbox.auth.SiteCall
import com.xjtu.toolbox.auth.SiteChannel
import com.xjtu.toolbox.auth.SiteReply
import com.xjtu.toolbox.auth.read
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class KtorLmsBrowserIdentityTest {
    @Test
    fun realSiteChannelBlocksDuringWebAndChecksAccountAgainAfterClose() = runTest {
        val identity = KtorLmsIdentity()
        var user = 11
        var profileReads = 0
        var requests = 0
        var openDuringResponse = false
        val backend = object : SiteChannel {
            override val siteName = "LMS"
            override val loginEpoch = 0L
            override fun token(name: String) = null
            override suspend fun ensureLogin(force: Boolean, staleEpoch: Long, userInitiated: Boolean, silent: Boolean) = Unit
            override suspend fun image(url: String, referer: String?) = byteArrayOf(1)
            override suspend fun send(request: CasRequest, call: SiteCall, method: String?, followRedirects: Boolean): SiteReply {
                val body = if (request.url.endsWith(LmsIndexProfile.PROFILE)) {
                    profileReads++
                    """{"id":$user}"""
                } else {
                    requests++
                    if (openDuringResponse) identity.beginWeb()
                    "{}"
                }
                return SiteReply(200, request.url, body.encodeToByteArray())
            }
        }
        val background = KtorLmsChannel(backend, identity)
        val foreground = KtorLmsChannel(backend, identity)
        val request = CasRequest("$LMS_SITE_URL/api/courses")
        background.read(request)
        foreground.read(request)
        assertEquals(1, profileReads)
        openDuringResponse = true
        assertFailsWith<KtorLmsBusyException> { foreground.read(request) }
        assertFailsWith<KtorLmsBusyException> { background.read(request) }
        assertFailsWith<KtorLmsBusyException> { background.image(request.url) }
        identity.endWeb()
        user = 22
        assertFailsWith<KtorLmsExpired> { background.read(request) }
        assertEquals(2, profileReads)
        assertEquals(3, requests)
    }
}
