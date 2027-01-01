package com.xjtu.toolbox.library

/** One ordering per workspace. All access is protected by the account identity lock. */
internal class KtorBookingHistoryOrder {
    private var issued = 0L
    private var recorded = 0L
    var needsHomeRefresh = false
        private set

    fun begin(): Long = ++issued

    fun accept(ticket: Long): Boolean {
        if (ticket <= recorded || ticket > issued) return false
        recorded = ticket
        return true
    }

    fun acted() {
        recorded = ++issued
        needsHomeRefresh = true
    }

    /** 拿到了操作之后发出的那次查询。 */
    fun refreshed() {
        needsHomeRefresh = false
    }

    fun isCurrent(ticket: Long): Boolean = ticket == recorded
}
