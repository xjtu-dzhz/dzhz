package com.xjtu.toolbox.harmony

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.account.DEMO_ACCOUNT_ID
import com.xjtu.toolbox.auth.casSha256
import com.xjtu.toolbox.emptyroom.SeatReminderRequest
import com.xjtu.toolbox.emptyroom.StudySeatHooks
import com.xjtu.toolbox.emptyroom.StudySeatStore
import com.xjtu.toolbox.mobile.KtorCampusLiveActivity
import com.xjtu.toolbox.notification.TimedReminders
import com.xjtu.toolbox.notification.notificationIds
import com.xjtu.toolbox.notification.observeSelfTodoReminders
import com.xjtu.toolbox.bus.BusTrips
import com.xjtu.toolbox.platform.FileStore
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.platform.showBriefMessage
import com.xjtu.toolbox.schedule.HolidayCalendar
import com.xjtu.toolbox.schedule.KeyValueScheduleCacheStore
import com.xjtu.toolbox.schedule.PrivateScheduleStorage
import com.xjtu.toolbox.ui.PrivateThings
import com.xjtu.toolbox.util.campusEpochMsOf
import com.xjtu.toolbox.util.nowOnCampus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private fun digest(input: String) = casSha256(input.encodeToByteArray()).toHexString()
internal fun localReminderReceipts(account: String?) =
    keyValueStore("local_reminders_" + (account?.let(::digest) ?: "guest"))

private val reminderSyncMutex = Mutex()
private val seatSyncChanges = MutableStateFlow(0L)
private val readyTodoOwner = MutableStateFlow<Pair<Long, String?>?>(null)
private var lastTodoPayload: String = "[]"
private var lastTodoAccount: String? = null
private var lastTodoEpoch: Long = -1L
private var currentNotificationAllowed: Boolean = false

internal fun installStudySeatHooks() {
    StudySeatHooks.apply {
        canRemind = { currentNotificationAllowed }
        onChanged = ::requestStudySeatReminderSync
    }
    TimedReminders.supported = true
    TimedReminders.onChanged = {
        requestStudySeatReminderSync()
        KtorCampusLiveActivity.notifyChanged()
    }
    BusTrips.holidays = { account ->
        val files = PrivateScheduleStorage(account) { true }
        HolidayCalendar { null }.peekCached(KeyValueScheduleCacheStore(FileStore(), timetable = files)).keys
    }
    PrivateThings.onHidesAmountsChanged = { Host.post("updateForms", "") }
}

internal fun clearStudySeatHooks() {
    StudySeatHooks.apply {
        canRemind = { false }
        onChanged = null
    }
    TimedReminders.onChanged = {}
    PrivateThings.onHidesAmountsChanged = {}
}

internal fun requestStudySeatReminderSync(account: String? = null) {
    if (account == null || account == AccountContext.activeAccountId) {
        seatSyncChanges.value++
        Host.post("updateForms", "SmartCard")
    }
}

internal fun phoneSeatReminderRequest(
    scope: CoroutineScope,
    isCurrent: () -> Boolean,
): SeatReminderRequest = { onResult ->
    if (!isCurrent()) {
        onResult(false)
    } else {
        scope.launch {
            val granted = try {
                Host.call("textNoticePermission", "") == "enabled"
            } catch (_: HostError) {
                false
            }
            if (isCurrent()) {
                currentNotificationAllowed = granted
                onResult(granted)
                if (granted) requestStudySeatReminderSync()
            }
        }
    }
}

internal fun revokeLocalReminders() {
    readyTodoOwner.value = null
    lastTodoPayload = "[]"
    lastTodoAccount = null
    lastTodoEpoch = -1L
    currentNotificationAllowed = false
    Host.post("scheduleNoticeCancel", com.xjtu.toolbox.notification.LibraryReminderDeadline.NOTICE_ID.toString())
    Host.post("localReminderSync", "", "[]")
    Host.post("scheduleProxyReminderSync", "", "[]")
    // 此时还是换之前的账号：它交给系统的考试提醒撤掉了，换回来以后由后台补
    mobileAccounts.state.value.active?.accountId?.let { previous ->
        com.xjtu.toolbox.notification.ExamReminders(previous).handedOver(emptySet(), emptyList(), kotlin.time.Clock.System.now().toEpochMilliseconds())
    }
    com.xjtu.toolbox.notification.CampusWatch.entries.flatMap { watch -> watch.kinds.flatMap(watch::notificationIds) }.forEach {
        Host.post("scheduleNoticeCancel", it.toString())
    }
    for (i in 0 until com.xjtu.toolbox.agent.PidaiDeferredPayload.MAX_NOTICES) {
        Host.post("scheduleNoticeCancel", (com.xjtu.toolbox.agent.PidaiDeferredPayload.NOTICE_ID + i).toString())
    }
    cancelSwipeNotice()
    KtorCampusLiveActivity.clearActiveRun()
    HarmonyLiveView.clearNonBlocking()
}

