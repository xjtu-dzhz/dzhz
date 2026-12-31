// l10n-ignore-file
package com.xjtu.toolbox.sports

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.account.KtorSports
import com.xjtu.toolbox.auth.LocalAuthExpiry
import com.xjtu.toolbox.auth.LoginType
import com.xjtu.toolbox.campus.l10n.CampusStrings
import com.xjtu.toolbox.data.l10n.DataStrings
import com.xjtu.toolbox.error.FriendlyError
import com.xjtu.toolbox.error.SessionExpiredFailure
import com.xjtu.toolbox.fitness.FitnessItem
import com.xjtu.toolbox.fitness.FitnessScore
import com.xjtu.toolbox.fitness.FitnessYear
import com.xjtu.toolbox.fitness.SportsCourse
import com.xjtu.toolbox.fitness.SportsCourseDetail
import com.xjtu.toolbox.fitness.SportsCourseList
import com.xjtu.toolbox.fitness.SportsField
import com.xjtu.toolbox.fitness.SportsFitnessDocument
import com.xjtu.toolbox.fitness.SportsFitnessRecord
import com.xjtu.toolbox.fitness.SportsInformation
import com.xjtu.toolbox.fitness.SportsRunKind
import com.xjtu.toolbox.fitness.SportsRunRecord
import com.xjtu.toolbox.fitness.SportsRunRecords
import com.xjtu.toolbox.fitness.SportsRunWeb
import com.xjtu.toolbox.fitness.SportsTerm
import com.xjtu.toolbox.fitness.hasResults
import com.xjtu.toolbox.fitness.orderedFitnessYears
import com.xjtu.toolbox.home.MobileHomeSummaries
import com.xjtu.toolbox.home.fitnessHomeStat
import com.xjtu.toolbox.liveview.CampusLiveActivityPolicy
import com.xjtu.toolbox.mobile.KtorNoDemoPage
import com.xjtu.toolbox.mobile.KtorPageBox
import com.xjtu.toolbox.mobile.KtorPageContext
import com.xjtu.toolbox.mobile.KtorSiteGate
import com.xjtu.toolbox.mobile.KtorWorkspace
import com.xjtu.toolbox.mobile.rememberKtorPlugins
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.plugin.VerifiedWebUiScript
import com.xjtu.toolbox.ui.l10n.CommonStrings
import io.github.dzhz.ui.controls.AppFilterChip
import io.github.dzhz.ui.controls.AppIconButton
import io.github.dzhz.ui.controls.Icon
import io.github.dzhz.ui.controls.IconTile
import io.github.dzhz.ui.controls.PillButton
import io.github.dzhz.ui.controls.Tag
import io.github.dzhz.ui.controls.Text
import io.github.dzhz.ui.feedback.DropRefresh
import io.github.dzhz.ui.feedback.EmptyState
import io.github.dzhz.ui.feedback.ErrorState
import io.github.dzhz.ui.feedback.LoadingState
import io.github.dzhz.ui.feedback.NoticeBar
import io.github.dzhz.ui.feedback.NoticeTone
import io.github.dzhz.ui.glass.GlassIconMenu
import io.github.dzhz.ui.glass.GlassToolbarActionButton
import io.github.dzhz.ui.glass.PageScaffold
import io.github.dzhz.ui.glass.rememberGlassTopAppBarScrollBehavior
import io.github.dzhz.ui.lists.Dot
import io.github.dzhz.ui.lists.ExpandRow
import io.github.dzhz.ui.lists.FieldRow
import io.github.dzhz.ui.lists.ListRow
import io.github.dzhz.ui.lists.PageList
import io.github.dzhz.ui.lists.SwitchPreference
import io.github.dzhz.ui.overlay.DialogButtons
import io.github.dzhz.ui.overlay.RoundDialog
import io.github.dzhz.ui.page.DockedPageTabs
import io.github.dzhz.ui.platform.BackHandler
import io.github.dzhz.ui.surface.AppCardColor
import io.github.dzhz.ui.surface.ContinuousRoundedShape
import io.github.dzhz.ui.surface.SolidCard
import io.github.dzhz.ui.theme.DzhzTheme
import io.github.dzhz.ui.theme.LocalContentColor
import io.github.dzhz.ui.theme.LocalIsDarkTheme
import io.github.dzhz.ui.theme.SemanticColors
import io.github.dzhz.ui.motion.HeroMesh
import io.github.dzhz.ui.motion.RollingNumberText
import kotlin.math.abs
import kotlin.math.round
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private const val TAB_FITNESS = 0
private const val TAB_RUN = 1
private const val TAB_COURSES = 2
private val OLED_UNLOCK_DRAG_DP = 120.dp

private sealed interface SportsDialogState {
    data class Loading(val title: String) : SportsDialogState
    data class Info(
        val title: String,
        val fields: List<SportsField>,
        val links: List<String> = emptyList(),
        val error: String? = null,
    ) : SportsDialogState
    data class Course(
        val course: SportsCourse,
        val termId: String,
        val detail: SportsCourseDetail? = null,
        val score: SportsInformation? = null,
        val scoreLoading: Boolean = false,
        val scoreError: String? = null,
        val loading: Boolean = true,
        val error: String? = null,
    ) : SportsDialogState
}

