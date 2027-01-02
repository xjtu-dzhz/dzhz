package com.xjtu.toolbox.harmony

import com.xjtu.toolbox.account.DEMO_ACCOUNT_ID
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.schedule.CalendarSyncBatchPlan
import com.xjtu.toolbox.schedule.CalendarSyncChange
import com.xjtu.toolbox.schedule.CalendarSyncCommitted
import com.xjtu.toolbox.schedule.CalendarSyncDestination
import com.xjtu.toolbox.schedule.CalendarSyncFields
import com.xjtu.toolbox.schedule.CalendarSyncIds
import com.xjtu.toolbox.schedule.CalendarSyncKey
import com.xjtu.toolbox.schedule.CalendarSyncRemoval
import com.xjtu.toolbox.schedule.CalendarSyncReview
import com.xjtu.toolbox.schedule.CalendarSyncSnapshot
import com.xjtu.toolbox.schedule.CalendarSyncStateStore
import com.xjtu.toolbox.schedule.CalendarSyncTermRead
import com.xjtu.toolbox.schedule.SystemCalendarEvent
import com.xjtu.toolbox.schedule.SystemCalendarPreferences
import com.xjtu.toolbox.schedule.SystemCalendarRow
import com.xjtu.toolbox.schedule.SystemCalendarRules
import com.xjtu.toolbox.schedule.SystemCalendarSource
import com.xjtu.toolbox.schedule.SystemCalendarWriter
import com.xjtu.toolbox.schedule.calendarSyncDisplayName
import com.xjtu.toolbox.schedule.defaultCalendarDisplayName
import com.xjtu.toolbox.settings.CalendarReadHost
import com.xjtu.toolbox.settings.CalendarReadPermission
import com.xjtu.toolbox.settings.IcsPicker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.concurrent.Volatile
import kotlin.time.Instant

/** Only the document chosen by the user goes to the shared import preview. */
internal fun phoneIcsPicker(onLoaded: (String) -> Unit) = IcsPicker {
    val text = try {
        Host.call("calendarPick", "")
    } catch (error: HostError) {
        if (!error.message.orEmpty().startsWith("已取消")) Host.notify(error.message ?: "无法读取日历文件")
        return@IcsPicker
    }
    onLoaded(text)
}

/** CalendarKit reads, cached permission flags, and durable reconciliation state for unverified mutations. */
internal object PhoneCalendar : CalendarReadHost {
    private const val PENDING_SYNC_STORE = "harmony_calendar_pending_sync"
    private const val KEY_PENDING_WRITES = "pending_writes"
    private const val KEY_PENDING_REMOVALS = "pending_removals"

    val changes = MutableStateFlow(0L)
    @Volatile internal var cachedReadAuthorized: Boolean = false
    @Volatile internal var cachedWriteAuthorized: Boolean = false
    @Volatile internal var authLoaded: Boolean = false

    private val pendingStore by lazy { keyValueStore(PENDING_SYNC_STORE, retainCorruptCopy = false) }

    @Serializable
    internal data class PendingSyncWrite(
        val key: CalendarSyncKey,
        val fields: CalendarSyncFields,
        val reminders: List<Int>? = null,
        val calendarId: Long,
    )

    @Serializable
    internal data class PendingSyncRemoval(
        val key: CalendarSyncKey,
        val previous: CalendarSyncSnapshot,
        val calendarId: Long,
    )

    private fun readPendingWrites(): List<PendingSyncWrite> =
        pendingStore.getString(KEY_PENDING_WRITES)?.let {
            runCatching { Json.decodeFromString<List<PendingSyncWrite>>(it) }.getOrNull()
        }.orEmpty()

    private fun savePendingWrites(items: List<PendingSyncWrite>) {
        pendingStore.putStringDurably(
            KEY_PENDING_WRITES,
            if (items.isEmpty()) null else Json.encodeToString(items),
        )
    }

