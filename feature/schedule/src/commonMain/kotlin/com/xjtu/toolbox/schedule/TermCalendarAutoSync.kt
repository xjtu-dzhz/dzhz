package com.xjtu.toolbox.schedule

import com.xjtu.toolbox.platform.Log
import com.xjtu.toolbox.schedule.l10n.ScheduleStrings
import kotlin.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate

/** 一轮自动同步的结果：同步后的偏好，以及日历里真的改了没有。 */
internal class TermCalendarSynced(val prefs: CalendarSyncPreferences, val mutated: Boolean)

/**
 * 把一个学期的教务课表写进系统日历，日程页和后台都走这里。不弹权限框。
 * 途中账号、学期、设置变了（[isCurrent] 为 false）就停下，返回 null；权限没了、目标日历没了记在偏好里。
 */
internal suspend fun syncTermCalendar(
    writer: SystemCalendarWriter,
    account: String,
    term: String,
    start: LocalDate,
    courses: List<CourseItem>,
    totalWeeks: Int,
    prefs: CalendarSyncPreferences,
    io: CoroutineDispatcher,
    isCurrent: () -> Boolean,
): TermCalendarSynced? {
    val strings = ScheduleStrings.current
    fun failed(status: CalendarSyncRunStatus, error: String) = TermCalendarSynced(
        CalendarSyncStateStore.updatePreferences(account) { it.copy(lastSyncStatus = status, lastSyncError = error) }, mutated = false,
    )
    // 授权状态还没读到，不能当成没权限
    if (!writer.ensureAuthorizationLoaded()) return null
    if (!writer.hasAuthorization(readOnly = false)) return failed(CalendarSyncRunStatus.NO_PERMISSION, strings.calErrPermAutoSyncLost)
    if (!isCurrent()) return null
    val namespace = withContext(io) { CalendarSyncIds.ensureNamespace(account, isCurrent) }
    val destination = writer.resolveTarget(namespace, prefs)
        ?: return failed(CalendarSyncRunStatus.TARGET_MISSING, strings.calErrTargetMissingShort)
    val summary = CalendarSyncIds.summarizeTermTimetable(courses, term, totalWeeks)
    val desired = withContext(io) { CalendarSyncIds.termTimetable(courses, account, term, start, totalWeeks, isCurrent) }
    val termRead = writer.readTermDetailed(namespace, term, CalendarSyncKey.TIMETABLE, destination, prefs.reminderMinutes != null)
    val plan = withContext(io) {
        val reminders = CalendarSyncStateStore.reminderPolicy(account, term, destination.calendarId, prefs)
        val managed = destination.calendarId?.let { CalendarSyncStateStore.readManagedSnapshots(account, term, it) }.orEmpty()
        buildTermSyncPlan(
            destination, desired, termRead.snapshots, managed, termRead.protectedKeys, reminders,
            recurrenceAccountId = account.takeIf { writer.supportsRecurrence },
        )
    }
    if (!isCurrent()) return null
    withContext(io) { CalendarSyncStateStore.prepareSnapshots(account, destination.calendarId, desired, plan) }
    if (plan.hasMutations) {
        writer.applyTermPlan(plan, isCurrent, CalendarSyncStateStore.recorder(account, destination))
        writer.colorNewCalendar(account, destination)
        if (!isCurrent()) return null
    }
    val finalDest = writer.resolveTarget(namespace, prefs) ?: destination
    val fingerprint = termSyncFingerprint(term, finalDest.calendarId, desired)
    val unchanged = !plan.hasMutations && prefs.lastSyncedFingerprint == fingerprint &&
        prefs.lastSyncTerm == term && prefs.lastSyncStatus == CalendarSyncRunStatus.SUCCESS
    // 途中可能改过日历颜色，没变化时也读最新的
    val saved = if (unchanged) CalendarSyncStateStore.readPreferences(account) else CalendarSyncStateStore.updatePreferences(account) {
        it.copy(
            lastSyncTerm = term,
            lastSyncAtMs = Clock.System.now().toEpochMilliseconds(),
            lastSyncTargetName = finalDest.displayName,
            lastSyncTargetId = finalDest.calendarId,
            lastSyncStatus = CalendarSyncRunStatus.SUCCESS,
            lastSyncSummary = if (plan.hasMutations) ScheduleCalendarSync.formatPlanSummary(plan)
                else ScheduleCalendarSync.upToDateSummary(plan, summary.sessionCount),
            lastSyncError = null,
            lastSyncedFingerprint = fingerprint,
        )
    }
    return TermCalendarSynced(saved, plan.hasMutations)
}

/** 改了目标日历、提醒，或关掉了自动同步，正在跑的那一轮就该停下。 */
internal fun CalendarSyncPreferences.stillWanted(account: String): Boolean =
    CalendarSyncStateStore.readPreferences(account).let {
        it.autoSyncEnabled && it.targetCalendarId == targetCalendarId && it.reminderMinutes == reminderMinutes
    }

/** 后台发现课表改了以后更新系统日历：没开自动同步、没权限、课表缓存不全时什么都不做。 */
object TermCalendarAutoSync {
    private const val TAG = "TermCalendarAutoSync"

    /** 只写教务确认过的当前学期。返回日历里真的改了没有。 */
    suspend fun run(
        account: String,
        cache: ScheduleCacheStore,
        writer: SystemCalendarWriter,
        io: CoroutineDispatcher,
        isCurrent: () -> Boolean,
    ): Boolean = try {
        val prefs = CalendarSyncStateStore.readPreferences(account)
        val term = ScheduleCache.readConfirmedCurrentTerm(cache)?.takeIf { CalendarSyncKey.isValidTermCode(it) }
        val start = term?.let { ScheduleCache.readStartDate(cache, it) }
        val courses = term?.let { ScheduleCache.readOptimizedCourses(cache, it, Long.MAX_VALUE) }
            ?.filter { !it.isUserCreated && !it.isExam && !it.isSystemCalendar }.orEmpty()
        if (account.isBlank() || !prefs.autoSyncEnabled || term == null || start == null || courses.isEmpty()) false
        else syncTermCalendar(
            writer, account, term, start, courses,
            ScheduleCache.totalWeeks(cache, term, courses).coerceAtLeast(TermWeeks.DEFAULT_TOTAL_WEEKS), prefs, io,
        ) {
            isCurrent() && ScheduleCache.readConfirmedCurrentTerm(cache) == term && prefs.stillWanted(account)
        }?.mutated == true
    } catch (_: CancellationException) {
        // 换了账号、学期或设置时这一轮自己停下，不能连调用方也带走；真被取消时照常抛出
        currentCoroutineContext().ensureActive()
        false
    } catch (e: Exception) {
        Log.w(TAG, "background calendar sync failed: ${e.message}")
        false
    }
}
