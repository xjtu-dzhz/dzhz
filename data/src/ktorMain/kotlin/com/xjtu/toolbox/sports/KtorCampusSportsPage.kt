package com.xjtu.toolbox.sports

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FactCheck
import androidx.compose.material.icons.filled.QrCode
import androidx.compose.material.icons.filled.SportsGymnastics
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.School
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.account.KtorSports
import com.xjtu.toolbox.agent.PidaiHideOrb
import com.xjtu.toolbox.auth.LocalAuthExpiry
import com.xjtu.toolbox.auth.LoginType
import com.xjtu.toolbox.data.l10n.DataStrings
import com.xjtu.toolbox.error.FriendlyError
import com.xjtu.toolbox.error.SessionExpiredFailure
import com.xjtu.toolbox.fitness.FitnessScreen
import com.xjtu.toolbox.fitness.FitnessStandardSex
import com.xjtu.toolbox.fitness.FitnessStandardYear
import com.xjtu.toolbox.fitness.SportsCourse
import com.xjtu.toolbox.fitness.SportsCourseAction
import com.xjtu.toolbox.fitness.SportsCourseDetail
import com.xjtu.toolbox.fitness.SportsCourseList
import com.xjtu.toolbox.fitness.SportsCourses
import com.xjtu.toolbox.fitness.SportsField
import com.xjtu.toolbox.fitness.SportsFitnessDocument
import com.xjtu.toolbox.fitness.SportsFitnessRecord
import com.xjtu.toolbox.fitness.SportsInformation
import com.xjtu.toolbox.fitness.SportsRunCounts
import com.xjtu.toolbox.fitness.SportsRunForecast
import com.xjtu.toolbox.fitness.SportsRunKind
import com.xjtu.toolbox.fitness.SportsRunOutlook
import com.xjtu.toolbox.fitness.SportsRunRecord
import com.xjtu.toolbox.fitness.SportsRunRecords
import com.xjtu.toolbox.fitness.SportsRunWeb
import com.xjtu.toolbox.fitness.SportsRunWeeks
import com.xjtu.toolbox.fitness.SportsTerm
import com.xjtu.toolbox.fitness.SportsWriteUncertainException
import com.xjtu.toolbox.fitness.fitnessBonusThresholds
import com.xjtu.toolbox.fitness.fitnessExtraPoints
import com.xjtu.toolbox.fitness.sportsRunDate
import com.xjtu.toolbox.fitness.sportsRunForecast
import com.xjtu.toolbox.fitness.sportsRunWeeks
import com.xjtu.toolbox.home.MobileHomeSummaries
import com.xjtu.toolbox.home.fitnessHomeStat
import com.xjtu.toolbox.liveview.CampusLiveActivityPolicy
import com.xjtu.toolbox.mobile.KtorCampusLiveActivity
import com.xjtu.toolbox.mobile.KtorNoDemoPage
import com.xjtu.toolbox.mobile.KtorPageBox
import com.xjtu.toolbox.mobile.KtorPageContext
import com.xjtu.toolbox.mobile.KtorSiteGate
import com.xjtu.toolbox.mobile.KtorWorkspace
import com.xjtu.toolbox.mobile.rememberKtorPlugins
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.platform.CodeMatrix
import com.xjtu.toolbox.platform.KeyValueStore
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.platform.qrCodeModules
import com.xjtu.toolbox.platform.showBriefMessage
import com.xjtu.toolbox.platform.showFailure
import com.xjtu.toolbox.platform.synchronizedBlock
import com.xjtu.toolbox.platform.withFreshSnapshot
import com.xjtu.toolbox.plugin.VerifiedWebUiScript
import com.xjtu.toolbox.schedule.TermWeeks
import com.xjtu.toolbox.ui.l10n.CommonStrings
import com.xjtu.toolbox.util.TermYears
import com.xjtu.toolbox.util.todayOnCampus
import io.github.dzhz.ui.controls.AppChipTabRow
import io.github.dzhz.ui.controls.AppIconButton
import io.github.dzhz.ui.controls.ChoiceTile
import io.github.dzhz.ui.controls.Icon
import io.github.dzhz.ui.controls.IconTile
import io.github.dzhz.ui.controls.PillButton
import io.github.dzhz.ui.controls.Tag
import io.github.dzhz.ui.controls.Text
import io.github.dzhz.ui.controls.TextLink
import io.github.dzhz.ui.controls.TextLinkDefaults
import io.github.dzhz.ui.feedback.DropRefresh
import io.github.dzhz.ui.feedback.EmptyState
import io.github.dzhz.ui.feedback.ErrorState
import io.github.dzhz.ui.feedback.LoadingState
import io.github.dzhz.ui.feedback.NoticeBar
import io.github.dzhz.ui.feedback.NoticeTone
import io.github.dzhz.ui.fields.TextField
import io.github.dzhz.ui.glass.GlassIconMenu
import io.github.dzhz.ui.glass.GlassToolbarActionButton
import io.github.dzhz.ui.glass.PageScaffold
import io.github.dzhz.ui.glass.ReportScrollPosition
import io.github.dzhz.ui.glass.rememberGlassTopAppBarScrollBehavior
import io.github.dzhz.ui.glass.rememberReportedLazyListState
import io.github.dzhz.ui.lists.Dot
import io.github.dzhz.ui.lists.ExpandArrow
import io.github.dzhz.ui.lists.ExpandRow
import io.github.dzhz.ui.lists.FieldRow
import io.github.dzhz.ui.lists.Legend
import io.github.dzhz.ui.lists.LegendItem
import io.github.dzhz.ui.lists.ListRow
import io.github.dzhz.ui.lists.PageList
import io.github.dzhz.ui.lists.SectionDivider
import io.github.dzhz.ui.lists.SwitchPreference
import io.github.dzhz.ui.media.CodeDots
import io.github.dzhz.ui.media.CodePicture
import io.github.dzhz.ui.media.CodePlate
import io.github.dzhz.ui.media.MiniBar
import io.github.dzhz.ui.media.MiniBars
import io.github.dzhz.ui.media.RingChart
import io.github.dzhz.ui.media.RingPart
import io.github.dzhz.ui.motion.HeroMesh
import io.github.dzhz.ui.motion.SkeletonList
import io.github.dzhz.ui.motion.drillSeeThrough
import io.github.dzhz.ui.motion.drillTransform
import io.github.dzhz.ui.overlay.AppDropdownMenu
import io.github.dzhz.ui.overlay.DialogButtons
import io.github.dzhz.ui.overlay.ElementAnchor
import io.github.dzhz.ui.overlay.RoundDialog
import io.github.dzhz.ui.overlay.morphSource
import io.github.dzhz.ui.overlay.rememberElementAnchor
import io.github.dzhz.ui.overlay.rememberMorphSharedText
import io.github.dzhz.ui.page.DockedPageTabs
import io.github.dzhz.ui.platform.BackHandler
import io.github.dzhz.ui.surface.AppCardColor
import io.github.dzhz.ui.surface.SolidCard
import io.github.dzhz.ui.theme.DzhzTheme
import io.github.dzhz.ui.theme.LocalIsDarkTheme
import io.github.dzhz.ui.theme.SemanticColors
import io.ktor.http.URLProtocol
import io.ktor.http.Url
import kotlin.math.abs
import kotlin.random.Random
import kotlin.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val OLED_UNLOCK_DRAG_DP = 120.dp
private val courseGroupColor = Color(0xFF346CC5)
private val runGroupColor = Color(0xFF288577)
private val fitnessGroupColor = Color(0xFF7860B4)

// ── Navigation Destinations (1:1 Android SportsDestination) ──────────────────

private sealed interface KtorSportsDest {
    data object Home : KtorSportsDest
    data object Fitness : KtorSportsDest
    data object Standards : KtorSportsDest
    data class Notices(val page: Int = 1) : KtorSportsDest
    data class Notice(val id: String) : KtorSportsDest
    data object Graduation : KtorSportsDest
    data object QrCode : KtorSportsDest
    data class FitnessItem(val year: String, val item: Int) : KtorSportsDest
    data class Courses(val term: String = "", val list: SportsCourseList = SportsCourseList.MINE) : KtorSportsDest
    data class Course(val id: String, val term: String) : KtorSportsDest
    data class CourseScore(val id: String, val term: String) : KtorSportsDest
    data class Run(val term: String = "", val records: Boolean = false) : KtorSportsDest
    data class RunRecord(val record: SportsRunRecord) : KtorSportsDest
    data object RunRules : KtorSportsDest
}

private fun KtorSportsDest.saveKey(): String = when (this) {
    is KtorSportsDest.RunRecord -> "record_${record.id}_${record.year}"
    else -> toString()
}

private fun KtorSportsDest.panelKey(): String = when (this) {
    is KtorSportsDest.Run -> "run"
    is KtorSportsDest.Courses -> "courses"
    is KtorSportsDest.Notices -> "notices"
    else -> saveKey()
}

@Composable
private fun KtorSportsDest.title(): String {
    val s = DataStrings.current
    return when (this) {
        KtorSportsDest.Home -> s.ktorSportsTitleHome
        KtorSportsDest.Fitness -> s.ktorSportsTitleFitness
        KtorSportsDest.Standards -> s.ktorSportsTitleStandards
        is KtorSportsDest.Notices -> s.ktorSportsTitleNotices
        is KtorSportsDest.Notice -> s.ktorSportsTitleNoticeDetail
        KtorSportsDest.Graduation -> s.ktorSportsTitleGraduation
        KtorSportsDest.QrCode -> s.ktorSportsTitleQrcode
        is KtorSportsDest.FitnessItem -> s.ktorSportsTitleFitnessItem
        is KtorSportsDest.Courses -> s.ktorSportsTitleCourses
        is KtorSportsDest.Course -> s.ktorSportsTitleCourseDetail
        is KtorSportsDest.CourseScore -> s.ktorSportsTitleCourseScore
        is KtorSportsDest.Run -> if (records) s.ktorSportsTabRunRecords else s.ktorSportsTabRunScore
        is KtorSportsDest.RunRecord -> s.ktorSportsTabRunRecords
        KtorSportsDest.RunRules -> s.ktorSportsTitleRunRules
    }
}

private sealed interface KtorSportsPageData {
    data class Notices(val value: List<SportsFitnessRecord>) : KtorSportsPageData
    data class Document(val value: SportsFitnessDocument) : KtorSportsPageData
    data class QrCode(val value: String) : KtorSportsPageData
    data class Courses(val value: SportsCourses) : KtorSportsPageData
    data class Course(val value: SportsCourseDetail) : KtorSportsPageData
    data class Information(val value: SportsInformation) : KtorSportsPageData
    data class Run(
        val terms: List<SportsTerm>,
        val term: String,
        val score: SportsInformation?,
        val records: SportsRunRecords?,
        val recordsError: String? = null,
        val start: LocalDate? = null,
        val calendarError: String? = null,
        val scoreError: String? = null,
    ) : KtorSportsPageData
}

private data class KtorSportsPageState(
    val data: KtorSportsPageData? = null,
    val loading: Boolean = false,
    val error: String? = null,
    val loadingMore: Boolean = false,
)

private data class KtorSportsConfirmation(
    val detail: SportsCourseDetail,
    val action: SportsCourseAction,
)

private data class KtorSportsNavFrame(
    val destination: KtorSportsDest,
    val depth: Int,
    val visit: Int,
    val savedStates: SaveableStateHolder,
    val liveRun: Boolean = false,
) {
    val key: Pair<Int, String> get() = visit to if (liveRun) "live_run" else destination.panelKey()
}

// ── KMP Uncertain-Write Journal (account-scoped via KeyValueStore) ──────────

@Serializable
private data class PendingKtorSportsWrite(
    val kind: String,
    val id: String = "",
    val term: String = "",
    val before: String = "",
    val attempt: String = "",
) {
    fun canReview(target: KtorSportsDest, data: KtorSportsPageData): Boolean = when (kind) {
        "favorite", "course" -> (target == KtorSportsDest.Course(id, term) && data is KtorSportsPageData.Course) ||
            (kind == "course" && target is KtorSportsDest.Courses && target.list == SportsCourseList.MINE &&
                data is KtorSportsPageData.Courses && data.value.termId == term)
        "unknown" -> data is KtorSportsPageData.Courses
        else -> false
    }
}

