package com.xjtu.toolbox.nav

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PageSpotTest {
    @AfterTest fun clear() = PageSpot.request(null)

    /** 待办、通知、小组件存的都是地址：带着停在哪一处，也得认得出是哪一页。 */
    @Test fun theAddressStillLeadsToThePage() {
        val address = PageSpot.address(AppRoute.Coupon, "可领取&1")
        assertEquals(AppRoute.Coupon, appRouteOf(address))
        PageSpot.request(address)
        assertNull(PageSpot.take(AppRoute.Venue), "别的页取不走")
        assertEquals("可领取&1", PageSpot.take(AppRoute.Coupon))
        assertNull(PageSpot.take(AppRoute.Coupon), "只用一次")
    }

    @Test fun aPlainAddressDropsWhatWasLeftOver() {
        assertEquals(AppRoute.Coupon.id, PageSpot.address(AppRoute.Coupon, null))
        PageSpot.request(PageSpot.address(AppRoute.Coupon, "AVAILABLE"))
        PageSpot.request(AppRoute.Coupon.id)
        assertNull(PageSpot.take(AppRoute.Coupon))
        // 自己带参数的页不掺进来
        assertEquals(AppRoute.Lms(7, 42).id, PageSpot.address(AppRoute.Lms(7, 42), "x"))
    }

    @Test fun deepLinksCarryItToo() {
        val link = checkNotNull(XjtuDeepLink.linkFor(AppRoute.Schedule, "exam:2027-01-05"))
        val target = checkNotNull(XjtuDeepLink.parse(link))
        assertEquals(AppRoute.Schedule, target.route)
        PageSpot.request(target.address)
        assertEquals("exam:2027-01-05", PageSpot.take(AppRoute.Schedule))
        assertEquals("xjtu://schedule", XjtuDeepLink.linkFor(AppRoute.Schedule))
    }
}