    private fun readPendingRemovals(): List<PendingSyncRemoval> =
        pendingStore.getString(KEY_PENDING_REMOVALS)?.let {
            runCatching { Json.decodeFromString<List<PendingSyncRemoval>>(it) }.getOrNull()
        }.orEmpty()

    private fun savePendingRemovals(items: List<PendingSyncRemoval>) {
        pendingStore.putStringDurably(
            KEY_PENDING_REMOVALS,
            if (items.isEmpty()) null else Json.encodeToString(items),
        )
    }

    internal fun recordPendingWrites(additions: List<PendingSyncWrite>) {
        if (additions.isEmpty()) return
        val keys = additions.map { it.calendarId to it.key }.toSet()
        val kept = readPendingWrites().filterNot { (it.calendarId to it.key) in keys }
        savePendingWrites(kept + additions)
    }

    internal fun recordPendingRemovals(additions: List<PendingSyncRemoval>) {
        if (additions.isEmpty()) return
        val keys = additions.map { it.calendarId to it.key }.toSet()
        val kept = readPendingRemovals().filterNot { (it.calendarId to it.key) in keys }
        savePendingRemovals(kept + additions)
    }

    internal fun clearPendingForKeys(calendarId: Long, keys: Set<CalendarSyncKey>) {
        if (calendarId <= 0L || keys.isEmpty()) return
        val writes = readPendingWrites()
        val filteredWrites = writes.filterNot { it.calendarId == calendarId && it.key in keys }
        if (filteredWrites.size != writes.size) savePendingWrites(filteredWrites)
        val removals = readPendingRemovals()
        val filteredRemovals = removals.filterNot { it.calendarId == calendarId && it.key in keys }
        if (filteredRemovals.size != removals.size) savePendingRemovals(filteredRemovals)
    }

    /** Reconciles previously unverified writes/removals strictly against a verified term read. */
    internal fun reconcilePending(
        accountNamespace: String,
        term: String,
        source: String,
        calendarId: Long,
        destination: CalendarSyncDestination,
        snapshots: Map<CalendarSyncKey, List<CalendarSyncSnapshot>>,
        protectedKeys: Set<CalendarSyncKey>,
        withReminders: Boolean,
    ) {
        val accountId = mobileAccounts.state.value.accounts
            .firstOrNull { CalendarSyncIds.knownNamespace(it.accountId) == accountNamespace }
            ?.accountId
            ?: return

        val writes = readPendingWrites()
        if (writes.isNotEmpty()) {
            val remainingWrites = mutableListOf<PendingSyncWrite>()
            val verifiedChanges = mutableListOf<CalendarSyncChange>()
            for (pending in writes) {
                if (pending.calendarId != calendarId ||
                    pending.key.accountNamespace != accountNamespace ||
                    pending.key.term != term ||
                    pending.key.source != source
                ) {
                    remainingWrites += pending
                    continue
                }
                if (pending.key in protectedKeys) continue
                val current = snapshots[pending.key]?.singleOrNull()
                if (current == null || current.fields != pending.fields) continue
                val desiredReminders = pending.reminders?.sorted()
                if (desiredReminders == null) {
                    verifiedChanges += CalendarSyncChange(pending.key, pending.fields, previous = current, destination = destination)
                } else if (!withReminders || current.reminders == null) {
                    remainingWrites += pending
                } else if (current.reminders == desiredReminders) {
                    verifiedChanges += CalendarSyncChange(
                        pending.key,
                        pending.fields,
                        previous = current,
                        destination = destination,
                        reminders = desiredReminders,
                    )
                }
                // Otherwise reminder differs from requested -> do not claim receipt (preserve user edit).
            }
            if (verifiedChanges.isNotEmpty()) {
                CalendarSyncStateStore.recordCommitted(accountId, calendarId, verifiedChanges, emptyList())
            }
            if (remainingWrites.size != writes.size) savePendingWrites(remainingWrites)
        }

        val removals = readPendingRemovals()
        if (removals.isNotEmpty()) {
            val remainingRemovals = mutableListOf<PendingSyncRemoval>()
            val verifiedRemovals = mutableListOf<CalendarSyncRemoval>()
            for (pending in removals) {
                if (pending.calendarId != calendarId ||
                    pending.key.accountNamespace != accountNamespace ||
                    pending.key.term != term ||
                    pending.key.source != source
                ) {
                    remainingRemovals += pending
                    continue
                }
                val current = snapshots[pending.key]
                if (current.isNullOrEmpty() && pending.key !in protectedKeys) {
                    verifiedRemovals += CalendarSyncRemoval(pending.key, pending.previous, destination)
                } else if (current?.singleOrNull()?.fields == pending.previous.fields &&
                    current.singleOrNull()?.eventId == pending.previous.eventId
                ) {
                    remainingRemovals += pending
                }
                // Otherwise event changed externally -> drop pending removal without deleting or recording.
            }
            if (verifiedRemovals.isNotEmpty()) {
                CalendarSyncStateStore.recordCommitted(accountId, calendarId, emptyList(), verifiedRemovals)
            }
            if (remainingRemovals.size != removals.size) savePendingRemovals(remainingRemovals)
        }
    }

