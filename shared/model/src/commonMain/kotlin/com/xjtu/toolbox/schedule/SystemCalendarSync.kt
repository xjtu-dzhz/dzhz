package com.xjtu.toolbox.schedule

import com.xjtu.toolbox.platform.base64UrlEncode
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.platform.synchronizedBlock
import com.xjtu.toolbox.util.AppJson
import com.xjtu.toolbox.util.CampusTimeZone
import kotlinx.datetime.LocalDate
import kotlinx.datetime.atStartOfDayIn
import kotlinx.serialization.Serializable
import kotlin.time.Duration.Companion.minutes
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** 支持整学期教务课表同步、单次自建日程同步、目标日历选择、以及本应用日历改名。 */
interface SystemCalendarWriter {
    /** 仅支持就地改名的平台开放，保留原日历及其所有事件。 */
    val renameCalendar: (suspend (CalendarSyncKey, CalendarSyncDestination, String, () -> Boolean) -> Unit)?
        get() = null
    suspend fun authorize(readOnly: Boolean): Boolean
    /** 非交互式权限检查（供自动同步使用，不得弹权限框）。 */
    fun hasAuthorization(readOnly: Boolean): Boolean = false
    suspend fun read(key: CalendarSyncKey): List<CalendarSyncSnapshot>
    suspend fun preview(key: CalendarSyncKey): CalendarSyncReview =
        CalendarSyncReview(read(key))
    suspend fun write(changes: List<CalendarSyncChange>, isCurrent: () -> Boolean)

    /** 列出设备上当前可写入的系统日历（应排除其他账号的应用专属日历）。 */
    suspend fun listWritableCalendars(accountNamespace: String? = null): List<CalendarSyncDestination> = emptyList()

    /** 解析目标日历；[targetCalendarId] 为空时返回或预备当前账号专属本地日历。不存在或不可写时返回 null。 */
    suspend fun resolveDestination(
        accountNamespace: String,
        targetCalendarId: Long? = null,
    ): CalendarSyncDestination? = null

    /** 批量读取目标日历下指定账号与学期、来源由本应用创建的日程。 */
    suspend fun readTerm(
        accountNamespace: String,
        term: String,
        source: String,
        destination: CalendarSyncDestination,
    ): Map<CalendarSyncKey, List<CalendarSyncSnapshot>> = emptyMap()

    /** 批量读取并同时标记用户改成全天/重复等受保护的应用日程。 */
    suspend fun readTermDetailed(
        accountNamespace: String,
        term: String,
        source: String,
        destination: CalendarSyncDestination,
    ): CalendarSyncTermRead = CalendarSyncTermRead(readTerm(accountNamespace, term, source, destination))

    /** 批量应用整学期变更计划（新增、更新、清理）。 */
    suspend fun applyTermPlan(plan: CalendarSyncBatchPlan, isCurrent: () -> Boolean) {
        if (plan.changes.isNotEmpty()) write(plan.changes, isCurrent)
    }
}

@Serializable
data class CalendarSyncDestination(
    val displayName: String,
    val calendarId: Long? = null,
    val accountName: String = "",
    val isAppOwned: Boolean = true,
) {
    init {
        require(
            displayName.isNotBlank() && displayName.length <= 64 &&
                (calendarId == null || calendarId > 0) &&
                '\u0000' !in displayName && '\u0000' !in accountName,
        )
    }
}

@Serializable
data class CalendarSyncReview(
    val matches: List<CalendarSyncSnapshot>,
    val destination: CalendarSyncDestination? = null,
)

@Serializable
data class CalendarSyncRemoval(
    val key: CalendarSyncKey,
    val previous: CalendarSyncSnapshot,
    val destination: CalendarSyncDestination,
)

@Serializable
data class CalendarSyncTermRead(
    val snapshots: Map<CalendarSyncKey, List<CalendarSyncSnapshot>>,
    val protectedKeys: Set<CalendarSyncKey> = emptySet(),
)

