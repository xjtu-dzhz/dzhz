package com.xjtu.toolbox.auth

import com.xjtu.toolbox.account.Account
import com.xjtu.toolbox.account.BrowserCookieInstall
import com.xjtu.toolbox.account.BrowserSessionHandoff
import com.xjtu.toolbox.lms.LmsLogin
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import java.security.KeyPairGenerator
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LmsBrowserCookiesTest {

    private val publicKey by lazy {
        val key = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        Base64.getEncoder().encodeToString(key.public.encoded)
    }

    private val lmsNewCourse = "${LmsLogin.BASE_URL}/course/12"
    private val lmsH5Homework = "https://lms-h5.xjtu.edu.cn/course/44114/homework/1711640"
    private val casLogin = "https://${XJTULogin.CAS_HOST}/cas/login"
    private fun account() = Account(
        accountId = "fixture",
        password = "synthetic",
        fpVisitorId = "fixture",
        rsaPublicKey = publicKey,
        rsaKeyTime = System.currentTimeMillis(),
    )

    @Test
    fun lmsWebHandoffEnforcesSingleConsumptionExactUrlAndAccountSwitchGuard() = runTest {
        val install = checkNotNull(BrowserCookieInstall.forIssuer(casLogin, "TGC=synthetic"))
        var active = true
        var reads = 0
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()

        val single = BrowserSessionHandoff(lmsH5Homework, { active }) {
            reads++
            listOf(install)
        }
        assertEquals(listOf(install), single.consume(lmsH5Homework))
        assertTrue(single.consume(lmsH5Homework).isEmpty())
        assertEquals(1, reads)

        val wrong = BrowserSessionHandoff(lmsH5Homework, { active }) {
            reads++
            listOf(install)
        }
        assertTrue(wrong.consume(lmsNewCourse).isEmpty())
        assertTrue(wrong.consume(lmsH5Homework).isEmpty())
        assertEquals(1, reads)

        val switched = BrowserSessionHandoff(lmsNewCourse, { active }) {
            started.complete(Unit)
            release.await()
            listOf(install)
        }
        val inFlight = async { switched.consume(lmsNewCourse) }
        started.await()
        active = false
        release.complete(Unit)
        assertTrue(inFlight.await().isEmpty())
        assertFalse(switched.validFor(lmsNewCourse))
    }

    @Test
    fun appUserAgentMatchesHarmonyBridgeValidationContract() {
        val ua = com.xjtu.toolbox.network.APP_UA
        assertTrue(ua.isNotEmpty())
        assertTrue(ua.length <= 512)
        assertTrue(ua.none { it == '\r' || it == '\n' || it.code in 0..0x1f })
    }

}