private class KtorSportsWriteStore(
    private val storeKey: String,
    private val store: KeyValueStore,
) {
    fun read(): PendingKtorSportsWrite? = synchronizedBlock(lock) {
        store.withFreshSnapshot { readUnlocked() }
    }

    fun begin(value: PendingKtorSportsWrite): PendingKtorSportsWrite? = synchronizedBlock(lock) {
        store.withFreshSnapshot {
            require(value.attempt.isNotBlank())
            val current = readUnlocked()
            if (current != null) return@withFreshSnapshot current
            store.putStringDurably(PENDING_KEY, journalJson.encodeToString(value))
            executing[storeKey] = value
            null
        }
    }

    fun isExecuting(value: PendingKtorSportsWrite): Boolean = synchronizedBlock(lock) {
        executing[storeKey] == value
    }

    fun finish(value: PendingKtorSportsWrite, clear: Boolean = false) = synchronizedBlock(lock) {
        if (executing[storeKey] != value) return@synchronizedBlock
        val removed = executing.remove(storeKey)
        if (clear && removed != null) {
            store.withFreshSnapshot {
                if (clearUnlocked(value)) Unit
            }
        }
    }

    fun clear(expected: PendingKtorSportsWrite): Boolean = synchronizedBlock(lock) {
        store.withFreshSnapshot { clearUnlocked(expected) }
    }

    private fun clearUnlocked(expected: PendingKtorSportsWrite): Boolean {
        if (expected.kind == "unknown" && !expected.attempt.startsWith("corrupt:")) return false
        if (executing[storeKey] == expected) return false
        if (readUnlocked() != expected) return false
        store.putStringDurably(PENDING_KEY, null)
        return true
    }

    private fun readUnlocked(): PendingKtorSportsWrite? = runCatching {
        executing[storeKey] ?: store.getString(PENDING_KEY)?.let { text ->
            val decoded = runCatching { journalJson.decodeFromString<PendingKtorSportsWrite?>(text) }
            val kind = decoded.getOrNull()?.kind
            if (decoded.isSuccess && (kind == null || kind in setOf("favorite", "course"))) {
                decoded.getOrNull()
            } else if (kind in retiredKinds) {
                try {
                    store.putStringDurably(PENDING_KEY, null)
                } catch (_: Exception) {
                }
                null
            } else {
                val fingerprint = fnv1aHex("$storeKey\u0000$text")
                PendingKtorSportsWrite("unknown", attempt = "corrupt:$fingerprint")
            }
        }
    }.getOrElse { PendingKtorSportsWrite("unknown") }

    companion object {
        private const val PENDING_KEY = "pending"
        private val lock = Any()
        private val journalJson = Json { ignoreUnknownKeys = true }
        private val retiredKinds = setOf("book", "cancelBooking", "exemption", "cancelExemption")
        private val executing = mutableMapOf<String, PendingKtorSportsWrite>()

        fun forAccount(accountId: String): KtorSportsWriteStore {
            val name = "sports_pending_write${AccountContext.suffixFor(accountId)}"
            return KtorSportsWriteStore(name, keyValueStore(name))
        }
    }
}

private fun fnv1aHex(input: String): String {
    var hash = 0xcbf29ce484222325uL
    for (byte in input.encodeToByteArray()) {
        hash = hash xor byte.toUByte().toULong()
        hash *= 0x100000001b3uL
    }
    return hash.toString(16).padStart(16, '0')
}

private fun randomAttemptId(): String =
    buildString(32) {
        repeat(4) {
            append(Random.nextLong().toULong().toString(16).padStart(16, '0').take(8))
        }
    }

// ── State Holder (mirrors Android CampusSportsViewModel) ───────────────────