@Serializable
data class CalendarSyncBatchPlan(
    val destination: CalendarSyncDestination,
    val changes: List<CalendarSyncChange>,
    val removals: List<CalendarSyncRemoval>,
    val unchangedCount: Int,
    val protectedCount: Int,
    /** 日历现有内容已与课表完全一致的键，与被保护的键区分开，供 [updatedManagedSnapshots] 刷新快照。 */
    val unchangedUids: Set<String> = emptySet(),
) {
    val insertCount: Int get() = changes.count { it.previous == null }
    val updateCount: Int get() = changes.count { it.previous != null }
    val removeCount: Int get() = removals.size
    val hasMutations: Boolean get() = changes.isNotEmpty() || removals.isNotEmpty()
}

@Serializable
data class TermTimetableSummary(
    val term: String,
    val startWeek: Int,
    val endWeek: Int,
    val totalWeeks: Int,
    val courseCount: Int,
    val sessionCount: Int,
)

@Serializable
enum class CalendarSyncRunStatus {
    IDLE,
    SUCCESS,
    NO_PERMISSION,
    TARGET_MISSING,
    FAILED,
}

@Serializable
data class CalendarSyncPreferences(
    val autoSyncEnabled: Boolean = false,
    val targetCalendarId: Long? = null,
    val targetCalendarName: String? = null,
    val targetCalendarAccount: String? = null,
    val lastSyncTerm: String? = null,
    val lastSyncAtMs: Long? = null,
    val lastSyncTargetName: String? = null,
    val lastSyncTargetId: Long? = null,
    val lastSyncStatus: CalendarSyncRunStatus = CalendarSyncRunStatus.IDLE,
    val lastSyncSummary: String = "",
    val lastSyncError: String? = null,
    val lastSyncedFingerprint: String? = null,
)

fun calendarSyncDisplayName(key: CalendarSyncKey, alias: String?): String {
    val label = alias.orEmpty().filterNot(Char::isISOControl).trim().take(32)
        .dropLastWhile { it in '\uD800'..'\uDBFF' }.trimEnd()
    val suffix = key.accountNamespace.take(8)
    return if (label.isEmpty()) "岱宗盒子课表（$suffix）" else "岱宗盒子课表（$label · $suffix）"
}

fun defaultCalendarDisplayName(accountNamespace: String, singleAccount: Boolean): String {
    if (singleAccount) return "岱宗盒子课表"
    return "岱宗盒子课表（${accountNamespace.take(8)}）"
}

@Serializable
data class CalendarSyncKey(
    val accountNamespace: String,
    val term: String,
    val uid: String,
    val source: String,
) {
    init {
        require(uuid.matches(accountNamespace) && uuid.matches(uid) && termCode.matches(term) &&
            (source == SOURCE || source == TIMETABLE))
    }

    companion object {
        const val SOURCE = "self-created"
        const val TIMETABLE = "timetable"
        const val MARKER_PREFIX = "dzhz/schedule/v2/"
        internal val uuid = Regex("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}")
        internal val termCode = Regex("[0-9]{4}-[0-9]{4}-[0-9]{1,2}")

        fun isValidTermCode(term: String): Boolean = termCode.matches(term)

        /** 从去掉 `@xjtu-toolbox` 后缀的 UID 标识严格解析；不符合格式或命名空间/学期/来源则返回 null。 */
        fun parseIdentifier(
            identifier: String,
            expectedNamespace: String? = null,
            expectedTerm: String? = null,
            expectedSource: String? = null,
        ): CalendarSyncKey? {
            if (!identifier.startsWith(MARKER_PREFIX)) return null
            val parts = identifier.removePrefix(MARKER_PREFIX).split('/')
            if (parts.size != 4) return null
            val (source, namespace, term, uid) = parts
            if (expectedSource != null && source != expectedSource) return null
            if (expectedNamespace != null && namespace != expectedNamespace) return null
            if (expectedTerm != null && term != expectedTerm) return null
            return runCatching { CalendarSyncKey(namespace, term, uid, source) }.getOrNull()
        }
    }

    val identifier: String get() = "$MARKER_PREFIX$source/$accountNamespace/$term/$uid"
}