/** 鸿蒙端校园体育聚合页：体测、校园乐跑（含实时内嵌网页与防误触黑屏）、体育课程。 */
@Composable
internal fun KtorCampusSportsPage(context: KtorPageContext) {
    if (context.isDemo) return KtorNoDemoPage(DataStrings.current.ktorPageFitness, context)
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
    val campusStrings = CampusStrings.current
    val commonStrings = CommonStrings.current
    val dataStrings = DataStrings.current

    var selectedTab by rememberSaveable(workspace.accountId, workspace.epoch) { mutableIntStateOf(TAB_FITNESS) }
    var activeRunEntry by remember(workspace) { mutableStateOf<String?>(null) }
    var startingRun by remember(workspace) { mutableStateOf(false) }
    var startRunError by remember(workspace) { mutableStateOf<String?>(null) }
    var bgBridgeEnabled by remember(workspace) { mutableStateOf(workspace.platform.sportsBgLocationBridgeEnabled()) }
    var confirmEnableBgBridge by remember { mutableStateOf(false) }
    var dialogState by remember(workspace) { mutableStateOf<SportsDialogState?>(null) }

    // ── 体测状态 ──
    var fitnessYears by remember(sports) { mutableStateOf<List<FitnessYear>>(emptyList()) }
    var fitnessYearId by rememberSaveable(workspace.accountId, workspace.epoch) { mutableStateOf<String?>(null) }
    var fitnessScore by remember(sports) { mutableStateOf<FitnessScore?>(null) }
    var fitnessLatestYear by rememberSaveable(workspace.accountId, workspace.epoch) { mutableStateOf<String?>(null) }
    var fitnessLoading by remember(sports) { mutableStateOf(false) }
    var fitnessRefreshing by remember(sports) { mutableStateOf(false) }
    var fitnessError by remember(sports) { mutableStateOf<String?>(null) }
    var fitnessLoaded by remember(sports) { mutableStateOf(false) }
    var fitnessNotices by remember(sports) { mutableStateOf<List<SportsFitnessRecord>>(emptyList()) }
    var fitnessNoticesExpanded by remember(sports) { mutableStateOf(false) }
    var fitnessNoticesLoading by remember(sports) { mutableStateOf(false) }
    var fitnessNoticesError by remember(sports) { mutableStateOf<String?>(null) }

    // ── 乐跑状态 ──
    var runTerms by remember(sports) { mutableStateOf<List<SportsTerm>>(emptyList()) }
    var runTermId by rememberSaveable(workspace.accountId, workspace.epoch) { mutableStateOf("") }
    var runScore by remember(sports) { mutableStateOf<SportsInformation?>(null) }
    var runScoreError by remember(sports) { mutableStateOf<String?>(null) }
    var runRecords by remember(sports) { mutableStateOf<SportsRunRecords?>(null) }
    var runRecordsError by remember(sports) { mutableStateOf<String?>(null) }
    var runLoading by remember(sports) { mutableStateOf(false) }
    var runRefreshing by remember(sports) { mutableStateOf(false) }
    var runLoaded by remember(sports) { mutableStateOf(false) }
    var runKindName by rememberSaveable(workspace.accountId, workspace.epoch) { mutableStateOf("") }
    val runKindFilter: SportsRunKind? = when (runKindName) {
        SportsRunKind.A.name -> SportsRunKind.A
        SportsRunKind.B.name -> SportsRunKind.B
        else -> null
    }
    var runScoreExpanded by rememberSaveable(workspace.accountId, workspace.epoch) { mutableStateOf(false) }

    // ── 体育课程状态 ──
    var courseTerms by remember(sports) { mutableStateOf<List<SportsTerm>>(emptyList()) }
    var courseTermId by rememberSaveable(workspace.accountId, workspace.epoch) { mutableStateOf("") }
    var courseListName by rememberSaveable(workspace.accountId, workspace.epoch) { mutableStateOf(SportsCourseList.MINE.name) }
    val courseListType: SportsCourseList = SportsCourseList.entries.firstOrNull { it.name == courseListName } ?: SportsCourseList.MINE
    var courseItems by remember(sports) { mutableStateOf<List<SportsCourse>>(emptyList()) }
    var courseLoading by remember(sports) { mutableStateOf(false) }
    var courseRefreshing by remember(sports) { mutableStateOf(false) }
    var courseError by remember(sports) { mutableStateOf<String?>(null) }
    var courseLoaded by remember(sports) { mutableStateOf(false) }

    val selectedFitnessYear = fitnessYears.firstOrNull { it.yearNum == fitnessYearId }
    val selectedRunTerm = runTerms.firstOrNull { it.id == runTermId }
    val selectedCourseTerm = courseTerms.firstOrNull { it.id == courseTermId }

    fun pushFitnessSummary(year: FitnessYear, score: FitnessScore) {
        if (!workspace.isCurrent()) return
        val stat = fitnessHomeStat(year.name, score)
        MobileHomeSummaries.push(workspace.cache, AppRoute.Fitness, stat.value, stat.detail, stat.lines)
    }

    fun handleFailure(error: Throwable, action: String): String? {
        if (error is SessionExpiredFailure) {
            authExpiry.onAuthExpired(AppRoute.Fitness, context.back)
            return null
        }
        return FriendlyError.of(error, action)
    }

    suspend fun loadFitness(refresh: Boolean = false) {
        if (refresh) fitnessRefreshing = true else fitnessLoading = true
        fitnessError = null
        try {
            val loadedYears = sports.fitness.years()
            if (!workspace.isCurrent()) return
            fitnessYears = loadedYears
            val kept = loadedYears.firstOrNull { it.yearNum == fitnessYearId }
            if (kept != null && (refresh || fitnessScore == null)) {
                val score = sports.fitness.score(kept.yearNum)
                if (!workspace.isCurrent()) return
                fitnessScore = score
                if (kept.yearNum == fitnessLatestYear || score.hasResults()) {
                    fitnessLatestYear = kept.yearNum
                    pushFitnessSummary(kept, score)
                }
            } else {
                val candidates = orderedFitnessYears(loadedYears)
                var picked: Pair<FitnessYear, FitnessScore>? = null
                var fallback: Pair<FitnessYear, FitnessScore>? = null
                var lastErr: String? = null
                for (year in candidates.take(3)) {
                    val result = try {
                        Result.success(sports.fitness.score(year.yearNum))
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (e: Exception) {
                        if (e is SessionExpiredFailure) throw e
                        Result.failure(e)
                    }
                    val s = result.getOrNull()
                    if (s == null) {
                        lastErr = result.exceptionOrNull()?.let { FriendlyError.of(it, campusStrings.fitnessActionQuery) }
                            ?: campusStrings.fitnessNoYearData
                        continue
                    }
                    if (s.hasResults()) {
                        picked = year to s
                        break
                    }
                    if (fallback == null) fallback = year to s
                }
                val chosen = picked ?: fallback
                if (!workspace.isCurrent()) return
                if (chosen != null) {
                    fitnessYearId = chosen.first.yearNum
                    fitnessScore = chosen.second
                    fitnessLatestYear = chosen.first.yearNum
                    pushFitnessSummary(chosen.first, chosen.second)
                } else {
                    fitnessYearId = candidates.firstOrNull()?.yearNum
                    fitnessScore = null
                    fitnessError = lastErr ?: campusStrings.fitnessNoYearData
                }
            }
            fitnessLoaded = true
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (e: Exception) {
            fitnessError = handleFailure(e, campusStrings.fitnessActionQuery)
        } finally {
            fitnessLoading = false
            fitnessRefreshing = false
        }
    }

    suspend fun selectFitnessYear(year: FitnessYear) {
        fitnessYearId = year.yearNum
        fitnessLoading = true
        fitnessError = null
        try {
            val score = sports.fitness.score(year.yearNum)
            if (!workspace.isCurrent()) return
            fitnessScore = score
            if (year.yearNum == fitnessLatestYear) pushFitnessSummary(year, score)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (e: Exception) {
            fitnessScore = null
            fitnessError = handleFailure(e, campusStrings.fitnessActionQuery)
        } finally {
            fitnessLoading = false
        }
    }

    suspend fun loadFitnessNotices() {
        fitnessNoticesLoading = true
        fitnessNoticesError = null
        try {
            val list = sports.sports.fitnessNotices(1)
            if (!workspace.isCurrent()) return
            fitnessNotices = list
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (e: Exception) {
            fitnessNoticesError = handleFailure(e, "加载体测通知")
        } finally {
            fitnessNoticesLoading = false
        }
    }

    suspend fun loadRun(termOverride: String? = null, refresh: Boolean = false) {
        if (refresh) runRefreshing = true else runLoading = true
        runScoreError = null
        runRecordsError = null
        try {
            val terms = if (refresh || runTerms.isEmpty()) {
                sports.sports.runTerms(records = false)
            } else runTerms
            if (!workspace.isCurrent()) return
            runTerms = terms
            val targetTerm = (termOverride ?: runTermId).ifBlank { terms.firstOrNull()?.id.orEmpty() }
            runTermId = targetTerm
            if (targetTerm.isBlank()) {
                runScore = null
                runRecords = null
                runLoaded = true
                return
            }
            val scoreResult = try {
                Result.success(sports.sports.runScore(targetTerm))
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                if (e is SessionExpiredFailure) throw e
                Result.failure(e)
            }
            val recordsResult = try {
                Result.success(sports.sports.runRecords(targetTerm, page = 1))
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                if (e is SessionExpiredFailure) throw e
                Result.failure(e)
            }
            if (!workspace.isCurrent()) return
            scoreResult.fold(
                onSuccess = { runScore = it },
                onFailure = { runScoreError = FriendlyError.of(it, "查询乐跑成绩") },
            )
            recordsResult.fold(
                onSuccess = { runRecords = it },
                onFailure = { runRecordsError = FriendlyError.of(it, "查询乐跑记录") },
            )
            runLoaded = true
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (e: Exception) {
            val msg = handleFailure(e, "查询校园乐跑")
            if (msg != null) runScoreError = msg
        } finally {
            runLoading = false
            runRefreshing = false
        }
    }

    suspend fun loadCourses(
        termOverride: String? = null,
        listOverride: SportsCourseList? = null,
        refresh: Boolean = false,
    ) {
        val targetList = listOverride ?: courseListType
        val targetTerm = termOverride ?: courseTermId
        courseListName = targetList.name
        if (refresh) courseRefreshing = true else courseLoading = true
        courseError = null
        try {
            val result = sports.sports.courses(targetTerm, targetList)
            if (!workspace.isCurrent()) return
            courseTerms = result.terms
            courseTermId = result.termId
            courseItems = result.items
            courseLoaded = true
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (e: Exception) {
            courseError = handleFailure(e, "查询体育课程")
        } finally {
            courseLoading = false
            courseRefreshing = false
        }
    }

    fun openInfoDialog(title: String, loader: suspend () -> SportsInformation) {
        dialogState = SportsDialogState.Loading(title)
        scope.launch {
            try {
                val info = loader()
                if (!workspace.isCurrent()) return@launch
                dialogState = SportsDialogState.Info(info.title.ifBlank { title }, info.fields)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                val msg = handleFailure(e, title)
                if (msg != null) dialogState = SportsDialogState.Info(title, emptyList(), error = msg)
                else dialogState = null
            }
        }
    }

    fun openNoticeDialog(notice: SportsFitnessRecord) {
        dialogState = SportsDialogState.Loading(notice.title.ifBlank { "通知详情" })
        scope.launch {
            try {
                val doc: SportsFitnessDocument = sports.sports.fitnessNotice(notice.id)
                if (!workspace.isCurrent()) return@launch
                dialogState = SportsDialogState.Info(
                    title = doc.information.title.ifBlank { notice.title.ifBlank { "通知详情" } },
                    fields = doc.information.fields,
                    links = doc.links,
                )
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                val msg = handleFailure(e, "加载通知详情")
                if (msg != null) dialogState = SportsDialogState.Info(notice.title, emptyList(), error = msg)
                else dialogState = null
            }
        }
    }

    fun openCourseDialog(course: SportsCourse, termId: String) {
        dialogState = SportsDialogState.Course(course = course, termId = termId)
        scope.launch {
            try {
                val detail = sports.sports.course(course.id, termId)
                if (!workspace.isCurrent()) return@launch
                val current = dialogState as? SportsDialogState.Course ?: return@launch
                if (current.course.id == course.id && current.termId == termId) {
                    dialogState = current.copy(detail = detail, loading = false)
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                val msg = handleFailure(e, "查询课程详情")
                val current = dialogState as? SportsDialogState.Course
                if (msg != null && current != null && current.course.id == course.id) {
                    dialogState = current.copy(loading = false, error = msg)
                } else if (msg == null) {
                    dialogState = null
                }
            }
        }
    }

    fun loadCourseScoreInDialog(current: SportsDialogState.Course) {
        dialogState = current.copy(scoreLoading = true, scoreError = null)
        scope.launch {
            try {
                val score = sports.sports.courseScore(current.course.id, current.termId)
                if (!workspace.isCurrent()) return@launch
                val shown = dialogState as? SportsDialogState.Course ?: return@launch
                if (shown.course.id == current.course.id && shown.termId == current.termId) {
                    dialogState = shown.copy(score = score, scoreLoading = false)
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                val msg = handleFailure(e, "查询课程成绩")
                val shown = dialogState as? SportsDialogState.Course
                if (msg != null && shown != null && shown.course.id == current.course.id) {
                    dialogState = shown.copy(scoreLoading = false, scoreError = msg)
                } else if (msg == null) {
                    dialogState = null
                }
            }
        }
    }

    fun startLiveRun() {
        if (startingRun) return
        startingRun = true
        startRunError = null
        scope.launch {
            try {
                val result = sports.runEntry(workspace.accountId)
                if (!workspace.isCurrent()) return@launch
                result.fold(
                    onSuccess = { entry -> activeRunEntry = entry },
                    onFailure = { err -> startRunError = err.message ?: dataStrings.ktorActionFailedRetry },
                )
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                startRunError = handleFailure(e, "启动校园乐跑")
            } finally {
                startingRun = false
            }
        }
    }

    LaunchedEffect(sports, selectedTab) {
        when (selectedTab) {
            TAB_FITNESS -> if (!fitnessLoaded && !fitnessLoading) loadFitness()
            TAB_RUN -> if (!runLoaded && !runLoading) loadRun()
            TAB_COURSES -> if (!courseLoaded && !courseLoading) loadCourses()
        }
    }

    val openPortalWeb: () -> Unit = {
        context.open(AppRoute.Browser(SportsRunWeb.ORIGIN))
    }

    val runningEntry = activeRunEntry
    AnimatedContent(
        targetState = runningEntry,
        modifier = Modifier.fillMaxSize(),
        transitionSpec = { EnterTransition.None togetherWith ExitTransition.None },
        contentKey = { it.orEmpty() },
        label = "campusSportsRunTransition",
    ) { entry ->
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
                        scope.launch { loadRun(refresh = true) }
                    }
                },
            )
        } else {
            val scrollBehavior = rememberGlassTopAppBarScrollBehavior()
            val subtitle = when (selectedTab) {
                TAB_FITNESS -> selectedFitnessYear?.name
                TAB_RUN -> selectedRunTerm?.name
                else -> selectedCourseTerm?.name
            }
            val refreshing = when (selectedTab) {
                TAB_FITNESS -> fitnessRefreshing
                TAB_RUN -> runRefreshing
                else -> courseRefreshing
            }

            PageScaffold(
                title = "校园体育",
                subtitle = subtitle,
                onBack = context.back,
                scrollBehavior = scrollBehavior,
                actions = {
                    when (selectedTab) {
                        TAB_FITNESS -> {
                            if (fitnessYears.size > 1) {
                                var open by remember { mutableStateOf(false) }
                                GlassIconMenu(
                                    expanded = open,
                                    onExpandedChange = { open = it },
                                    icon = { Icon(Icons.Filled.DateRange, contentDescription = campusStrings.fitnessSwitchYearDesc) },
                                ) {
                                    fitnessYears.forEach { year ->
                                        option(year.name, selected = year.yearNum == fitnessYearId, enabled = !fitnessLoading) {
                                            if (year.yearNum != fitnessYearId) scope.launch { selectFitnessYear(year) }
                                        }
                                    }
                                }
                            }
                            GlassToolbarActionButton(onClick = openPortalWeb) {
                                Icon(Icons.Outlined.OpenInNew, contentDescription = "在网页中打开")
                            }
                        }
                        TAB_RUN -> {
                            GlassToolbarActionButton(onClick = { openInfoDialog("乐跑规则与进度") { sports.sports.runRules() } }) {
                                Icon(Icons.Outlined.Info, contentDescription = "乐跑规则")
                            }
                            if (runTerms.size > 1) {
                                var open by remember { mutableStateOf(false) }
                                GlassIconMenu(
                                    expanded = open,
                                    onExpandedChange = { open = it },
                                    icon = { Icon(Icons.Filled.DateRange, contentDescription = "切换学期") },
                                ) {
                                    runTerms.forEach { term ->
                                        option(term.name, selected = term.id == runTermId, enabled = !runLoading) {
                                            if (term.id != runTermId) scope.launch { loadRun(termOverride = term.id) }
                                        }
                                    }
                                }
                            }
                        }
                        else -> {
                            if (courseTerms.size > 1) {
                                var open by remember { mutableStateOf(false) }
                                GlassIconMenu(
                                    expanded = open,
                                    onExpandedChange = { open = it },
                                    icon = { Icon(Icons.Filled.DateRange, contentDescription = "切换学期") },
                                ) {
                                    courseTerms.forEach { term ->
                                        option(term.name, selected = term.id == courseTermId, enabled = !courseLoading) {
                                            if (term.id != courseTermId) scope.launch { loadCourses(termOverride = term.id) }
                                        }
                                    }
                                }
                            }
                            GlassToolbarActionButton(onClick = openPortalWeb) {
                                Icon(Icons.Outlined.OpenInNew, contentDescription = "在网页中打开")
                            }
                        }
                    }
                },
                bottomContent = {
                    DockedPageTabs(
                        tabs = listOf("体测", "校园乐跑", "体育课程"),
                        selectedTabIndex = selectedTab,
                        onTabSelected = { selectedTab = it },
                    )
                },
            ) { page ->
                DropRefresh(
                    refreshing = refreshing,
                    onRefresh = {
                        scope.launch {
                            when (selectedTab) {
                                TAB_FITNESS -> loadFitness(refresh = true)
                                TAB_RUN -> loadRun(refresh = true)
                                else -> loadCourses(refresh = true)
                            }
                        }
                    },
                    scrollBehavior = scrollBehavior,
                    topPadding = page.top,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    PageList(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = page.top + 12.dp, bottom = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        when (selectedTab) {
                            TAB_FITNESS -> fitnessTabItems(
                                strings = campusStrings,
                                years = fitnessYears,
                                selectedYear = selectedFitnessYear,
                                score = fitnessScore,
                                loading = fitnessLoading,
                                refreshing = fitnessRefreshing,
                                error = fitnessError,
                                notices = fitnessNotices,
                                noticesExpanded = fitnessNoticesExpanded,
                                noticesLoading = fitnessNoticesLoading,
                                noticesError = fitnessNoticesError,
                                onRetry = { scope.launch { loadFitness() } },
                                onItemClick = { year, index ->
                                    openInfoDialog("项目详情") { sports.sports.fitnessItem(year.yearNum, index + 1) }
                                },
                                onGraduationScore = {
                                    openInfoDialog("毕业体测总评") { sports.sports.graduationScore() }
                                },
                                onToggleNotices = {
                                    fitnessNoticesExpanded = !fitnessNoticesExpanded
                                    if (fitnessNoticesExpanded && fitnessNotices.isEmpty() && !fitnessNoticesLoading) {
                                        scope.launch { loadFitnessNotices() }
                                    }
                                },
                                onRetryNotices = { scope.launch { loadFitnessNotices() } },
                                onNoticeClick = { openNoticeDialog(it) },
                            )
                            TAB_RUN -> runTabItems(
                                termId = runTermId,
                                score = runScore,
                                scoreError = runScoreError,
                                records = runRecords,
                                recordsError = runRecordsError,
                                loading = runLoading,
                                startingRun = startingRun,
                                startRunError = startRunError,
                                bgBridgeEnabled = bgBridgeEnabled,
                                kindFilter = runKindFilter,
                                scoreExpanded = runScoreExpanded,
                                onStartRun = ::startLiveRun,
                                onToggleBgBridge = { enabled ->
                                    if (enabled) confirmEnableBgBridge = true
                                    else {
                                        workspace.platform.setSportsBgLocationBridgeEnabled(false)
                                        bgBridgeEnabled = false
                                    }
                                },
                                onOpenRules = { openInfoDialog("乐跑规则与进度") { sports.sports.runRules() } },
                                onOpenWeb = openPortalWeb,
                                onRetry = { scope.launch { loadRun(refresh = true) } },
                                onKindFilter = { runKindName = it?.name.orEmpty() },
                                onToggleScoreExpanded = { runScoreExpanded = !runScoreExpanded },
                                onRecordClick = { record ->
                                    if (record.detailAvailable) {
                                        openInfoDialog(record.title.ifBlank { "跑步记录详情" }) {
                                            sports.sports.runDetail(record)
                                        }
                                    }
                                },
                            )
                            else -> coursesTabItems(
                                listType = courseListType,
                                items = courseItems,
                                termId = courseTermId,
                                loading = courseLoading,
                                error = courseError,
                                onSelectList = { next ->
                                    if (next != courseListType && !courseLoading) {
                                        scope.launch { loadCourses(listOverride = next) }
                                    }
                                },
                                onRetry = { scope.launch { loadCourses(refresh = true) } },
                                onCourseClick = { openCourseDialog(it, courseTermId) },
                                onOpenWeb = openPortalWeb,
                            )
                        }
                    }
                }
            }
        }
    }

    // ── 实验性后台定位桥确认对话框 ──
    RoundDialog(
        show = confirmEnableBgBridge,
        title = "开启后台定位实验桥？",
        summary = "此开关为实验性能力：在实时乐跑进入后台时，将系统定位桥接到学校网页页面以降低轨迹中断风险。不同系统版本下行为可能存在差异，请以学校页面实际记录为准。",
        onDismissRequest = { confirmEnableBgBridge = false },
    ) {
        DialogButtons(
            confirm = "确认开启",
            onConfirm = {
                confirmEnableBgBridge = false
                workspace.platform.setSportsBgLocationBridgeEnabled(true)
                bgBridgeEnabled = true
            },
            cancel = commonStrings.cancel,
            onCancel = { confirmEnableBgBridge = false },
        )
    }

    // ── 通用详情 / 通知 / 课程弹窗 ──
    when (val state = dialogState) {
        is SportsDialogState.Loading -> RoundDialog(
            show = true,
            title = state.title,
            onDismissRequest = { dialogState = null },
        ) {
            Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                LoadingState(commonStrings.loading)
            }
        }
        is SportsDialogState.Info -> RoundDialog(
            show = true,
            title = state.title,
            onDismissRequest = { dialogState = null },
        ) {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (state.error != null) {
                    Text(state.error, color = DzhzTheme.colors.danger, style = DzhzTheme.type.small)
                } else if (state.fields.isEmpty()) {
                    Text(commonStrings.empty, color = DzhzTheme.colors.muted, style = DzhzTheme.type.small)
                } else {
                    state.fields.forEach { field ->
                        FieldRow(field.label, field.value, stacked = true)
                    }
                }
                if (state.links.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.links.forEach { link ->
                            PillButton(
                                text = "在网页中打开链接",
                                onClick = {
                                    dialogState = null
                                    context.openWeb(link)
                                },
                                modifier = Modifier.fillMaxWidth(),
                                small = true,
                                icon = Icons.Outlined.OpenInNew,
                            )
                        }
                    }
                }
                DialogButtons(confirm = commonStrings.close, onConfirm = { dialogState = null })
            }
        }
        is SportsDialogState.Course -> RoundDialog(
            show = true,
            title = state.course.name.ifBlank { "课程详情" },
            onDismissRequest = { dialogState = null },
        ) {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                when {
                    state.loading -> Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                        LoadingState(commonStrings.loading)
                    }
                    state.error != null -> Text(state.error, color = DzhzTheme.colors.danger, style = DzhzTheme.type.small)
                    else -> {
                        val fields = state.detail?.fields.orEmpty().ifEmpty {
                            listOfNotNull(
                                state.course.teacher.takeIf { it.isNotBlank() }?.let { SportsField("教师", it) },
                                state.course.time.takeIf { it.isNotBlank() }?.let { SportsField("时间", it) },
                                state.course.address.takeIf { it.isNotBlank() }?.let { SportsField("地点", it) },
                                state.course.quota.takeIf { it.isNotBlank() }?.let { SportsField("名额", it) },
                            )
                        }
                        fields.forEach { field ->
                            FieldRow(field.label, field.value, stacked = true)
                        }
                    }
                }

                when {
                    state.scoreLoading -> NoticeBar("正在读取课程成绩与考勤…", tone = NoticeTone.Info)
                    state.scoreError != null -> NoticeBar(state.scoreError, tone = NoticeTone.Warning)
                    state.score != null -> SolidCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(state.score.title.ifBlank { "课程成绩" }, style = DzhzTheme.type.body, fontWeight = FontWeight.SemiBold)
                            if (state.score.fields.isEmpty()) {
                                Text("暂无课程成绩记录", style = DzhzTheme.type.small, color = DzhzTheme.colors.muted)
                            } else {
                                state.score.fields.forEach { FieldRow(it.label, it.value, stacked = true) }
                            }
                        }
                    }
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton(
                        text = if (state.score == null) "成绩与考勤" else "刷新成绩",
                        onClick = { loadCourseScoreInDialog(state) },
                        enabled = !state.scoreLoading,
                        modifier = Modifier.weight(1f),
                        small = true,
                    )
                    PillButton(
                        text = "网页办理",
                        onClick = {
                            dialogState = null
                            openPortalWeb()
                        },
                        modifier = Modifier.weight(1f),
                        small = true,
                        icon = Icons.Outlined.OpenInNew,
                    )
                }
                DialogButtons(confirm = commonStrings.close, onConfirm = { dialogState = null })
            }
        }
        null -> Unit
    }
}

