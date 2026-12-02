package com.xjtu.toolbox.sports

import android.app.Application
import android.os.Looper
import com.xjtu.toolbox.fitness.*
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
class CampusSportsViewModelTest {
    private fun until(check: () -> Boolean) {
        repeat(500) {
            shadowOf(Looper.getMainLooper()).idle()
            if (check()) return
            Thread.sleep(5)
        }
        assertTrue("异步操作没有完成", check())
    }

    @Test fun switchingSectionsUsesCacheAndRefreshKeepsVisibleData() {
        val source = FakeSource()
        val vm = CampusSportsViewModel(source)
        val target = SportsDestination.Courses()
        vm.open(target)
        until { vm.state.data != null }
        val first = vm.state.data
        vm.open(SportsDestination.Run())
        until { !vm.state.loading }
        vm.back { fail("不应退出") }
        assertEquals(first, vm.state.data)
        assertEquals(1, source.courseLoads)
        source.courseWait = CompletableDeferred()
        vm.load(refresh = true)
        until { vm.state.loading }
        assertEquals(first, vm.state.data)
        source.courseWait!!.complete(Unit)
        until { !vm.state.loading }
        assertEquals(2, source.courseLoads)
    }

    @Test fun directoryEntriesAlwaysStartAtTheFirstTabAndReuseLoadedData() {
        val source = FakeSource()
        val vm = CampusSportsViewModel(source)
        vm.enter(SportsDestination.Courses(list = SportsCourseList.FAVORITES))
        assertEquals(SportsDestination.Courses(), vm.destination)
        until { vm.state.data != null }
        vm.open(SportsDestination.Courses("term", SportsCourseList.FAVORITES), replace = true)
        until { !vm.state.loading }
        vm.open(SportsDestination.Course("course", "term"))
        until { !vm.state.loading }
        vm.back { fail("详情应返回原标签") }
        assertEquals(SportsCourseList.FAVORITES, (vm.destination as SportsDestination.Courses).list)
        vm.back {}
        val firstVisit = vm.moduleVisit
        vm.enter(SportsDestination.Courses(list = SportsCourseList.AVAILABLE))
        assertEquals(SportsDestination.Courses(), vm.destination)
        assertEquals(firstVisit + 1, vm.moduleVisit)
        assertNotNull(vm.state.data)
        assertEquals(2, source.courseLoads)
        vm.back {}
        vm.enter(SportsDestination.Run(records = true))
        assertEquals(SportsDestination.Run(), vm.destination)
        until { !vm.state.loading }
    }

    @Test fun runTabsShareOneSnapshotAndRefreshAndPagingUpdateBothTabs() {
        val source = FakeSource()
        val vm = CampusSportsViewModel(source)
        vm.open(SportsDestination.Run())
        until { vm.state.data != null }
        val first = vm.state.data
        vm.open(SportsDestination.Run("term", records = true), replace = true)
        assertSame(first, vm.state.data)
        assertFalse(vm.state.loading)
        assertEquals(1, source.runLoads)
        assertEquals(1, source.recordLoads)
        vm.moreRecords()
        until { !vm.state.loading }
        vm.open(SportsDestination.Run("term"), replace = true)
        assertEquals(2, (vm.state.data as SportsPage.Run).records?.page)
        assertEquals(1, source.runLoads)
        vm.load(refresh = true)
        until { !vm.state.loading }
        vm.open(SportsDestination.Run("term", records = true), replace = true)
        assertEquals(2, source.runLoads)
        assertEquals(3, source.recordLoads)
        assertEquals(1, (vm.state.data as SportsPage.Run).records?.page)
        vm.open(SportsDestination.Run("past", records = true), replace = true)
        until { !vm.state.loading }
        assertEquals("past", (vm.state.data as SportsPage.Run).term)
        assertEquals(3, source.runLoads)
    }

    @Test fun failedRefreshKeepsCacheAndReportsFailure() {
        val source = FakeSource()
        val vm = CampusSportsViewModel(source)
        vm.open(SportsDestination.Courses())
        until { vm.state.data != null }
        val first = vm.state.data
        source.failRead = true
        vm.load(refresh = true)
        until { !vm.state.loading }
        assertEquals(first, vm.state.data)
        assertNotNull(vm.state.error)
    }

    @Test fun readStartedBeforeWriteCannotRepopulateStaleCache() {
        val source = FakeSource()
        val vm = CampusSportsViewModel(source)
        source.courseWait = CompletableDeferred()
        vm.open(SportsDestination.Courses())
        until { vm.state.loading && source.courseLoads == 1 }
        vm.open(SportsDestination.Course("course", "term"))
        until { vm.state.data is SportsPage.Course }
        vm.confirmCourse(source.detail, SportsCourseAction.FAVORITE)
        vm.submit()
        until { !vm.busy && vm.state.data is SportsPage.Course }
        source.courseWait!!.complete(Unit)
        shadowOf(Looper.getMainLooper()).idle()
        vm.back { fail("不应退出") }
        // The in-flight pre-write response is discarded, so going back loads again.
        until { vm.state.data != null }
        assertEquals(2, source.courseLoads)
    }