@Serializable
data class CalendarSyncFields(
    val title: String,
    val location: String,
    val description: String,
    val startMs: Long,
    val endMs: Long,
) {
    init {
        require(title.isNotBlank() && title.length <= 5000 && location.length <= 5000 &&
            description.length <= 5000 && startMs < endMs &&
            listOf(title, location, description).none { '\u0000' in it })
    }
}

/** Each host returns these fields only after checking the exact account, source, term and UID marker. */
@Serializable
data class CalendarSyncSnapshot(val eventId: Long, val fields: CalendarSyncFields) {
    init { require(eventId > 0) }
}

@Serializable
data class CalendarSyncChange(
    val key: CalendarSyncKey,
    val fields: CalendarSyncFields,
    val previous: CalendarSyncSnapshot? = null,
    val destination: CalendarSyncDestination? = null,
)

data class CalendarSyncOccurrence(val course: CustomCourse, val week: Int, val fields: CalendarSyncFields)

/** 同步状态与上次写入快照（用于识别用户在系统日历里手动改过的日程，避免覆盖或误删）。 */
object CalendarSyncStateStore {
    private val lock = Any()
    private const val KEY_PREFS = "prefs"

    private fun store(accountId: String) = keyValueStore(
        "calendar_sync_state_" + base64UrlEncode(accountId.encodeToByteArray()),
        retainCorruptCopy = false,
    )

    private fun snapshotKey(term: String, calendarId: Long) = "snapshots:$term:$calendarId"

    fun readPreferences(accountId: String): CalendarSyncPreferences {
        if (accountId.isEmpty()) return CalendarSyncPreferences()
        return synchronizedBlock(lock) {
            val raw = store(accountId).getString(KEY_PREFS) ?: return@synchronizedBlock CalendarSyncPreferences()
            runCatching { AppJson.decodeFromString<CalendarSyncPreferences>(raw) }
                .getOrElse { CalendarSyncPreferences() }
        }
    }

    fun updatePreferences(
        accountId: String,
        transform: (CalendarSyncPreferences) -> CalendarSyncPreferences,
    ): CalendarSyncPreferences {
        require(accountId.isNotEmpty())
        return synchronizedBlock(lock) {
            val kv = store(accountId)
            val current = kv.getString(KEY_PREFS)
                ?.let { raw -> runCatching { AppJson.decodeFromString<CalendarSyncPreferences>(raw) }.getOrNull() }
                ?: CalendarSyncPreferences()
            val updated = transform(current)
            kv.putStringDurably(KEY_PREFS, AppJson.encodeToString(CalendarSyncPreferences.serializer(), updated))
            updated
        }
    }

    fun readManagedSnapshots(accountId: String, term: String, calendarId: Long): Map<String, CalendarSyncFields> {
        if (accountId.isEmpty() || calendarId <= 0) return emptyMap()
        return synchronizedBlock(lock) {
            val raw = store(accountId).getString(snapshotKey(term, calendarId)) ?: return@synchronizedBlock emptyMap()
            runCatching { AppJson.decodeFromString<Map<String, CalendarSyncFields>>(raw) }
                .getOrElse { emptyMap() }
        }
    }

    fun writeManagedSnapshots(
        accountId: String,
        term: String,
        calendarId: Long,
        snapshots: Map<String, CalendarSyncFields>,
    ) {
        require(accountId.isNotEmpty() && CalendarSyncKey.termCode.matches(term) && calendarId > 0)
        synchronizedBlock(lock) {
            store(accountId).putStringDurably(snapshotKey(term, calendarId), AppJson.encodeToString(snapshots))
        }
    }

    fun clearAccount(accountId: String) {
        require(accountId.isNotEmpty())
        synchronizedBlock(lock) { store(accountId).clear() }
    }
}

