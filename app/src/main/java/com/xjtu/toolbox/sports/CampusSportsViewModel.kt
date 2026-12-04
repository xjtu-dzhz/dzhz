package com.xjtu.toolbox.sports

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.xjtu.toolbox.error.FriendlyError
import com.xjtu.toolbox.error.SessionExpiredFailure
import com.xjtu.toolbox.fitness.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import java.util.UUID

internal sealed interface SportsDestination {
    data object Home : SportsDestination
    data object Fitness : SportsDestination
    data object FitnessHome : SportsDestination
    data object Standards : SportsDestination
    data class Notices(val page: Int = 1) : SportsDestination
    data class Notice(val id: String) : SportsDestination
    data object Graduation : SportsDestination
    data object QrCode : SportsDestination
    data object ExemptionForm : SportsDestination
    data object Exemptions : SportsDestination
    data class Exemption(val id: String) : SportsDestination
    data class FitnessItem(val year: String, val item: Int) : SportsDestination
    data class Courses(val term: String = "", val list: SportsCourseList = SportsCourseList.MINE) : SportsDestination
    data class Course(val id: String, val term: String) : SportsDestination
    data class CourseScore(val id: String, val term: String) : SportsDestination
    data class Run(val term: String = "", val records: Boolean = false) : SportsDestination
    data class RunRecord(val record: SportsRunRecord) : SportsDestination
    data object RunRules : SportsDestination
    data object Booking : SportsDestination
    data class Slots(val plan: String, val location: String, val date: String) : SportsDestination
    data object MyBookings : SportsDestination
    data class BookingDetail(val slot: SportsBookingSlot) : SportsDestination
}

internal sealed interface SportsPage {
    data class Modules(val value: List<SportsFitnessModule>) : SportsPage
    data class Notices(val value: List<SportsFitnessRecord>) : SportsPage
    data class Document(val value: SportsFitnessDocument) : SportsPage
    data class QrCode(val value: String) : SportsPage
    data class ExemptionForm(val value: SportsExemptionForm) : SportsPage
    data class Exemptions(val value: List<SportsFitnessRecord>) : SportsPage
    data class Exemption(val value: SportsExemptionDetail) : SportsPage
    data class Courses(val value: SportsCourses) : SportsPage
    data class Course(val value: SportsCourseDetail) : SportsPage
    data class Information(val value: SportsInformation) : SportsPage
    data class Run(val terms: List<SportsTerm>, val term: String, val score: SportsInformation?,
        val records: SportsRunRecords?, val recordsError: String? = null,
        val start: LocalDate? = null, val calendarError: String? = null, val scoreError: String? = null) : SportsPage
    data class Plan(val value: SportsBookingPlan) : SportsPage
    data class Slots(val value: SportsBookingSlots) : SportsPage
    data class Bookings(val value: List<SportsBookingSlot>) : SportsPage
    data class BookingDetail(val value: SportsBookingDetail) : SportsPage
}

internal data class SportsPageState(
    val data: SportsPage? = null,
    val loading: Boolean = false,
    val error: String? = null,
    val loadingMore: Boolean = false,
)

internal class SportsExemptionMaterials {
    var photos by mutableStateOf<List<String>>(emptyList())
}

internal sealed interface SportsConfirmation {
    data class Exemption(val form: SportsExemptionForm, val value: SportsExemptionSubmission) : SportsConfirmation
    data class CancelExemption(val id: String) : SportsConfirmation
    data class Course(val detail: SportsCourseDetail, val action: SportsCourseAction) : SportsConfirmation
    data class Booking(val value: SportsBookingConfirmation) : SportsConfirmation
    data class Cancel(val detail: SportsBookingDetail) : SportsConfirmation
}

