package com.xjtu.toolbox.calendar

import android.Manifest
import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CalendarContract
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.xjtu.toolbox.account.AccountStore
import com.xjtu.toolbox.data.DataCache
import com.xjtu.toolbox.dev.DemoOptions
import com.xjtu.toolbox.schedule.CalendarSyncBatchPlan
import com.xjtu.toolbox.schedule.CalendarSyncChange
import com.xjtu.toolbox.schedule.CalendarSyncDestination
import com.xjtu.toolbox.schedule.CalendarSyncFields
import com.xjtu.toolbox.schedule.CalendarSyncIds
import com.xjtu.toolbox.schedule.CalendarSyncKey
import com.xjtu.toolbox.schedule.CalendarSyncRemoval
import com.xjtu.toolbox.schedule.CalendarSyncReview
import com.xjtu.toolbox.schedule.CalendarSyncRunStatus
import com.xjtu.toolbox.schedule.CalendarSyncSnapshot
import com.xjtu.toolbox.schedule.CalendarSyncStateStore
import com.xjtu.toolbox.schedule.CalendarSyncTermRead
import com.xjtu.toolbox.schedule.ScheduleCache
import com.xjtu.toolbox.schedule.SystemCalendarRules
import com.xjtu.toolbox.schedule.SystemCalendarWriter
import com.xjtu.toolbox.schedule.TermWeeks
import com.xjtu.toolbox.schedule.buildTermSyncPlan
import com.xjtu.toolbox.schedule.calendarSyncDisplayName
import com.xjtu.toolbox.schedule.defaultCalendarDisplayName
import com.xjtu.toolbox.schedule.isSystemCalendar
import com.xjtu.toolbox.schedule.termSyncFingerprint
import com.xjtu.toolbox.schedule.updatedManagedSnapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@Composable
internal fun rememberAndroidCalendarWriter(): SystemCalendarWriter {
    val context = LocalContext.current.applicationContext
    val result = remember { mutableStateOf<CompletableDeferred<Boolean>?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        val pending = result.value
        result.value = null
        val allGranted = grants.isNotEmpty() && grants.values.all { it }
        pending?.complete(allGranted)
    }
    return remember(context, launcher) {
        AndroidCalendarWriter(context) { permissions ->
            withContext(Dispatchers.Main.immediate) {
                if (result.value != null) return@withContext false
                val pending = CompletableDeferred<Boolean>()
                result.value = pending
                try {
                    launcher.launch(permissions)
                } catch (error: Exception) {
                    result.value = null
                    throw error
                }
                pending.await()
            }
        }
    }
}

/** 供后台自动同步使用：只检查权限，绝不弹权限请求弹窗。 */
internal fun headlessAndroidCalendarWriter(context: Context): SystemCalendarWriter =
    AndroidCalendarWriter(context.applicationContext) { false }