/** The per-course key includes creation time because the key-value course store can reuse a deleted row ID. */
@OptIn(ExperimentalUuidApi::class)
object CalendarSyncIds {
    private val lock = Any()
    private const val NAMESPACE = "namespace"
    private fun termSlotsKey(term: String) = "term_slots:$term"

    private fun store(accountId: String) = keyValueStore(
        "calendar_sync_" + base64UrlEncode(accountId.encodeToByteArray()), retainCorruptCopy = false,
    )

    fun hasStoredIdentity(accountId: String): Boolean =
        accountId.isNotEmpty() && synchronizedBlock(lock) { store(accountId).contains(NAMESPACE) }

    fun knownNamespace(accountId: String): String? =
        accountId.takeIf(String::isNotEmpty)?.let { store(it).getString(NAMESPACE) }
            ?.takeIf(CalendarSyncKey.uuid::matches)

    fun ensureNamespace(accountId: String, isCurrent: () -> Boolean): String =
        synchronizedBlock(lock) {
            require(accountId.isNotEmpty() && isCurrent())
            val kv = store(accountId)
            val existing = kv.getString(NAMESPACE)
            if (existing != null) {
                check(CalendarSyncKey.uuid.matches(existing)) { "日历归属记录无法读取" }
                return@synchronizedBlock existing
            }
            check(isCurrent())
            Uuid.random().toString().also { kv.putStringDurably(NAMESPACE, it) }
        }

    fun clearAccount(accountId: String) {
        require(accountId.isNotEmpty())
        synchronizedBlock(lock) {
            store(accountId).clear()
            CalendarSyncStateStore.clearAccount(accountId)
        }
    }

    fun keyFor(occurrence: CalendarSyncOccurrence, isCurrent: () -> Boolean): CalendarSyncKey {
        val course = occurrence.course
        require(course.id > 0 && course.createdAt > 0)
        return keyFor(course.accountId, course.termCode, CalendarSyncKey.SOURCE,
            "event:${course.termCode}:${course.id}:${course.createdAt}:${occurrence.week}", isCurrent)
    }

    /** 用课号、周、星期、起始节次区分同一门课的多次授课。教室、教师和结束节次可原地更新。
     * 教务未提供课号时退到课程名。调到新时段时保留旧事件，避免覆盖其他课次。 */
    fun timetable(
        courses: List<CourseItem>, accountId: String, term: String, startOfTerm: LocalDate,
        week: Int, isCurrent: () -> Boolean,
    ): Map<CalendarSyncKey, CalendarSyncFields> {
        require(week in 1..53)
        val entries = timetableSlotsForWeek(courses, term, startOfTerm, week)
        check(entries.distinctBy { it.first }.size == entries.size) { "本周有课次无法区分，请核对课表" }
        return persistSlots(accountId, term, CalendarSyncKey.TIMETABLE, entries, isCurrent)
    }

    /** 计算整学期课表的预览摘要（不创建或写入任何 UUID）。 */
    fun summarizeTermTimetable(
        courses: List<CourseItem>,
        term: String,
        totalWeeks: Int,
    ): TermTimetableSummary {
        val upperWeek = totalWeeks.coerceIn(1, 53)
        val teaching = courses.filter { !it.isUserCreated && !it.isExam && !it.isSystemCalendar }
        var minWeek = Int.MAX_VALUE
        var maxWeek = 0
        val courseKeys = mutableSetOf<String>()
        var sessionCount = 0
        for (week in 1..upperWeek) {
            val weekCourses = teaching.filter { it.isInWeek(week) }.distinct()
            if (weekCourses.isEmpty()) continue
            if (week < minWeek) minWeek = week
            if (week > maxWeek) maxWeek = week
            weekCourses.forEach { course ->
                val title = course.courseName.trim()
                if (title.isEmpty()) return@forEach
                val id = course.courseCode.trim().ifBlank { title }
                courseKeys += id
                sessionCount++
            }
        }
        return if (sessionCount == 0) {
            TermTimetableSummary(term, 0, 0, upperWeek, 0, 0)
        } else {
            TermTimetableSummary(term, minWeek, maxWeek, upperWeek, courseKeys.size, sessionCount)
        }
    }