    override val preferences = SystemCalendarPreferences(onChanged = { changes.value++; Host.post("updateForms", "schedule") })

    override val supportsAgentCalendar = true
    suspend fun readScope(): String? = call("calendarReadStatus")?.takeIf { it == "own" || it == "whole" }.also { scope ->
        if (scope != null) cachedReadAuthorized = true
        else {
            cachedReadAuthorized = false
            cachedWriteAuthorized = false
        }
    }

    suspend fun refreshSyncAuthorization() {
        val readRaw = call("calendarSyncAuthStatus", "read") ?: return
        val read = readRaw == "1"
        val write = if (read) {
            val writeRaw = call("calendarSyncAuthStatus", "write") ?: return
            writeRaw == "1"
        } else {
            false
        }
        cachedReadAuthorized = read
        cachedWriteAuthorized = write
        authLoaded = true
    }

    override suspend fun hasReadPermission(): Boolean = readScope() != null

    override suspend fun requestRead(): CalendarReadPermission =
        if (call("calendarReadRequest", "own") in setOf("own", "whole")) {
            cachedReadAuthorized = true
            CalendarReadPermission.GRANTED
        } else {
            cachedReadAuthorized = false
            cachedWriteAuthorized = false
            CalendarReadPermission.DENIED
        }

    override suspend fun requestAdditionalCalendars(): Boolean = call("calendarReadRequest", "whole") == "whole"

    override fun openAppSettings() { Host.post("calendarReadSettings", "") }

    override suspend fun sources(): List<SystemCalendarSource> =
        decode<List<CalendarSource>>(call("calendarReadSources")).orEmpty().map {
            SystemCalendarSource(it.id, it.name, it.account)
        }

    suspend fun events(from: Instant, to: Instant, accountNamespace: String?): List<SystemCalendarEvent> {
        if (!preferences.enabled) return emptyList()
        val revision = changes.value
        val window = CalendarWindow(
            from.toEpochMilliseconds(), to.toEpochMilliseconds(), preferences.selectedCalendars, accountNamespace,
        )
        val rows = call("calendarReadWindow", Json.encodeToString(window))
        currentCoroutineContext().ensureActive()
        if (!preferences.enabled || changes.value != revision) return emptyList()
        return decodeEvents(rows)
    }

    internal fun decodeEvents(raw: String?): List<SystemCalendarEvent> {
        val rows = decode<List<CalendarRow>>(raw).orEmpty()
        return SystemCalendarRules.toEvents(rows.map(CalendarRow::toScheduleRow), TimeZone.currentSystemDefault())
    }

