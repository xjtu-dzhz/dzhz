package com.xjtu.toolbox.ios

import androidx.compose.ui.viewinterop.UIKitInteropInteractionMode
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import com.xjtu.toolbox.campus.IosAccounts
import com.xjtu.toolbox.campus.iosAccountSuffix
import com.xjtu.toolbox.error.FriendlyError
import com.xjtu.toolbox.inbox.InboxCategories
import com.xjtu.toolbox.inbox.InboxStore
import com.xjtu.toolbox.inbox.OwnInbox
import com.xjtu.toolbox.ios.l10n.IosStrings
import com.xjtu.toolbox.library.LibraryBookingOrder
import com.xjtu.toolbox.library.LibraryBookingTimer
import com.xjtu.toolbox.library.LibraryCountdownKind
import com.xjtu.toolbox.library.LibraryCountdownRules
import com.xjtu.toolbox.library.LibrarySeatFact
import com.xjtu.toolbox.library.MyBookingInfo
import com.xjtu.toolbox.library.URGENT_BOOKING_ACTIONS
import com.xjtu.toolbox.library.seatFact
import com.xjtu.toolbox.mobile.KTOR_BAR_RULES
import com.xjtu.toolbox.mobile.KTOR_OPENABLE_ROUTE_IDS
import com.xjtu.toolbox.mobile.KTOR_RELEASES_URL
import com.xjtu.toolbox.mobile.KtorSignals
import com.xjtu.toolbox.mobile.ktorSettings
import com.xjtu.toolbox.platform.keyValueStoreRootPath
import com.xjtu.toolbox.platform.showFailure
import com.xjtu.toolbox.settings.SettingsStore
import com.xjtu.toolbox.util.AppJson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import platform.Foundation.NSFileManager

/** iOS 共享设置存储，统一指向 `ktorSettings`。 */
internal val iosSettings: SettingsStore get() = ktorSettings

internal const val IOS_RELEASES_URL: String = KTOR_RELEASES_URL

internal val IOS_OPENABLE_ROUTE_IDS: Set<String>
    get() = KTOR_OPENABLE_ROUTE_IDS + IosMobilePlatform.openableRouteIdsExtra

internal val IOS_BAR_RULES get() = KTOR_BAR_RULES

/** 官方服务目录的缓存，按账号分。 */
internal const val IOS_OFFICIAL_SERVICES_STORE = "official_services_cache"

/** 按账号分的存储名，删账号时要清。 */
internal const val IOS_LIBRARY_STORE = "library_seat_fact"

/** 付款时勾了哪些加餐券，在钥匙串里。删账号时要清。 */
internal fun iosPaymentStore(accountId: String): String = "payment_code" + iosAccountSuffix(accountId)

/** 生成过的札记放在 Application Support 里：系统不会清，也不出现在「文件」App 中。 */
internal fun iosReportsPath(accountId: String?): String = "${keyValueStoreRootPath()}/term_reports${iosAccountSuffix(accountId)}"

internal fun deleteIosReports(accountId: String) {
    val path = iosReportsPath(accountId)
    val files = NSFileManager.defaultManager
    check(!files.fileExistsAtPath(path) || files.removeItemAtPath(path, null)) { IosStrings.current.termReportDeleteFailed }
}

/** 触摸直接交给网页，不等 Compose 先判断是不是自己的手势，否则滚动、点击都会慢一拍。 */
internal val iosWebInterop = UIKitInteropProperties(
    interactionMode = UIKitInteropInteractionMode.NonCooperative,
    isNativeAccessibilityEnabled = true,
)

/** 跨页面的信号，统一转发到 `KtorSignals`。 */
internal object IosSignals {
    val scheduleRevision: StateFlow<Int> get() = KtorSignals.scheduleRevision
    fun scheduleChanged() = KtorSignals.scheduleChanged()
}

private val networkModeScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

