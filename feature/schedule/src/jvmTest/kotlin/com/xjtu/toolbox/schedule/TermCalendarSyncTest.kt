package com.xjtu.toolbox.schedule

import com.xjtu.toolbox.platform.keyValueStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

@OptIn(ExperimentalCoroutinesApi::class, ExperimentalUuidApi::class)
class TermCalendarSyncTest {
    private val testDispatcher = StandardTestDispatcher()
    private val term = "2026-2027-1"
    private val start = LocalDate(2026, 9, 7)
    private lateinit var accountId: String

    @BeforeTest fun setUp() {
        Dispatchers.setMain(testDispatcher)
        accountId = "term-sync-" + Uuid.random()
    }

    @AfterTest fun tearDown() {
        CalendarSyncIds.clearAccount(accountId)
        Dispatchers.resetMain()
    }

    private class FakeWriter : SystemCalendarWriter {
        var readGranted = true
        var writeGranted = true
        var nextEventId = 100L
        var nextCalendarId = 10L
        val calendars = linkedMapOf<Long, CalendarSyncDestination>()
        val eventsByCalendar = linkedMapOf<Long, MutableMap<CalendarSyncKey, CalendarSyncSnapshot>>()
        val protectedByCalendar = linkedMapOf<Long, MutableSet<CalendarSyncKey>>()
        var appCalendarId: Long? = null
        var applyCalls = 0

        override fun hasAuthorization(readOnly: Boolean): Boolean =
            if (readOnly) readGranted else readGranted && writeGranted

        override suspend fun authorize(readOnly: Boolean): Boolean =
            if (readOnly) readGranted else readGranted && writeGranted

        override suspend fun read(key: CalendarSyncKey): List<CalendarSyncSnapshot> {
            val id = appCalendarId ?: return emptyList()
            return listOfNotNull(eventsByCalendar[id]?.get(key))
        }

        override suspend fun write(changes: List<CalendarSyncChange>, isCurrent: () -> Boolean) {
            error("use applyTermPlan")
        }

        override suspend fun listWritableCalendars(accountNamespace: String?): List<CalendarSyncDestination> =
            calendars.values.toList()

        override suspend fun resolveDestination(
            accountNamespace: String,
            targetCalendarId: Long?,
        ): CalendarSyncDestination? {
            if (targetCalendarId == null) {
                return appCalendarId?.let { calendars[it] } ?: CalendarSyncDestination(
                    displayName = "岱宗盒子课表",
                    calendarId = null,
                    accountName = "app.schedule.v2.$accountNamespace",
                    isAppOwned = true,
                )
            }
            return calendars[targetCalendarId]
        }

        override suspend fun readTermDetailed(
            accountNamespace: String,
            term: String,
            source: String,
            destination: CalendarSyncDestination,
        ): CalendarSyncTermRead {
            val id = destination.calendarId ?: return CalendarSyncTermRead(emptyMap())
            val map = eventsByCalendar[id].orEmpty()
                .filterKeys { it.accountNamespace == accountNamespace && it.term == term && it.source == source }
                .mapValues { listOf(it.value) }
            val protected = protectedByCalendar[id].orEmpty()
                .filter { it.accountNamespace == accountNamespace && it.term == term && it.source == source }
                .toSet()
            return CalendarSyncTermRead(map, protected)
        }

        override suspend fun applyTermPlan(plan: CalendarSyncBatchPlan, isCurrent: () -> Boolean) {
            assertTrue(isCurrent())
            applyCalls++
            val calId = plan.destination.calendarId ?: run {
                val createdId = nextCalendarId++
                val created = plan.destination.copy(calendarId = createdId)
                calendars[createdId] = created
                if (created.isAppOwned) appCalendarId = createdId
                createdId
            }
            val bucket = eventsByCalendar.getOrPut(calId) { linkedMapOf() }
            plan.changes.forEach { change ->
                val id = change.previous?.eventId ?: nextEventId++
                bucket[change.key] = CalendarSyncSnapshot(id, change.fields)
            }
            plan.removals.forEach { removal ->
                bucket.remove(removal.key)
            }
        }
    }

