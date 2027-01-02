package com.xjtu.toolbox.home

import com.xjtu.toolbox.coupon.CouponFilter
import com.xjtu.toolbox.coupon.CouponRecord
import com.xjtu.toolbox.coupon.CouponTodo
import com.xjtu.toolbox.coupon.countByExpiry
import com.xjtu.toolbox.coupon.earliestExpiry
import com.xjtu.toolbox.data.l10n.DataStrings
import com.xjtu.toolbox.inbox.InboxCategories
import com.xjtu.toolbox.inbox.InboxItem
import com.xjtu.toolbox.inbox.InboxStore
import com.xjtu.toolbox.inbox.OwnInbox
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.nav.PageSpot
import com.xjtu.toolbox.util.campusDateTimeOf
import kotlin.time.Clock

/** 到期前几天开始催。 */
private const val WARN_DAYS = 3

/**
 * 加餐券的待办，由这里一处写。首页六小时才查一次，所以券页每次查到也走这里，领完当场就撤，不用另外再查。
 */
object CouponStatus {
    /** 首页两类都查到了。 */
    fun publish(available: List<CouponRecord>, usable: List<CouponRecord>, account: String?) =
        save(pending(available, saved(account)) + listOfNotNull(expiring(usable)), account)

    /** 券页查到了其中一类，另一类的待办原样留着。已用完、已过期的不产生待办。返回现在最该说的那句，没有是 null。 */
    fun publish(filter: CouponFilter, records: List<CouponRecord>, account: String?): String? {
        val saved = saved(account)
        when (filter) {
            CouponFilter.AVAILABLE -> save(pending(records, saved) + saved.filterNot(CouponTodo::isPending), account)
            CouponFilter.USABLE -> save(saved.filter(CouponTodo::isPending) + listOfNotNull(expiring(records)), account)
            else -> Unit
        }
        return saved(account).firstOrNull()?.title
    }

    /** 最早到期的还剩几天；都没写有效期为 null：猜错日期催用户用券，比不催更糟。 */
    fun daysLeft(usable: List<CouponRecord>, now: Long = nowMs()): Int? = usable.earliestExpiry(now)
        ?.let { (campusDateTimeOf(it).date.toEpochDays() - campusDateTimeOf(now).date.toEpochDays()).toInt() }

    /** 快到期、该催的才给天数。 */
    fun warnDaysLeft(usable: List<CouponRecord>): Int? = daysLeft(usable)?.takeIf { it <= WARN_DAYS }

    /** 没领的按到期时间各记一条：一批到期后，别的批次还能领，待办要留着。 */
    private fun pending(available: List<CouponRecord>, saved: List<InboxItem>): List<InboxItem> {
        val strings = DataStrings.current
        return available.countByExpiry(nowMs()).map { (at, count) ->
            val id = if (at == 0L) CouponTodo.PENDING else "${CouponTodo.PENDING}:$at"
            // 一批分几次领的，领完时按最多那次算
            val most = saved.firstOrNull { it.id == id }?.doneTitle?.let { NUMBER.find(it) }?.value?.toIntOrNull() ?: 0
            todo(id, strings.homeCouponPendingMsg(count), at, CouponFilter.AVAILABLE, strings.homeCouponClaimedMsg(maxOf(count, most)))
        }
    }

    private fun expiring(usable: List<CouponRecord>): InboxItem? {
        val strings = DataStrings.current
        val days = warnDaysLeft(usable) ?: return null
        val text = if (days == 0) strings.homeCouponExpiringToday else strings.homeCouponExpiringDays(days)
        return todo(CouponTodo.EXPIRING, text, usable.earliestExpiry(nowMs()) ?: return null, CouponFilter.USABLE, strings.homeCouponExpiringDone)
    }

    private fun todo(id: String, text: String, at: Long, tab: CouponFilter, done: String) = OwnInbox.todo(
        InboxCategories.COUPON, id, DataStrings.current.homeCouponTitle, text,
        PageSpot.address(AppRoute.Coupon, tab.name), expiresAt = at, doneTitle = done,
    )

    private fun saved(account: String?) = InboxStore.load(account).todos[InboxCategories.COUPON].orEmpty()

    private fun save(items: List<InboxItem>, account: String?) = InboxStore.setTodos(InboxCategories.COUPON, items, account)

    private fun nowMs() = Clock.System.now().toEpochMilliseconds()

    private val NUMBER = Regex("""\d+""")
}