internal fun applyNetworkMode(accounts: IosAccounts) {
    networkModeScope.launch {
        try {
            accounts.applyNetworkMode()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (e: Exception) {
            showFailure(FriendlyError.of(e, IosStrings.current.settingsSwitchConnection))
        }
    }
}

/**
 * 某个账号最近一次查到的座位预约和倒计时，存在本机。
 * 图书馆页和首页的静默查询都往这里写，首页、小组件从这里读。只存动作名，不存带会话的网址。
 */
internal class IosLibraryStatus(accountId: String) {
    private val store = iosAccountStore(IOS_LIBRARY_STORE, accountId)

    val fact: LibrarySeatFact? get() = read(KEY_SEAT)
    val timer: LibraryBookingTimer? get() = read<SavedTimer>(KEY_TIMER)?.toTimer()

    /** 前台查到的。查询的先后由公共的图书馆接线排好了，这里记下时刻，挡住更早发出的后台检查。 */
    fun saveSeat(booking: MyBookingInfo?) {
        store.putLong(KEY_ACCEPTED, iosNowMs())
        store.putString(KEY_SEAT, booking.seatFact(iosNowMs())?.let { AppJson.encodeToString(it) })
    }

    fun saveTimer(timer: LibraryBookingTimer?) {
        store.putLong(KEY_ACCEPTED, iosNowMs())
        writeTimer(timer)
    }

    /** 记下 [askedAt] 发出的那次后台检查的结果；已经不作数的整份丢掉，返回 false。 */
    fun save(booking: MyBookingInfo?, askedAt: Long): Boolean {
        val now = iosNowMs()
        if (!LibraryBookingOrder.accepts(askedAt, store.getLong(KEY_ACCEPTED, 0L), actedAt = 0L, now)) return false
        store.putLong(KEY_ACCEPTED, askedAt)
        store.putString(KEY_SEAT, booking.seatFact(now)?.let { AppJson.encodeToString(it) })
        writeTimer(LibraryCountdownRules.reconcile(booking, timer, now))
        return true
    }

    private fun writeTimer(timer: LibraryBookingTimer?) =
        store.putString(KEY_TIMER, timer?.let { AppJson.encodeToString(SavedTimer.of(it)) })

    private inline fun <reified T> read(key: String): T? =
        store.getString(key)?.let { runCatching { AppJson.decodeFromString<T>(it) }.getOrNull() }

    private companion object {
        const val KEY_SEAT = "seat"
        const val KEY_TIMER = "timer"
        const val KEY_ACCEPTED = "accepted_at"
    }
}

@Serializable
private data class SavedTimer(
    val seat: String,
    val area: String?,
    val kind: LibraryCountdownKind,
    val deadline: Long?,
    val observed: Long,
    val leaveMinutes: Long? = null,
) {
    fun toTimer() = LibraryBookingTimer(seat, area, kind, deadline, observed, leaveMinutes)

    companion object {
        fun of(timer: LibraryBookingTimer) =
            SavedTimer(timer.seatId, timer.area, timer.kind, timer.deadlineEpochMs, timer.observedAtEpochMs, timer.leaveMinutes)
    }
}

/** 后台检查查到的预约：写本机和收纳里的待办，返回这份还作不作数。 */
internal fun saveIosLibrary(workspace: IosWorkspace, booking: MyBookingInfo?, askedAt: Long): Boolean {
    val accountId = workspace.accountId
    var accepted = false
    workspace.publishIfCurrent {
        accepted = IosLibraryStatus(accountId).save(booking, askedAt)
        if (accepted) {
            val urgent = booking?.actionUrls?.keys?.firstOrNull { it in URGENT_BOOKING_ACTIONS }
            val todos = listOfNotNull(urgent?.let { OwnInbox.library(it, booking) })
            InboxStore.setTodos(InboxCategories.LIBRARY, todos, accountId)
        }
    }
    return accepted
}