    /**
     * 展开整学期所有教学周的课表并分配稳定的 [CalendarSyncKey]。
     * 优先复用旧版单周同步写下的独立键，避免整学期同步时产生重复日程；
     * 新分配的槽位映射合并进 `"term_slots:$term"`，一次持久化提交完成。
     */
    fun termTimetable(
        courses: List<CourseItem>,
        accountId: String,
        term: String,
        startOfTerm: LocalDate,
        totalWeeks: Int,
        isCurrent: () -> Boolean,
    ): Map<CalendarSyncKey, CalendarSyncFields> {
        val upperWeek = totalWeeks.coerceIn(1, 53)
        val entries = buildList {
            for (week in 1..upperWeek) {
                val weekEntries = timetableSlotsForWeek(courses, term, startOfTerm, week)
                check(weekEntries.distinctBy { it.first }.size == weekEntries.size) {
                    "第 $week 周有课次无法区分，请核对课表"
                }
                addAll(weekEntries)
            }
        }.sortedBy { it.second.startMs }
        check(entries.distinctBy { it.first }.size == entries.size) { "本学期有课次无法区分，请核对课表" }
        return persistSlots(accountId, term, CalendarSyncKey.TIMETABLE, entries, isCurrent)
    }

    private fun timetableSlotsForWeek(
        courses: List<CourseItem>,
        term: String,
        startOfTerm: LocalDate,
        week: Int,
    ): List<Pair<String, CalendarSyncFields>> = courses.filter { it.isTeachingIn(week) }.distinct().map { course ->
        require(course.dayOfWeek in 1..7 && course.startSection <= course.endSection)
        val date = TermWeeks.dateOf(startOfTerm, week, course.dayOfWeek)
        val summer = XjtuTime.isSummerTime(date.month.ordinal + 1)
        require(XjtuTime.getClassTime(course.startSection, summer) != null &&
            XjtuTime.getClassTime(course.endSection, summer) != null)
        val day = date.atStartOfDayIn(CampusTimeZone)
        val (start, end) = course.clockMinutes(summer)
        val fields = CalendarSyncFields(
            course.courseName.trim(), course.location.trim(), course.teacher.trim(),
            (day + start.minutes).toEpochMilliseconds(), (day + end.minutes).toEpochMilliseconds(),
        )
        val code = course.courseCode.trim().let { if (it.isBlank()) "name:${fields.title}" else "code:$it" }
        val slot = "class:$term:$week:${course.dayOfWeek}:${course.startSection}:" +
            base64UrlEncode(code.encodeToByteArray())
        slot to fields
    }.sortedBy { it.second.startMs }

    private fun persistSlots(
        accountId: String,
        term: String,
        source: String,
        entries: List<Pair<String, CalendarSyncFields>>,
        isCurrent: () -> Boolean,
    ): Map<CalendarSyncKey, CalendarSyncFields> = synchronizedBlock(lock) {
        require(accountId.isNotEmpty() && CalendarSyncKey.termCode.matches(term) && isCurrent())
        if (entries.isEmpty()) return@synchronizedBlock emptyMap()
        val kv = store(accountId)
        val ns = kv.getString(NAMESPACE)?.also {
            check(CalendarSyncKey.uuid.matches(it)) { "日历归属记录无法读取" }
        } ?: run {
            check(isCurrent())
            Uuid.random().toString().also { kv.putStringDurably(NAMESPACE, it) }
        }
        val batchKey = termSlotsKey(term)
        val savedBatch = kv.getString(batchKey)
            ?.let { raw -> runCatching { AppJson.decodeFromString<Map<String, String>>(raw) }.getOrNull() }
            .orEmpty()
            .toMutableMap()
        var batchDirty = false
        val result = entries.associate { (slot, fields) ->
            // 优先兼容旧版逐条存储的 UUID，再查本学期批量表，都没有才生成新 UUID
            val uid = kv.getString(slot)?.also {
                check(CalendarSyncKey.uuid.matches(it)) { "日历归属记录无法读取" }
            } ?: savedBatch[slot]?.also {
                check(CalendarSyncKey.uuid.matches(it)) { "日历归属记录无法读取" }
            } ?: run {
                check(isCurrent())
                Uuid.random().toString().also {
                    savedBatch[slot] = it
                    batchDirty = true
                }
            }
            CalendarSyncKey(ns, term, uid, source) to fields
        }
        if (batchDirty) {
            check(isCurrent())
            kv.putStringDurably(batchKey, AppJson.encodeToString(savedBatch))
        }
        check(result.size == entries.size) { "日历归属记录重复" }
        result
    }