    private suspend fun call(op: String, value: String = ""): String? = try {
        Host.call(op, value)
    } catch (_: HostError) {
        null
    }

    private inline fun <reified T> decode(raw: String?): T? =
        raw?.takeIf(String::isNotBlank)?.let { runCatching { Json.decodeFromString<T>(it) }.getOrNull() }

    @Serializable private data class CalendarSource(val id: String, val name: String, val account: String)
    @Serializable internal data class CalendarWindow(
        val from: Long, val to: Long, val selected: Set<String>, val accountNamespace: String?,
    )
    @Serializable private data class CalendarRow(
        val title: String? = null,
        val beginMillis: Long,
        val endMillis: Long,
        val allDay: Boolean,
        val location: String? = null,
        val calendarName: String,
        val uid: String? = null,
        val eventId: Long,
    ) {
        fun toScheduleRow() = SystemCalendarRow(
            title, beginMillis, endMillis, allDay, location, calendarName, uid, eventId = eventId,
        )
    }
}

internal class PhoneCalendarWriter(private val isCurrent: () -> Boolean) : SystemCalendarWriter {
    val visitCalendar: suspend (Long, Long) -> Boolean = { requestedAt, launchBefore ->
        call("calendarOpen", "$requestedAt,$launchBefore") == "1"
    }

    val openEvent: suspend (SystemCalendarEvent) -> Boolean = { event ->
        val opened = if (event.eventId > 0L) {
            val reply = call("calendarReadOpenEvent", event.eventId.toString())
            reply == "opened" || reply == "1"
        } else {
            val now = kotlin.time.Clock.System.now().toEpochMilliseconds()
            visitCalendar(now, now + 1500L)
        }
        if (opened && isCurrent()) {
            PhoneCalendar.changes.value++
            Host.post("updateForms", "schedule")
        }
        opened
    }

    override val supportsTermSync: Boolean = true
    override val supportsReminders: Boolean = true

    override val setCalendarColor: (suspend (String, Int) -> Unit) = { accountNamespace, argb ->
        val hex = "#" + (argb and 0xFFFFFF).toString(16).padStart(6, '0').uppercase()
        call("calendarSyncSetColor", Json.encodeToString(CalendarColorRequest(accountNamespace, hex)))
    }

    override fun hasAuthorization(readOnly: Boolean): Boolean =
        if (readOnly) PhoneCalendar.cachedReadAuthorized || PhoneCalendar.cachedWriteAuthorized
        else PhoneCalendar.cachedWriteAuthorized

    override suspend fun ensureAuthorizationLoaded(): Boolean {
        if (!PhoneCalendar.authLoaded) PhoneCalendar.refreshSyncAuthorization()
        return PhoneCalendar.authLoaded
    }

    override suspend fun authorize(readOnly: Boolean): Boolean {
        val granted = call("calendarSyncPermission", if (readOnly) "read" else "write") == "1"
        if (readOnly) {
            PhoneCalendar.cachedReadAuthorized = granted
            if (!granted) PhoneCalendar.cachedWriteAuthorized = false
        } else {
            PhoneCalendar.cachedWriteAuthorized = granted
            if (granted) PhoneCalendar.cachedReadAuthorized = true
        }
        PhoneCalendar.authLoaded = true
        return granted
    }

    override suspend fun listWritableCalendars(accountNamespace: String?): List<CalendarSyncDestination> {
        val ns = accountNamespace?.takeIf(String::isNotBlank) ?: return emptyList()
        return Json.decodeFromString(call("calendarSyncListWritable", Json.encodeToString(CalendarListRequest(ns))))
    }

    override suspend fun resolveDestination(
        accountNamespace: String,
        targetCalendarId: Long?,
    ): CalendarSyncDestination? {
        val newName = if (targetCalendarId == null) defaultNameForNamespace(accountNamespace) else null
        val raw = call(
            "calendarSyncResolveDestination",
            Json.encodeToString(CalendarResolveRequest(accountNamespace, targetCalendarId, newName)),
        )
        return if (raw.isBlank() || raw == "null") null else Json.decodeFromString(raw)
    }

