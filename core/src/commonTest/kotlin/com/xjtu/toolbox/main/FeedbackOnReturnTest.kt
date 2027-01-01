package com.xjtu.toolbox.main

import com.xjtu.toolbox.nav.AppRoute
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FeedbackOnReturnTest {
    private val home = BottomTab.HOME.name
    private val courses = BottomTab.COURSES.name

    /** 只看课表页签的人不进功能页，要靠切回首页这一下。 */
    @Test
    fun switchingBackToHomeCountsButOpeningOnHomeDoesNot() {
        assertEquals(courses, tabLeftForHome(courses, home))
        assertNull(tabLeftForHome(null, home))
        assertNull(tabLeftForHome(home, home))
        assertNull(tabLeftForHome(home, courses))
        assertNull(tabLeftForHome(courses, BottomTab.PROFILE.name))
    }

    @Test
    fun doesNotAskAfterPaymentCodeSettingsOrFeedback() {
        assertTrue(asksAfter(courses))
        assertTrue(asksAfter(AppRoute.Library.id))
        for (route in listOf(AppRoute.PaymentCode, AppRoute.Settings, AppRoute.Feedback)) assertFalse(asksAfter(route.id))
    }
}
