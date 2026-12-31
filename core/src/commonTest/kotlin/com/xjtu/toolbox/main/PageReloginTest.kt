package com.xjtu.toolbox.main

import com.xjtu.toolbox.main.PageRelogin.Phase
import com.xjtu.toolbox.nav.AppRoute
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertTrue

class PageReloginTest {
    private var now = 100_000L
    private val page = PageRelogin { now }

    @Test
    fun firstExpirySignsInAgainAndReplacesThePage() {
        page.expired(AppRoute.Coupon) { false }
        assertEquals(Phase.Relogin, page.phase)
        val before = page.models

        page.finished(ok = true)
        assertEquals(Phase.Content, page.phase)
        assertEquals(1, page.round)
        assertNotSame(before, page.models)
    }

    @Test
    fun expiringRightAfterSigningInStopsUntilTheUserRetries() {
        page.expired(AppRoute.Coupon) { false }
        page.finished(ok = true)
        val first = page.models
        now += PageRelogin.WINDOW_MS - 1

        page.expired(AppRoute.Coupon) { false }
        assertEquals(Phase.Failed, page.phase)
        assertEquals(1, page.round)

        page.retry()
        assertEquals(Phase.Relogin, page.phase)
        page.finished(ok = true)
        assertEquals(2, page.round)
        assertNotSame(first, page.models)
    }

    @Test
    fun aLaterExpirySignsInAgain() {
        page.expired(AppRoute.Coupon) { false }
        page.finished(ok = true)
        now += PageRelogin.WINDOW_MS

        page.expired(AppRoute.Coupon) { false }
        assertEquals(Phase.Relogin, page.phase)
    }

    @Test
    fun failedSignInKeepsThePageAndIgnoresRepeatedReports() {
        page.expired(AppRoute.Coupon) { false }
        page.expired(AppRoute.Coupon) { false }
        page.finished(ok = false)
        assertEquals(Phase.Failed, page.phase)
        assertEquals(0, page.round)

        page.expired(AppRoute.Coupon) { false }
        assertEquals(Phase.Failed, page.phase)
        page.dismiss()
        assertEquals(Phase.Content, page.phase)
    }

    /** 课表的几个请求各报各的：登不上之后短时间内再报，不能又去登录学校。 */
    @Test
    fun reportsAfterAFailedSignInDoNotSignInAgain() {
        page.expired(AppRoute.Schedule) { true }
        page.finished(ok = false)
        page.dismiss()
        now += PageRelogin.WINDOW_MS - 1

        page.expired(AppRoute.Schedule) { true }
        assertEquals(Phase.Failed, page.phase)
    }

    @Test
    fun reopeningAFailedPageLaterTriesAgain() {
        page.expired(AppRoute.Coupon) { false }
        page.finished(ok = false)
        page.entered()
        assertEquals(Phase.Failed, page.phase)

        now += PageRelogin.WINDOW_MS
        page.entered()
        assertEquals(Phase.Relogin, page.phase)
    }

    /** 页面手上有内容时，重登期间和登不上之后都留着；下一次失效按那时有没有内容重新算。 */
    @Test
    fun contentStaysWhileSigningInAndAfterFailing() {
        page.expired(AppRoute.Attendance) { true }
        assertTrue(page.keepContent)
        page.finished(ok = false)
        assertTrue(page.keepContent)
        page.dismiss()

        page.expired(AppRoute.Attendance) { false }
        assertFalse(page.keepContent)
    }

    /** 重登期间用户换了筛选、内容清空了：登不上时要停在报错画面，不能当成有内容收起来。 */
    @Test
    fun contentClearedWhileSigningInIsNoLongerKept() {
        var records = listOf("券")
        page.expired(AppRoute.Coupon) { records.isNotEmpty() }
        assertTrue(page.keepContent)

        records = emptyList()
        page.finished(ok = false)
        assertFalse(page.keepContent)
        assertEquals(Phase.Failed, page.phase)
    }
}