    override suspend fun read(key: CalendarSyncKey): List<CalendarSyncSnapshot> =
        preview(key).matches

    override suspend fun preview(key: CalendarSyncKey): CalendarSyncReview {
        val name = defaultNameForNamespace(key.accountNamespace)
        val request = CalendarPreviewRequest(key, name)
        return Json.decodeFromString(call("calendarSyncPreview", Json.encodeToString(request)))
    }

    override suspend fun readTerm(
        accountNamespace: String,
        term: String,
        source: String,
        destination: CalendarSyncDestination,
    ): Map<CalendarSyncKey, List<CalendarSyncSnapshot>> =
        readTermDetailed(accountNamespace, term, source, destination, withReminders = false).snapshots

    override suspend fun readTermDetailed(
        accountNamespace: String,
        term: String,
        source: String,
        destination: CalendarSyncDestination,
        withReminders: Boolean,
    ): CalendarSyncTermRead {
        // Pending destination (calendar not yet created) has no events to read.
        val calendarId = destination.calendarId ?: return CalendarSyncTermRead(
            snapshots = emptyMap(),
            protectedKeys = emptySet(),
        )
        val raw = call(
            "calendarSyncReadTerm",
            Json.encodeToString(CalendarReadTermRequest(accountNamespace, term, source, destination, withReminders)),
        )
        val decoded = Json.decodeFromString<CalendarTermReadPayload>(raw)
        val map = LinkedHashMap<CalendarSyncKey, List<CalendarSyncSnapshot>>(decoded.entries.size)
        for (entry in decoded.entries) {
            map[entry.key] = entry.snapshots
        }
        val protectedSet = decoded.protectedKeys.toSet()
        PhoneCalendar.reconcilePending(
            accountNamespace = accountNamespace,
            term = term,
            source = source,
            calendarId = calendarId,
            destination = destination,
            snapshots = map,
            protectedKeys = protectedSet,
            withReminders = withReminders,
        )
        return CalendarSyncTermRead(snapshots = map, protectedKeys = protectedSet)
    }

    override suspend fun write(
        changes: List<CalendarSyncChange>,
        isCurrent: () -> Boolean,
        onCommitted: CalendarSyncCommitted,
    ) {
        if (changes.isEmpty()) return
        HarmonyTermCalendarPolicy.rejectUnsupportedChanges(changes)?.let { throw HostError(it) }
        val destination = checkNotNull(changes.first().destination)
        if (changes.size == 1 && changes.first().reminders == null && destination.calendarId != null) {
            val change = changes.first()
            call("calendarSyncWrite", Json.encodeToString(change), isCurrent).toLongOrNull()
                ?: throw HostError("系统日历结果无法确认")
            HarmonyTermCalendarPolicy.confirmedCalendarId(change)?.let { calendarId ->
                onCommitted(calendarId, listOf(change), emptyList())
                PhoneCalendar.clearPendingForKeys(calendarId, setOf(change.key))
            }
            PhoneCalendar.changes.value++
            Host.post("updateForms", "schedule")
            return
        }
        applyTermPlan(
            CalendarSyncBatchPlan(
                destination = destination,
                changes = changes,
                removals = emptyList(),
                unchangedCount = 0,
                protectedCount = 0,
            ),
            isCurrent,
            onCommitted,
        )
    }