internal class CampusSportsViewModel(
    private var source: CampusSportsSource,
    private val writeStore: SportsWriteStore = SportsWriteStore(),
    private val termStart: suspend (SportsTerm) -> LocalDate? = { null },
) : ViewModel() {
    private val pages = mutableStateMapOf<SportsDestination, SportsPageState>()
    private var dataEpoch = 0
    private var pendingWrite = writeStore.read()
    private var reviewedDestination by mutableStateOf<SportsDestination?>(null)
    val canConfirmWriteReview: Boolean get() = writeUncertain && !unknownWrite &&
        reviewedDestination == destination && pendingWrite?.let { !writeStore.isExecuting(it) } == true
    val unknownWrite: Boolean get() = pendingWrite?.kind == "unknown"
    val canRecoverUnknownWrite: Boolean get() = writeUncertain && unknownWrite &&
        pendingWrite?.let { it.attempt.startsWith("corrupt:") && !writeStore.isExecuting(it) } == true
    val writeReleaseCandidate: PendingSportsWrite? get() =
        pendingWrite.takeIf { canConfirmWriteReview || canRecoverUnknownWrite }
    private var history = listOf<SportsDestination>(SportsDestination.Home)
    private val exemptionMaterials = mutableMapOf<SportsExemptionForm, SportsExemptionMaterials>()
    fun exemptionMaterials(form: SportsExemptionForm): SportsExemptionMaterials =
        exemptionMaterials.getOrPut(form) { SportsExemptionMaterials() }
    val navigationDepth: Int get() = history.size
    var destination by mutableStateOf<SportsDestination>(SportsDestination.Home)
        private set
    var moduleVisit by mutableIntStateOf(0)
        private set
    val state: SportsPageState get() = stateFor(destination)
    fun stateFor(target: SportsDestination): SportsPageState = pages[cacheKey(target)] ?: SportsPageState()
    // 成绩和记录使用同一个学期快照。默认学期查询与解析后的具体学期号也复用同一缓存。
    private fun cacheKey(target: SportsDestination): SportsDestination {
        val normalized = if (target is SportsDestination.Run) target.copy(records = false) else target
        if (normalized in pages) return normalized
        return pages.entries.firstOrNull { (key, state) ->
            when {
                normalized is SportsDestination.Run && key is SportsDestination.Run ->
                    normalized.term.isNotBlank() && (state.data as? SportsPage.Run)?.term == normalized.term
                normalized is SportsDestination.Courses && key is SportsDestination.Courses ->
                    normalized.term.isNotBlank() && key.list == normalized.list &&
                        (state.data as? SportsPage.Courses)?.value?.termId == normalized.term
                else -> false
            }
        }?.key ?: normalized
    }

    fun courseOptions(): SportsCourses? = pages.values.mapNotNull { (it.data as? SportsPage.Courses)?.value }.firstOrNull()
    fun runOptions(): SportsPage.Run? = pages.values.mapNotNull { it.data as? SportsPage.Run }.firstOrNull()
    fun slotDates(target: SportsDestination.Slots): List<String> = pages.entries.firstNotNullOfOrNull { (key, state) ->
        if (key is SportsDestination.Slots && key.plan == target.plan && key.location == target.location)
            (state.data as? SportsPage.Slots)?.value?.dates else null
    }.orEmpty()
    var confirmation by mutableStateOf<SportsConfirmation?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var notice by mutableStateOf<String?>(null)
        private set
    var authExpired by mutableStateOf(false)
        private set
    var writeUncertain by mutableStateOf(pendingWrite != null)
        private set

    /** Relogin can replace SiteSession while the account and its reconciliation journal stay the same. */
    fun updateSource(value: CampusSportsSource) {
        if (source === value || busy) return
        source = value
        dataEpoch++
        confirmation = null
        reviewedDestination = null
        authExpired = false
        pages.keys.toList().forEach { key ->
            pages[key] = pages.getValue(key).copy(loading = false, loadingMore = false)
        }
        load(refresh = true)
    }

    /** Directory entry starts a fresh module visit; tab changes and detail navigation use open(). */
    fun enter(target: SportsDestination) {
        if (busy) return
        moduleVisit++
        exemptionMaterials.clear()
        confirmation = null
        open(when (target) {
            is SportsDestination.Run -> SportsDestination.Run()
            is SportsDestination.Courses -> SportsDestination.Courses()
            else -> target
        })
    }

    fun open(target: SportsDestination, replace: Boolean = false) {
        if (busy) return
        history = if (replace) history.dropLast(1) + target else history + target
        destination = target
        notice = null
        load()
    }

    fun back(onExit: () -> Unit) {
        if (busy) return
        confirmation = null
        if (history.size == 1) onExit() else {
            history = history.dropLast(1)
            destination = history.last()
            load()
        }
    }

    fun load(refresh: Boolean = false) {
        if (busy) return
        val currentPending = writeStore.read()
        if (pendingWrite != currentPending) reviewedDestination = null
        pendingWrite = currentPending
        writeUncertain = currentPending != null
        val target = destination
        if (target == SportsDestination.Home || target == SportsDestination.Fitness || target == SportsDestination.Standards) return
        val key = cacheKey(target)
        val old = pages[key] ?: SportsPageState()
        if (old.loading || (!refresh && old.data != null)) return
        val epoch = dataEpoch
        val requestSource = source
        val pending = pendingWrite
        val reviewable = pending != null && !writeStore.isExecuting(pending)
        if (refresh) reviewedDestination = null
        pages[key] = old.copy(loading = true, error = null)
        if (refresh) notice = null
        viewModelScope.launch {
            try {
                val data = fetch(target, old.data, requestSource)
                if (epoch != dataEpoch) return@launch
                val complete = data !is SportsPage.Run ||
                    data.scoreError == null && data.recordsError == null && data.calendarError == null
                val latestPending = writeStore.read()
                pendingWrite = latestPending
                writeUncertain = latestPending != null
                if (latestPending != pending) reviewedDestination = null
                // A matching business state cannot prove that the school finished this attempt.
                else if (refresh && reviewable && destination == target && complete && pending.canReview(target, data)) {
                    reviewedDestination = target
                }
                pages[key] = SportsPageState(data)
                if (refresh && destination == target && complete) {
                    // A detail refresh alone cannot resolve an uncertain write: reload its parent lists too.
                    dataEpoch++
                    pages.keys.filter { it != key }.forEach { pages.remove(it) }
                    notice = "已刷新学校数据"
                }
            } catch (e: CancellationException) {
                if (epoch == dataEpoch) pages[key] = old
                throw e
            } catch (e: Exception) {
                if (epoch == dataEpoch) {
                    failure(e)
                    pages[key] = old.copy(error = FriendlyError.of(e, "加载校园体育"))
                }
            }
        }
    }

    private suspend fun fetch(target: SportsDestination, previous: SportsPage?, source: CampusSportsSource): SportsPage = when (target) {
        is SportsDestination.Courses -> SportsPage.Courses(source.courses(target.term, target.list))
        is SportsDestination.Course -> SportsPage.Course(source.course(target.id, target.term))
        is SportsDestination.CourseScore -> SportsPage.Information(source.courseScore(target.id, target.term))
        is SportsDestination.Run -> fetchRun(target, previous, source)
        is SportsDestination.RunRecord -> SportsPage.Information(source.runDetail(target.record))
        SportsDestination.RunRules -> SportsPage.Information(source.runRules())
        SportsDestination.Booking -> SportsPage.Plan(source.bookingPlan())
        is SportsDestination.Slots -> SportsPage.Slots(source.bookingSlots(target.plan, target.location, target.date))
        SportsDestination.MyBookings -> SportsPage.Bookings(source.bookings())
        is SportsDestination.BookingDetail -> SportsPage.BookingDetail(source.bookingDetail(target.slot))
        else -> fetchFitness(target, source)
    }

    private suspend fun fetchFitness(target: SportsDestination, source: CampusSportsSource): SportsPage = when (target) {
        SportsDestination.FitnessHome -> SportsPage.Modules(source.fitnessModules())
        is SportsDestination.Notices -> SportsPage.Notices(source.fitnessNotices(target.page))
        is SportsDestination.Notice -> SportsPage.Document(source.fitnessNotice(target.id))
        SportsDestination.Graduation -> SportsPage.Information(source.graduationScore())
        SportsDestination.QrCode -> SportsPage.QrCode(source.fitnessQrCode())
        SportsDestination.ExemptionForm -> SportsPage.ExemptionForm(source.exemptionForm())
        SportsDestination.Exemptions -> SportsPage.Exemptions(source.exemptions())
        is SportsDestination.Exemption -> SportsPage.Exemption(source.exemption(target.id))
        is SportsDestination.FitnessItem -> SportsPage.Information(source.fitnessItem(target.year, target.item))
        else -> error("No remote fitness page")
    }

    private suspend fun fetchRun(target: SportsDestination.Run, previous: SportsPage?, source: CampusSportsSource): SportsPage.Run {
        val terms = source.runTerms(target.records)
        val term = target.term.ifBlank { (terms.firstOrNull { it.current } ?: terms.firstOrNull())?.id.orEmpty() }
        if (term.isBlank()) return SportsPage.Run(terms, "", null, null)
        var scoreError: String? = null
        val score = try { source.runScore(term) } catch (e: CancellationException) { throw e
        } catch (e: Exception) {
            if (e is SessionExpiredFailure) throw e
            scoreError = FriendlyError.of(e, "读取乐跑成绩")
            null
        }
        var recordsError: String? = null
        val records = try { source.runRecords(term, 1) } catch (e: CancellationException) { throw e
        } catch (e: Exception) {
            if (e is SessionExpiredFailure) throw e
            recordsError = FriendlyError.of(e, "读取乐跑记录")
            null
        }
        if (records != null && records.items.isEmpty() && (score?.runCounts?.points ?: 0.0) > 0) {
            recordsError = "学校成绩已有计次，但记录接口未返回明细，请重试读取记录。"
        }
        var calendarError: String? = null
        val start = try {
            terms.firstOrNull { it.id == term }?.let { termStart(it) }
        } catch (e: CancellationException) { throw e
        } catch (e: Exception) {
            if (e is com.xjtu.toolbox.auth.AccountSwitchedException) throw e
            calendarError = FriendlyError.of(e, "读取日程学期起点")
            null
        }
        val previousRun = (previous as? SportsPage.Run)?.takeIf {
            it.term == term && (it.score != null || it.records != null)
        }
        return if ((scoreError != null || recordsError != null) && previousRun != null &&
            (records == null || previousRun.records != null)) {
            // Score and records are one snapshot; a partial refresh must not mix their totals.
            previousRun.copy(
                scoreError = scoreError?.let { "显示上次成绩与记录。$it" }
                    ?: previousRun.scoreError.takeIf { previousRun.score == null },
                recordsError = recordsError?.let { "显示上次成绩与记录。$it" }
                    ?: previousRun.recordsError.takeIf { previousRun.records == null },
                start = if (calendarError == null) start else previousRun.start,
                calendarError = calendarError,
            )
        } else {
            SportsPage.Run(terms, term, score, records, recordsError, start, calendarError, scoreError)
        }
    }

    fun moreRecords() {
        val target = destination as? SportsDestination.Run ?: return
        val key = cacheKey(target)
        val old = pages[key] ?: return
        val page = old.data as? SportsPage.Run ?: return
        val records = page.records ?: return
        if (old.loading || busy || !records.hasMore) return
        val epoch = dataEpoch
        val requestSource = source
        pages[key] = old.copy(loading = true, loadingMore = true, error = null)
        viewModelScope.launch {
            try {
                val more = requestSource.runRecords(page.term, records.page + 1)
                if (epoch != dataEpoch) return@launch
                val added = more.items.any { row -> records.items.none { it.id == row.id && it.year == row.year } }
                val merged = records.copy(
                    items = (records.items + more.items).distinctBy { it.id to it.year },
                    page = more.page, hasMore = more.hasMore && added,
                )
                pages[key] = SportsPageState(page.copy(records = merged,
                    recordsError = if (more.hasMore && !added) "学校返回重复页，记录尚未加载完整，请刷新后重试。" else page.recordsError))
            } catch (e: CancellationException) {
                if (epoch == dataEpoch) pages[key] = old
                throw e
            } catch (e: Exception) {
                if (epoch == dataEpoch) {
                    failure(e)
                    pages[key] = old.copy(error = FriendlyError.of(e, "加载乐跑记录"))
                }
            }
        }
    }

    fun confirmCourse(detail: SportsCourseDetail, action: SportsCourseAction) {
        if (!busy && !writeUncertain) confirmation = SportsConfirmation.Course(detail, action)
    }

    fun confirmExemption(form: SportsExemptionForm, value: SportsExemptionSubmission) {
        if (!busy && !writeUncertain) confirmation = SportsConfirmation.Exemption(form, value)
    }

    fun confirmExemptionCancellation(id: String) {
        if (!busy && !writeUncertain) confirmation = SportsConfirmation.CancelExemption(id)
    }

    fun openModule(module: SportsFitnessModule, onOpen: (String) -> Unit) {
        if (busy) return
        if (module.message.isNotBlank()) { notice = module.message; return }
        busy = true
        viewModelScope.launch {
            try {
                onOpen(source.fitnessModuleUrl(module))
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) {
                failure(e)
                notice = FriendlyError.of(e, "打开学校功能")
            } finally { busy = false }
        }
    }

    fun openModuleByName(name: String, onOpen: (String) -> Unit) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            try {
                val module = source.fitnessModules().firstOrNull { it.name == name }
                    ?: error("学校暂未返回$name 的入口，请刷新后重试。")
                check(module.message.isBlank()) { module.message }
                onOpen(source.fitnessModuleUrl(module))
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) {
                failure(e)
                notice = FriendlyError.of(e, "打开学校功能")
            } finally { busy = false }
        }
    }

    fun reportLocalFailure(message: String) { notice = message }
    fun consumeAuthExpiry() { authExpired = false }

    fun confirmReviewedWrite(expected: PendingSportsWrite? = pendingWrite, recoverUnknown: Boolean = false) {
        if (busy || !(canConfirmWriteReview || recoverUnknown && canRecoverUnknownWrite)) return
        try {
            val reviewed = expected
            val cleared = reviewed != null && writeStore.clear(reviewed)
            pendingWrite = writeStore.read()
            writeUncertain = pendingWrite != null
            reviewedDestination = null
            notice = if (cleared) "已手动解除本地限制，未重试；学校仍可能处理中。"
                else "核对期间出现新的办理记录，请先刷新后确认。"
        } catch (e: Exception) { notice = FriendlyError.of(e, "解除本机办理限制") }
    }

    fun enterFitnessService(name: String, target: SportsDestination) {
        if (busy) return
        if (target == SportsDestination.Standards) { enter(target); return }
        busy = true
        viewModelScope.launch {
            try {
                val module = source.fitnessModules().firstOrNull { it.name == name || name == "体测二维码" && it.id == "1415" }
                if (module?.message?.isNotBlank() == true) notice = module.message
                else {
                    busy = false
                    enter(target)
                }
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) {
                failure(e)
                notice = FriendlyError.of(e, "读取学校功能状态")
            } finally { busy = false }
        }
    }

    fun confirmCancellation(detail: SportsBookingDetail) {
        if (!busy && !writeUncertain && detail.canCancel) confirmation = SportsConfirmation.Cancel(detail)
    }

    fun prepareBooking(detail: SportsBookingDetail) {
        if (busy || writeUncertain || !detail.canBook) return
        busy = true
        notice = null
        viewModelScope.launch {
            try {
                confirmation = SportsConfirmation.Booking(source.prepareBooking(detail))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failure(e)
                notice = FriendlyError.of(e, "检查体测预约资格")
            } finally {
                busy = false
            }
        }
    }

    fun dismissConfirmation() {
        if (!busy) confirmation = null
    }

    fun submit(passCode: String = "") {
        val selected = confirmation ?: return
        if (busy || writeUncertain) return
        busy = true
        notice = null
        viewModelScope.launch {
            var started = false
            var acknowledged = false
            var write: PendingSportsWrite? = null
            try {
                val pendingWriteValue = pendingFor(selected)
                write = pendingWriteValue
                // Persist before calling the source: a lost page/process must not enable a replay.
                val existing = writeStore.begin(pendingWriteValue)
                if (existing != null) {
                    pendingWrite = existing
                    writeUncertain = true
                    confirmation = null
                    notice = "另一个体育页面尚有未核对的办理，请先刷新相关学校记录。"
                    return@launch
                }
                pendingWrite = pendingWriteValue
                started = true
                reviewedDestination = null
                dataEpoch++
                pages.keys.toList().forEach { key -> pages[key] = pages.getValue(key).copy(loading = false, loadingMore = false) }
                when (selected) {
                    is SportsConfirmation.Exemption -> source.submitExemption(selected.form, selected.value)
                    is SportsConfirmation.CancelExemption -> source.cancelExemption(selected.id)
                    is SportsConfirmation.Course -> source.courseAction(selected.detail, selected.action, passCode)
                    is SportsConfirmation.Booking -> source.book(selected.value)
                    is SportsConfirmation.Cancel -> source.cancelBooking(selected.detail)
                }
                acknowledged = true
                writeStore.finish(pendingWriteValue, clear = true)
                pendingWrite = writeStore.read()
                writeUncertain = pendingWrite != null
                confirmation = null
                dataEpoch++
                pages.clear()
                if (selected is SportsConfirmation.Exemption) {
                    exemptionMaterials.remove(selected.form)
                    history = history.dropLast(1) + SportsDestination.Exemptions
                    destination = SportsDestination.Exemptions
                }
                notice = "操作成功"
            } catch (e: CancellationException) {
                writeUncertain = pendingWrite != null
                throw e
            } catch (e: Exception) {
                failure(e)
                if (started && (acknowledged || e is SportsWriteUncertainException || e is com.xjtu.toolbox.auth.AccountSwitchedException)) {
                    writeUncertain = true
                    confirmation = null
                    if (selected is SportsConfirmation.Exemption) {
                        history = history.dropLast(1) + SportsDestination.Exemptions
                        destination = SportsDestination.Exemptions
                    }
                } else if (started) {
                    try {
                        write?.let { writeStore.finish(it, clear = true) }
                        pendingWrite = writeStore.read()
                        writeUncertain = pendingWrite != null
                    } catch (storageError: Exception) {
                        writeUncertain = true
                        confirmation = null
                    }
                }
                // Preparation handles are single-use even when the submission is rejected.
                if (selected is SportsConfirmation.Booking) confirmation = null
                notice = FriendlyError.of(e, "办理校园体育业务")
            } finally {
                if (started) write?.let { writeStore.finish(it) }
                busy = false
            }
            if (!writeUncertain || destination == SportsDestination.Exemptions) load(refresh = writeUncertain)
        }
    }

    private suspend fun pendingFor(selected: SportsConfirmation): PendingSportsWrite = when (selected) {
        is SportsConfirmation.Course -> PendingSportsWrite(
            if (selected.action == SportsCourseAction.FAVORITE) "favorite" else "course",
            selected.detail.course.id, selected.detail.termId,
            before = if (selected.action == SportsCourseAction.FAVORITE) selected.detail.favorite.toString()
                else source.courses(selected.detail.termId, SportsCourseList.MINE).items.any { it.id == selected.detail.course.id }.toString(),
        )
        is SportsConfirmation.Booking -> selected.value.detail.slot.pending("book")
        is SportsConfirmation.Cancel -> selected.detail.slot.pending("cancelBooking")
        is SportsConfirmation.CancelExemption -> PendingSportsWrite("cancelExemption", selected.id)
        is SportsConfirmation.Exemption -> PendingSportsWrite("exemption", term = selected.form.year,
            previousIds = source.exemptions().map { it.id }.toSet())
    }.copy(attempt = UUID.randomUUID().toString())

    private fun SportsBookingSlot.pending(kind: String) =
        PendingSportsWrite(kind, classId, date = date, time = testTime, appointment = appointmentId)

    private fun failure(error: Exception) {
        if (error is SessionExpiredFailure) authExpired = true
    }
}