    @Test fun confirmationAndRepeatedClicksDoNotWriteUntilExplicitSubmit() {
        val source = FakeSource()
        val vm = CampusSportsViewModel(source)
        vm.open(SportsDestination.Course("course", "term"))
        until { vm.state.data != null }
        vm.confirmCourse(source.detail, SportsCourseAction.ENROLLMENT)
        assertEquals(0, source.writes)
        source.writeWait = CompletableDeferred()
        vm.submit("口令")
        vm.submit("口令")
        vm.dismissConfirmation()
        until { source.writes == 1 }
        assertTrue(vm.busy)
        assertNotNull(vm.confirmation)
        source.writeWait!!.complete(Unit)
        until { !vm.busy }
        assertEquals(1, source.writes)
        assertNull(vm.confirmation)
    }

    @Test fun uncertainWriteBlocksAnotherWriteUntilAffectedDetailRefresh() {
        val source = FakeSource()
        val vm = CampusSportsViewModel(source)
        val target = SportsDestination.Course("course", "term")
        vm.open(target)
        until { vm.state.data != null }
        source.failWrite = true
        vm.confirmCourse(source.detail, SportsCourseAction.ENROLLMENT)
        vm.submit()
        until { !vm.busy && vm.writeUncertain }
        vm.confirmCourse(source.detail, SportsCourseAction.ENROLLMENT)
        vm.submit()
        assertEquals(1, source.writes)
        vm.open(SportsDestination.RunRules)
        until { vm.state.data != null }
        vm.load(refresh = true)
        until { !vm.state.loading }
        assertTrue(vm.writeUncertain)
        vm.back {}
        vm.load(refresh = true)
        until { !vm.state.loading }
        assertFalse(vm.writeUncertain)
        assertNull(vm.confirmation)
    }

    @Test fun repeatedRecordPagesStopPaginationWithoutDuplicatingRows() {
        val source = FakeSource()
        val vm = CampusSportsViewModel(source)
        vm.open(SportsDestination.Run(records = true))
        until { vm.state.data is SportsPage.Run }
        vm.moreRecords()
        until { !vm.state.loading }
        val records = (vm.state.data as SportsPage.Run).records!!
        assertEquals(1, records.items.size)
        assertFalse(records.hasMore)
        assertEquals(2, records.page)
        assertNotNull((vm.state.data as SportsPage.Run).recordsError)
    }

    @Test fun recordFailurePreservesScoreAndReportsSeparateError() {
        val source = FakeSource()
        source.failRecords = true
        val vm = CampusSportsViewModel(source)
        vm.open(SportsDestination.Run())
        until { !vm.state.loading && vm.state.data is SportsPage.Run }
        val page = vm.state.data as SportsPage.Run
        assertNotNull(page.score)
        assertNull(page.records)
        assertNotNull(page.recordsError)
        assertNull(vm.state.error)
    }

    @Test fun scoreFailureDoesNotPreventReadingTheRecordsTab() {
        val fake = FakeSource()
        val source = object : CampusSportsSource by fake {
            override suspend fun runScore(termId: String): SportsInformation = error("成绩暂不可用")
        }
        val vm = CampusSportsViewModel(source)
        vm.open(SportsDestination.Run())
        until { !vm.state.loading }
        val page = vm.state.data as SportsPage.Run
        assertNull(page.score)
        assertNotNull(page.scoreError)
        assertNotNull(page.records)
        assertNull(page.recordsError)
        vm.open(SportsDestination.Run("term", records = true), replace = true)
        assertSame(page, vm.state.data)
        assertEquals(1, fake.recordLoads)
    }

    @Test fun failedScoreRefreshPreservesTheWholeSnapshotUntilRecovery() {
        var failScore = false
        val fake = FakeSource()
        val source = object : CampusSportsSource by fake {
            override suspend fun runScore(termId: String): SportsInformation {
                if (failScore) error("成绩暂不可用")
                return SportsInformation("乐跑成绩", emptyList(), SportsRunCounts(1, 0))
            }
        }
        val vm = CampusSportsViewModel(source)
        vm.open(SportsDestination.Run())
        until { !vm.state.loading }
        val first = vm.state.data as SportsPage.Run
        failScore = true
        vm.load(refresh = true)
        until { !vm.state.loading }
        val stale = vm.state.data as SportsPage.Run
        assertSame(first.score, stale.score)
        assertSame(first.records, stale.records)
        assertNotNull(stale.scoreError)
        assertNull(vm.notice)
        failScore = false
        vm.open(SportsDestination.Run("term", records = true), replace = true)
        vm.load(refresh = true)
        until { !vm.state.loading }
        assertNull((vm.state.data as SportsPage.Run).scoreError)
        assertEquals("已刷新学校数据", vm.notice)
    }

