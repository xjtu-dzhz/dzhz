package com.xjtu.toolbox.home

import com.xjtu.toolbox.coupon.CouponFilter
import com.xjtu.toolbox.coupon.CouponRecord
import com.xjtu.toolbox.coupon.CouponTodo
import com.xjtu.toolbox.inbox.InboxCategories
import com.xjtu.toolbox.inbox.InboxStore
import com.xjtu.toolbox.l10n.AppLocale
import com.xjtu.toolbox.l10n.ResolvedLanguage
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.nav.appRouteOf
import com.xjtu.toolbox.util.todayOnCampus
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.plus

/** 加餐券的待办：领完当场撤，另一类不受影响，办完的换个说法。 */
class CouponStatusTest {
    private val account = "coupon-status-test"

    @BeforeTest fun setUp() {
        AppLocale.overrideForTest(ResolvedLanguage.ZH_CN)
        InboxStore.clearAccount(account)
    }

    @AfterTest fun tearDown() {
        InboxStore.clearAccount(account)
        AppLocale.overrideForTest(null)
    }

    private fun coupon(id: String, days: Int) = CouponRecord(
        sendId = id, showCardId = id, voucherName = "校庆加餐券", typeName = "加餐券", amountFen = 500, leftAmountFen = 500, leftCount = 1,
        startDate = "", endDate = todayOnCampus().plus(days, DateTimeUnit.DAY).toString(), imageUrl = "",
    )
    private fun todos() = InboxStore.load(account).todos[InboxCategories.COUPON].orEmpty()

    @Test fun claimingOnTheCouponPageClearsTheTodoRightAway() {
        val fresh = listOf(coupon("a", 20), coupon("b", 20))
        CouponStatus.publish(fresh, listOf(coupon("c", 1)), account)
        assertEquals(listOf("有 2 张加餐券没领", "有加餐券 1 天后到期"), todos().map { it.title })
        todos().forEach { assertEquals(AppRoute.Coupon, appRouteOf(checkNotNull(it.route))) }

        // 分两次领完
        CouponStatus.publish(CouponFilter.AVAILABLE, fresh.drop(1), account)
        assertEquals("有 1 张加餐券没领", todos().first().title)
        CouponStatus.publish(CouponFilter.AVAILABLE, emptyList(), account)
        assertEquals(listOf(CouponTodo.EXPIRING), todos().map { it.id }, "只撤没领的那条")
        assertEquals(listOf("已领取 2 张加餐券"), InboxStore.load(account).finished.map { it.item.title })
    }

    @Test fun lookingAtUsableOnesKeepsTheUnclaimed() {
        CouponStatus.publish(listOf(coupon("a", 20)), emptyList(), account)
        CouponStatus.publish(CouponFilter.USABLE, emptyList(), account)
        CouponStatus.publish(CouponFilter.EXPIRED, emptyList(), account)
        assertTrue(todos().single().let(CouponTodo::isPending))
    }
}