    private fun keyFor(
        accountId: String, term: String, source: String, event: String, isCurrent: () -> Boolean,
    ): CalendarSyncKey =
        synchronizedBlock(lock) {
            require(accountId.isNotEmpty() && CalendarSyncKey.termCode.matches(term) && isCurrent())
            val store = store(accountId)
            fun savedId(key: String): String {
                val existing = store.getString(key)
                if (existing != null) {
                    check(CalendarSyncKey.uuid.matches(existing)) { "日历归属记录无法读取" }
                    return existing
                }
                check(isCurrent())
                return Uuid.random().toString().also { store.putStringDurably(key, it) }
            }
            CalendarSyncKey(savedId(NAMESPACE), term, savedId(event), source)
        }
}

fun CourseItem.isTeachingIn(week: Int) =
    !isUserCreated && !isExam && !isSystemCalendar && isInWeek(week)

fun calendarSyncOccurrence(
    course: CustomCourse,
    accountId: String,
    term: String,
    startOfTerm: LocalDate,
    week: Int,
): CalendarSyncOccurrence? {
    if (accountId.isEmpty() || course.accountId != accountId || course.termCode != term ||
        !CalendarSyncKey.termCode.matches(term) || course.id <= 0 || course.createdAt <= 0 ||
        course.dayOfWeek !in 1..7 || week !in 1..53 || course.weekBits.getOrNull(week - 1) != '1') return null

    val date = TermWeeks.dateOf(startOfTerm, week, course.dayOfWeek)
    val dayStart = date.atStartOfDayIn(CampusTimeZone)
    val (start, end) = course.toCourseItem().clockMinutes(XjtuTime.isSummerTime(date.month.ordinal + 1))
    val fields = runCatching {
        CalendarSyncFields(
            course.courseName.trim(), course.location.trim(), decodeAgendaNote(course.note),
            (dayStart + start.minutes).toEpochMilliseconds(), (dayStart + end.minutes).toEpochMilliseconds(),
        )
    }.getOrNull() ?: return null
    return CalendarSyncOccurrence(course, week, fields)
}

/** 单次预览变更判定：仅支持新增或更新唯一匹配的本应用日程。 */
fun calendarSyncChange(
    key: CalendarSyncKey,
    fields: CalendarSyncFields,
    matches: List<CalendarSyncSnapshot>,
): CalendarSyncChange? {
    check(matches.size <= 1) { "系统日历中有重复记录，无法确认归属" }
    val previous = matches.singleOrNull()
    return if (previous?.fields == fields) null else CalendarSyncChange(key, fields, previous)
}