private class KtorSportsController(
    private val workspace: KtorWorkspace,
    private val sports: KtorSports,
    private val writeStore: KtorSportsWriteStore,
    private val calendar: SportsScheduleCalendar,
    private val scope: CoroutineScope,
) {
    private val pages = mutableStateMapOf<KtorSportsDest, KtorSportsPageState>()
    private var dataEpoch = 0
    private var pendingWrite: PendingKtorSportsWrite? = writeStore.read()
    private var reviewedDestination by mutableStateOf<KtorSportsDest?>(null)

    val unknownWrite: Boolean get() = pendingWrite?.kind == "unknown"
    val canConfirmWriteReview: Boolean
        get() = writeUncertain && !unknownWrite &&
            reviewedDestination == destination &&
            pendingWrite?.let { !writeStore.isExecuting(it) } == true
    val canRecoverUnknownWrite: Boolean
        get() = writeUncertain && unknownWrite &&
            pendingWrite?.let { it.attempt.startsWith("corrupt:") && !writeStore.isExecuting(it) } == true
    val writeReleaseCandidate: PendingKtorSportsWrite?
        get() = pendingWrite.takeIf { canConfirmWriteReview || canRecoverUnknownWrite }

    private var history = listOf<KtorSportsDest>(KtorSportsDest.Home)
    val navigationDepth: Int get() = history.size
    var destination by mutableStateOf<KtorSportsDest>(KtorSportsDest.Home)
        private set
    var moduleVisit by mutableIntStateOf(0)
        private set

    var confirmation by mutableStateOf<KtorSportsConfirmation?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var confirmError by mutableStateOf<String?>(null)
        private set
    var authExpired by mutableStateOf(false)
        private set
    var writeUncertain by mutableStateOf(pendingWrite != null)
        private set

    val state: KtorSportsPageState get() = stateFor(destination)

    fun stateFor(target: KtorSportsDest): KtorSportsPageState = pages[cacheKey(target)] ?: KtorSportsPageState()

    private fun cacheKey(target: KtorSportsDest): KtorSportsDest {
        val normalized = if (target is KtorSportsDest.Run) target.copy(records = false) else target
        if (normalized in pages) return normalized
        return pages.entries.firstOrNull { (key, st) ->
            when {
                normalized is KtorSportsDest.Run && key is KtorSportsDest.Run ->
                    normalized.term.isNotBlank() && (st.data as? KtorSportsPageData.Run)?.term == normalized.term
                normalized is KtorSportsDest.Courses && key is KtorSportsDest.Courses ->
                    normalized.term.isNotBlank() && key.list == normalized.list &&
                        (st.data as? KtorSportsPageData.Courses)?.value?.termId == normalized.term
                else -> false
            }
        }?.key ?: normalized
    }

    fun courseOptions(): SportsCourses? =
        pages.values.mapNotNull { (it.data as? KtorSportsPageData.Courses)?.value }.firstOrNull()

    fun runOptions(): KtorSportsPageData.Run? =
        pages.values.mapNotNull { it.data as? KtorSportsPageData.Run }.firstOrNull()

    fun consumeAuthExpiry() {
        authExpired = false
    }

    fun enter(target: KtorSportsDest) {
        if (busy) return
        moduleVisit++
        confirmation = null
        open(
            when (target) {
                is KtorSportsDest.Run -> KtorSportsDest.Run()
                is KtorSportsDest.Courses -> KtorSportsDest.Courses()
                else -> target
            },
        )
    }

    fun open(target: KtorSportsDest, replace: Boolean = false) {
        if (busy) return
        history = if (replace) history.dropLast(1) + target else history + target
        destination = target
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
        if (target == KtorSportsDest.Home || target == KtorSportsDest.Fitness || target == KtorSportsDest.Standards) return
        val key = cacheKey(target)
        val old = pages[key] ?: KtorSportsPageState()
        if (old.loading || (!refresh && old.data != null)) return
        val epoch = dataEpoch
        val pending = pendingWrite
        val reviewable = pending != null && !writeStore.isExecuting(pending)
        if (refresh) reviewedDestination = null
        pages[key] = old.copy(loading = true, error = null)
        scope.launch {
            try {
                val data = fetch(target, old.data)
                if (epoch != dataEpoch || !workspace.isCurrent()) return@launch
                val complete = data !is KtorSportsPageData.Run ||
                    (data.scoreError == null && data.recordsError == null && data.calendarError == null)
                val latestPending = writeStore.read()
                pendingWrite = latestPending
                writeUncertain = latestPending != null
                if (latestPending != pending) reviewedDestination = null
                else if (refresh && reviewable && destination == target && complete && pending.canReview(target, data)) {
                    reviewedDestination = target
                }
                pages[key] = KtorSportsPageState(data)
                if (refresh && destination == target && complete) {
                    dataEpoch++
                    val kept = pages[key]
                    pages.clear()
                    if (kept != null) pages[key] = kept
                    showBriefMessage(DataStrings.current.ktorSportsRefreshed)
                }
            } catch (cancel: CancellationException) {
                if (epoch == dataEpoch) pages[key] = old
                throw cancel
            } catch (e: Exception) {
                if (epoch == dataEpoch) {
                    handleFailure(e)
                    pages[key] = old.copy(error = FriendlyError.of(e, DataStrings.current.ktorSportsLoadAction))
                }
            }
        }
    }

    private suspend fun fetch(target: KtorSportsDest, previous: KtorSportsPageData?): KtorSportsPageData = when (target) {
        is KtorSportsDest.Courses -> KtorSportsPageData.Courses(sports.sports.courses(target.term, target.list))
        is KtorSportsDest.Course -> KtorSportsPageData.Course(sports.sports.course(target.id, target.term))
        is KtorSportsDest.CourseScore -> KtorSportsPageData.Information(sports.sports.courseScore(target.id, target.term))
        is KtorSportsDest.Run -> fetchRun(target, previous)
        is KtorSportsDest.RunRecord -> KtorSportsPageData.Information(sports.sports.runDetail(target.record))
        KtorSportsDest.RunRules -> KtorSportsPageData.Information(sports.sports.runRules())
        is KtorSportsDest.Notices -> KtorSportsPageData.Notices(sports.sports.fitnessNotices(target.page))
        is KtorSportsDest.Notice -> KtorSportsPageData.Document(sports.sports.fitnessNotice(target.id))
        KtorSportsDest.Graduation -> KtorSportsPageData.Information(sports.sports.graduationScore())
        KtorSportsDest.QrCode -> KtorSportsPageData.QrCode(sports.sports.fitnessQrCode())
        is KtorSportsDest.FitnessItem -> KtorSportsPageData.Information(sports.sports.fitnessItem(target.year, target.item))
        KtorSportsDest.Home, KtorSportsDest.Fitness, KtorSportsDest.Standards -> error("No remote page")
    }

    private suspend fun fetchRun(target: KtorSportsDest.Run, previous: KtorSportsPageData?): KtorSportsPageData.Run {
        val enrollYear = runCatching { workspace.platform.enrollYearOf(workspace.epoch, workspace.accountId) }.getOrNull()
        val terms = TermYears.sinceEnroll(sports.sports.runTerms(target.records), enrollYear) { it.name.ifBlank { it.id } }
        val term = target.term.ifBlank { (terms.firstOrNull { it.current } ?: terms.firstOrNull())?.id.orEmpty() }
        if (term.isBlank()) return KtorSportsPageData.Run(terms, "", null, null)
        val strings = DataStrings.current

        var scoreError: String? = null
        val score = try {
            sports.sports.runScore(term)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (e: Exception) {
            if (e is SessionExpiredFailure) throw e
            scoreError = FriendlyError.of(e, strings.ktorSportsReadRunScore)
            null
        }

        var recordsError: String? = null
        val records = try {
            sports.sports.runRecords(term, 1)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (e: Exception) {
            if (e is SessionExpiredFailure) throw e
            recordsError = FriendlyError.of(e, strings.ktorSportsReadRunRecords)
            null
        }

        if (records != null && records.items.isEmpty() && (score?.runCounts?.points ?: 0.0) > 0) {
            recordsError = strings.ktorSportsRecordsMissingDetail
        }

        var calendarError: String? = null
        val start = try {
            terms.firstOrNull { it.id == term }?.let { calendar.start(it) }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (e: Exception) {
            calendarError = FriendlyError.of(e, strings.ktorSportsReadTermStart)
            null
        }

        val previousRun = (previous as? KtorSportsPageData.Run)?.takeIf {
            it.term == term && (it.score != null || it.records != null)
        }
        return if ((scoreError != null || recordsError != null) && previousRun != null &&
            (records == null || previousRun.records != null)
        ) {
            previousRun.copy(
                scoreError = scoreError?.let { strings.ktorSportsShowingCached(it) }
                    ?: previousRun.scoreError.takeIf { previousRun.score == null },
                recordsError = recordsError?.let { strings.ktorSportsShowingCached(it) }
                    ?: previousRun.recordsError.takeIf { previousRun.records == null },
                start = if (calendarError == null) start else previousRun.start,
                calendarError = calendarError,
            )
        } else {
            KtorSportsPageData.Run(terms, term, score, records, recordsError, start, calendarError, scoreError)
        }
    }

    fun moreRecords() {
        val target = destination as? KtorSportsDest.Run ?: return
        val key = cacheKey(target)
        val old = pages[key] ?: return
        val page = old.data as? KtorSportsPageData.Run ?: return
        val records = page.records ?: return
        if (old.loading || busy || !records.hasMore) return
        val epoch = dataEpoch
        pages[key] = old.copy(loading = true, loadingMore = true, error = null)
        scope.launch {
            try {
                val more = sports.sports.runRecords(page.term, records.page + 1)
                if (epoch != dataEpoch || !workspace.isCurrent()) return@launch
                val added = more.items.any { row -> records.items.none { it.id == row.id && it.year == row.year } }
                val merged = records.copy(
                    items = (records.items + more.items).distinctBy { it.id to it.year },
                    page = more.page,
                    hasMore = more.hasMore && added,
                )
                pages[key] = KtorSportsPageState(
                    page.copy(
                        records = merged,
                        recordsError = if (more.hasMore && !added) DataStrings.current.ktorSportsDupPageError else page.recordsError,
                    ),
                )
            } catch (cancel: CancellationException) {
                if (epoch == dataEpoch) pages[key] = old
                throw cancel
            } catch (e: Exception) {
                if (epoch == dataEpoch) {
                    handleFailure(e)
                    pages[key] = old.copy(error = FriendlyError.of(e, DataStrings.current.ktorSportsLoadMoreRecordsAction))
                }
            }
        }
    }

    fun enterFitnessService(moduleName: String, target: KtorSportsDest) {
        if (busy) return
        if (target == KtorSportsDest.Standards) {
            enter(target)
            return
        }
        busy = true
        scope.launch {
            try {
                val module = sports.sports.fitnessModules().firstOrNull {
                    it.name == moduleName || (moduleName == "体测二维码" && it.id == "1415") // l10n-ignore
                }
                if (module?.message?.isNotBlank() == true) {
                    showBriefMessage(module.message)
                } else {
                    busy = false
                    enter(target)
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                handleFailure(e)
                showFailure(FriendlyError.of(e, DataStrings.current.ktorSportsReadModuleStatus))
            } finally {
                busy = false
            }
        }
    }

    fun confirmCourse(detail: SportsCourseDetail, action: SportsCourseAction) {
        if (!busy && !writeUncertain) confirmation = KtorSportsConfirmation(detail, action)
    }

    fun dismissConfirmation() {
        if (!busy) {
            confirmation = null
            confirmError = null
        }
    }

    fun confirmReviewedWrite(expected: PendingKtorSportsWrite? = pendingWrite, recoverUnknown: Boolean = false) {
        if (busy || !(canConfirmWriteReview || (recoverUnknown && canRecoverUnknownWrite))) return
        val strings = DataStrings.current
        try {
            val cleared = expected != null && writeStore.clear(expected)
            pendingWrite = writeStore.read()
            writeUncertain = pendingWrite != null
            reviewedDestination = null
            showBriefMessage(if (cleared) strings.ktorSportsReleasedMsg else strings.ktorSportsReleaseConflictMsg)
        } catch (e: Exception) {
            showFailure(FriendlyError.of(e, strings.ktorSportsReleaseLimit))
        }
    }

    fun submit(passCode: String = "") {
        val selected = confirmation ?: return
        if (busy || writeUncertain) return
        busy = true
        confirmError = null
        val strings = DataStrings.current
        scope.launch {
            var started = false
            var acknowledged = false
            var write: PendingKtorSportsWrite? = null
            try {
                val pendingValue = pendingFor(selected)
                write = pendingValue
                val existing = writeStore.begin(pendingValue)
                if (existing != null) {
                    pendingWrite = existing
                    writeUncertain = true
                    confirmation = null
                    showBriefMessage(strings.ktorSportsPendingWriteOtherPage)
                    return@launch
                }
                pendingWrite = pendingValue
                started = true
                reviewedDestination = null
                dataEpoch++
                pages.keys.toList().forEach { key ->
                    pages[key] = pages.getValue(key).copy(loading = false, loadingMore = false)
                }
                sports.sports.courseAction(selected.detail, selected.action, passCode)
                acknowledged = true
                writeStore.finish(pendingValue, clear = true)
                pendingWrite = writeStore.read()
                writeUncertain = pendingWrite != null
                confirmation = null
                dataEpoch++
                pages.clear()
                showBriefMessage(strings.ktorSportsActionSuccess)
            } catch (cancel: CancellationException) {
                writeUncertain = pendingWrite != null
                throw cancel
            } catch (e: Exception) {
                handleFailure(e)
                if (started && (acknowledged || e is SportsWriteUncertainException || !workspace.isCurrent())) {
                    writeUncertain = true
                    confirmation = null
                } else if (started) {
                    try {
                        write?.let { writeStore.finish(it, clear = true) }
                        pendingWrite = writeStore.read()
                        writeUncertain = pendingWrite != null
                    } catch (_: Exception) {
                        writeUncertain = true
                        confirmation = null
                    }
                }
                val message = FriendlyError.of(e, strings.ktorSportsCourseBusinessAction)
                if (confirmation != null) confirmError = message else showBriefMessage(message)
            } finally {
                if (started) write?.let { writeStore.finish(it) }
                busy = false
            }
            if (!writeUncertain) load()
        }
    }

    private suspend fun pendingFor(selected: KtorSportsConfirmation): PendingKtorSportsWrite = PendingKtorSportsWrite(
        kind = if (selected.action == SportsCourseAction.FAVORITE) "favorite" else "course",
        id = selected.detail.course.id,
        term = selected.detail.termId,
        before = if (selected.action == SportsCourseAction.FAVORITE) {
            selected.detail.favorite.toString()
        } else {
            sports.sports.courses(selected.detail.termId, SportsCourseList.MINE)
                .items.any { it.id == selected.detail.course.id }.toString()
        },
        attempt = randomAttemptId(),
    )

    private fun handleFailure(error: Exception) {
        if (error is SessionExpiredFailure) authExpired = true
    }
}

// ── Entry Point (backwards-compatible signature) ────────────────────────────

/** 鸿蒙端校园体育聚合页：对齐 Android 多级目录架构，保留防误触黑屏、后台定位实验桥与实况窗。 */
@Composable
internal fun KtorCampusSportsPage(context: KtorPageContext) {
    if (context.isDemo) return KtorNoDemoPage(DataStrings.current.ktorSportsTitleHome, context)
    KtorSiteGate(context, LoginType.FITNESS) { workspace ->
        KtorCampusSportsContent(context, workspace)
    }
}

@Composable
private fun KtorCampusSportsContent(
    context: KtorPageContext,
    workspace: KtorWorkspace,
) {
    val sports = remember(workspace) { KtorSports(workspace.accounts, workspace.epoch) }
    val plugins = rememberKtorPlugins(context)
    val authExpiry = LocalAuthExpiry.current
    val scope = rememberCoroutineScope()
    val dataStrings = DataStrings.current
    val commonStrings = CommonStrings.current

    val writeStore = remember(workspace.accountId) { KtorSportsWriteStore.forAccount(workspace.accountId) }
    val calendar = remember(workspace) {
        SportsScheduleCalendar(
            cache = workspace.cache,
            source = { workspace.accounts.timetable(workspace.epoch, interactive = false) },
            isCurrent = { workspace.isCurrent() },
        )
    }
    val controller = remember(workspace, sports, writeStore, calendar) {
        KtorSportsController(workspace, sports, writeStore, calendar, scope)
    }

    LaunchedEffect(controller.authExpired) {
        if (controller.authExpired) {
            controller.consumeAuthExpiry()
            authExpiry.onAuthExpired(AppRoute.Fitness, context.back)
        }
    }

    var activeRunEntry by remember(workspace) { mutableStateOf<String?>(null) }
    var startingRun by remember(workspace) { mutableStateOf(false) }
    var bgBridgeEnabled by remember(workspace) { mutableStateOf(workspace.platform.sportsBgLocationBridgeEnabled()) }
    var confirmEnableBgBridge by remember { mutableStateOf(false) }

    val directoryStates = rememberSaveableStateHolder()
    val moduleStates = key(controller.moduleVisit) { rememberSaveableStateHolder() }

    val startLiveRun: () -> Unit = {
        if (!startingRun && !controller.busy) {
            startingRun = true
            scope.launch {
                try {
                    val result = sports.runEntry(workspace.accountId)
                    if (!workspace.isCurrent()) return@launch
                    result.fold(
                        onSuccess = { entry -> activeRunEntry = entry },
                        onFailure = { err -> showFailure(err.message ?: dataStrings.ktorActionFailedRetry) },
                    )
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (e: Exception) {
                    if (e is SessionExpiredFailure) {
                        authExpiry.onAuthExpired(AppRoute.Fitness, context.back)
                    } else {
                        showFailure(FriendlyError.of(e, dataStrings.ktorSportsStartRunAction))
                    }
                } finally {
                    startingRun = false
                }
            }
        }
    }

    val openPortalWeb: () -> Unit = {
        context.open(AppRoute.Browser(SportsRunWeb.ORIGIN))
    }

    val liveRun = activeRunEntry != null
    BackHandler(enabled = !liveRun) {
        controller.back(context.back)
    }

    val target = controller.destination
    val isDirectory = target == KtorSportsDest.Home
    val frame = KtorSportsNavFrame(
        destination = target,
        depth = controller.navigationDepth + if (liveRun) 1 else 0,
        visit = if (isDirectory && !liveRun) 0 else controller.moduleVisit,
        savedStates = if (isDirectory && !liveRun) directoryStates else moduleStates,
        liveRun = liveRun,
    )
    val seeThrough = drillSeeThrough()

    AnimatedContent(
        targetState = frame,
        modifier = Modifier.fillMaxSize(),
        transitionSpec = {
            if (initialState.liveRun || targetState.liveRun) {
                // Avoid alpha transitions over the native WebGL WebView surface.
                EnterTransition.None togetherWith ExitTransition.None
            } else {
                drillTransform(initialState.depth, targetState.depth, seeThrough)
            }
        },
        contentKey = { it.key },
        label = "ktorSportsPage",
    ) { shown ->
        shown.savedStates.SaveableStateProvider(if (shown.liveRun) "live_run" else shown.destination.panelKey()) {
            when {
                shown.liveRun -> {
                    val entry = activeRunEntry
                    if (entry != null) {
                        KtorSportsRunView(
                            workspace = workspace,
                            entry = entry,
                            readWebUi = { runCatching { plugins.readSportsRunUi() }.getOrNull() },
                            bgBridgeEnabled = bgBridgeEnabled,
                            onRequestEnableBgBridge = { confirmEnableBgBridge = true },
                            onDisableBgBridge = {
                                workspace.platform.setSportsBgLocationBridgeEnabled(false)
                                bgBridgeEnabled = false
                            },
                            onOpenWebFallback = openPortalWeb,
                            onClose = { ran ->
                                activeRunEntry = null
                                if (ran && workspace.isCurrent()) {
                                    controller.load(refresh = true)
                                }
                            },
                        )
                    }
                }
                shown.destination == KtorSportsDest.Fitness -> {
                    FitnessScreen(
                        source = sports.fitness,
                        onBack = { controller.back(context.back) },
                        onScoreLoaded = { year, score ->
                            if (workspace.isCurrent()) {
                                val stat = fitnessHomeStat(year.name, score)
                                MobileHomeSummaries.push(workspace.cache, AppRoute.Fitness, stat.value, stat.detail, stat.lines)
                            }
                        },
                        onItemClick = { year, item ->
                            controller.open(KtorSportsDest.FitnessItem(year.yearNum, item))
                        },
                    )
                }
                else -> {
                    KtorSportsPageScaffold(
                        controller = controller,
                        target = shown.destination,
                        bgBridgeEnabled = bgBridgeEnabled,
                        onToggleBgBridge = { enabled ->
                            if (enabled) confirmEnableBgBridge = true
                            else {
                                workspace.platform.setSportsBgLocationBridgeEnabled(false)
                                bgBridgeEnabled = false
                            }
                        },
                        onBack = context.back,
                        onOpenWeb = context::openWeb,
                        onOpenPortalWeb = openPortalWeb,
                        onStartRun = startLiveRun,
                    )
                }
            }
        }
    }

    // ── 实验性后台定位桥确认对话框（HarmonyOS 特有） ──
    RoundDialog(
        show = confirmEnableBgBridge,
        title = dataStrings.ktorSportsBgBridgeDialogTitle,
        summary = dataStrings.ktorSportsBgBridgeDialogBody,
        onDismissRequest = { confirmEnableBgBridge = false },
    ) {
        DialogButtons(
            confirm = dataStrings.ktorSportsBgBridgeConfirm,
            onConfirm = {
                confirmEnableBgBridge = false
                workspace.platform.setSportsBgLocationBridgeEnabled(true)
                bgBridgeEnabled = true
            },
            cancel = commonStrings.cancel,
            onCancel = { confirmEnableBgBridge = false },
        )
    }
}

// ── Shared Subpage Scaffold ─────────────────────────────────────────────────

@Composable
private fun KtorSportsPageScaffold(
    controller: KtorSportsController,
    target: KtorSportsDest,
    bgBridgeEnabled: Boolean,
    onToggleBgBridge: (Boolean) -> Unit,
    onBack: () -> Unit,
    onOpenWeb: (String) -> Unit,
    onOpenPortalWeb: () -> Unit,
    onStartRun: () -> Unit,
) {
    val s = DataStrings.current
    val state = controller.stateFor(target)
    val runTerm = (state.data as? KtorSportsPageData.Run)?.term ?: (target as? KtorSportsDest.Run)?.term.orEmpty()
    var runKind by rememberSaveable(runTerm) { mutableStateOf<SportsRunKind?>(null) }
    var runMonth by rememberSaveable(runTerm) { mutableStateOf("") }
    var standardSex by rememberSaveable(target.panelKey()) { mutableStateOf(FitnessStandardSex.MALE) }
    var standardYear by rememberSaveable(target.panelKey()) { mutableStateOf(FitnessStandardYear.JUNIOR) }
    var releaseCandidate by remember(controller) { mutableStateOf<PendingKtorSportsWrite?>(null) }
    var schoolRecordsChecked by remember(controller, releaseCandidate) { mutableStateOf(false) }
    var releaseRiskAccepted by remember(controller, releaseCandidate) { mutableStateOf(false) }

    val scroll = rememberGlassTopAppBarScrollBehavior()
    val listState = if (target is KtorSportsDest.Run) {
        val lists = key(runTerm) { rememberLazyListState() to rememberLazyListState() }
        (if (target.records) lists.second else lists.first).also { ReportScrollPosition(it, scroll) }
    } else {
        rememberReportedLazyListState(scroll)
    }

    val runOptions = (target as? KtorSportsDest.Run)?.let { state.data as? KtorSportsPageData.Run ?: controller.runOptions() }
    val courseOptions = (target as? KtorSportsDest.Courses)?.let { (state.data as? KtorSportsPageData.Courses)?.value ?: controller.courseOptions() }
    val terms = runOptions?.terms ?: courseOptions?.terms.orEmpty()
    val selectedTerm = when (target) {
        is KtorSportsDest.Run -> target.term.ifBlank { runOptions?.term.orEmpty() }
        is KtorSportsDest.Courses -> target.term.ifBlank { courseOptions?.termId.orEmpty() }
        else -> ""
    }

    PageScaffold(
        title = target.title(),
        subtitle = terms.firstOrNull { it.id == selectedTerm }?.name,
        onBack = { controller.back(onBack) },
        scrollBehavior = scroll,
        actions = {
            if (target is KtorSportsDest.Run) {
                GlassToolbarActionButton(onClick = { controller.open(KtorSportsDest.RunRules) }) {
                    Icon(Icons.Outlined.Info, contentDescription = s.ktorSportsRunRulesDesc)
                }
            }
            if (terms.size > 1) {
                var termMenuOpen by remember { mutableStateOf(false) }
                GlassIconMenu(
                    expanded = termMenuOpen,
                    onExpandedChange = { termMenuOpen = it },
                    icon = { Icon(Icons.Filled.DateRange, contentDescription = s.ktorSportsSwitchTermDesc) },
                ) {
                    terms.forEach { term ->
                        option(term.name, selected = term.id == selectedTerm, enabled = !controller.busy) {
                            if (term.id == selectedTerm) return@option
                            when (target) {
                                is KtorSportsDest.Run -> controller.open(target.copy(term = term.id), replace = true)
                                is KtorSportsDest.Courses -> controller.open(target.copy(term = term.id), replace = true)
                                else -> Unit
                            }
                        }
                    }
                }
            }
            if (target == KtorSportsDest.Home || target is KtorSportsDest.Courses) {
                GlassToolbarActionButton(onClick = onOpenPortalWeb) {
                    Icon(Icons.Outlined.OpenInNew, contentDescription = s.ktorSportsOpenInWeb)
                }
            }
        },
        bottomContent = if (target is KtorSportsDest.Run) {
            {
                DockedPageTabs(
                    tabs = listOf(s.ktorSportsTabRunScore, s.ktorSportsTabRunRecords),
                    selectedTabIndex = if (target.records) 1 else 0,
                    onTabSelected = { idx ->
                        val records = idx == 1
                        if (records != target.records) {
                            controller.open(target.copy(term = selectedTerm, records = records), replace = true)
                        }
                    },
                )
            }
        } else {
            null
        },
    ) { page ->
        val top = page.top
        DropRefresh(
            refreshing = state.loading && !state.loadingMore && state.data != null,
            onRefresh = { controller.load(refresh = true) },
            scrollBehavior = scroll,
            topPadding = top,
            modifier = Modifier.fillMaxSize(),
        ) {
            PageList(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = top + 12.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (controller.writeUncertain) {
                    item("pending-write") {
                        NoticeBar(
                            text = if (controller.unknownWrite) s.ktorSportsUnknownWriteBody else s.ktorSportsPendingWriteBody,
                            title = s.ktorSportsPendingWriteTitle,
                            tone = NoticeTone.Warning,
                            trailing = controller.writeReleaseCandidate?.let { candidate ->
                                {
                                    PillButton(
                                        text = if (controller.unknownWrite) s.ktorSportsRecoverLog else s.ktorSportsReleaseLimit,
                                        onClick = { releaseCandidate = candidate },
                                        small = true,
                                    )
                                }
                            },
                        )
                    }
                }
                if (target == KtorSportsDest.Home) {
                    item("live-run") { SportsStartRunButton(onStartRun) { controller.busy } }
                    sportsServiceDirectory(sportsHomeGroups(controller, s), !controller.busy)
                }
                if (target == KtorSportsDest.Standards) {
                    sportsFitnessStandards(
                        sex = standardSex,
                        year = standardYear,
                        onSex = { standardSex = it },
                        onYear = { standardYear = it },
                    )
                }
                if (target is KtorSportsDest.Courses) {
                    sportsCourseFilters(courseOptions?.termId.orEmpty(), target, controller)
                }
                if (state.loading && state.data == null) {
                    item("loading") {
                        SkeletonList(
                            Modifier.semantics { contentDescription = s.ktorSportsLoadingSection },
                            rows = 4,
                            rowHeight = 96.dp,
                        )
                    }
                }
                state.error?.let { message ->
                    item("page-error") {
                        ErrorState(message, onRetry = { controller.load(refresh = true) })
                    }
                }
                when (val data = state.data) {
                    is KtorSportsPageData.Notices -> if (target is KtorSportsDest.Notices) {
                        sportsFitnessNotices(data.value, target, controller)
                    }
                    is KtorSportsPageData.Document -> item("notice-doc") {
                        SportsDocument(data.value, onOpenWeb)
                    }
                    is KtorSportsPageData.QrCode -> item("fitness-qr") {
                        SportsQrCodePlate(data.value)
                    }
                    is KtorSportsPageData.Courses -> if (target is KtorSportsDest.Courses) {
                        sportsCoursesList(data.value, target, controller)
                    }
                    is KtorSportsPageData.Course -> sportsCourseDetail(data.value, controller)
                    is KtorSportsPageData.Information -> item("info-block") {
                        if (target == KtorSportsDest.RunRules || target is KtorSportsDest.RunRecord) {
                            RunInformation(data.value, rules = target == KtorSportsDest.RunRules)
                        } else {
                            SportsFields(data.value.fields, data.value.title)
                        }
                    }
                    is KtorSportsPageData.Run -> if (target is KtorSportsDest.Run) {
                        sportsRunContent(
                            page = data,
                            target = target,
                            controller = controller,
                            kind = runKind,
                            onKind = { runKind = it },
                            month = runMonth,
                            onMonth = { runMonth = it },
                            bgBridgeEnabled = bgBridgeEnabled,
                            onToggleBgBridge = onToggleBgBridge,
                        )
                    }
                    null -> Unit
                }
            }
        }

        SportsConfirmationDialog(controller)

        RoundDialog(
            show = releaseCandidate != null,
            title = s.ktorSportsReleaseDialogTitle,
            onDismissRequest = { releaseCandidate = null },
        ) {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(if (controller.unknownWrite) s.ktorSportsReleaseUnknownBody else s.ktorSportsReleaseKnownBody)
                Text(s.ktorSportsReleaseRiskNote, style = DzhzTheme.type.small, color = DzhzTheme.colors.muted)
                ChoiceTile(
                    text = s.ktorSportsReleaseCheckVerified,
                    selected = schoolRecordsChecked,
                    multiple = true,
                    onClick = { schoolRecordsChecked = !schoolRecordsChecked },
                )
                ChoiceTile(
                    text = s.ktorSportsReleaseCheckRisk,
                    selected = releaseRiskAccepted,
                    multiple = true,
                    onClick = { releaseRiskAccepted = !releaseRiskAccepted },
                )
                DialogButtons(
                    confirm = s.ktorSportsReleaseConfirm,
                    onConfirm = {
                        val candidate = releaseCandidate
                        releaseCandidate = null
                        controller.confirmReviewedWrite(candidate, recoverUnknown = candidate?.kind == "unknown")
                    },
                    cancel = s.ktorSportsReleaseCancel,
                    onCancel = { releaseCandidate = null },
                    danger = true,
                    enabled = schoolRecordsChecked && releaseRiskAccepted && !controller.busy,
                )
            }
        }
    }
}

// ── Home Directory (1:1 Android SportsServiceDirectory) ─────────────────────

private data class SportsServiceEntry(
    val title: String,
    val summary: String,
    val icon: ImageVector,
    val onOpen: () -> Unit,
)

private data class SportsServiceGroupEntry(
    val title: String,
    val color: Color,
    val services: List<SportsServiceEntry>,
)

private fun sportsHomeGroups(
    controller: KtorSportsController,
    s: com.xjtu.toolbox.data.l10n.DataStringsTable,
): List<SportsServiceGroupEntry> {
    fun fitness(title: String, summary: String, icon: ImageVector, target: KtorSportsDest, module: String) =
        SportsServiceEntry(title, summary, icon) { controller.enterFitnessService(module, target) }

    return listOf(
        SportsServiceGroupEntry(
            title = s.ktorSportsDirRun,
            color = runGroupColor,
            services = listOf(
                SportsServiceEntry(s.ktorSportsDirRunScores, s.ktorSportsDirRunScoresSub, Icons.Filled.BarChart) {
                    controller.enter(KtorSportsDest.Run())
                },
                SportsServiceEntry(s.ktorSportsDirRunRules, s.ktorSportsDirRunRulesSub, Icons.Filled.FactCheck) {
                    controller.enter(KtorSportsDest.RunRules)
                },
            ),
        ),
        SportsServiceGroupEntry(
            title = s.ktorSportsDirFitness,
            color = fitnessGroupColor,
            services = listOf(
                fitness(s.ktorSportsTitleFitness, s.ktorSportsDirFitnessScoresSub, Icons.Filled.Assessment, KtorSportsDest.Fitness, "一年多测成绩"), // l10n-ignore
                fitness(s.ktorSportsTitleGraduation, s.ktorSportsDirFitnessGradSub, Icons.Outlined.School, KtorSportsDest.Graduation, "毕业分数"), // l10n-ignore
                SportsServiceEntry(s.ktorSportsDirStandards, s.ktorSportsDirStandardsSub, Icons.Filled.Timeline) {
                    controller.enter(KtorSportsDest.Standards)
                },
                fitness(s.ktorSportsTitleNotices, s.ktorSportsDirNoticesSub, Icons.Outlined.Campaign, KtorSportsDest.Notices(), "体测公告"), // l10n-ignore
                fitness(s.ktorSportsTitleQrcode, s.ktorSportsDirQrSub, Icons.Filled.QrCode, KtorSportsDest.QrCode, "体测二维码"), // l10n-ignore
            ),
        ),
        SportsServiceGroupEntry(
            title = s.ktorSportsTitleCourses,
            color = courseGroupColor,
            services = listOf(
                SportsServiceEntry(s.ktorSportsDirCourseQuery, s.ktorSportsDirCourseQuerySub, Icons.Filled.SportsGymnastics) {
                    controller.enter(KtorSportsDest.Courses())
                },
            ),
        ),
    )
}

private fun LazyListScope.sportsServiceDirectory(groups: List<SportsServiceGroupEntry>, enabled: Boolean) {
    groups.forEach { group ->
        item(key = group.title) {
            SportsDirectorySection(group, enabled)
        }
    }
}

@Composable
private fun SportsStartRunButton(onStartRun: () -> Unit, busy: () -> Boolean) {
    val s = DataStrings.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(s.ktorSportsDirLiveRunNote, style = DzhzTheme.type.note, color = DzhzTheme.colors.muted)
        PillButton(
            onClick = { if (!busy()) onStartRun() },
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            primary = true,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Filled.DirectionsRun, contentDescription = null, modifier = Modifier.size(20.dp), tint = DzhzTheme.colors.onAccent)
                Text(s.ktorSportsDirStartLiveRun, color = DzhzTheme.colors.onAccent)
            }
        }
    }
}

@Composable
private fun SportsDirectorySection(group: SportsServiceGroupEntry, enabled: Boolean) {
    val s = DataStrings.current
    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SportsSectionTitle(group.title)
        SolidCard(Modifier.fillMaxWidth()) {
            group.services.forEach { service ->
                ListRow(
                    title = service.title,
                    note = service.summary,
                    leading = { IconTile(service.icon, group.color, size = 40.dp) },
                    chevron = true,
                    titleLines = Int.MAX_VALUE,
                    noteLines = Int.MAX_VALUE,
                    onClickLabel = s.ktorSportsDirOpenService(service.title),
                    onClick = service.onOpen.takeIf { enabled },
                )
            }
        }
    }
}

