package com.xjtu.toolbox.auth

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** 站点登录失败的冷却，安卓、桌面、网页服务端和 iOS 共用这一份。 */
class SiteLoginCooldownTest {
    private var now = 1_000L
    private val cooldown = SiteLoginCooldown { now }

    @Test
    fun `失败后 60 秒内拦下并报剩余秒数，到点放行`() {
        cooldown.failed("jwxt")
        now += 15_500L
        val blocked = assertFailsWith<LoginCooldownException> { cooldown.check("jwxt", "教务系统") }
        assertEquals("教务系统", blocked.siteName)
        assertEquals(45L, blocked.retryAfterSeconds)

        now += 44_500L
        cooldown.check("jwxt", "教务系统")
        assertEquals(0L, cooldown.remainingSeconds("jwxt"))
    }

    @Test
    fun `各站点各算各的，登录成功后解除`() {
        cooldown.failed("jwxt")
        cooldown.check("library", "图书馆")
        cooldown.cleared("jwxt")
        cooldown.check("jwxt", "教务系统")
    }

    @Test
    fun `再次失败从头计时`() {
        cooldown.failed("jwxt")
        now += 50_000L
        cooldown.failed("jwxt")
        now += 20_000L
        assertEquals(40L, cooldown.remainingSeconds("jwxt"))
    }
}