internal class AndroidCalendarWriter(
    private val context: Context,
    private val requestPermissions: suspend (Array<String>) -> Boolean,
) : SystemCalendarWriter {
    private val resolver = context.contentResolver

    override fun hasAuthorization(readOnly: Boolean): Boolean =
        if (readOnly) granted(Manifest.permission.READ_CALENDAR)
        else granted(Manifest.permission.READ_CALENDAR) && granted(Manifest.permission.WRITE_CALENDAR)

    override suspend fun authorize(readOnly: Boolean): Boolean {
        val required = if (readOnly) {
            arrayOf(Manifest.permission.READ_CALENDAR)
        } else {
            arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
        }
        val missing = required.filterNot(::granted).toTypedArray()
        return missing.isEmpty() || requestPermissions(missing)
    }

    override suspend fun read(key: CalendarSyncKey): List<CalendarSyncSnapshot> = withContext(Dispatchers.IO) {
        check(granted(Manifest.permission.READ_CALENDAR)) { "日历读取权限未授予" }
        ownedCalendar(key.accountNamespace)?.let { matchingEvents(it, key) }.orEmpty()
    }

    private fun displayName(accountNamespace: String): String {
        val accounts = AccountStore().list()
        accounts.singleOrNull { CalendarSyncIds.knownNamespace(it.accountId) == accountNamespace }
            ?: error("日历账号归属已变化")
        return defaultCalendarDisplayName(accountNamespace, singleAccount = accounts.size == 1)
    }

    override suspend fun preview(key: CalendarSyncKey): CalendarSyncReview = withContext(Dispatchers.IO) {
        check(granted(Manifest.permission.READ_CALENDAR)) { "日历读取权限未授予" }
        val destination = ownedDestination(key.accountNamespace)
            ?: CalendarSyncDestination(
                displayName = displayName(key.accountNamespace),
                accountName = accountName(key.accountNamespace),
                isAppOwned = true,
            )
        CalendarSyncReview(destination.calendarId?.let { matchingEvents(it, key) }.orEmpty(), destination)
    }

    override suspend fun listWritableCalendars(accountNamespace: String?): List<CalendarSyncDestination> =
        withContext(Dispatchers.IO) {
            check(granted(Manifest.permission.READ_CALENDAR)) { "日历读取权限未授予" }
            val ownAccount = accountNamespace?.let(::accountName)
            val appPrefix = "${context.packageName}.schedule.v2."
            val projection = arrayOf(
                Calendars._ID,
                Calendars.CALENDAR_DISPLAY_NAME,
                Calendars.ACCOUNT_NAME,
                Calendars.ACCOUNT_TYPE,
            )
            val selectionWithDeleted =
                "${Calendars.CALENDAR_ACCESS_LEVEL} >= ? AND ${Calendars.DELETED} = 0"
            val selectionFallback = "${Calendars.CALENDAR_ACCESS_LEVEL} >= ?"
            val args = arrayOf(Calendars.CAL_ACCESS_CONTRIBUTOR.toString())
            val cursor = runCatching {
                resolver.query(Calendars.CONTENT_URI, projection, selectionWithDeleted, args, "${Calendars._ID} ASC")
            }.getOrElse {
                resolver.query(Calendars.CONTENT_URI, projection, selectionFallback, args, "${Calendars._ID} ASC")
            } ?: return@withContext emptyList()
            cursor.use { c ->
                buildList {
                    while (c.moveToNext()) {
                        val id = c.getLong(0)
                        val name = c.getString(1).orEmpty().ifBlank { "未命名日历" }.take(64)
                        val accName = c.getString(2).orEmpty()
                        val accType = c.getString(3).orEmpty()
                        val isAnyAppOwned = accType == CalendarContract.ACCOUNT_TYPE_LOCAL &&
                            accName.startsWith(appPrefix)
                        if (isAnyAppOwned && accName != ownAccount) continue
                        val isAppOwned = isAnyAppOwned && accName == ownAccount
                        add(CalendarSyncDestination(name, id, accName, isAppOwned))
                    }
                }
            }
        }

    override suspend fun resolveDestination(
        accountNamespace: String,
        targetCalendarId: Long?,
    ): CalendarSyncDestination? = withContext(Dispatchers.IO) {
        check(granted(Manifest.permission.READ_CALENDAR)) { "日历读取权限未授予" }
        if (targetCalendarId == null) {
            return@withContext ownedDestination(accountNamespace) ?: CalendarSyncDestination(
                displayName = displayName(accountNamespace),
                calendarId = null,
                accountName = accountName(accountNamespace),
                isAppOwned = true,
            )
        }
        val projection = arrayOf(
            Calendars._ID,
            Calendars.CALENDAR_DISPLAY_NAME,
            Calendars.ACCOUNT_NAME,
            Calendars.ACCOUNT_TYPE,
            Calendars.CALENDAR_ACCESS_LEVEL,
        )
        val selectionWithDeleted =
            "${Calendars._ID} = ? AND ${Calendars.CALENDAR_ACCESS_LEVEL} >= ? AND ${Calendars.DELETED} = 0"
        val selectionFallback = "${Calendars._ID} = ? AND ${Calendars.CALENDAR_ACCESS_LEVEL} >= ?"
        val args = arrayOf(targetCalendarId.toString(), Calendars.CAL_ACCESS_CONTRIBUTOR.toString())
        val cursor = runCatching {
            resolver.query(Calendars.CONTENT_URI, projection, selectionWithDeleted, args, null)
        }.getOrElse {
            resolver.query(Calendars.CONTENT_URI, projection, selectionFallback, args, null)
        } ?: return@withContext null
        cursor.use { c ->
            if (!c.moveToFirst()) return@use null
            val id = c.getLong(0)
            val name = c.getString(1).orEmpty().ifBlank { "未命名日历" }.take(64)
            val accName = c.getString(2).orEmpty()
            val accType = c.getString(3).orEmpty()
            val isAppOwned = accType == CalendarContract.ACCOUNT_TYPE_LOCAL &&
                accName == accountName(accountNamespace)
            CalendarSyncDestination(name, id, accName, isAppOwned)
        }
    }

    override suspend fun readTerm(
        accountNamespace: String,
        term: String,
        source: String,
        destination: CalendarSyncDestination,
    ): Map<CalendarSyncKey, List<CalendarSyncSnapshot>> =
        readTermDetailed(accountNamespace, term, source, destination).snapshots

    override suspend fun readTermDetailed(
        accountNamespace: String,
        term: String,
        source: String,
        destination: CalendarSyncDestination,
    ): CalendarSyncTermRead = withContext(Dispatchers.IO) {
        check(granted(Manifest.permission.READ_CALENDAR)) { "日历读取权限未授予" }
        val calendarId = destination.calendarId ?: return@withContext CalendarSyncTermRead(emptyMap())
        queryTermEvents(calendarId, accountNamespace, term, source)
    }

    override val renameCalendar: suspend (CalendarSyncKey, CalendarSyncDestination, String, () -> Boolean) -> Unit =
        { key, previous, alias, current ->
            withContext(Dispatchers.IO) {
                writeAccess.withLock {
                    requireCurrent(current)
                    val id = checkNotNull(previous.calendarId)
                    val name = if (alias.isBlank()) displayName(key.accountNamespace) else calendarSyncDisplayName(key, alias)
                    val values = ContentValues().apply { put(Calendars.CALENDAR_DISPLAY_NAME, name) }
                    check(resolver.update(
                        Calendars.CONTENT_URI, values,
                        "${Calendars._ID} = ? AND $calendarAccount AND ${Calendars.CALENDAR_DISPLAY_NAME} = ?",
                        calendarArgs(key.accountNamespace, id) + previous.displayName,
                    ) == 1) { "日历已变化，请重新预览" }
                }
            }
        }

    override suspend fun write(changes: List<CalendarSyncChange>, isCurrent: () -> Boolean) {
        withContext(Dispatchers.IO) {
            writeAccess.withLock {
                requireCurrent(isCurrent)
                val key = changes.first().key
                val destination = checkNotNull(changes.first().destination)
                require(changes.map { it.key }.distinct().size == changes.size && changes.all {
                    it.key.accountNamespace == key.accountNamespace && it.key.term == key.term &&
                        it.key.source == key.source && it.destination == destination
                })
                val existing = ownedDestination(key.accountNamespace)
                check(existing == destination || (existing == null && destination.calendarId == null)) {
                    "日历已变化，请重新预览"
                }
                val calendar = existing?.calendarId ?: run {
                    check(changes.all { it.previous == null }) { "日历归属无法确认" }
                    requireCurrent(isCurrent)
                    createCalendar(key.accountNamespace, destination.displayName)
                }
                // 所有课次在同一事务内复核并写入，避免权限变化或冲突时只改了半周。
                val operations = arrayListOf(
                    ContentProviderOperation.newAssertQuery(Calendars.CONTENT_URI)
                        .withSelection("${Calendars._ID} = ? AND $calendarAccount AND ${Calendars.CALENDAR_DISPLAY_NAME} = ?",
                            calendarArgs(key.accountNamespace, calendar) + destination.displayName)
                        .withExpectedCount(1).build(),
                )
                val indices = changes.map { change ->
                    val marker = eventMarker(change.key)
                    operations += ContentProviderOperation.newAssertQuery(Events.CONTENT_URI)
                        .withSelection(ownedEvent, arrayOf(calendar.toString(), marker))
                        .withExpectedCount(if (change.previous == null) 0 else 1).build()
                    operations += eventOperation(calendar, change)
                    operations.lastIndex
                }
                requireCurrent(isCurrent)
                val written = resolver.applyBatch(CalendarContract.AUTHORITY, operations)
                changes.forEachIndexed { index, change ->
                    requireCurrent(isCurrent)
                    val id = change.previous?.eventId ?: checkNotNull(
                        written[indices[index]].uri?.lastPathSegment?.toLongOrNull()
                    ) { "系统日历结果无法确认" }
                    check(matchingEvents(calendar, change.key) == listOf(CalendarSyncSnapshot(id, change.fields))) {
                        "系统日历结果无法确认，请重新预览"
                    }
                }
            }
        }
    }

    override suspend fun applyTermPlan(plan: CalendarSyncBatchPlan, isCurrent: () -> Boolean) {
        if (!plan.hasMutations) return
        withContext(Dispatchers.IO) {
            writeAccess.withLock {
                requireCurrent(isCurrent)
                val sampleKey = plan.changes.firstOrNull()?.key ?: plan.removals.first().key
                val ns = sampleKey.accountNamespace
                val term = sampleKey.term
                val source = sampleKey.source
                val destination = plan.destination

                val allKeys = plan.changes.map { it.key } + plan.removals.map { it.key }
                require(allKeys.distinct().size == allKeys.size) { "同步变更存在重复键" }
                require(allKeys.all { it.accountNamespace == ns && it.term == term && it.source == source }) {
                    "同步变更跨账号或跨学期"
                }

                val calendarId = if (destination.isAppOwned) {
                    val existing = ownedDestination(ns)
                    check(existing == destination || (existing == null && destination.calendarId == null)) {
                        "日历已变化，请重新预览"
                    }
                    existing?.calendarId ?: run {
                        check(plan.changes.all { it.previous == null } && plan.removals.isEmpty()) {
                            "日历归属无法确认"
                        }
                        requireCurrent(isCurrent)
                        createCalendar(ns, destination.displayName)
                    }
                } else {
                    val id = checkNotNull(destination.calendarId) { "目标日历无效" }
                    val verified = resolveCalendarWritable(id, ns)
                        ?: error("所选目标日历不存在或不可写")
                    check(verified.displayName == destination.displayName && !verified.isAppOwned) {
                        "目标日历已变化，请重新预览"
                    }
                    id
                }

                // 仅在应用专属本地日历使用 CALLER_IS_SYNCADAPTER 硬删；第三方日历走普通 URI 以便其同步适配器传播删除。
                val deleteUri = if (destination.isAppOwned) {
                    Events.CONTENT_URI.buildUpon()
                        .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
                        .appendQueryParameter(Calendars.ACCOUNT_NAME, accountName(ns))
                        .appendQueryParameter(Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
                        .build()
                } else {
                    Events.CONTENT_URI
                }

                // 分批提交（每批最多 50 条变更 ≈ 100 个 op），防止整学期数据量触发 Binder 1 MB 上限。
                val mutations = buildList<TermMutation> {
                    plan.changes.forEach { add(TermMutation.Upsert(it)) }
                    plan.removals.forEach { add(TermMutation.Remove(it)) }
                }
                for (chunk in mutations.chunked(MAX_BATCH_MUTATIONS)) {
                    requireCurrent(isCurrent)
                    val ops = ArrayList<ContentProviderOperation>(chunk.size * 2 + 1)
                    ops += if (destination.isAppOwned) {
                        ContentProviderOperation.newAssertQuery(Calendars.CONTENT_URI)
                            .withSelection(
                                "${Calendars._ID} = ? AND $calendarAccount AND ${Calendars.CALENDAR_DISPLAY_NAME} = ?",
                                calendarArgs(ns, calendarId) + destination.displayName,
                            )
                            .withExpectedCount(1).build()
                    } else {
                        ContentProviderOperation.newAssertQuery(Calendars.CONTENT_URI)
                            .withSelection(
                                "${Calendars._ID} = ? AND ${Calendars.CALENDAR_ACCESS_LEVEL} >= ?",
                                arrayOf(calendarId.toString(), Calendars.CAL_ACCESS_CONTRIBUTOR.toString()),
                            )
                            .withExpectedCount(1).build()
                    }
                    for (mutation in chunk) {
                        when (mutation) {
                            is TermMutation.Upsert -> {
                                val change = mutation.change
                                ops += ContentProviderOperation.newAssertQuery(Events.CONTENT_URI)
                                    .withSelection(ownedEvent, arrayOf(calendarId.toString(), eventMarker(change.key)))
                                    .withExpectedCount(if (change.previous == null) 0 else 1).build()
                                ops += eventOperation(calendarId, change)
                            }
                            is TermMutation.Remove -> {
                                ops += deleteOperation(deleteUri, calendarId, mutation.removal)
                            }
                        }
                    }
                    requireCurrent(isCurrent)
                    resolver.applyBatch(CalendarContract.AUTHORITY, ops)
                }

                // 批量单次查询复核全部写入与清理结果。
                requireCurrent(isCurrent)
                val verified = queryTermEvents(calendarId, ns, term, source)
                for (change in plan.changes) {
                    val found = verified.snapshots[change.key].orEmpty()
                    check(found.size == 1 && found.single().fields == change.fields) {
                        "系统日历结果无法确认，请重新同步"
                    }
                }
                for (removal in plan.removals) {
                    check(verified.snapshots[removal.key].isNullOrEmpty()) {
                        "旧日程清理结果无法确认，请重新同步"
                    }
                }
            }
        }
    }

    private sealed interface TermMutation {
        data class Upsert(val change: CalendarSyncChange) : TermMutation
        data class Remove(val removal: CalendarSyncRemoval) : TermMutation
    }

    private fun eventOperation(calendar: Long, change: CalendarSyncChange): ContentProviderOperation {
        val before = change.previous
        val key = change.key
        val fields = change.fields
        val marker = eventMarker(key)
        val values = ContentValues().apply {
            put(Events.TITLE, fields.title)
            put(Events.DTSTART, fields.startMs)
            put(Events.DTEND, fields.endMs)
            put(Events.EVENT_LOCATION, fields.location)
            put(Events.DESCRIPTION, fields.description)
            put(Events.EVENT_TIMEZONE, "Asia/Shanghai")
        }
        return if (before == null) {
            ContentProviderOperation.newInsert(Events.CONTENT_URI)
                .withValue(Events.CALENDAR_ID, calendar)
                .withValue(Events.UID_2445, marker)
                .withValue(Events.CUSTOM_APP_PACKAGE, context.packageName)
                .withValues(values).build()
        } else {
            val (where, args) = casWhereAndArgs(calendar, marker, before)
            ContentProviderOperation.newUpdate(Events.CONTENT_URI).withSelection(where, args)
                .withValues(values).withExpectedCount(1).build()
        }
    }

    private fun deleteOperation(
        deleteUri: Uri,
        calendar: Long,
        removal: CalendarSyncRemoval,
    ): ContentProviderOperation {
        val (where, args) = casWhereAndArgs(calendar, eventMarker(removal.key), removal.previous)
        return ContentProviderOperation.newDelete(deleteUri).withSelection(where, args)
            .withExpectedCount(1).build()
    }

    private fun casWhereAndArgs(
        calendar: Long,
        marker: String,
        before: CalendarSyncSnapshot,
    ): Pair<String, Array<String>> {
        val where = "${Events._ID} = ? AND $ownedEvent AND ${Events.CUSTOM_APP_PACKAGE} = ? AND " +
            "${Events.TITLE} = ? AND ${Events.DTSTART} = ? AND ${Events.DTEND} = ? AND " +
            "COALESCE(${Events.EVENT_LOCATION}, '') = ? AND COALESCE(${Events.DESCRIPTION}, '') = ? AND " +
            "${Events.ALL_DAY} = 0 AND COALESCE(${Events.RRULE}, '') = '' AND COALESCE(${Events.RDATE}, '') = ''"
        val expected = before.fields
        val args = arrayOf(
            before.eventId.toString(), calendar.toString(), marker, context.packageName,
            expected.title, expected.startMs.toString(), expected.endMs.toString(),
            expected.location, expected.description,
        )
        return where to args
    }

    private suspend fun requireCurrent(isCurrent: () -> Boolean) {
        currentCoroutineContext().ensureActive()
        if (!isCurrent()) throw CancellationException("账号或学期已切换")
        check(granted(Manifest.permission.READ_CALENDAR) && granted(Manifest.permission.WRITE_CALENDAR)) {
            "日历权限未授予"
        }
    }

    private fun ownedCalendar(accountNamespace: String): Long? = ownedDestination(accountNamespace)?.calendarId

    private fun ownedDestination(accountNamespace: String): CalendarSyncDestination? {
        val cursor = checkNotNull(resolver.query(
            Calendars.CONTENT_URI,
            arrayOf(Calendars._ID, Calendars.CALENDAR_DISPLAY_NAME, Calendars.ACCOUNT_NAME),
            calendarAccount,
            calendarArgs(accountNamespace),
            null,
        )) { "无法读取本应用的系统日历" }
        return cursor.use {
            check(it.count <= 1) { "日历归属无法确认" }
            if (it.moveToFirst()) CalendarSyncDestination(it.getString(1), it.getLong(0), it.getString(2).orEmpty(), true)
            else null
        }
    }

    private fun resolveCalendarWritable(calendarId: Long, accountNamespace: String): CalendarSyncDestination? {
        val projection = arrayOf(
            Calendars._ID,
            Calendars.CALENDAR_DISPLAY_NAME,
            Calendars.ACCOUNT_NAME,
            Calendars.ACCOUNT_TYPE,
        )
        val cursor = runCatching {
            resolver.query(
                Calendars.CONTENT_URI, projection,
                "${Calendars._ID} = ? AND ${Calendars.CALENDAR_ACCESS_LEVEL} >= ? AND ${Calendars.DELETED} = 0",
                arrayOf(calendarId.toString(), Calendars.CAL_ACCESS_CONTRIBUTOR.toString()), null,
            )
        }.getOrElse {
            resolver.query(
                Calendars.CONTENT_URI, projection,
                "${Calendars._ID} = ? AND ${Calendars.CALENDAR_ACCESS_LEVEL} >= ?",
                arrayOf(calendarId.toString(), Calendars.CAL_ACCESS_CONTRIBUTOR.toString()), null,
            )
        } ?: return null
        return cursor.use { c ->
            if (!c.moveToFirst()) return@use null
            val accName = c.getString(2).orEmpty()
            val accType = c.getString(3).orEmpty()
            val isAppOwned = accType == CalendarContract.ACCOUNT_TYPE_LOCAL && accName == accountName(accountNamespace)
            CalendarSyncDestination(
                c.getString(1).orEmpty().ifBlank { "未命名日历" }.take(64),
                c.getLong(0),
                accName,
                isAppOwned,
            )
        }
    }

    private fun matchingEvents(calendar: Long, key: CalendarSyncKey): List<CalendarSyncSnapshot> {
        val columns = arrayOf(
            Events._ID, Events.TITLE, Events.EVENT_LOCATION, Events.DESCRIPTION, Events.DTSTART, Events.DTEND,
            Events.CUSTOM_APP_PACKAGE, Events.ALL_DAY, Events.RRULE, Events.RDATE,
        )
        val cursor = checkNotNull(resolver.query(
            Events.CONTENT_URI, columns, ownedEvent, arrayOf(calendar.toString(), eventMarker(key)), null,
        )) { "无法读取本应用的系统日程" }
        return cursor.use {
            buildList {
                while (it.moveToNext()) {
                    check(it.getString(6) == context.packageName && it.getInt(7) == 0 &&
                        it.getString(8).isNullOrEmpty() && it.getString(9).isNullOrEmpty()) {
                        "系统日历事件归属无法确认"
                    }
                    add(CalendarSyncSnapshot(
                        it.getLong(0),
                        CalendarSyncFields(
                            it.getString(1).orEmpty(), it.getString(2).orEmpty(), it.getString(3).orEmpty(),
                            it.getLong(4), it.getLong(5),
                        ),
                    ))
                }
            }
        }
    }

    private fun queryTermEvents(
        calendarId: Long,
        accountNamespace: String,
        term: String,
        source: String,
    ): CalendarSyncTermRead {
        val prefix = "${CalendarSyncKey.MARKER_PREFIX}$source/$accountNamespace/$term/"
        val columns = arrayOf(
            Events._ID, Events.UID_2445, Events.TITLE, Events.EVENT_LOCATION, Events.DESCRIPTION,
            Events.DTSTART, Events.DTEND, Events.CUSTOM_APP_PACKAGE, Events.ALL_DAY, Events.RRULE, Events.RDATE,
        )
        val cursor = checkNotNull(resolver.query(
            Events.CONTENT_URI,
            columns,
            "${Events.CALENDAR_ID} = ? AND ${Events.UID_2445} LIKE ? AND ${Events.DELETED} = 0 AND ${Events.CUSTOM_APP_PACKAGE} = ?",
            arrayOf(calendarId.toString(), "$prefix%", context.packageName),
            null,
        )) { "无法读取本应用的系统日程" }
        val snapshots = linkedMapOf<CalendarSyncKey, MutableList<CalendarSyncSnapshot>>()
        val protectedKeys = linkedSetOf<CalendarSyncKey>()
        cursor.use { c ->
            while (c.moveToNext()) {
                val rawUid = c.getString(1).orEmpty()
                if (!rawUid.endsWith(SystemCalendarRules.OWN_UID_SUFFIX)) continue
                val identifier = rawUid.removeSuffix(SystemCalendarRules.OWN_UID_SUFFIX)
                val key = CalendarSyncKey.parseIdentifier(
                    identifier = identifier,
                    expectedNamespace = accountNamespace,
                    expectedTerm = term,
                    expectedSource = source,
                ) ?: continue
                if (c.getString(7) != context.packageName) continue
                val isComplexEdit = c.getInt(8) != 0 ||
                    !c.getString(9).isNullOrEmpty() ||
                    !c.getString(10).isNullOrEmpty()
                if (isComplexEdit) {
                    protectedKeys += key
                    continue
                }
                val fields = runCatching {
                    CalendarSyncFields(
                        title = c.getString(2).orEmpty(),
                        location = c.getString(3).orEmpty(),
                        description = c.getString(4).orEmpty(),
                        startMs = c.getLong(5),
                        endMs = c.getLong(6),
                    )
                }.getOrNull()
                if (fields == null) {
                    protectedKeys += key
                    continue
                }
                snapshots.getOrPut(key) { mutableListOf() }.add(CalendarSyncSnapshot(c.getLong(0), fields))
            }
        }
        return CalendarSyncTermRead(snapshots, protectedKeys)
    }

    private fun createCalendar(accountNamespace: String, name: String): Long {
        val account = accountName(accountNamespace)
        val uri = Calendars.CONTENT_URI.buildUpon()
            .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
            .appendQueryParameter(Calendars.ACCOUNT_NAME, account)
            .appendQueryParameter(Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
            .build()
        val values = ContentValues().apply {
            put(Calendars.ACCOUNT_NAME, account)
            put(Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
            put(Calendars.NAME, account)
            put(Calendars.CALENDAR_DISPLAY_NAME, name)
            put(Calendars.OWNER_ACCOUNT, account)
            put(Calendars.CALENDAR_TIME_ZONE, "Asia/Shanghai")
            put(Calendars.CALENDAR_ACCESS_LEVEL, Calendars.CAL_ACCESS_OWNER)
            put(Calendars.VISIBLE, 1)
            // 本地日历也需要此标志，系统才会在新日期范围展开 Instances。
            put(Calendars.SYNC_EVENTS, 1)
        }
        val id = resolver.insert(uri, values)?.let(ContentUris::parseId)
        check(id != null && ownedCalendar(accountNamespace) == id) { "无法确认本应用的系统日历" }
        return id
    }

    private fun granted(permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    private fun accountName(accountNamespace: String) = "${context.packageName}.schedule.v2.$accountNamespace"

    private fun calendarArgs(accountNamespace: String, id: Long? = null) =
        listOfNotNull(id?.toString(), accountName(accountNamespace), CalendarContract.ACCOUNT_TYPE_LOCAL, accountName(accountNamespace))
            .toTypedArray()

    private fun eventMarker(key: CalendarSyncKey) = key.identifier + SystemCalendarRules.OWN_UID_SUFFIX

    companion object {
        private val writeAccess = Mutex()
        private const val MAX_BATCH_MUTATIONS = 50
        private const val calendarAccount = "${Calendars.ACCOUNT_NAME} = ? AND ${Calendars.ACCOUNT_TYPE} = ? AND ${Calendars.OWNER_ACCOUNT} = ?"
        private const val ownedEvent = "${Events.CALENDAR_ID} = ? AND ${Events.UID_2445} = ? AND ${Events.DELETED} = 0"
    }
}

/** 后台课表变化后静默执行一次整学期自动同步（仅在已开启开关且已授予权限时执行）。 */
internal object AndroidAutoCalendarSync {
    private const val TAG = "AndroidAutoCalendarSync"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()

    fun requestSync(context: Context) {
        val app = context.applicationContext
        val generation = DemoOptions.generation
        scope.launch {
            if (!mutex.tryLock()) return@launch
            try {
                if (DemoOptions.isActive() || generation != DemoOptions.generation) return@launch
                val accountId = AccountStore().activeAccountId()?.takeIf(String::isNotEmpty) ?: return@launch
                val prefs = CalendarSyncStateStore.readPreferences(accountId)
                if (!prefs.autoSyncEnabled) return@launch
                val writer = headlessAndroidCalendarWriter(app)
                if (!writer.hasAuthorization(readOnly = false)) {
                    CalendarSyncStateStore.updatePreferences(accountId) {
                        it.copy(
                            lastSyncStatus = CalendarSyncRunStatus.NO_PERMISSION,
                            lastSyncError = "日历读写权限未授予，请打开「系统日历」重新授权",
                        )
                    }
                    return@launch
                }
                val cache = DataCache(app, accountId)
                val term = ScheduleCache.readCurrentTerm(cache)?.takeIf { CalendarSyncKey.isValidTermCode(it) }
                    ?: return@launch
                val start = ScheduleCache.readStartDate(cache, term) ?: return@launch
                val courses = ScheduleCache.readOptimizedCourses(cache, term, Long.MAX_VALUE)
                    ?.filter { !it.isUserCreated && !it.isExam && !it.isSystemCalendar }
                    ?.takeIf { it.isNotEmpty() } ?: return@launch
                val totalWeeks = ScheduleCache.totalWeeks(cache, term, courses)
                    .coerceAtLeast(TermWeeks.DEFAULT_TOTAL_WEEKS)
                val isCurrent = {
                    !DemoOptions.isActive() && generation == DemoOptions.generation &&
                        AccountStore().activeAccountId() == accountId &&
                        CalendarSyncStateStore.readPreferences(accountId).autoSyncEnabled
                }
                if (!isCurrent()) return@launch
                val namespace = CalendarSyncIds.ensureNamespace(accountId, isCurrent)
                val destination = writer.resolveDestination(namespace, prefs.targetCalendarId) ?: run {
                    CalendarSyncStateStore.updatePreferences(accountId) {
                        it.copy(
                            lastSyncStatus = CalendarSyncRunStatus.TARGET_MISSING,
                            lastSyncError = "所选目标日历不存在或不可写，请重新选择",
                        )
                    }
                    return@launch
                }
                val desired = CalendarSyncIds.termTimetable(courses, accountId, term, start, totalWeeks, isCurrent)
                val termRead = writer.readTermDetailed(namespace, term, CalendarSyncKey.TIMETABLE, destination)
                val managed = destination.calendarId?.let {
                    CalendarSyncStateStore.readManagedSnapshots(accountId, term, it)
                }.orEmpty()
                val plan = buildTermSyncPlan(destination, desired, termRead.snapshots, managed, termRead.protectedKeys)
                if (!isCurrent()) return@launch
                if (plan.hasMutations) {
                    writer.applyTermPlan(plan, isCurrent)
                    if (!isCurrent()) return@launch
                }
                val finalDest = writer.resolveDestination(namespace, prefs.targetCalendarId) ?: destination
                val finalCalendarId = finalDest.calendarId
                if (finalCalendarId != null) {
                    CalendarSyncStateStore.writeManagedSnapshots(
                        accountId, term, finalCalendarId,
                        updatedManagedSnapshots(managed, desired, plan),
                    )
                }
                val fp = termSyncFingerprint(term, finalCalendarId, desired)
                val summary = if (plan.hasMutations) {
                    buildList {
                        if (plan.insertCount > 0) add("新增 ${plan.insertCount} 条")
                        if (plan.updateCount > 0) add("更新 ${plan.updateCount} 条")
                        if (plan.removeCount > 0) add("清理 ${plan.removeCount} 条")
                        if (plan.protectedCount > 0) add("保留手动修改 ${plan.protectedCount} 条")
                    }.joinToString("，")
                } else {
                    if (plan.protectedCount > 0) "已是最新（保留 ${plan.protectedCount} 条手动修改）"
                    else "已是最新（共 ${desired.size} 节）"
                }
                CalendarSyncStateStore.updatePreferences(accountId) {
                    it.copy(
                        lastSyncTerm = term,
                        lastSyncAtMs = System.currentTimeMillis(),
                        lastSyncTargetName = finalDest.displayName,
                        lastSyncTargetId = finalCalendarId,
                        lastSyncStatus = CalendarSyncRunStatus.SUCCESS,
                        lastSyncSummary = summary,
                        lastSyncError = null,
                        lastSyncedFingerprint = fp,
                    )
                }
                if (plan.hasMutations) SystemCalendar.refreshSurfaces(app)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                Log.w(TAG, "background auto calendar sync failed: ${e.message}")
            } finally {
                mutex.unlock()
            }
        }
    }
}