// ── Fitness Subpages: Notices, Document, QR, Standards ─────────────────────

private fun LazyListScope.sportsFitnessNotices(
    rows: List<SportsFitnessRecord>,
    target: KtorSportsDest.Notices,
    controller: KtorSportsController,
) {
    val s = DataStrings.current
    if (rows.isEmpty()) item("notices-empty") { EmptyState(s.ktorSportsFitnessNoticesEmpty) }
    else item("notices-head") { SportsSectionTitle(s.ktorSportsFitnessSchoolNotices) }
    itemsIndexed(rows, key = { index, row -> "${row.id}_$index" }) { _, row ->
        SportsChoice(row.title, row.summary, onClick = { controller.open(KtorSportsDest.Notice(row.id)) })
    }
    val hasPrevious = target.page > 1
    val hasNext = rows.size >= 10
    if (hasPrevious || hasNext) {
        item("notices-pager") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (hasPrevious) {
                    PillButton(
                        text = s.ktorSportsFitnessPrevPage,
                        onClick = { controller.open(target.copy(page = target.page - 1), replace = true) },
                        modifier = Modifier.weight(1f),
                        small = true,
                    )
                }
                if (hasNext) {
                    PillButton(
                        text = s.ktorSportsFitnessNextPage,
                        onClick = { controller.open(target.copy(page = target.page + 1), replace = true) },
                        modifier = Modifier.weight(1f),
                        small = true,
                    )
                }
            }
        }
    }
}

@Composable
private fun SportsDocument(document: SportsFitnessDocument, onOpenWeb: (String) -> Unit) {
    val s = DataStrings.current
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SportsFields(document.information.fields, document.information.title)
        if (document.links.isNotEmpty()) SportsSectionTitle(s.ktorSportsFitnessAttachments)
        document.links.forEachIndexed { index, raw ->
            val parsed = runCatching { Url(raw) }.getOrNull()
            if (parsed != null && parsed.protocol == URLProtocol.HTTPS && parsed.host.isNotBlank()) {
                val tail = parsed.segments.lastOrNull { it.isNotBlank() }.orEmpty()
                SportsChoice(
                    title = s.ktorSportsFitnessAttachmentIdx(index + 1),
                    summary = tail,
                    onClick = { onOpenWeb(raw) },
                    icon = Icons.Outlined.AttachFile,
                )
            }
        }
    }
}

