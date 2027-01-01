package com.xjtu.toolbox.venue

import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.account.DEMO_ACCOUNT_ID
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.platform.synchronizedBlock
import com.xjtu.toolbox.settings.SettingsStore
import com.xjtu.toolbox.util.AppJson
import com.xjtu.toolbox.util.UsageLog
import com.xjtu.toolbox.util.todayOnCampus
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.minus
import kotlinx.serialization.Serializable

/** 订过的一场：[date] 是 yyyy-MM-dd，时段、场馆、场地照学校页面上写的存。 */
@Serializable
data class VenueVisit(val date: String, val slot: String, val venue: String, val area: String)

/**
 * 场馆预约的本机记录，给年度手账用。订单缓存只有第一页，更新应用又会清掉，所以每次看「我的订单」时另记一份。
 * 一个订单一条，键为订单号，几台设备记下的是同一份内容。取消的不留。
 */
object VenueLog {
    private val lock = Any()

    private fun store(account: String) = keyValueStore("venue_log" + AccountContext.suffixFor(account))

    fun record(account: String?, orders: List<OrderInfo>) {
        if (account.isNullOrBlank() || account == DEMO_ACCOUNT_ID || !SettingsStore().yearRecords) return
        val oldest = todayOnCampus().minus(UsageLog.KEEP_DAYS, DateTimeUnit.DAY).toString()
        val cleared = UsageLog.clearedThrough(account)?.toString().orEmpty()
        synchronizedBlock(lock) {
            val store = store(account)
            store.keys().filter { key -> visits(store.getString(key)).let { it.isNotEmpty() && it.all { visit -> visit.date < oldest } } }.forEach(store::remove)
            for (order in orders) {
                val saved = store.getString(order.orderId)
                when (order.status) {
                    1 -> {
                        val visits = order.details.filter { it.date >= oldest && it.date > cleared }.map { VenueVisit(it.date, it.timeSlot, it.serviceName, it.areaName) }
                        val text = AppJson.encodeToString(visits)
                        if (visits.isNotEmpty() && text != saved) store.putString(order.orderId, text)
                    }
                    2 -> if (saved != null) store.remove(order.orderId)
                }
            }
        }
    }

    /** 随手账记录一起清空。留下空的条目而不删键，理由见 [UsageLog]；清空过的日子，之后再看到那些订单也不会记回来。 */
    internal fun clear(account: String) = synchronizedBlock(lock) {
        val store = store(account)
        store.keys().forEach { store.putString(it, "[]") }
    }

    /** 别的设备清空过的日子也不算，它那时可能还有没同步过来的。 */
    fun all(account: String): List<VenueVisit> {
        val cleared = UsageLog.clearedThrough(account)?.toString().orEmpty()
        return synchronizedBlock(lock) {
            val store = store(account)
            store.keys().flatMap { visits(store.getString(it)) }
        }.filter { it.date > cleared }.sortedBy { it.date + it.slot }
    }

    private fun visits(saved: String?): List<VenueVisit> =
        saved?.let { runCatching { AppJson.decodeFromString<List<VenueVisit>>(it) }.getOrNull() }.orEmpty()
}
