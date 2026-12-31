package com.xjtu.toolbox.main

import com.xjtu.toolbox.main.PageRelogin.Phase
import com.xjtu.toolbox.nav.AppRoute
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull

class PageReloginTest {
    private var now = 100_000L
    private val page = PageRelogin { now }

    @Test
    fun firstExpirySignsInAgainAndReplacesThePage() {
        page.expired(AppRoute.Coupon)
        assertEquals(Phase.Relogin, page.phase)
        assertNull(page.models)

        page.finished(ok = true)
        assertEquals(Phase.Content, page.phase)
        assertEquals(1, page.round)
        assertNotNull(page.models)
    }

    @Test
    fun expiringRightAfterSigningInStopsUntilTheUserRetries() {
        page.expired(AppRoute.Coupon)
        page.finished(ok = true)
        val first = page.models
        now += PageRelogin.WINDOW_MS - 1

        page.expired(AppRoute.Coupon)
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
        page.expired(AppRoute.Coupon)
        page.finished(ok = true)
        now += PageRelogin.WINDOW_MS

        page.expired(AppRoute.Coupon)
        assertEquals(Phase.Relogin, page.phase)
    }

    @Test
    fun failedSignInKeepsThePageAndIgnoresRepeatedReports() {
        page.expired(AppRoute.Coupon)
        page.expired(AppRoute.Coupon)
        page.finished(ok = false)
        assertEquals(Phase.Failed, page.phase)
        assertEquals(0, page.round)

        page.expired(AppRoute.Coupon)
        assertEquals(Phase.Failed, page.phase)
        page.dismiss()
        assertEquals(Phase.Content, page.phase)
    }
}