@Composable
private fun SportsQrCodePlate(value: String) {
    val s = DataStrings.current
    var matrix by remember(value) { mutableStateOf<CodeMatrix?>(null) }
    var failed by remember(value) { mutableStateOf(false) }

    LaunchedEffect(value) {
        failed = false
        matrix = null
        val encoded = withContext(Dispatchers.Default) { qrCodeModules(value) }
        if (encoded == null) failed = true else matrix = encoded
    }

    when {
        failed -> ErrorState(s.ktorSportsFitnessQrFailed, compact = true)
        matrix != null -> {
            val dots = remember(matrix) {
                val m = matrix!!
                CodeDots(m.width, m.height) { x, y -> m[x, y] }
            }
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                CodePlate(value) {
                    CodePicture(dots, Modifier.size(240.dp), quiet = 1)
                    Text(s.ktorSportsFitnessStudentId(value), style = DzhzTheme.type.small)
                }
            }
        }
        else -> Box(Modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) {
            LoadingState(message = null, compact = true)
        }
    }
}

private fun LazyListScope.sportsFitnessStandards(
    sex: FitnessStandardSex,
    year: FitnessStandardYear,
    onSex: (FitnessStandardSex) -> Unit,
    onYear: (FitnessStandardYear) -> Unit,
) {
    item("std-hero") {
        val s = DataStrings.current
        SportsHero(s.ktorSportsStdHeroTitle, "100 + 20", s.ktorSportsStdHeroSub)
    }
    item("std-weights") {
        val s = DataStrings.current
        val primary = DzhzTheme.colors.accent
        val summary = DzhzTheme.colors.muted
        val weights = listOf(
            s.ktorSportsStdItemBmi to 15,
            s.ktorSportsStdItemVital to 15,
            s.ktorSportsStdItemSprint to 20,
            s.ktorSportsStdItemSitReach to 10,
            s.ktorSportsStdItemLongJump to 10,
            s.ktorSportsStdItemStrength to 10,
            s.ktorSportsStdItemEndurance to 20,
        )
        SportsCard {
            Text(s.ktorSportsStdWeightsTitle, style = DzhzTheme.type.body, fontWeight = FontWeight.SemiBold)
            weights.forEach { (name, weight) ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(name, Modifier.weight(1f), style = DzhzTheme.type.small)
                        Text("$weight%", style = DzhzTheme.type.small, fontWeight = FontWeight.SemiBold)
                    }
                    Canvas(
                        Modifier.fillMaxWidth().height(7.dp).semantics {
                            contentDescription = s.ktorSportsStdWeightCd(name, weight)
                        },
                    ) {
                        drawRoundRect(primary.copy(alpha = 0.10f), cornerRadius = CornerRadius(size.height / 2))
                        drawRoundRect(primary, size = size.copy(width = size.width * weight / 20f), cornerRadius = CornerRadius(size.height / 2))
                    }
                }
            }
            Text(s.ktorSportsStdWeightsNote, style = DzhzTheme.type.note, color = summary)
        }
    }
    item("std-grades") {
        val s = DataStrings.current
        val primary = DzhzTheme.colors.accent
        val tones = SemanticColors.current
        SportsCard {
            Text(s.ktorSportsStdGradeTitle, style = DzhzTheme.type.body, fontWeight = FontWeight.SemiBold)
            listOf(
                Triple(s.ktorSportsStdGradeExc, s.ktorSportsStdGradeExcRange, tones.success.foreground),
                Triple(s.ktorSportsStdGradeGood, s.ktorSportsStdGradeGoodRange, primary),
                Triple(s.ktorSportsStdGradePass, s.ktorSportsStdGradePassRange, tones.warning.foreground),
                Triple(s.ktorSportsStdGradeFail, s.ktorSportsStdGradeFailRange, DzhzTheme.colors.danger),
            ).forEach { (label, range, color) ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Dot(color)
                    Text(label, Modifier.weight(1f), style = DzhzTheme.type.small)
                    Text(range, style = DzhzTheme.type.small)
                }
            }
            Text(s.ktorSportsStdGradeNote, style = DzhzTheme.type.note, color = DzhzTheme.colors.muted)
        }
    }
    item("std-bonus-title") {
        SportsSectionTitle(DataStrings.current.ktorSportsStdBonusTitle)
    }
    item("std-sex") {
        val s = DataStrings.current
        SportsFilters(listOf(s.ktorSportsStdMale, s.ktorSportsStdFemale), sex.ordinal) {
            onSex(FitnessStandardSex.entries[it])
        }
    }
    item("std-year") {
        val s = DataStrings.current
        SportsFilters(listOf(s.ktorSportsStdLowerYears, s.ktorSportsStdUpperYears), year.ordinal) {
            onYear(FitnessStandardYear.entries[it])
        }
    }
    item("std-bonus-table") {
        val s = DataStrings.current
        val primary = DzhzTheme.colors.accent
        val strength = if (sex == FitnessStandardSex.MALE) s.ktorSportsStdPullup else s.ktorSportsStdSitup
        val run = if (sex == FitnessStandardSex.MALE) s.ktorSportsStdRunMale else s.ktorSportsStdRunFemale
        SportsCard {
            Text(s.ktorSportsStdBonusHint, style = DzhzTheme.type.small)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(s.ktorSportsStdBonusCol, Modifier.width(42.dp), style = DzhzTheme.type.note)
                Text(s.ktorSportsStdStrengthCol(strength), Modifier.weight(1f), style = DzhzTheme.type.note)
                Text(s.ktorSportsStdRunCol(run), Modifier.weight(1f), style = DzhzTheme.type.note)
            }
            fitnessBonusThresholds(sex, year).asReversed().forEach { row ->
                SectionDivider(0.dp, 0.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("+${row.bonus}", Modifier.width(42.dp), color = primary, fontWeight = FontWeight.SemiBold)
                    Text("≥ ${row.repetitions}", Modifier.weight(1f), style = DzhzTheme.type.small)
                    Text("≤ ${sportsMinutes(row.runSeconds)}", Modifier.weight(1f), style = DzhzTheme.type.small)
                }
            }
        }
    }
    item("std-calc") {
        val s = DataStrings.current
        val strength = if (sex == FitnessStandardSex.MALE) s.ktorSportsStdPullup else s.ktorSportsStdSitup
        val run = if (sex == FitnessStandardSex.MALE) s.ktorSportsStdRunMale else s.ktorSportsStdRunFemale
        FitnessBonusCalculator(sex, year, strength, run)
    }
    item("std-grad") {
        val s = DataStrings.current
        SportsCard {
            Text(s.ktorSportsStdGradTitle, style = DzhzTheme.type.body, fontWeight = FontWeight.SemiBold)
            Text(s.ktorSportsStdGradFormula, style = DzhzTheme.type.small)
            Text(s.ktorSportsStdGradNote, style = DzhzTheme.type.note, color = DzhzTheme.colors.muted)
        }
    }
}

@Composable
private fun FitnessBonusCalculator(
    sex: FitnessStandardSex,
    year: FitnessStandardYear,
    strength: String,
    run: String,
) {
    val s = DataStrings.current
    var base by rememberSaveable(sex, year) { mutableStateOf("") }
    var repetitions by rememberSaveable(sex, year) { mutableStateOf("") }
    var time by rememberSaveable(sex, year) { mutableStateOf("") }
    val baseValue = base.toDoubleOrNull()?.takeIf { it.isFinite() && it in 0.0..100.0 }
    val repValue = repetitions.toIntOrNull()?.takeIf { it in 0..10_000 }
    val seconds = sportsRunSeconds(time)
    val valid = (base.isBlank() || baseValue != null) &&
        (repetitions.isBlank() || repValue != null) &&
        (time.isBlank() || seconds != null)
    val bonus = fitnessExtraPoints(sex, year, repValue, seconds)

    SportsCard {
        Text(s.ktorSportsStdCalcTitle, style = DzhzTheme.type.body, fontWeight = FontWeight.SemiBold)
        TextField(base, { base = it }, label = s.ktorSportsStdCalcBase, singleLine = true, modifier = Modifier.fillMaxWidth())
        TextField(repetitions, { repetitions = it }, label = s.ktorSportsStdCalcReps(strength), singleLine = true, modifier = Modifier.fillMaxWidth())
        TextField(time, { time = it }, label = s.ktorSportsStdCalcTime(run), singleLine = true, modifier = Modifier.fillMaxWidth())
        if (!valid) {
            Text(s.ktorSportsStdCalcInvalid, color = DzhzTheme.colors.danger, style = DzhzTheme.type.note)
        } else if (repetitions.isNotBlank() || time.isNotBlank()) {
            Text(
                s.ktorSportsStdCalcBonusLine(bonus.first, bonus.second, bonus.first + bonus.second),
                style = DzhzTheme.type.small,
                fontWeight = FontWeight.SemiBold,
            )
            baseValue?.let {
                val total = it + bonus.first + bonus.second
                val grade = localizedStandardGrade(total, s)
                Text(s.ktorSportsStdCalcTotalLine(sportsPoints(total), grade), color = DzhzTheme.colors.accent)
            }
        }
        Text(s.ktorSportsStdCalcNote, style = DzhzTheme.type.note, color = DzhzTheme.colors.muted)
    }
}

private fun localizedStandardGrade(score: Double, s: com.xjtu.toolbox.data.l10n.DataStringsTable): String = when {
    !score.isFinite() || score < 0 || score > 120 -> s.ktorSportsStdGradeInvalid
    score >= 90 -> s.ktorSportsStdGradeExc
    score >= 80 -> s.ktorSportsStdGradeGood
    score >= 60 -> s.ktorSportsStdGradePass
    else -> s.ktorSportsStdGradeFail
}

// ── Run Subpages: Dashboard, Week Calendar, Records, Rules ──────────────────

private fun LazyListScope.sportsRunContent(
    page: KtorSportsPageData.Run,
    target: KtorSportsDest.Run,
    controller: KtorSportsController,
    kind: SportsRunKind?,
    onKind: (SportsRunKind?) -> Unit,
    month: String,
    onMonth: (String) -> Unit,
    bgBridgeEnabled: Boolean,
    onToggleBgBridge: (Boolean) -> Unit,
) {
    val s = DataStrings.current
    if (page.term.isBlank()) {
        item("run-no-terms") { EmptyState(s.ktorSportsRunNoTerms) }
        return
    }
    if (!target.records) {
        sportsRunOverview(page, target, controller, bgBridgeEnabled, onToggleBgBridge)
    } else {
        sportsRunRecords(page, controller, kind, onKind, month, onMonth)
    }
}

private fun LazyListScope.sportsRunOverview(
    page: KtorSportsPageData.Run,
    target: KtorSportsDest.Run,
    controller: KtorSportsController,
    bgBridgeEnabled: Boolean,
    onToggleBgBridge: (Boolean) -> Unit,
) {
    val s = DataStrings.current
    page.scoreError?.let { message ->
        item("run-score-error") {
            RunQueryNotice(s.ktorSportsRunScoreStale, message) { controller.load(refresh = true) }
        }
    }
    page.score?.let { score ->
        item("run-dashboard") {
            SportsRunDashboard(
                page = page,
                onRecords = { controller.open(target.copy(term = page.term, records = true), replace = true) },
                onLoadMore = if (page.records?.hasMore == true) controller::moreRecords else null,
                loading = controller.state.loading,
            )
        }
        if (score.fields.isNotEmpty()) {
            item("run-school-score") {
                var expanded by rememberSaveable(page.term) { mutableStateOf(false) }
                SolidCard(Modifier.fillMaxWidth()) {
                    ExpandRow(
                        title = s.ktorSportsRunSchoolStats,
                        expanded = expanded,
                        onToggle = { expanded = !expanded },
                        trailing = {
                            Text(
                                if (expanded) s.ktorSportsRunCollapse else s.ktorSportsRunExpand,
                                style = DzhzTheme.type.note,
                                color = DzhzTheme.colors.muted,
                            )
                        },
                    ) {
                        Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
                            RunInformationFields(score.fields)
                        }
                    }
                }
            }
        }
    }
    page.recordsError?.let { message ->
        item("run-records-err-ov") {
            RunQueryNotice(
                title = if (page.records == null) s.ktorSportsRunRecordsUnavail else s.ktorSportsRunRecordsCheck,
                message = message,
                onRetry = { controller.load(refresh = true) },
            )
        }
    }
    // HarmonyOS experimental background location bridge setting
    item("run-bg-bridge") {
        SolidCard(Modifier.fillMaxWidth()) {
            SwitchPreference(
                title = s.ktorSportsBgBridgeTitle,
                summary = if (bgBridgeEnabled) s.ktorSportsBgBridgeOn else s.ktorSportsBgBridgeOff,
                checked = bgBridgeEnabled,
                onCheckedChange = onToggleBgBridge,
                startAction = {
                    Icon(
                        Icons.Outlined.LocationOn,
                        contentDescription = null,
                        tint = if (bgBridgeEnabled) DzhzTheme.colors.accent else DzhzTheme.colors.muted,
                    )
                },
            )
        }
    }
}