internal suspend fun bindLocalReminders(lifecycle: Lifecycle, epoch: Long, account: String?) {
    if (account == DEMO_ACCOUNT_ID) return
    val reported = mutableSetOf<String>()
    fun ownsAccount(): Boolean =
        AccountContext.switchEpoch == epoch && AccountContext.activeAccountId == account &&
            (account == null || mobileAccounts.ownsSession(epoch, account))

    suspend fun submitMerged(
        todoPayload: String,
        enqueue: (() -> Unit) -> Unit,
    ): Pair<String, StudySeatReminderPlan.Entry?> = reminderSyncMutex.withLock {
        if (!ownsAccount()) return@withLock """{"delivered":[],"retry":false}""" to null
        val allowed = try {
            Host.call("textNoticeStatus", "") == "enabled"
        } catch (_: HostError) {
            false
        }
        if (!ownsAccount()) return@withLock """{"delivered":[],"retry":false}""" to null
        currentNotificationAllowed = allowed
        lastTodoPayload = todoPayload
        lastTodoAccount = account
        lastTodoEpoch = epoch
        readyTodoOwner.value = epoch to account

        val now = nowOnCampus()
        val store = localReminderReceipts(account)
        val delivered = store.getStringSet(StudySeatReminderPlan.DELIVERED_KEY).orEmpty()
        val seat = StudySeatStore.current(account, now)
        val merged = StudySeatReminderPlan.mergeSnapshot(
            todoPayloadJson = todoPayload,
            account = account,
            seat = seat.takeIf { allowed },
            now = now,
            deliveredKeys = delivered,
            digest = ::digest,
        )
        val timed = TimedReminderPlan.append(
            payloadJson = merged.payload,
            account = account,
            items = if (allowed) TimedReminders.all(account) else emptyList(),
            deliveredKeys = store.getStringSet(TimedReminderPlan.DELIVERED_KEY).orEmpty(),
            digest = ::digest,
        )
        val rawResult = Host.call("localReminderSync", "", timed.payload, enqueueWith = enqueue)
        if (!ownsAccount()) return@withLock rawResult to null
        val timedReply = TimedReminderPlan.strip(rawResult, timed) { keys ->
            mobileAccounts.withIdentityLock { if (ownsAccount()) store.putStringSet(TimedReminderPlan.DELIVERED_KEY, keys) }
        }
        val stripped = StudySeatReminderPlan.stripSeatSlot(timedReply, merged.seatSlotId) {
            mobileAccounts.withIdentityLock {
                if (!ownsAccount()) return@withIdentityLock
                merged.seatKey?.let { key ->
                    if (store.getStringSet(StudySeatReminderPlan.DELIVERED_KEY) != setOf(key)) {
                        store.putStringSet(StudySeatReminderPlan.DELIVERED_KEY, setOf(key))
                    }
                }
                StudySeatStore.claimReminder(account, nowOnCampus())
            }
        }
        if (seat == null && delivered.isNotEmpty()) {
            mobileAccounts.withIdentityLock {
                if (ownsAccount()) store.putStringSet(StudySeatReminderPlan.DELIVERED_KEY, emptySet())
            }
        }
        stripped to merged.entry
    }

    lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
        coroutineScope {
            launch {
                observeSelfTodoReminders(
                    account, { localReminderReceipts(account) }, ::digest,
                    ownsAccount = ::ownsAccount,
                    locked = { action -> mobileAccounts.withIdentityLock(action) },
                    replace = { payload, enqueue -> submitMerged(payload, enqueue).first },
                    report = { if (reported.add(it)) showBriefMessage(it) },
                )
            }
            launch {
                seatSyncChanges.collectLatest {
                    readyTodoOwner.first { it == epoch to account }
                    if (!ownsAccount()) return@collectLatest
                    val todoSnapshot = reminderSyncMutex.withLock {
                        if (lastTodoEpoch == epoch && lastTodoAccount == account) lastTodoPayload else return@collectLatest
                    }
                    StudySeatStore.sweep(account, nowOnCampus())
                    val (reply, entry) = try {
                        submitMerged(todoSnapshot) { action ->
                            mobileAccounts.withIdentityLock { if (ownsAccount()) action() }
                        }
                    } catch (_: HostError) {
                        return@collectLatest
                    }
                    val retry = runCatching {
                        Json.parseToJsonElement(reply).jsonObject["retry"]?.jsonPrimitive?.booleanOrNull == true
                    }.getOrDefault(false)
                    if (retry || !ownsAccount()) return@collectLatest
                    val now = nowOnCampus()
                    val seat = StudySeatStore.current(account, now)
                    val nowMs = campusEpochMsOf(now)
                    val wakeAt = listOfNotNull(
                        StudySeatReminderPlan.nextWakeMs(entry, seat, now),
                        TimedReminderPlan.nextWakeMs(TimedReminders.all(account, nowMs), nowMs),
                    ).minOrNull() ?: return@collectLatest
                    val delayMs = (wakeAt - nowMs).coerceAtLeast(1_000L)
                    delay(delayMs)
                    if (ownsAccount()) seatSyncChanges.value++
                }
            }
        }
    }
}