    private fun makeHost(writer: FakeWriter, courses: List<CourseItem>): Pair<ScheduleHost, ScheduleViewModel> {
        val cache = KeyValueScheduleCacheStore(keyValueStore("schedule_$accountId", retainCorruptCopy = false))
        ScheduleCache.writeCurrentTerm(cache, term)
        ScheduleCache.writeLastTerm(cache, term)
        ScheduleCache.writeStartDate(cache, term, start, weeks = 4)
        ScheduleCache.writeOptimizedCourses(cache, term, courses)
        val host = object : ScheduleHost {
            override val honored = emptySet<ScheduleCapability>()
            override val io = Dispatchers.Unconfined
            override val courseLinks = null
            override val systemCalendarWriter: SystemCalendarWriter = writer
            override fun cache(accountId: String?) = cache
            override val customCourses = KeyValueCustomCourseStore(keyValueStore("custom_$accountId", retainCorruptCopy = false))
            override val login = object : ScheduleLogin {
                override val accountId = this@TermCalendarSyncTest.accountId
                override val studentId = ""
                override val hasCredentials = false
            }
            override val session = object : ScheduleSession {
                override val source = null
                override val isLoggedIn = false
                override suspend fun ensureLogin(userInitiated: Boolean) = error("offline")
                override suspend fun reAuthenticate(userInitiated: Boolean) = error("offline")
                override suspend fun fetchSchedule(source: JwxtScheduleSource, termCode: String, userInitiated: Boolean) =
                    error("offline")
            }
            override val holidays = object : HolidaySource {
                override fun peekCached(cache: ScheduleCacheStore) = emptyMap<LocalDate, String>()
                override suspend fun refresh(cache: ScheduleCacheStore, force: Boolean) = emptyMap<LocalDate, String>()
            }
        }
        return host to ScheduleViewModel(host)
    }