@Composable
private fun SportsRunDashboard(
    page: KtorSportsPageData.Run,
    today: LocalDate = todayOnCampus(),
    onRecords: (() -> Unit)? = null,
    onLoadMore: (() -> Unit)? = null,
    loading: Boolean = false,
) {
    val s = DataStrings.current
    val score = page.score ?: return
    if (score.fields.any { it.value.trim() == "免跑" }) { // l10n-ignore
        SportsCard { RunInformationFields(listOf(SportsField(s.ktorSportsOvSchoolScore, s.ktorSportsOvExempt))) }
        return
    }
    val counts = score.runCounts
    if (counts == null) {
        SportsCard {
            Text(s.ktorSportsOvIncompleteAb, style = DzhzTheme.type.small, color = DzhzTheme.colors.muted)
        }
        return
    }
    val start = page.start
    val recordsVerified = page.records?.hasMore == false && page.recordsError == null && page.scoreError == null
    val weeks = remember(page.records, start, counts, recordsVerified) {
        start?.let {
            val parsed = sportsRunWeeks(page.records?.items, it, counts)
            if (recordsVerified) parsed else parsed.copy(complete = false)
        }
    }
    val week = start?.let { TermWeeks.weekOf(it, today) }
    val observed = weeks?.weeks?.getOrNull((week ?: 0) - 1)?.let { it.a + it.b } ?: 0
    val forecast = start?.let {
        sportsRunForecast(it, today, counts, if (weeks?.complete == true) observed else null, observed)
    }
    val largeFont = LocalDensity.current.fontScale > 1.3f

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SportsCard {
            RunCardHeader(s.ktorSportsOvTermProgress)
            BoxWithConstraints {
                if (maxWidth < 280.dp || largeFont) {
                    Column(
                        Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        SportsRunRing(counts)
                        RunOutlook(forecast, counts)
                    }
                } else {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SportsRunRing(counts)
                        Column(Modifier.weight(1f)) { RunOutlook(forecast, counts) }
                    }
                }
            }
            if (forecast != null) {
                val timing = when {
                    forecast.week < 1 -> s.ktorSportsOvNotStarted
                    forecast.week > 14 -> s.ktorSportsOvEnded
                    else -> s.ktorSportsOvWeekNum(forecast.week)
                }
                val thisWeek = when {
                    week in 1..14 && weeks?.complete == true -> s.ktorSportsOvWeekCounted(observed)
                    week in 1..14 && observed > 0 -> s.ktorSportsOvWeekRead(observed)
                    else -> ""
                }
                SectionDivider(0.dp, 0.dp)
                Text(
                    s.ktorSportsOvDeadline(timing, thisWeek, forecast.deadline),
                    style = DzhzTheme.type.note,
                    color = DzhzTheme.colors.muted,
                )
            }
        }
        if (start != null && forecast != null && weeks != null) {
            SportsCard { RunWeekCalendar(weeks, start, forecast.week) }
            if (!weeks.complete || weeks.outsidePeriodRecords > 0) {
                SportsCard { RunRecordCheck(page, weeks, onRecords, onLoadMore, loading) }
            }
        } else {
            SportsCard {
                Text(
                    page.calendarError ?: s.ktorSportsOvMissingTermStart,
                    style = DzhzTheme.type.note,
                    color = DzhzTheme.colors.muted,
                )
            }
        }
    }
}

@Composable
private fun SportsRunRing(counts: SportsRunCounts) {
    val s = DataStrings.current
    val primary = DzhzTheme.colors.accent
    val secondary = SemanticColors.current.success.foreground
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        RingChart(
            parts = listOf(
                RingPart(counts.normal.toFloat(), primary, s.ktorSportsOvTypeA),
                RingPart(counts.b * 0.5f, secondary, s.ktorSportsOvTypeB),
            ),
            description = s.ktorSportsOvRingCd(counts.normal, counts.b, sportsPoints(counts.points)),
            total = maxOf(40f, counts.points.toFloat()),
            title = s.ktorSportsOvTargetTitle,
            size = 144.dp,
            format = { s.ktorSportsOvPtsValue(sportsPoints(it.toDouble())) },
        )
        Legend(
            listOf(
                LegendItem(s.ktorSportsOvLegendA(counts.normal), primary),
                LegendItem(s.ktorSportsOvLegendB(counts.b), secondary),
            ),
        )
    }
}

@Composable
private fun RunOutlook(forecast: SportsRunForecast?, counts: SportsRunCounts) {
    val s = DataStrings.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val label = when {
            counts.points >= 40 -> s.ktorSportsOvStatusAchieved
            forecast == null -> s.ktorSportsOvStatusNoCalendar
            forecast.outlook == SportsRunOutlook.POSSIBLE -> s.ktorSportsOvStatusPossible
            forecast.outlook == SportsRunOutlook.CHECK_THIS_WEEK -> s.ktorSportsOvStatusCheckWeek
            else -> s.ktorSportsOvStatusImpossible
        }
        val tone = when {
            counts.points >= 40 -> SemanticColors.current.success.foreground
            forecast?.outlook == SportsRunOutlook.IMPOSSIBLE -> SemanticColors.current.danger.foreground
            forecast?.outlook == SportsRunOutlook.CHECK_THIS_WEEK -> SemanticColors.current.warning.foreground
            else -> DzhzTheme.colors.accent
        }
        Tag(label, color = tone)
        if (counts.points < 40) {
            RunStat(s.ktorSportsOvDeficit, s.ktorSportsOvPtsValue(sportsPoints(40 - counts.points)))
            if (forecast != null) {
                RunStat(
                    s.ktorSportsOvRemainingRuns,
                    if (forecast.remainingMin == forecast.remainingMax) {
                        s.ktorSportsOvRemainingExact(forecast.remainingMax)
                    } else {
                        s.ktorSportsOvRemainingRange(forecast.remainingMin, forecast.remainingMax)
                    },
                )
                RunStat(s.ktorSportsOvMaxPts, s.ktorSportsOvPtsValue(sportsPoints(forecast.maximumPoints)))
            }
        }
    }
}

@Composable
private fun RunStat(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = DzhzTheme.type.note, color = DzhzTheme.colors.muted)
        Text(value, style = DzhzTheme.type.small, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun RunWeekCalendar(value: SportsRunWeeks, start: LocalDate, currentWeek: Int) {
    val s = DataStrings.current
    var selected by rememberSaveable(start.toString(), currentWeek) { mutableIntStateOf(currentWeek.coerceIn(1, 14)) }
    val primary = DzhzTheme.colors.accent
    val bColor = SemanticColors.current.success.foreground
    val summary = DzhzTheme.colors.muted
    val fontScale = LocalDensity.current.fontScale

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(s.ktorSportsDashWeeklyTitle, Modifier.weight(1f), style = DzhzTheme.type.body, fontWeight = FontWeight.SemiBold)
            Text(s.ktorSportsDashWeeklySub, style = DzhzTheme.type.note, color = summary)
        }
        Legend(listOf(LegendItem(s.ktorSportsDashLegendA, primary), LegendItem(s.ktorSportsDashLegendB, bColor)))
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columns = (maxWidth / (40.dp * fontScale.coerceAtLeast(1f))).toInt().coerceIn(3, 7)
            MiniBars(
                bars = value.weeks.map { week ->
                    val known = value.complete || week.number in value.observedWeeks
                    MiniBar(
                        parts = listOf(week.a.toFloat() to primary, week.b.toFloat() to bColor),
                        label = "${week.number}",
                        known = known,
                        note = if (known) {
                            s.ktorSportsDashWeekCd(week.number, if (value.complete) "" else s.ktorSportsDashReadPrefix, week.a, week.b)
                        } else {
                            s.ktorSportsDashWeekSyncCd(week.number)
                        },
                    )
                },
                max = value.weeks.maxOf { it.a + it.b }.coerceAtLeast(3).toFloat(),
                columns = columns,
                isPicked = { value.weeks[it].number == selected },
                onPick = { selected = value.weeks[it].number },
            )
        }
        SectionDivider(0.dp, 0.dp, Modifier.padding(top = 2.dp))
        val week = value.weeks[selected - 1]
        Text(
            s.ktorSportsDashWeekRange(selected, TermWeeks.dateOf(start, selected, 1), TermWeeks.dateOf(start, selected, 7)),
            style = DzhzTheme.type.small,
        )
        Text(
            if (value.complete || selected in value.observedWeeks) {
                s.ktorSportsDashWeekSummary(
                    if (value.complete) "" else s.ktorSportsDashReadPrefix,
                    week.a,
                    week.b,
                    sportsPoints(week.a + week.b * 0.5),
                )
            } else {
                s.ktorSportsDashWeekPending
            },
            style = DzhzTheme.type.note,
            color = summary,
        )
    }
}

@Composable
private fun RunRecordCheck(
    page: KtorSportsPageData.Run,
    weeks: SportsRunWeeks,
    onRecords: (() -> Unit)?,
    onLoadMore: (() -> Unit)?,
    loading: Boolean,
) {
    val s = DataStrings.current
    val common = CommonStrings.current
    var show by remember(page) { mutableStateOf(false) }
    val reason = when {
        page.scoreError != null -> page.scoreError
        page.records == null -> s.ktorSportsOvCheckReadFailed
        page.recordsError != null -> s.ktorSportsOvCheckIncompleteUpdate
        page.records.hasMore -> s.ktorSportsOvCheckIncompleteLoad
        weeks.unparsedRecords > 0 -> s.ktorSportsOvCheckUnparsed(weeks.unparsedRecords)
        page.score?.runCounts?.let { it.normal != weeks.totalA || it.b != weeks.totalB } == true ->
            s.ktorSportsOvCheckMismatch(weeks.totalA, weeks.totalB)
        else -> s.ktorSportsOvCheckOutside(weeks.outsidePeriodRecords)
    }
    val anchor = rememberElementAnchor()
    RunCardHeader(s.ktorSportsOvReconcileTitle, s.ktorSportsOvReconcileView, anchor = anchor) { show = true }
    Text(reason, style = DzhzTheme.type.note, color = DzhzTheme.colors.muted)
    RoundDialog(show = show, title = s.ktorSportsOvReconcileTitle, anchor = anchor, onDismissRequest = { show = false }) {
        Column(Modifier.fillMaxWidth().heightIn(max = 440.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(
                Modifier.weight(1f, fill = false).heightIn(max = 340.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(reason, style = DzhzTheme.type.small)
                Text(s.ktorSportsOvWeekOneLabel(page.start?.toString().orEmpty()), style = DzhzTheme.type.small)
                page.records?.items.orEmpty().filter { row ->
                    row.count == null || row.kind == null || page.start?.let { sportsRunDate(row.monthLabel, row.dayLabel, it) } == null
                }.forEach { row ->
                    Text(
                        s.ktorSportsQKindCount(row.kind?.name.orEmpty(), row.count ?: 0) +
                            " · ${row.monthLabel} ${row.dayLabel}\n" +
                            row.fields.joinToString(" · ") { "${it.label}: ${it.value}" },
                        style = DzhzTheme.type.small,
                    )
                }
            }
            if (onLoadMore != null) {
                PillButton(
                    s.ktorSportsRunLoadMore,
                    onClick = { show = false; onLoadMore() },
                    enabled = !loading,
                    modifier = Modifier.fillMaxWidth(),
                    primary = true,
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PillButton(common.close, onClick = { show = false }, modifier = Modifier.weight(1f))
                if (onRecords != null) {
                    PillButton(
                        s.ktorSportsOvViewRecords,
                        onClick = { show = false; onRecords() },
                        modifier = Modifier.weight(1f),
                        primary = onLoadMore == null,
                    )
                }
            }
        }
    }
}

private fun LazyListScope.sportsRunRecords(
    page: KtorSportsPageData.Run,
    controller: KtorSportsController,
    kind: SportsRunKind?,
    onKind: (SportsRunKind?) -> Unit,
    month: String,
    onMonth: (String) -> Unit,
) {
    val s = DataStrings.current
    if (page.score != null) {
        page.scoreError?.let { message ->
            item("run-rec-cached") { RunQueryNotice(s.ktorSportsRunUsingCached, message) { controller.load(refresh = true) } }
        }
    }
    page.recordsError?.let { message ->
        item("run-rec-err") { RunQueryNotice(s.ktorSportsRunCheckRecords, message) { controller.load(refresh = true) } }
    }
    page.records?.let { records ->
        val otherLabel = s.ktorSportsRunOtherRecords
        val allGroups = runRecordGroups(records.items, null, "", page.start, otherLabel)
        val groups = runRecordGroups(records.items, kind, month, page.start, otherLabel)
        item("run-record-filters") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SportsFilters(
                    tabs = listOf(s.ktorSportsRunFilterAll, s.ktorSportsRunFilterA, s.ktorSportsRunFilterB),
                    selectedTabIndex = when (kind) {
                        null -> 0
                        SportsRunKind.A -> 1
                        SportsRunKind.B -> 2
                    },
                ) {
                    onKind(
                        when (it) {
                            1 -> SportsRunKind.A
                            2 -> SportsRunKind.B
                            else -> null
                        },
                    )
                }
                Row(Modifier.fillMaxWidth().padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        s.ktorSportsRunRecordsCount(groups.sumOf { it.second.size }),
                        Modifier.weight(1f),
                        style = DzhzTheme.type.note,
                        color = DzhzTheme.colors.muted,
                    )
                    RunOptionPicker(
                        label = month.ifBlank { s.ktorSportsRunAllMonths },
                        title = s.ktorSportsRunPickMonth,
                        options = listOf("" to s.ktorSportsRunAllMonths) + allGroups.map { it.first to it.first },
                        selected = month,
                        onSelect = onMonth,
                    )
                }
            }
        }
        if (groups.isEmpty()) {
            item("run-record-empty") {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    EmptyState(if (records.items.isEmpty()) s.ktorSportsRunEmptyTerm else s.ktorSportsRunEmptyFilter)
                    if (kind != null || month.isNotBlank()) {
                        TextLink(
                            s.ktorSportsRunClearFilter,
                            onClick = { onKind(null); onMonth("") },
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = TextLinkDefaults.TouchPadding,
                        )
                    }
                }
            }
        }
        groups.forEach { (label, rows) ->
            item("run-month-$label") {
                RunMonthCard(label, rows) { controller.open(KtorSportsDest.RunRecord(it)) }
            }
        }
        if (records.hasMore) {
            item("run-record-more") {
                TextLink(
                    text = if (controller.state.loadingMore) s.ktorSportsRunLoadingMore else s.ktorSportsRunLoadMore,
                    onClick = controller::moreRecords,
                    enabled = !controller.state.loading,
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = TextLinkDefaults.TouchPadding,
                )
            }
        }
    }
    if (page.records == null && page.recordsError == null) {
        item("run-no-records") { EmptyState(s.ktorSportsRunNoRecords) }
    }
}