private fun LazyListScope.fitnessTabItems(
    strings: com.xjtu.toolbox.campus.l10n.CampusStringsTable,
    years: List<FitnessYear>,
    selectedYear: FitnessYear?,
    score: FitnessScore?,
    loading: Boolean,
    refreshing: Boolean,
    error: String?,
    notices: List<SportsFitnessRecord>,
    noticesExpanded: Boolean,
    noticesLoading: Boolean,
    noticesError: String?,
    onRetry: () -> Unit,
    onItemClick: (FitnessYear, Int) -> Unit,
    onGraduationScore: () -> Unit,
    onToggleNotices: () -> Unit,
    onRetryNotices: () -> Unit,
    onNoticeClick: (SportsFitnessRecord) -> Unit,
) {
    when {
        loading && score == null -> item("fitness-loading") {
            Box(Modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) {
                LoadingState(strings.fitnessLoading)
            }
        }
        years.isEmpty() && error != null && score == null -> item("fitness-error") {
            ErrorState(strings.fitnessError(error), onRetry = onRetry, modifier = Modifier.fillMaxWidth())
        }
        years.isEmpty() -> item("fitness-empty") {
            EmptyState(strings.fitnessEmptyYears, modifier = Modifier.fillMaxWidth())
        }
        else -> {
            score?.let { result ->
                item("fitness-hero") {
                    FitnessScoreHeroCard(result, strings)
                }
                if (result.items.isNotEmpty()) {
                    item("fitness-items") {
                        SolidCard(Modifier.fillMaxWidth()) {
                            Column {
                                Text(
                                    strings.fitnessItemsTitle,
                                    style = DzhzTheme.type.body,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                                )
                                if (result.items.any { it.value == "未测" }) {
                                    Text(
                                        strings.fitnessUntestedNote,
                                        style = DzhzTheme.type.note,
                                        color = DzhzTheme.colors.muted,
                                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp).offset(y = (-6).dp),
                                    )
                                }
                                result.items.forEachIndexed { index, item ->
                                    FitnessItemEntryRow(
                                        item = item,
                                        strings = strings,
                                        onClick = if (selectedYear != null && !loading && !refreshing) {
                                            { onItemClick(selectedYear, index) }
                                        } else null,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            if (error != null && score == null) {
                item("fitness-year-error") {
                    ErrorState(strings.fitnessError(error), onRetry = onRetry, modifier = Modifier.fillMaxWidth())
                }
            }
            item("fitness-graduation") {
                SolidCard(Modifier.fillMaxWidth(), onClick = onGraduationScore) {
                    ListRow(
                        title = "毕业体测总评",
                        note = "查看各学年体测汇总与毕业达标情况",
                        leading = { IconTile(Icons.Outlined.Info, DzhzTheme.colors.accent, size = 40.dp) },
                        chevron = true,
                    )
                }
            }
            item("fitness-notices") {
                SolidCard(Modifier.fillMaxWidth()) {
                    ExpandRow(
                        title = "体测通知",
                        summary = if (notices.isNotEmpty()) "最近 ${notices.size} 条通知" else "点击查看体育部最新通知",
                        expanded = noticesExpanded,
                        onToggle = onToggleNotices,
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            when {
                                noticesLoading -> LoadingState("正在加载体测通知…")
                                noticesError != null -> ErrorState(noticesError, onRetry = onRetryNotices)
                                notices.isEmpty() -> EmptyState("暂无体测通知")
                                else -> notices.forEach { notice ->
                                    ListRow(
                                        title = notice.title.ifBlank { "未命名通知" },
                                        note = notice.summary,
                                        chevron = true,
                                        contentPadding = PaddingValues(vertical = 8.dp),
                                        onClick = { onNoticeClick(notice) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.runTabItems(
    termId: String,
    score: SportsInformation?,
    scoreError: String?,
    records: SportsRunRecords?,
    recordsError: String?,
    loading: Boolean,
    startingRun: Boolean,
    startRunError: String?,
    bgBridgeEnabled: Boolean,
    kindFilter: SportsRunKind?,
    scoreExpanded: Boolean,
    onStartRun: () -> Unit,
    onToggleBgBridge: (Boolean) -> Unit,
    onOpenRules: () -> Unit,
    onOpenWeb: () -> Unit,
    onRetry: () -> Unit,
    onKindFilter: (SportsRunKind?) -> Unit,
    onToggleScoreExpanded: () -> Unit,
    onRecordClick: (SportsRunRecord) -> Unit,
) {
    item("run-start-card") {
        SolidCard(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    IconTile(Icons.AutoMirrored.Filled.DirectionsRun, DzhzTheme.colors.accent, size = 44.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("实时校园乐跑", style = DzhzTheme.type.body, fontWeight = FontWeight.SemiBold)
                        Text("内置隔离网页打开学校跑步页，支持 OLED 防误触黑屏遮罩", style = DzhzTheme.type.note, color = DzhzTheme.colors.muted)
                    }
                }
                PillButton(
                    text = if (startingRun) "正在进入跑步页…" else "开始跑步",
                    onClick = onStartRun,
                    enabled = !startingRun,
                    primary = true,
                    icon = Icons.AutoMirrored.Filled.DirectionsRun,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton(
                        text = "乐跑规则",
                        onClick = onOpenRules,
                        small = true,
                        icon = Icons.Outlined.Info,
                        modifier = Modifier.weight(1f),
                    )
                    PillButton(
                        text = "网页打开",
                        onClick = onOpenWeb,
                        small = true,
                        icon = Icons.Outlined.OpenInNew,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (startRunError != null) {
                    NoticeBar(
                        text = startRunError,
                        title = "未能启动实时跑步",
                        tone = NoticeTone.Danger,
                        trailing = { PillButton("重试", onStartRun, small = true) },
                    )
                }
            }
        }
    }

    item("run-settings") {
        SolidCard(Modifier.fillMaxWidth()) {
            SwitchPreference(
                title = "后台定位实验桥",
                summary = if (bgBridgeEnabled) "已开启：切到后台时桥接系统定位到学校网页" else "实验性功能，默认关闭",
                checked = bgBridgeEnabled,
                onCheckedChange = onToggleBgBridge,
                startAction = { Icon(Icons.Outlined.LocationOn, contentDescription = null, tint = if (bgBridgeEnabled) DzhzTheme.colors.accent else DzhzTheme.colors.muted) },
            )
        }
    }

    when {
        loading && score == null && records == null -> item("run-loading") {
            Box(Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
                LoadingState("正在加载校园乐跑数据…")
            }
        }
        termId.isBlank() && scoreError == null && recordsError == null -> item("run-no-terms") {
            EmptyState("暂无可查询的乐跑学期")
        }
        else -> {
            if (scoreError != null) {
                item("run-score-error") {
                    NoticeBar(
                        text = scoreError,
                        title = "乐跑成绩加载失败",
                        tone = NoticeTone.Warning,
                        trailing = { PillButton("重试", onRetry, small = true) },
                    )
                }
            }
            score?.let { info ->
                item("run-summary") {
                    SolidCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("乐跑成绩概览", style = DzhzTheme.type.body, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                info.runCounts?.let { counts ->
                                    Tag(text = "折算 ${formatOneDecimalIfNeeded(counts.points)} 分", color = DzhzTheme.colors.accent)
                                }
                            }
                            info.runCounts?.let { counts ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    RunMetricBox(label = "A 类有效", value = "${counts.normal} 次", modifier = Modifier.weight(1f))
                                    RunMetricBox(label = "B 类有效", value = "${counts.b} 次", modifier = Modifier.weight(1f))
                                    RunMetricBox(label = "合计", value = "${counts.normal + counts.b} 次", modifier = Modifier.weight(1f))
                                }
                            }
                            if (info.fields.isNotEmpty()) {
                                ExpandRow(
                                    title = "学校原始统计",
                                    expanded = scoreExpanded,
                                    onToggle = onToggleScoreExpanded,
                                    contentPadding = PaddingValues(top = 4.dp),
                                ) {
                                    Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        info.fields.forEach { FieldRow(it.label, it.value, stacked = true) }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (recordsError != null) {
                item("run-records-error") {
                    NoticeBar(
                        text = recordsError,
                        title = "乐跑记录加载失败",
                        tone = NoticeTone.Warning,
                        trailing = { PillButton("重试", onRetry, small = true) },
                    )
                }
            }

            records?.let { data ->
                val filtered = data.items.filter { kindFilter == null || it.kind == kindFilter }
                item("run-record-filters") {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppFilterChip(selected = kindFilter == null, onClick = { onKindFilter(null) }, label = "全部 (${data.items.size})")
                        AppFilterChip(
                            selected = kindFilter == SportsRunKind.A,
                            onClick = { onKindFilter(SportsRunKind.A) },
                            label = "A 类",
                        )
                        AppFilterChip(
                            selected = kindFilter == SportsRunKind.B,
                            onClick = { onKindFilter(SportsRunKind.B) },
                            label = "B 类",
                        )
                    }
                }
                if (filtered.isEmpty()) {
                    item("run-records-empty") {
                        EmptyState(if (data.items.isEmpty()) "本学期暂无乐跑记录" else "当前筛选下没有记录")
                    }
                } else {
                    val grouped = filtered.groupBy { it.monthLabel.ifBlank { "其他记录" } }
                    grouped.forEach { (month, rows) ->
                        item("run-group-$month") {
                            SolidCard(Modifier.fillMaxWidth()) {
                                Column {
                                    Text(
                                        "$month · ${rows.size} 条",
                                        style = DzhzTheme.type.note,
                                        color = DzhzTheme.colors.muted,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                                    )
                                    rows.forEach { record ->
                                        val note = record.fields.joinToString(" · ") { "${it.label}：${it.value}" }
                                        ListRow(
                                            title = record.dayLabel.ifBlank { record.title },
                                            note = note,
                                            trailing = {
                                                record.kind?.let { kind ->
                                                    Tag(
                                                        text = "${kind.name} 类",
                                                        color = if (kind == SportsRunKind.A) SemanticColors.current.success.foreground else DzhzTheme.colors.accent,
                                                    )
                                                }
                                            },
                                            chevron = record.detailAvailable,
                                            onClick = if (record.detailAvailable) ({ onRecordClick(record) }) else null,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.coursesTabItems(
    listType: SportsCourseList,
    items: List<SportsCourse>,
    termId: String,
    loading: Boolean,
    error: String?,
    onSelectList: (SportsCourseList) -> Unit,
    onRetry: () -> Unit,
    onCourseClick: (SportsCourse) -> Unit,
    onOpenWeb: () -> Unit,
) {
    item("course-filters") {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(
                SportsCourseList.MINE to "我的课程",
                SportsCourseList.AVAILABLE to "可选课程",
                SportsCourseList.NEXT_TERM to "下学期",
                SportsCourseList.FAVORITES to "收藏",
            ).forEach { (type, label) ->
                AppFilterChip(selected = listType == type, onClick = { onSelectList(type) }, label = label)
            }
        }
    }

    when {
        loading && items.isEmpty() -> item("course-loading") {
            Box(Modifier.fillMaxWidth().padding(vertical = 36.dp), contentAlignment = Alignment.Center) {
                LoadingState("正在加载体育课程…")
            }
        }
        error != null && items.isEmpty() -> item("course-error") {
            ErrorState(error, onRetry = onRetry, modifier = Modifier.fillMaxWidth())
        }
        items.isEmpty() -> item("course-empty") {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                EmptyState("当前筛选下暂无体育课程")
                PillButton("在网页中查看", onClick = onOpenWeb, icon = Icons.Outlined.OpenInNew, small = true)
            }
        }
        else -> {
            if (error != null) {
                item("course-stale-error") {
                    NoticeBar(error, tone = NoticeTone.Warning, trailing = { PillButton("重试", onRetry, small = true) })
                }
            }
            itemsIndexed(items, key = { index, course -> "${termId}_${course.id}_$index" }) { _, course ->
                SolidCard(Modifier.fillMaxWidth(), onClick = { onCourseClick(course) }) {
                    ListRow(
                        title = course.name.ifBlank { "体育课程" },
                        note = listOf(course.teacher, course.time, course.address, course.quota)
                            .filter { it.isNotBlank() }
                            .joinToString("\n"),
                        noteLines = 4,
                        titleLines = 2,
                        chevron = course.id.isNotBlank(),
                    )
                }
            }
            item("course-web-fallback") {
                PillButton(
                    text = "在网页中办理选课 / 退课",
                    onClick = onOpenWeb,
                    icon = Icons.Outlined.OpenInNew,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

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
    val dark = LocalIsDarkTheme.current
    val colors = DzhzTheme.colors
    val dataStrings = DataStrings.current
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
            LoadingState("正在准备跑步页面…", Modifier.fillMaxSize())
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
    val runStartedAtMs = remember(controller) { kotlin.time.Clock.System.now().toEpochMilliseconds() }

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
            controller.show()
        }
    }
    LaunchedEffect(controller, controller.running) {
        while (workspace.isCurrent()) {
            val nowMs = kotlin.time.Clock.System.now().toEpochMilliseconds()
            val elapsedSec = ((nowMs - runStartedAtMs) / 1000L).coerceAtLeast(0L)
            runCatching {
                workspace.platform.notifications.syncCampusLiveActivity(
                    CampusLiveActivityPolicy.Snapshot.SportsRun(
                        elapsedSeconds = elapsedSec,
                        distanceText = "跑步计时中",
                        paused = !controller.running,
                    ),
                    nowEpochMs = nowMs,
                )
            }
            kotlinx.coroutines.delay(5_000L)
        }
    }
    DisposableEffect(controller) {
        onDispose {
            controller.darkCover = false
            controller.dismissLeave()
            workspace.scope.launch {
                runCatching {
                    workspace.platform.notifications.syncCampusLiveActivity(
                        CampusLiveActivityPolicy.Snapshot.None,
                    )
                }
            }
        }
    }

    BackHandler(enabled = true) {
        if (!darkCover) controller.guardedBack()
    }

    if (!workspace.isCurrent()) {
        KtorPageBox {
            ErrorState(
                message = dataStrings.ktorAccountSwitched,
                onRetry = null,
                modifier = Modifier.fillMaxSize(),
            )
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
                            "校园乐跑",
                            style = DzhzTheme.type.body,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (controller.running) {
                            Tag(text = "跑步中", color = SemanticColors.current.success.foreground)
                        }
                    }
                    if (bgBridgeEnabled) {
                        Text(
                            "后台定位实验桥已开启",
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
                    Icon(Icons.Filled.DarkMode, contentDescription = "OLED 防误触黑屏")
                }
                AppIconButton(
                    onClick = {
                        if (bgBridgeEnabled) onDisableBgBridge() else onRequestEnableBgBridge()
                    },
                ) {
                    Icon(
                        Icons.Outlined.LocationOn,
                        contentDescription = "后台定位实验桥",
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
                                text = "在网页中打开",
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
                        if (controller.running) "防误触黑屏中 · 跑步进行中" else "防误触黑屏中",
                        color = Color.White.copy(alpha = 0.24f + progress * 0.36f),
                        style = DzhzTheme.type.body,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        "长按屏幕或水平滑动解锁",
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
        title = "离开跑步页面？",
        summary = SportsRunWeb.LEAVE_MESSAGE,
        onDismissRequest = controller::dismissLeave,
    ) {
        DialogButtons(
            confirm = "确认离开",
            onConfirm = controller::confirmLeave,
            cancel = commonStrings.cancel,
            onCancel = controller::dismissLeave,
            danger = true,
        )
    }
}

@Composable
private fun FitnessScoreHeroCard(
    score: FitnessScore,
    strings: com.xjtu.toolbox.campus.l10n.CampusStringsTable,
) {
    val primary = DzhzTheme.colors.accent
    val muted = DzhzTheme.colors.muted
    SolidCard(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth()) {
            HeroMesh(base = AppCardColor, accent = primary, modifier = Modifier.matchParentSize())
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(strings.fitnessTotalScore, color = muted, style = DzhzTheme.type.note)
                val total = score.totalScore.trim().toDoubleOrNull()
                if (total != null) {
                    RollingNumberText(
                        value = total,
                        format = { if (score.totalScore.contains('.')) oneDecimal(it) else it.roundToInt().toString() },
                        color = primary,
                        style = DzhzTheme.type.large,
                        fontWeight = FontWeight.Bold,
                    )
                } else {
                    Text(score.totalScore, color = primary, style = DzhzTheme.type.large, fontWeight = FontWeight.Bold)
                }
                val meta = listOf(score.totalGrade, score.reportStatus).filter { it.isNotBlank() }.joinToString(" · ")
                if (meta.isNotBlank()) Text(meta, style = DzhzTheme.type.small)
            }
        }
    }
}

@Composable
private fun FitnessItemEntryRow(
    item: FitnessItem,
    strings: com.xjtu.toolbox.campus.l10n.CampusStringsTable,
    onClick: (() -> Unit)?,
) {
    val untested = item.value == "未测"
    val muted = DzhzTheme.colors.muted
    val accent = when {
        untested -> muted.copy(alpha = 0.5f)
        item.tone.lowercase() == "green" -> SemanticColors.current.success.foreground
        item.tone.lowercase() == "red" -> DzhzTheme.colors.danger
        else -> DzhzTheme.colors.accent
    }
    CompositionLocalProvider(LocalContentColor provides if (untested) muted else DzhzTheme.colors.ink) {
        ListRow(
            title = item.name,
            leading = { Dot(accent, size = 9.dp) },
            trailing = {
                Column(horizontalAlignment = Alignment.End) {
                    if (untested) {
                        Text(strings.fitnessUntested, style = DzhzTheme.type.small, color = muted)
                    } else {
                        Text(item.value, style = DzhzTheme.type.small, fontWeight = FontWeight.Bold)
                        Text(item.grade, color = accent, style = DzhzTheme.type.note)
                    }
                }
            },
            onClick = onClick,
        )
    }
}

@Composable
private fun RunMetricBox(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .background(DzhzTheme.colors.page, shape = ContinuousRoundedShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(value, style = DzhzTheme.type.body, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(1.dp))
        Text(label, style = DzhzTheme.type.note, color = DzhzTheme.colors.muted)
    }
}

private fun oneDecimal(value: Float): String {
    val negative = value < 0
    val scaled = round(abs(value) * 10).toLong()
    val body = "${scaled / 10}.${scaled % 10}"
    return if (negative) "-$body" else body
}

private fun formatOneDecimalIfNeeded(value: Double): String {
    val rounded = round(value * 10.0) / 10.0
    return if (rounded % 1.0 == 0.0) rounded.toInt().toString() else rounded.toString()
}