    @Test fun partialRecordsRemainVisibleWhenTheNextRefreshAlsoFails() {
        var failScore = true
        val fake = FakeSource()
        val source = object : CampusSportsSource by fake {
            override suspend fun runScore(termId: String): SportsInformation {
                if (failScore) error("成绩暂不可用")
                return SportsInformation("乐跑成绩", emptyList())
            }
        }
        val vm = CampusSportsViewModel(source)
        vm.open(SportsDestination.Run())
        until { !vm.state.loading }
        val first = vm.state.data as SportsPage.Run
        failScore = false
        fake.failRecords = true
        vm.load(refresh = true)
        until { !vm.state.loading }
        val stale = vm.state.data as SportsPage.Run
        assertSame(first.records, stale.records)
        assertNotNull(stale.scoreError)
        assertNotNull(stale.recordsError)
    }

    @Test fun failedRecordRefreshKeepsTheSameTermSnapshotAndCanRecoverFromEitherTab() {
        val fake = FakeSource()
        var scoreCount = 1
        val source = object : CampusSportsSource by fake {
            override suspend fun runScore(termId: String) =
                SportsInformation("乐跑成绩", emptyList(), SportsRunCounts(scoreCount, 0))
        }
        val vm = CampusSportsViewModel(source)
        vm.open(SportsDestination.Courses())
        until { !vm.state.loading && vm.state.data is SportsPage.Courses }
        val courses = vm.state.data
        vm.open(SportsDestination.Run())
        until { !vm.state.loading && vm.state.data is SportsPage.Run }
        val first = vm.state.data as SportsPage.Run
        fake.failRecords = true
        scoreCount = 2
        vm.load(refresh = true)
        until { !vm.state.loading }
        val failed = vm.state.data as SportsPage.Run
        assertSame(first.records, failed.records)
        assertSame(first.score, failed.score)
        assertNotNull(failed.recordsError)
        assertNull(vm.notice)
        assertSame(courses, vm.stateFor(SportsDestination.Courses()).data)
        vm.open(SportsDestination.Run("term", records = true), replace = true)
        assertSame(failed, vm.state.data)
        fake.failRecords = false
        vm.load(refresh = true)
        until { !vm.state.loading }
        val recovered = vm.state.data as SportsPage.Run
        assertEquals(2, recovered.score?.runCounts?.normal)
        assertNull(recovered.recordsError)
        vm.open(SportsDestination.Run("term"), replace = true)
        assertSame(recovered, vm.state.data)
    }

    @Test fun failedRecordLoadForAnotherTermDoesNotReuseThePreviousTermSnapshot() {
        val source = FakeSource()
        val vm = CampusSportsViewModel(source)
        vm.open(SportsDestination.Run())
        until { !vm.state.loading && vm.state.data is SportsPage.Run }
        source.failRecords = true
        vm.open(SportsDestination.Run("past"), replace = true)
        until { !vm.state.loading }
        val page = vm.state.data as SportsPage.Run
        assertEquals("past", page.term)
        assertNull(page.records)
        assertNotNull(page.recordsError)
    }

    @Test fun emptyRecordRefreshWithNonzeroScorePreservesTheLastSnapshot() {
        var empty = false
        val source = object : CampusSportsSource by FakeSource() {
            override suspend fun runScore(termId: String) =
                SportsInformation("乐跑成绩", emptyList(), SportsRunCounts(1, 0))
            override suspend fun runRecords(termId: String, page: Int) = SportsRunRecords(emptyList(),
                if (empty) emptyList() else listOf(SportsRunRecord("a", "", "", emptyList(), SportsRunKind.A,
                    dayLabel = "2026-09-07", count = 1, detailAvailable = false)), 1, false)
        }
        val vm = CampusSportsViewModel(source)
        vm.open(SportsDestination.Run())
        until { !vm.state.loading && vm.state.data is SportsPage.Run }
        val first = vm.state.data as SportsPage.Run
        empty = true
        vm.load(refresh = true)
        until { !vm.state.loading }
        val failed = vm.state.data as SportsPage.Run
        assertSame(first.records, failed.records)
        assertTrue(failed.recordsError.orEmpty().contains("未返回明细"))
    }