private fun runRecordGroups(
    records: List<SportsRunRecord>,
    kind: SportsRunKind?,
    month: String,
    start: LocalDate?,
    otherLabel: String,
): List<Pair<String, List<SportsRunRecord>>> = records
    .filter { kind == null || it.kind == kind }
    .sortedByDescending { runRecordOrder(it, start) }
    .groupBy { it.monthLabel.ifBlank { otherLabel } }
    .filterKeys { month.isBlank() || it == month }
    .map { it.key to it.value }

private data class RunRecordOrder(val year: Int, val month: Int, val day: Int) : Comparable<RunRecordOrder> {
    override fun compareTo(other: RunRecordOrder): Int =
        compareValuesBy(this, other, { it.year }, { it.month }, { it.day })
}

private fun runRecordOrder(record: SportsRunRecord, start: LocalDate?): RunRecordOrder {
    val date = start?.let { sportsRunDate(record.monthLabel, record.dayLabel, it) }
    if (date != null) return RunRecordOrder(date.year, date.month.ordinal + 1, date.day)
    fun shortNumber(text: String, maximum: Int): Int =
        Regex("""\d{1,4}""").findAll(text).mapNotNull { it.value.toIntOrNull() }
            .lastOrNull { it in 1..maximum } ?: -1
    val year = sequenceOf(record.monthLabel, record.dayLabel).mapNotNull { label ->
        Regex("""(?<!\d)(\d{4})(?:年|[-/.])""").find(label)?.groupValues?.get(1)?.toIntOrNull() // l10n-ignore
    }.firstOrNull() ?: 0
    val weekday = """[(（]?(?:星期|周)[一二三四五六日天1-7][)）]?""" // l10n-ignore
    val day = record.dayLabel.trim()
        .replace(Regex("""\s+$weekday\s*$|^$weekday\s*"""), "").trim()
        .replace(Regex("""\s+\d{1,2}:\d{2}(?::\d{2})?\s*$"""), "").trim()
        .replace(Regex("""\s*$weekday\s*$"""), "").trim()
    return RunRecordOrder(year, shortNumber(record.monthLabel, 12), shortNumber(day, 31))
}

@Composable
private fun RunCardHeader(
    title: String,
    action: String? = null,
    anchor: ElementAnchor? = null,
    onAction: (() -> Unit)? = null,
) {
    val sharedTitle = rememberMorphSharedText(anchor)
    Row(
        Modifier
            .then(if (anchor != null) Modifier.morphSource(anchor, cornerRadius = 12.dp) else Modifier)
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .then(if (onAction != null) Modifier.clickable(role = Role.Button, onClick = onAction) else Modifier),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            Modifier.weight(1f).then(sharedTitle.modifier),
            style = DzhzTheme.type.body,
            fontWeight = FontWeight.SemiBold,
            onTextLayout = sharedTitle.onTextLayout,
        )
        if (action != null) Text(action, style = DzhzTheme.type.note, color = DzhzTheme.colors.muted)
        if (onAction != null) ExpandArrow(false)
    }
}

@Composable
private fun RunMonthCard(label: String, rows: List<SportsRunRecord>, onDetail: (SportsRunRecord) -> Unit) {
    val s = DataStrings.current
    val summary = DzhzTheme.colors.muted
    SolidCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(label, Modifier.weight(1f), style = DzhzTheme.type.body, fontWeight = FontWeight.SemiBold)
                val a = rows.filter { it.kind == SportsRunKind.A }.sumOf { it.count ?: 0 }
                val b = rows.filter { it.kind == SportsRunKind.B }.sumOf { it.count ?: 0 }
                if (a > 0) Tag(s.ktorSportsQKindCount(SportsRunKind.A.name, a), color = runKindColor(SportsRunKind.A))
                if (b > 0) Tag(s.ktorSportsQKindCount(SportsRunKind.B.name, b), color = runKindColor(SportsRunKind.B))
                if (a == 0 && b == 0) Text(s.ktorSportsQRowsCount(rows.size), style = DzhzTheme.type.note, color = summary)
            }
            rows.forEach { record -> RunRecordItem(record) { onDetail(record) } }
        }
    }
}

@Composable
private fun runKindColor(kind: SportsRunKind?) = when (kind) {
    SportsRunKind.A -> DzhzTheme.colors.accent
    SportsRunKind.B -> SemanticColors.current.success.foreground
    null -> DzhzTheme.colors.muted
}

@Composable
private fun RunOptionPicker(
    label: String,
    title: String,
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var show by remember { mutableStateOf(false) }
    Box(modifier) {
        PillButton(onClick = { show = true }, small = true, enabled = options.isNotEmpty(), onClickLabel = title) {
            Icon(Icons.Outlined.CalendarMonth, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text(label, style = DzhzTheme.type.small, fontWeight = FontWeight.Medium)
            Spacer(Modifier.width(2.dp))
            Icon(Icons.Filled.ExpandMore, contentDescription = null, modifier = Modifier.size(16.dp))
        }
        AppDropdownMenu(show, { show = false }) {
            options.forEach { (value, name) ->
                option(name, selected = value == selected) {
                    if (selected != value) onSelect(value)
                }
            }
        }
    }
}

@Composable
private fun RunQueryNotice(title: String, message: String, onRetry: () -> Unit) {
    NoticeBar(
        text = message,
        tone = NoticeTone.Warning,
        title = title,
        trailing = { PillButton(CommonStrings.current.retry, onRetry, small = true) },
    )
}

@Composable
private fun RunRecordItem(record: SportsRunRecord, onDetail: () -> Unit) {
    val s = DataStrings.current
    var summary by remember(record) { mutableStateOf(false) }
    val remote = record.detailAvailable && record.id.isNotBlank() && record.year.isNotBlank()
    val anchor = rememberElementAnchor()
    val color = runKindColor(record.kind)
    ListRow(
        title = record.dayLabel.ifBlank { record.title },
        modifier = Modifier.morphSource(anchor, containerColor = AppCardColor),
        note = record.fields.filter { it.label != "类型" }.joinToString(" · ") { it.value }, // l10n-ignore
        leading = {
            IconTile(color, size = 36.dp) {
                Text(record.kind?.name ?: "—", style = DzhzTheme.type.small, fontWeight = FontWeight.SemiBold, color = color)
            }
        },
        chevron = true,
        titleLines = Int.MAX_VALUE,
        noteLines = Int.MAX_VALUE,
        onClick = { if (remote) onDetail() else summary = true },
    )
    RoundDialog(show = summary, title = s.ktorSportsQSummaryTitle, anchor = anchor, onDismissRequest = { summary = false }) {
        Column(Modifier.fillMaxWidth().heightIn(max = 440.dp)) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                RunInformationFields(
                    listOf(
                        SportsField(
                            s.ktorSportsQDateLabel,
                            record.title.ifBlank { "${record.monthLabel} ${record.dayLabel}".trim() },
                        ),
                    ) + record.fields,
                )
            }
            PillButton(CommonStrings.current.close, onClick = { summary = false }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp))
        }
    }
}

@Composable
private fun RunInformationFields(fields: List<SportsField>, title: String = "") {
    val stacked = LocalDensity.current.fontScale > 1.3f
    fun short(field: SportsField) = !stacked && field.label.length <= 6 && field.value.length <= 10 && '\n' !in field.value
    val rows = fields.fold(mutableListOf<MutableList<SportsField>>()) { acc, field ->
        val last = acc.lastOrNull()
        if (short(field) && last != null && last.size == 1 && short(last[0])) last += field
        else acc += mutableListOf(field)
        acc
    }
    SportsCard {
        if (title.isNotBlank()) Text(title, style = DzhzTheme.type.body, fontWeight = FontWeight.SemiBold)
        rows.forEach { row ->
            val field = row.first()
            if (row.size == 2 || short(field)) {
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    row.forEach { cell ->
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(cell.label, style = DzhzTheme.type.note, color = DzhzTheme.colors.muted)
                            Text(cell.value, style = DzhzTheme.type.small, fontWeight = FontWeight.Medium)
                        }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            } else if (stacked || field.value.length > 24 || '\n' in field.value) {
                Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(field.label, style = DzhzTheme.type.note, color = DzhzTheme.colors.muted)
                    Text(field.value, style = DzhzTheme.type.small)
                }
            } else {
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(field.label, Modifier.weight(1f), style = DzhzTheme.type.small, color = DzhzTheme.colors.muted)
                    Text(field.value, Modifier.weight(1f), style = DzhzTheme.type.small, fontWeight = FontWeight.Medium)
                }
            }
        }
        if (fields.isEmpty()) {
            Text(DataStrings.current.ktorSportsNoInfo, Modifier.padding(vertical = 12.dp), style = DzhzTheme.type.small, color = DzhzTheme.colors.muted)
        }
    }
}

@Composable
private fun RunInformation(information: SportsInformation, rules: Boolean) {
    val s = DataStrings.current
    val notes = information.fields.filter { it.label in setOf("跑步须知", "跑步提示") } // l10n-ignore
    val data = information.fields - notes.toSet()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        RunInformationFields(data, if (rules) s.ktorSportsQCountsAndProgress else s.ktorSportsQThisRun)
        notes.forEach { field ->
            SportsCard {
                Text(field.label, style = DzhzTheme.type.body, fontWeight = FontWeight.SemiBold)
                Text(field.value, style = DzhzTheme.type.small, color = DzhzTheme.colors.muted)
            }
        }
    }
}

// ── Courses Subpages (native enroll/drop + passcode + favorites) ────────────

private fun LazyListScope.sportsCourseFilters(
    termId: String,
    target: KtorSportsDest.Courses,
    controller: KtorSportsController,
) {
    val lists = SportsCourseList.entries
    item("course-tabs") {
        val s = DataStrings.current
        SportsFilters(
            tabs = listOf(s.ktorSportsCoursesTabMine, s.ktorSportsCoursesTabAvailable, s.ktorSportsCoursesTabNext, s.ktorSportsCoursesTabFav),
            selectedTabIndex = lists.indexOf(target.list),
        ) {
            controller.open(target.copy(term = target.term.ifBlank { termId }, list = lists[it]), replace = true)
        }
    }
}

private fun LazyListScope.sportsCoursesList(
    page: SportsCourses,
    target: KtorSportsDest.Courses,
    controller: KtorSportsController,
) {
    val s = DataStrings.current
    if (page.items.isEmpty()) {
        item("courses-empty") { EmptyState(s.ktorSportsCoursesEmpty) }
    } else {
        item("courses-sec") {
            SportsSectionTitle(
                when (target.list) {
                    SportsCourseList.MINE -> s.ktorSportsCoursesSecMine
                    SportsCourseList.AVAILABLE -> s.ktorSportsCoursesSecAvailable
                    SportsCourseList.NEXT_TERM -> s.ktorSportsCoursesTabNext
                    SportsCourseList.FAVORITES -> s.ktorSportsFavoriteCourse
                },
            )
        }
    }
    itemsIndexed(page.items, key = { index, row -> "${row.id}_$index" }) { _, row ->
        SportsChoice(
            title = row.name.ifBlank { s.ktorSportsTitleCourses },
            summary = listOf(row.teacher, row.time, row.address, row.quota).filter { it.isNotBlank() }.joinToString("\n"),
            onClick = { controller.open(KtorSportsDest.Course(row.id, page.termId)) },
            enabled = row.id.isNotBlank() && !controller.busy,
        )
    }
}

