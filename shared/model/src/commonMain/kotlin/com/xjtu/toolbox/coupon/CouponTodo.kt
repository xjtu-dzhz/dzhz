package com.xjtu.toolbox.coupon

import com.xjtu.toolbox.inbox.InboxCategories
import com.xjtu.toolbox.inbox.InboxItem
import com.xjtu.toolbox.inbox.InboxStore

/** 加餐券两种待办的编号。 */
object CouponTodo {
    /** 没领的，后面再跟到期时间分批。 */
    const val PENDING = "coupon:pending"

    /** 领了快到期的。 */
    const val EXPIRING = "coupon:expiring"

    fun isPending(item: InboxItem): Boolean = item.id.startsWith(PENDING)

    /** 进券页先看哪一类：还有没领的就先领。 */
    fun firstTab(): CouponFilter =
        if (InboxStore.load().todos[InboxCategories.COUPON].orEmpty().any(::isPending)) CouponFilter.AVAILABLE else CouponFilter.USABLE
}
