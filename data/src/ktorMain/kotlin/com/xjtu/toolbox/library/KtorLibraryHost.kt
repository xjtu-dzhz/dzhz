package com.xjtu.toolbox.library

import com.xjtu.toolbox.account.KtorAccounts
import com.xjtu.toolbox.agent.LibraryAgentQuery
import com.xjtu.toolbox.agent.ScheduleAgentResult
import com.xjtu.toolbox.auth.StaleSessionOperation
import com.xjtu.toolbox.auth.libraryRequest
import com.xjtu.toolbox.auth.refreshLibraryLogin
import com.xjtu.toolbox.auth.withSessionGuard
import com.xjtu.toolbox.inbox.OwnInbox
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject

internal data class QuietSeatRefreshTarget(
    val at: Long,
    val seat: LibrarySeatFact?,
)

internal class KtorLibraryHost(
    private val accounts: KtorAccounts,
    private val epoch: Long,
    private val account: String?,
    private val scope: CoroutineScope,
    private val cacheDirectory: suspend () -> String,
    private val lastModifiedMillis: (String) -> Long,
    private val readTimer: () -> LibraryBookingTimer?,
    private val writeTimer: (LibraryBookingTimer?) -> Unit,
    private val invalidateHome: () -> Unit,
    private val onMyPageSeatCard: (String?, MyBookingInfo?) -> (suspend (() -> Boolean) -> Unit)? = { _, _ -> null },
    private val onDeskBookingConfirmed: (String?, MyBookingInfo, Long) -> Unit = { _, _, _ -> },
    private val bulletinQuietEnabled: () -> Boolean = { false },
    private val claimQuietSeatRefresh: (String, Instant) -> QuietSeatRefreshTarget? = { _, _ -> null },
    private val onQuietSeatRefreshed: (String, MyBookingInfo?, LibrarySeatFact?) -> (suspend (() -> Boolean) -> Unit)? = { _, _, _ -> null },
) {
    // Both pages share this order under the account lock. A local action invalidates all older reads.
    private val history = KtorBookingHistoryOrder()

    private fun beginHistoryRead(): (String, String, MyBookingInfo?) -> Unit {
        val order = accounts.withIdentityLock { history.begin() }
        return { html, url, booking ->
            val cards = LibraryPages.parseCards(html, url)
            val submit = accounts.withIdentityLock {
                if (!isCurrent()) throw StaleSessionOperation()
                if (!history.accept(order)) throw LibraryBookingQuery.Superseded()
                val registration = onMyPageSeatCard(account, booking)
                LibraryLog.recordCards(account, cards)
                LibraryLog.recordStatus(account, booking?.area, booking?.seatId, booking?.statusText)
                registration
            }
            if (submit != null) scope.launch {
                submit { accounts.withIdentityLock { isCurrent() && history.isCurrent(order) } }
            }
        }
    }

    private val service = LibraryService.observingBookings(
        exchange = { request -> accounts.withAccount(epoch) { it.libraryRequest(request) } },
        begin = ::beginHistoryRead,
    )
    /** 首页和后台用：不弹登录。 */
    val homeReader: LibraryService = LibraryService.observingBookings(
        exchange = { request -> accounts.withAccount(epoch) { it.libraryRequest(request.copy(interactive = false)) } },
        begin = ::beginHistoryRead,
    )

    fun needsHomeRefresh(): Boolean = accounts.withIdentityLock { history.needsHomeRefresh }

    private val plans = LibraryPlanCache(cacheDirectory, lastModifiedMillis)

    private fun libraryQuery(reader: LibraryService) = LibraryAgentQuery(
        reader::getFloorAreas, { reader.cachedAreaStats }, LibraryService.AREA_MAP, reader::getSeats,
    ) { code ->
        val layout = reader.getSeatLayout(code)
        val name = LibraryPages.planImageNames(code).getValue(null)
        plans.get(name, reader::getPlanImage)?.let { name to layout }
    }

    /** 手机上小岱只查账号当前的校区，不切换。 */
    suspend fun agentAvailability(args: JsonObject): ScheduleAgentResult =
        withContext(Dispatchers.IO) {
            withSessionGuard(::isCurrent) {
                val reader = service.silentReader()
                libraryQuery(reader).readOnly(args, reader.getCurrentCampus(interactive = false), reader.fetchMyBooking())
            }
        }

    val source = AppLibrarySource(
        service = service,
        images = plans,
        restoreScope = scope,
        current = ::isCurrent,
    )

    suspend fun reAuthenticate() {
        withContext(Dispatchers.IO) {
            withSessionGuard(::isCurrent) {
                accounts.withAccount(epoch) { it.refreshLibraryLogin() }
            }
        }
    }

    // One host per session. A late refresh must not undo a more recent local action.
    private var acceptedAt = 0L
    private var actedAt = 0L

    fun publishBooking(booking: MyBookingInfo?, desk: Boolean, askedAt: Long) {
        accounts.withIdentityLock {
            val now = Clock.System.now().toEpochMilliseconds()
            if (!isCurrent()) return@withIdentityLock
            if (!LibraryBookingOrder.accepts(askedAt, acceptedAt, actedAt, now)) {
                // 更晚的结果先到了，但人在座位前是扫码时确认的，只有这一份知道：记着的还是这个座位就补上
                val last = LibraryLog.readMarks(account).lastOrNull()
                if (desk && booking != null && last != null && last.status != LibraryLog.ENDED && last.seat == booking.seatId && LibraryBookingOrder.accepts(askedAt, 0L, actedAt, now)) {
                    LibraryLog.recordStatus(account, last.area, last.seat, last.status, desk = true)
                    onDeskBookingConfirmed(account, booking, askedAt)
                }
                return@withIdentityLock
            }
            acceptedAt = askedAt
            history.refreshed()
            LibraryLog.recordStatus(account, booking?.area, booking?.seatId, booking?.statusText, desk)
            OwnInbox.publishLibrary(booking, account)
            // Store the same epoch timestamp as the accepted query, even if the UI replays it later.
            if (desk && booking != null) onDeskBookingConfirmed(account, booking, askedAt)
            val previous = readTimer()
            val timer = LibraryCountdownRules.reconcile(booking, previous, now)
            if (timer != previous) writeTimer(timer)
        }
    }

    fun acted(timer: LibraryBookingTimer?) {
        accounts.withIdentityLock {
            if (!isCurrent()) return@withIdentityLock
            history.acted()
            invalidateHome()
            actedAt = Clock.System.now().toEpochMilliseconds()
            writeTimer(timer)
        }
    }

    suspend fun refreshQuietSeatWhileActive() {
        val owner = account ?: return
        val reader = service.silentReader()
        while (isCurrent() && bulletinQuietEnabled()) {
            val now = Clock.System.now()
            val refresh = runCatching { claimQuietSeatRefresh(owner, now) }.getOrNull()
            if (refresh == null) {
                delay(60_000L)
                continue
            }
            val wait = refresh.at - now.toEpochMilliseconds()
            if (wait > 0L) {
                delay(wait)
                continue
            }
            val result = try {
                withTimeoutOrNull(60_000L) { reader.fetchMyBooking() }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                null
            }
            result?.onSuccess { booking ->
                val submit = accounts.withIdentityLock {
                    if (isCurrent() && bulletinQuietEnabled()) {
                        onQuietSeatRefreshed(owner, booking, refresh.seat)
                    } else null
                }
                submit?.invoke(::isCurrent)
            }
        }
    }

    private fun isCurrent() = account != null && accounts.ownsSession(epoch, account)
}