private fun LazyListScope.sportsCourseDetail(
    page: SportsCourseDetail,
    controller: KtorSportsController,
) {
    val s = DataStrings.current
    val detailFields = page.fields.ifEmpty { listOf(SportsField(s.ktorSportsCoursesFieldCourse, page.course.name)) }
    val groups = detailFields.groupBy {
        when (it.label) {
            "上课时间", "上课地点", "课程名额" -> s.ktorSportsCoursesSecSchedule // l10n-ignore
            "课程介绍" -> s.ktorSportsCoursesSecIntro // l10n-ignore
            else -> s.ktorSportsCoursesSecInfo
        }
    }
    groups.forEach { (title, fields) ->
        item("course-group-$title") { SportsFields(fields, title) }
    }
    item("course-actions-title") { SportsSectionTitle(s.ktorSportsCoursesSecActions) }
    item("course-actions") {
        SportsCard {
            if (page.canSubmit && page.buttonName.isNotBlank()) {
                PillButton(
                    text = page.buttonName,
                    onClick = { controller.confirmCourse(page, SportsCourseAction.ENROLLMENT) },
                    enabled = !controller.busy && !controller.writeUncertain,
                    modifier = Modifier.fillMaxWidth(),
                    primary = true,
                )
            }
            if (page.canFavorite) {
                PillButton(
                    text = if (page.favorite) s.ktorSportsUnfavorite else s.ktorSportsFavoriteCourse,
                    onClick = { controller.confirmCourse(page, SportsCourseAction.FAVORITE) },
                    enabled = !controller.busy && !controller.writeUncertain,
                    icon = if (page.favorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            ListRow(
                title = s.ktorSportsTitleCourseScore,
                chevron = true,
                enabled = !controller.busy,
                contentPadding = PaddingValues(0.dp),
            ) {
                controller.open(KtorSportsDest.CourseScore(page.course.id, page.termId))
            }
        }
    }
}

@Composable
private fun SportsConfirmationDialog(controller: KtorSportsController) {
    val selected = controller.confirmation ?: return
    val s = DataStrings.current
    val common = CommonStrings.current
    val favorite = selected.action == SportsCourseAction.FAVORITE
    val title = if (favorite) {
        if (selected.detail.favorite) s.ktorSportsUnfavorite else s.ktorSportsFavoriteCourse
    } else {
        selected.detail.buttonName
    }
    var passCode by remember(selected) { mutableStateOf("") }
    RoundDialog(show = true, title = title, onDismissRequest = controller::dismissConfirmation) {
        Column(Modifier.fillMaxWidth().heightIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(
                Modifier.weight(1f, fill = false).heightIn(max = 310.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(selected.detail.course.name)
                if (!favorite) {
                    Text(selected.detail.buttonDescription.ifBlank { s.ktorSportsConfirmCourseFallback }, style = DzhzTheme.type.small)
                    if (selected.detail.requiresPassCode) {
                        TextField(
                            value = passCode,
                            onValueChange = { passCode = it },
                            label = s.ktorSportsCoursePasscode,
                            singleLine = true,
                            enabled = !controller.busy,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                controller.confirmError?.let {
                    Text(it, color = DzhzTheme.colors.danger, style = DzhzTheme.type.small)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PillButton(common.cancel, onClick = controller::dismissConfirmation, enabled = !controller.busy, modifier = Modifier.weight(1f))
                PillButton(
                    text = if (controller.busy) s.ktorSportsSubmitting else common.confirm,
                    onClick = { controller.submit(passCode) },
                    enabled = !controller.busy && !controller.writeUncertain,
                    modifier = Modifier.weight(1f),
                    primary = true,
                )
            }
        }
    }
}

// ── Live Run Embedded WebView (HarmonyOS OLED cover + bg bridge + LiveView + PidaiHideOrb) ──

@Composable
private fun KtorSportsRunView(
    workspace: KtorWorkspace,
    entry: String,
    readWebUi: suspend () -> VerifiedWebUiScript?,
    bgBridgeEnabled: Boolean,
    onRequestEnableBgBridge: () -> Unit,
    onDisableBgBridge: () -> Unit,
    onOpenWebFallback: () -> Unit,
    onClose: (Boolean) -> Unit,
) {
    // 跑步时隐藏小岱悬浮球，避免遮挡地图与操作按钮
    PidaiHideOrb()

    val dark = LocalIsDarkTheme.current
    val colors = DzhzTheme.colors
    val s = DataStrings.current
    val commonStrings = CommonStrings.current
    val themeSnapshot by rememberUpdatedState(
        SportsRunThemeColors(
            bgArgb = colors.card.toArgb(),
            fgArgb = colors.ink.toArgb(),
            primaryArgb = colors.accent.toArgb(),
            dark = dark,
        ),
    )

    var webUiLoaded by remember(entry) { mutableStateOf(false) }
    var webUi by remember(entry) { mutableStateOf<VerifiedWebUiScript?>(null) }
    LaunchedEffect(entry) {
        webUi = readWebUi()
        webUiLoaded = true
    }

    if (!webUiLoaded) {
        KtorPageBox {
            LoadingState(s.ktorSportsRunPreparing, Modifier.fillMaxSize())
        }
        return
    }

    val controller = remember(workspace, entry, webUi) {
        workspace.platform.browser.createSportsRunController(
            entry = entry,
            epoch = workspace.epoch,
            accountId = workspace.accountId,
            webUi = webUi,
            themeSnapshot = { themeSnapshot },
            onClose = onClose,
        ).also {
            it.bgLocationBridge = bgBridgeEnabled
        }
    }

    var darkCover by remember(controller) { mutableStateOf(false) }
    var dragDistancePx by remember(controller) { mutableFloatStateOf(0f) }
    val unlockDragPx = with(LocalDensity.current) { OLED_UNLOCK_DRAG_DP.toPx() }
    val runStartedAtMs = remember(controller) { Clock.System.now().toEpochMilliseconds() }

    LaunchedEffect(controller, bgBridgeEnabled) {
        controller.bgLocationBridge = bgBridgeEnabled
        controller.updateArea(dark)
    }
    LaunchedEffect(controller, darkCover, dark) {
        controller.darkCover = darkCover
        controller.updateArea(dark)
    }
    LaunchedEffect(controller, dark, colors) {
        controller.syncPageScript()
    }
    LaunchedEffect(controller, controller.attempt, controller.bounds.isEmpty) {
        if (!controller.bounds.isEmpty) {
            val ready = controller.show()
            if (!ready) return@LaunchedEffect
        }
    }
    LaunchedEffect(controller, controller.running) {
        while (workspace.isCurrent()) {
            val nowMs = Clock.System.now().toEpochMilliseconds()
            val elapsedSec = ((nowMs - runStartedAtMs) / 1000L).coerceAtLeast(0L)
            KtorCampusLiveActivity.setActiveRun(
                workspace.accountId,
                CampusLiveActivityPolicy.Snapshot.SportsRun(
                    elapsedSeconds = elapsedSec,
                    distanceText = s.ktorSportsRunLiveTiming,
                    paused = !controller.running,
                ),
            )
            delay(5_000L)
        }
    }
    DisposableEffect(controller) {
        onDispose {
            controller.darkCover = false
            controller.dismissLeave()
            KtorCampusLiveActivity.setActiveRun(workspace.accountId, null)
        }
    }

    BackHandler(enabled = true) {
        if (!darkCover) controller.guardedBack()
    }

    if (!workspace.isCurrent()) {
        KtorPageBox {
            ErrorState(message = s.ktorAccountSwitched, onRetry = null, modifier = Modifier.fillMaxSize())
        }
        return
    }

    Box(Modifier.fillMaxSize().background(colors.page)) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth()
                    .background(colors.card)
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                AppIconButton(onClick = controller::guardedBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = commonStrings.back)
                }
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            s.ktorSportsDirRun,
                            style = DzhzTheme.type.body,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (controller.running) {
                            Tag(text = s.ktorSportsRunActiveTag, color = SemanticColors.current.success.foreground)
                        }
                    }
                    if (bgBridgeEnabled) {
                        Text(
                            s.ktorSportsBgBridgeEnabledHint,
                            style = DzhzTheme.type.note,
                            color = colors.accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                AppIconButton(
                    onClick = {
                        darkCover = true
                        dragDistancePx = 0f
                    },
                ) {
                    Icon(Icons.Filled.DarkMode, contentDescription = s.ktorSportsOledCoverDesc)
                }
                AppIconButton(
                    onClick = {
                        if (bgBridgeEnabled) onDisableBgBridge() else onRequestEnableBgBridge()
                    },
                ) {
                    Icon(
                        Icons.Outlined.LocationOn,
                        contentDescription = s.ktorSportsBgBridgeTitle,
                        tint = if (bgBridgeEnabled) colors.accent else colors.muted,
                    )
                }
            }

            Box(
                Modifier.weight(1f).fillMaxWidth().onGloballyPositioned { coords ->
                    controller.bounds = coords.boundsInWindow()
                },
            ) {
                controller.failure?.let { msg ->
                    Box(Modifier.fillMaxSize().background(colors.page).padding(24.dp), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            ErrorState(message = msg, onRetry = controller::retry)
                            PillButton(
                                text = s.ktorSportsOpenInWeb,
                                onClick = onOpenWebFallback,
                                icon = Icons.Outlined.OpenInNew,
                            )
                        }
                    }
                }
            }
        }

        // OLED 防误触纯黑遮罩：长按或水平滑动 >= 120.dp 解锁
        if (darkCover) {
            val unlock = {
                darkCover = false
                dragDistancePx = 0f
            }
            Box(
                Modifier.fillMaxSize()
                    .background(Color.Black)
                    .pointerInput(controller) {
                        detectTapGestures(onLongPress = { unlock() })
                    }
                    .pointerInput(controller, unlockDragPx) {
                        detectHorizontalDragGestures(
                            onDragStart = { dragDistancePx = 0f },
                            onDragEnd = { dragDistancePx = 0f },
                            onDragCancel = { dragDistancePx = 0f },
                            onHorizontalDrag = { _, dragAmount ->
                                dragDistancePx += dragAmount
                                if (abs(dragDistancePx) >= unlockDragPx) unlock()
                            },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                val progress = (abs(dragDistancePx) / unlockDragPx).coerceIn(0f, 1f)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(32.dp),
                ) {
                    Text(
                        if (controller.running) s.ktorSportsOledActiveRunning else s.ktorSportsOledActive,
                        color = Color.White.copy(alpha = 0.24f + progress * 0.36f),
                        style = DzhzTheme.type.body,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        s.ktorSportsOledUnlockHint,
                        color = Color.White.copy(alpha = 0.18f + progress * 0.32f),
                        style = DzhzTheme.type.note,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }

    RoundDialog(
        show = controller.pendingLeave != null,
        title = s.ktorSportsRunLeaveTitle,
        summary = s.ktorSportsRunLeaveMsg,
        onDismissRequest = controller::dismissLeave,
    ) {
        DialogButtons(
            confirm = s.ktorSportsRunLeaveConfirm,
            onConfirm = controller::confirmLeave,
            cancel = commonStrings.cancel,
            onCancel = controller::dismissLeave,
            danger = true,
        )
    }
}

// ── Reusable Visual Components (aligned with Android SportsVisualComponents) ─

@Composable
private fun SportsFilters(tabs: List<String>, selectedTabIndex: Int, onTabSelected: (Int) -> Unit) {
    if (tabs.isEmpty()) return
    AppChipTabRow(
        options = tabs.indices.toList(),
        selected = selectedTabIndex.coerceIn(tabs.indices),
        onSelect = onTabSelected,
        label = { tabs[it] },
        containerColor = Color.Unspecified,
        bleed = 16.dp,
    )
}

@Composable
private fun SportsHero(label: String, value: String, summary: String) {
    SolidCard(Modifier.fillMaxWidth()) {
        Box {
            HeroMesh(base = AppCardColor, accent = DzhzTheme.colors.accent, modifier = Modifier.matchParentSize())
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(label, style = DzhzTheme.type.note, color = DzhzTheme.colors.muted)
                Text(value, style = DzhzTheme.type.large, fontWeight = FontWeight.Bold)
                Text(summary, style = DzhzTheme.type.small)
            }
        }
    }
}

@Composable
private fun SportsSectionTitle(title: String) {
    Text(
        title,
        Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        style = DzhzTheme.type.note,
        color = DzhzTheme.colors.muted,
        fontWeight = FontWeight.Medium,
    )
}

@Composable
private fun SportsCard(content: @Composable ColumnScope.() -> Unit) {
    SolidCard(Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

@Composable
private fun SportsChoice(
    title: String,
    summary: String = "",
    onClick: () -> Unit,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) {
    SolidCard(Modifier.fillMaxWidth(), onClick = onClick.takeIf { enabled }) {
        ListRow(
            title = title,
            note = summary,
            chevron = enabled,
            titleLines = Int.MAX_VALUE,
            noteLines = Int.MAX_VALUE,
            leading = if (icon == null) null else ({ IconTile(icon, DzhzTheme.colors.accent, size = 40.dp) }),
        )
    }
}

@Composable
private fun SportsFields(fields: List<SportsField>, title: String = "") {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (title.isNotBlank()) SportsSectionTitle(title)
        SolidCard(Modifier.fillMaxWidth()) {
            Column {
                if (fields.isEmpty()) {
                    Text(DataStrings.current.ktorSportsNoInfo, Modifier.padding(16.dp), style = DzhzTheme.type.small)
                }
                fields.forEach {
                    FieldRow(it.label, it.value, Modifier.padding(horizontal = 16.dp, vertical = 10.dp), stacked = true)
                }
            }
        }
    }
}

// ── Pure Formatting Helpers ─────────────────────────────────────────────────

private fun sportsMinutes(seconds: Int) = "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"

private fun sportsRunSeconds(raw: String): Int? {
    val match = Regex("""^(\d{1,2})[:：](\d{1,2})$""").matchEntire(raw.trim()) ?: return null
    val minutes = match.groupValues[1].toInt()
    val seconds = match.groupValues[2].toInt()
    return (minutes * 60 + seconds).takeIf { seconds < 60 && it > 0 }
}

private fun sportsPoints(value: Double): String = if (value % 1 == 0.0) value.toLong().toString() else value.toString()