    override suspend fun applyTermPlan(
        plan: CalendarSyncBatchPlan,
        isCurrent: () -> Boolean,
        onCommitted: CalendarSyncCommitted,
    ) {
        if (!plan.hasMutations) return
        HarmonyTermCalendarPolicy.rejectUnsupportedPlan(plan)?.let { throw HostError(it) }
        var activeDestination = plan.destination
        var anyCommitted = false
        try {
            val changeChunks = plan.changes.chunked(BATCH_CHUNK_SIZE)
            for (chunk in changeChunks) {
                val payload = CalendarBatchPlanRequest(
                    destination = activeDestination,
                    changes = chunk,
                    removals = emptyList(),
                )
                val rawReply = callAllowingReceipt("calendarSyncApplyTermPlan", Json.encodeToString(payload), isCurrent)
                if (rawReply.isEmpty()) throw CancellationException("账号或学期已切换")
                val result = Json.decodeFromString<CalendarBatchResult>(rawReply)
                val calendarId = result.calendarId
                withContext(NonCancellable) {
                    if (result.created && calendarId > 0L) {
                        onCommitted(calendarId, emptyList(), emptyList())
                        activeDestination = activeDestination.copy(calendarId = calendarId)
                        anyCommitted = true
                    }
                    val committedChangeIds = result.committedChanges.toSet()
                    val committed = chunk.filter { it.key.uid in committedChangeIds }
                    if (committed.isNotEmpty() && calendarId > 0L) {
                        onCommitted(calendarId, committed, emptyList())
                        PhoneCalendar.clearPendingForKeys(calendarId, committed.map { it.key }.toSet())
                        anyCommitted = true
                    }
                    val unverifiedIds = result.unverifiedChanges.toSet()
                    if (unverifiedIds.isNotEmpty() && calendarId > 0L) {
                        val pending = chunk.filter { it.key.uid in unverifiedIds }.map {
                            PhoneCalendar.PendingSyncWrite(it.key, it.fields, it.reminders, calendarId)
                        }
                        PhoneCalendar.recordPendingWrites(pending)
                    }
                }
                result.error?.let {
                    invalidateAuthIfDenied(it)
                    throw HostError(it)
                }
                // Record verified commits/pending entries for the original account before cancelling remaining chunks.
                currentCoroutineContext().ensureActive()
                if (!isCurrent()) throw CancellationException("账号或学期已切换")
            }
            val removalChunks = plan.removals.chunked(BATCH_CHUNK_SIZE)
            for (chunk in removalChunks) {
                val payload = CalendarBatchPlanRequest(
                    destination = activeDestination,
                    changes = emptyList(),
                    removals = chunk,
                )
                val rawReply = callAllowingReceipt("calendarSyncApplyTermPlan", Json.encodeToString(payload), isCurrent)
                if (rawReply.isEmpty()) throw CancellationException("账号或学期已切换")
                val result = Json.decodeFromString<CalendarBatchResult>(rawReply)
                val calendarId = result.calendarId
                withContext(NonCancellable) {
                    val committedRemovalIds = result.committedRemovals.toSet()
                    val committed = chunk.filter { it.key.uid in committedRemovalIds }
                    if (committed.isNotEmpty() && calendarId > 0L) {
                        onCommitted(calendarId, emptyList(), committed)
                        PhoneCalendar.clearPendingForKeys(calendarId, committed.map { it.key }.toSet())
                        anyCommitted = true
                    }
                    val unverifiedRemovalIds = result.unverifiedRemovals.toSet()
                    if (unverifiedRemovalIds.isNotEmpty() && calendarId > 0L) {
                        val pending = chunk.filter { it.key.uid in unverifiedRemovalIds }.map {
                            PhoneCalendar.PendingSyncRemoval(it.key, it.previous, calendarId)
                        }
                        PhoneCalendar.recordPendingRemovals(pending)
                    }
                }
                result.error?.let {
                    invalidateAuthIfDenied(it)
                    throw HostError(it)
                }
                currentCoroutineContext().ensureActive()
                if (!isCurrent()) throw CancellationException("账号或学期已切换")
            }
        } finally {
            if (anyCommitted) {
                PhoneCalendar.changes.value++
                Host.post("updateForms", "schedule")
            }
        }
    }