    @Test fun defaultTermRolloverDoesNotReuseTheOldTermOnRecordFailure() {
        val fake = FakeSource()
        var current = "term"
        val source = object : CampusSportsSource by fake {
            override suspend fun runTerms(records: Boolean) = listOf(SportsTerm(current, "测试学期", true))
        }
        val vm = CampusSportsViewModel(source)
        vm.open(SportsDestination.Run())
        until { !vm.state.loading && vm.state.data is SportsPage.Run }
        current = "new-term"
        fake.failRecords = true
        vm.load(refresh = true)
        until { !vm.state.loading }
        val page = vm.state.data as SportsPage.Run
        assertEquals("new-term", page.term)
        assertNull(page.records)
        assertNotNull(page.recordsError)
    }

    @Test fun nativeStandardsDoNotRequireSchoolRequests() {
        var reads = 0
        val source = object : CampusSportsSource by FakeSource() {
            override suspend fun fitnessModules(): List<SportsFitnessModule> {
                reads++
                error("Offline")
            }
        }
        val vm = CampusSportsViewModel(source)
        vm.open(SportsDestination.Standards)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0, reads)
        assertFalse(vm.state.loading)
        assertNull(vm.state.error)
    }

    internal class FakeSource : CampusSportsSource {
        override suspend fun fitnessModules() = emptyList<SportsFitnessModule>()
        override suspend fun fitnessNotices(page: Int) = emptyList<SportsFitnessRecord>()
        override suspend fun fitnessNotice(id: String) = SportsFitnessDocument(SportsInformation("公告", emptyList()))
        override suspend fun graduationScore() = SportsInformation("毕业分数", emptyList())
        override suspend fun fitnessQrCode() = "test-student"
        override suspend fun exemptionForm() = SportsExemptionForm("2026", false, true, false)
        override suspend fun exemptions() = emptyList<SportsFitnessRecord>()
        override suspend fun exemption(id: String) = SportsExemptionDetail(SportsFitnessDocument(SportsInformation("申请详情", emptyList())), false)
        override suspend fun submitExemption(form: SportsExemptionForm, value: SportsExemptionSubmission) { writes++ }
        override suspend fun cancelExemption(id: String) { writes++ }
        override suspend fun fitnessItem(year: String, item: Int) = SportsInformation("分项", emptyList())
        override suspend fun fitnessModuleUrl(module: SportsFitnessModule) = error("Unexpected call")
        var courseLoads = 0
        var runLoads = 0
        var recordLoads = 0
        var writes = 0
        var failRead = false
        var failWrite = false
        var failRecords = false
        var courseWait: CompletableDeferred<Unit>? = null
        var writeWait: CompletableDeferred<Unit>? = null
        private val course = SportsCourse("course", "篮球", "", "", "", "")
        var detail = SportsCourseDetail(course, "term", emptyList(), "加入课程", "确认加入", "221", true, true, false, true)
        override suspend fun courses(termId: String, list: SportsCourseList): SportsCourses {
            courseLoads++
            courseWait?.await()
            if (failRead) error("网络异常")
            return SportsCourses(listOf(SportsTerm("term", "当前学期", true)), "term", listOf(course))
        }
        override suspend fun course(id: String, termId: String) = detail
        override suspend fun courseScore(id: String, termId: String) = SportsInformation("成绩", emptyList())
        override suspend fun courseAction(detail: SportsCourseDetail, action: SportsCourseAction, passCode: String) {
            writes++
            writeWait?.await()
            if (failWrite) throw SportsWriteUncertainException(java.io.IOException("timeout"))
        }
        override suspend fun runTerms(records: Boolean) = listOf(SportsTerm("term", "当前学期", true))
        override suspend fun runScore(termId: String): SportsInformation {
            runLoads++
            return SportsInformation("乐跑成绩", emptyList())
        }
        override suspend fun runRecords(termId: String, page: Int): SportsRunRecords {
            recordLoads++
            if (failRecords) error("记录读取失败")
            return SportsRunRecords(
                emptyList(), listOf(SportsRunRecord("record", "2026", "乐跑", emptyList())), page, true,
            )
        }
        override suspend fun runDetail(record: SportsRunRecord) = SportsInformation("乐跑记录", record.fields)
        override suspend fun runRules() = SportsInformation("乐跑规则", emptyList())
        override suspend fun bookingPlan() = SportsBookingPlan("", "", "", emptyList(), false)
        override suspend fun bookingSlots(planId: String, locationId: String, date: String) = SportsBookingSlots(emptyList(), emptyList())
        override suspend fun bookings() = emptyList<SportsBookingSlot>()
        override suspend fun bookingDetail(slot: SportsBookingSlot) = error("Unexpected call")
        override suspend fun prepareBooking(detail: SportsBookingDetail) = error("Unexpected call")
        override suspend fun book(confirmation: SportsBookingConfirmation) = error("Unexpected call")
        override suspend fun cancelBooking(detail: SportsBookingDetail) = error("Unexpected call")
    }
}