    @Test
    fun firstTimeEnableAutoSyncRequiresPreviewAndPermissionAndIsIdempotent() = runTest(testDispatcher) {
        val writer = FakeWriter()
        val courses = listOf(
            CourseItem("高等数学", location = "中二 1201", teacher = "张老师", weekBits = "1110", dayOfWeek = 1, startSection = 1, endSection = 2, courseCode = "MATH1"),
            CourseItem("线性代数", location = "东二 301", teacher = "李老师", weekBits = "1010", dayOfWeek = 3, startSection = 3, endSection = 4, courseCode = "LA1"),
        )
        val (host, vm) = makeHost(writer, courses)
        val scope = CoroutineScope(SupervisorJob() + testDispatcher)
        try {
            vm.bind()
            advanceUntilIdle()
            var fakeNow = 1_700_000_000_000L
            val sync = ScheduleCalendarSync(host, vm, scope) { fakeNow }

            // 拒绝写入权限时，不得开启自动同步且记录 NO_PERMISSION
            writer.writeGranted = false
            sync.setAutoSyncEnabled(true)
            advanceUntilIdle()
            assertFalse(CalendarSyncStateStore.readPreferences(accountId).autoSyncEnabled)
            assertEquals(CalendarSyncRunStatus.NO_PERMISSION, sync.prefs.lastSyncStatus)

            // 授权后首次开启：先进入预览弹窗，取消则不开启也不写入
            writer.writeGranted = true
            sync.setAutoSyncEnabled(true)
            advanceUntilIdle()
            val review = assertNotNull(sync.termReview)
            assertTrue(review.enableAutoSyncOnConfirm)
            assertEquals(2, review.summary.courseCount)
            assertEquals(5, review.summary.sessionCount)
            assertEquals(1, review.summary.startWeek)
            assertEquals(3, review.summary.endWeek)
            assertEquals(5, review.plan.insertCount)
            assertEquals(0, writer.applyCalls)
            sync.dismiss()
            assertNull(sync.termReview)
            assertFalse(CalendarSyncStateStore.readPreferences(accountId).autoSyncEnabled)

            // 重新预览并确认开启
            sync.setAutoSyncEnabled(true)
            advanceUntilIdle()
            val confirmedReview = assertNotNull(sync.termReview)
            sync.confirmTermSync(confirmedReview)
            advanceUntilIdle()
            assertTrue(sync.prefs.autoSyncEnabled)
            assertEquals(CalendarSyncRunStatus.SUCCESS, sync.prefs.lastSyncStatus)
            assertEquals(1, writer.applyCalls)
            val createdCalId = assertNotNull(writer.appCalendarId)
            assertEquals(5, writer.eventsByCalendar[createdCalId]?.size)

            // 重复自动同步：幂等无新增、无重复写入
            fakeNow += 60_000L
            sync.runAutoSyncIfNeeded()
            advanceUntilIdle()
            assertEquals(1, writer.applyCalls)
            assertEquals(5, writer.eventsByCalendar[createdCalId]?.size)

            // 关闭自动同步
            sync.setAutoSyncEnabled(false)
            assertFalse(sync.prefs.autoSyncEnabled)
            assertFalse(CalendarSyncStateStore.readPreferences(accountId).autoSyncEnabled)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun switchingTargetCalendarAndMissingTargetAreHandledCleanly() = runTest(testDispatcher) {
        val writer = FakeWriter()
        val personalCal = CalendarSyncDestination("个人日历", 77, "me@example.com", isAppOwned = false)
        writer.calendars[77] = personalCal
        val courses = listOf(
            CourseItem("大学物理", location = "中三 2101", weekBits = "1100", dayOfWeek = 2, startSection = 1, endSection = 2, courseCode = "PHY1"),
        )
        val (host, vm) = makeHost(writer, courses)
        val scope = CoroutineScope(SupervisorJob() + testDispatcher)
        try {
            vm.bind()
            advanceUntilIdle()
            val sync = ScheduleCalendarSync(host, vm, scope) { 1_700_000_000_000L }
            sync.loadWritableCalendars()
            advanceUntilIdle()
            assertEquals(listOf(personalCal), sync.writableCalendars)

            sync.selectTargetCalendar(personalCal)
            assertEquals(77L, sync.prefs.targetCalendarId)
            sync.prepareTermTimetable()
            advanceUntilIdle()
            val review = assertNotNull(sync.termReview)
            assertEquals(77L, review.plan.destination.calendarId)
            sync.confirmTermSync(review)
            advanceUntilIdle()
            assertEquals(2, writer.eventsByCalendar[77]?.size)
            assertNull(writer.appCalendarId)

            // 目标日历被用户删除后，预览应报 TARGET_MISSING 而非静默覆盖默认日历
            writer.calendars.remove(77)
            sync.prepareTermTimetable()
            advanceUntilIdle()
            assertNull(sync.termReview)
            assertEquals(CalendarSyncRunStatus.TARGET_MISSING, sync.prefs.lastSyncStatus)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun revokedPermissionDuringAutoSyncRecordsNoPermissionStatus() = runTest(testDispatcher) {
        val writer = FakeWriter()
        val courses = listOf(
            CourseItem("概率论", location = "中二 101", weekBits = "1000", dayOfWeek = 4, startSection = 5, endSection = 6, courseCode = "PROB1"),
        )
        val (host, vm) = makeHost(writer, courses)
        val scope = CoroutineScope(SupervisorJob() + testDispatcher)
        try {
            vm.bind()
            advanceUntilIdle()
            CalendarSyncStateStore.updatePreferences(accountId) { it.copy(autoSyncEnabled = true) }
            writer.writeGranted = false
            val sync = ScheduleCalendarSync(host, vm, scope) { 1_700_000_000_000L }
            sync.runAutoSyncIfNeeded()
            advanceUntilIdle()
            assertEquals(CalendarSyncRunStatus.NO_PERMISSION, sync.prefs.lastSyncStatus)
            assertEquals(0, writer.applyCalls)
        } finally {
            scope.cancel()
        }
    }
}