    private fun defaultNameForNamespace(accountNamespace: String): String {
        val snapshot = mobileAccounts.withIdentityLock {
            mobileAccounts.state.value.takeIf { isCurrent() }
        } ?: throw CancellationException("账号已切换")
        val account = snapshot.active ?: throw CancellationException("账号已切换")
        if (CalendarSyncIds.knownNamespace(account.accountId) != accountNamespace) {
            throw CancellationException("日历账号归属已变化")
        }
        val nonDemoCount = snapshot.accounts.count { it.accountId != DEMO_ACCOUNT_ID }
        return if (nonDemoCount == 1) {
            defaultCalendarDisplayName(accountNamespace, singleAccount = true)
        } else {
            val probeKey = CalendarSyncKey(
                accountNamespace = accountNamespace,
                term = "2026-2027-1",
                uid = "00000000-0000-4000-8000-000000000000",
                source = CalendarSyncKey.TIMETABLE,
            )
            calendarSyncDisplayName(probeKey, null)
        }
    }

    private suspend fun call(op: String, payload: String, validReview: () -> Boolean = { true }): String {
        val value = callAllowingReceipt(op, payload, validReview)
        if (!isCurrent() || !validReview()) throw CancellationException("账号或学期已切换")
        return value
    }

    /** Keeps the in-flight Host.call wait uncancelled until the host replies so receipts are never dropped. */
    private suspend fun callAllowingReceipt(op: String, payload: String, validReview: () -> Boolean): String {
        val valid = { isCurrent() && validReview() }
        if (!valid()) throw CancellationException("账号或学期已切换")
        return withContext(NonCancellable) {
            try {
                Host.call(op, payload, enqueueWith = { enqueue ->
                    mobileAccounts.withIdentityLock { if (valid()) enqueue() }
                })
            } catch (error: HostError) {
                invalidateAuthIfDenied(error.message)
                throw error
            }
        }
    }

    private fun invalidateAuthIfDenied(message: String?) {
        if (message?.contains("日历权限") == true) {
            PhoneCalendar.cachedWriteAuthorized = false
            PhoneCalendar.cachedReadAuthorized = false
        }
    }

    private companion object {
        const val BATCH_CHUNK_SIZE = 50
    }

    @Serializable private data class CalendarPreviewRequest(val key: CalendarSyncKey, val newDisplayName: String)
    @Serializable private data class CalendarListRequest(val accountNamespace: String)
    @Serializable private data class CalendarResolveRequest(
        val accountNamespace: String,
        val targetCalendarId: Long? = null,
        val newDisplayName: String? = null,
    )
    @Serializable private data class CalendarReadTermRequest(
        val accountNamespace: String,
        val term: String,
        val source: String,
        val destination: CalendarSyncDestination,
        val withReminders: Boolean = false,
    )
    @Serializable private data class CalendarTermEntryPayload(
        val key: CalendarSyncKey,
        val snapshots: List<CalendarSyncSnapshot>,
    )
    @Serializable private data class CalendarTermReadPayload(
        val entries: List<CalendarTermEntryPayload>,
        val protectedKeys: List<CalendarSyncKey> = emptyList(),
    )
    @Serializable private data class CalendarBatchPlanRequest(
        val destination: CalendarSyncDestination,
        val changes: List<CalendarSyncChange>,
        val removals: List<CalendarSyncRemoval>,
    )
    @Serializable private data class CalendarBatchResult(
        val calendarId: Long,
        val created: Boolean = false,
        val committedChanges: List<String> = emptyList(),
        val unverifiedChanges: List<String> = emptyList(),
        val committedRemovals: List<String> = emptyList(),
        val unverifiedRemovals: List<String> = emptyList(),
        val error: String? = null,
    )
    @Serializable private data class CalendarColorRequest(val accountNamespace: String, val color: String)
}