/** 生成可复现的整学期同步指纹（纯 Kotlin 64 位 FNV-1a，跨端一致）。 */
fun termSyncFingerprint(
    term: String,
    targetCalendarId: Long?,
    entries: Map<CalendarSyncKey, CalendarSyncFields>,
): String {
    var hash = -3750763034362895579L // 0xcbf29ce484222325
    val prime = 1099511628211L
    fun feed(text: String) {
        for (ch in text) {
            hash = hash xor ch.code.toLong()
            hash *= prime
        }
        hash = hash xor 0x1fL
        hash *= prime
    }
    feed(term)
    feed(targetCalendarId?.toString() ?: "app-owned")
    entries.entries.sortedBy { it.key.uid }.forEach { (key, fields) ->
        feed(key.uid)
        feed(fields.title)
        feed(fields.location)
        feed(fields.description)
        feed(fields.startMs.toString())
        feed(fields.endMs.toString())
    }
    return hash.toULong().toString(16).padStart(16, '0')
}

/**
 * 整学期同步差量规划：
 * - 新增本地有、日历无的课次；
 * - 仅更新内容与上次写入快照一致的未改写应用日程；
 * - 仅清理本地已消失且未被用户手动改写的应用日程；
 * - 若日历中某应用日程与上次写入快照不一致，或在 [protectedKeys] 中，则视为用户手动修改，跳过更新和删除。
 */
fun buildTermSyncPlan(
    destination: CalendarSyncDestination,
    desired: Map<CalendarSyncKey, CalendarSyncFields>,
    existing: Map<CalendarSyncKey, List<CalendarSyncSnapshot>>,
    managedSnapshots: Map<String, CalendarSyncFields>,
    protectedKeys: Set<CalendarSyncKey> = emptySet(),
): CalendarSyncBatchPlan {
    val changes = mutableListOf<CalendarSyncChange>()
    val removals = mutableListOf<CalendarSyncRemoval>()
    val unchangedUids = mutableSetOf<String>()
    var protectedCount = 0

    for ((key, fields) in desired.entries.sortedBy { it.value.startMs }) {
        if (key in protectedKeys) {
            protectedCount++
            continue
        }
        val matches = existing[key].orEmpty()
        check(matches.size <= 1) { "系统日历中有重复记录，无法确认归属" }
        val previous = matches.singleOrNull()
        when {
            previous == null -> changes += CalendarSyncChange(key, fields, previous = null, destination = destination)
            previous.fields == fields -> unchangedUids += key.uid
            managedSnapshots[key.uid] != null && previous.fields != managedSnapshots[key.uid] -> protectedCount++
            else -> changes += CalendarSyncChange(key, fields, previous = previous, destination = destination)
        }
    }

    for ((key, matches) in existing.entries.sortedBy { it.key.uid }) {
        if (key in desired) continue
        if (key in protectedKeys) {
            protectedCount++
            continue
        }
        check(matches.size <= 1) { "系统日历中有重复记录，无法确认归属" }
        val previous = matches.singleOrNull() ?: continue
        if (managedSnapshots[key.uid] != null && previous.fields != managedSnapshots[key.uid]) {
            protectedCount++
        } else {
            removals += CalendarSyncRemoval(key, previous, destination)
        }
    }

    return CalendarSyncBatchPlan(
        destination = destination,
        changes = changes,
        removals = removals,
        unchangedCount = unchangedUids.size,
        protectedCount = protectedCount,
        unchangedUids = unchangedUids,
    )
}

/**
 * 同步成功应用后，计算新的「上次由本应用写入」快照表（保留被保护的旧快照以便后续继续识别）。
 * 内容已一致的键也刷新：上次可能写进了日历却没来得及存快照，不补上，下次调课会被误认成用户手改。
 */
fun updatedManagedSnapshots(
    previous: Map<String, CalendarSyncFields>,
    desired: Map<CalendarSyncKey, CalendarSyncFields>,
    plan: CalendarSyncBatchPlan,
): Map<String, CalendarSyncFields> {
    val result = previous.toMutableMap()
    val syncedUids = plan.changes.mapTo(mutableSetOf()) { it.key.uid } + plan.unchangedUids
    val removedUids = plan.removals.map { it.key.uid }.toSet()
    removedUids.forEach { result.remove(it) }
    desired.forEach { (key, fields) ->
        if (key.uid in syncedUids || key.uid !in previous) result[key.uid] = fields
    }
    return result
}
