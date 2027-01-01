package com.xjtu.toolbox.mobile

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.xjtu.toolbox.account.attendanceSite
import com.xjtu.toolbox.account.ktorFitnessSource
import com.xjtu.toolbox.account.scores
import com.xjtu.toolbox.account.timetable
import com.xjtu.toolbox.attendance.AttendanceApi
import com.xjtu.toolbox.auth.LoginType
import com.xjtu.toolbox.hello.MajorHistoryStore
import com.xjtu.toolbox.home.HomeStatStore
import com.xjtu.toolbox.home.ensureKtorSchedule
import com.xjtu.toolbox.jwapp.withPreciseScores
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.schedule.readAs
import com.xjtu.toolbox.schedule.writeAs
import com.xjtu.toolbox.termreport.MusicOutput
import com.xjtu.toolbox.termreport.studentYearsFor
import kotlinx.coroutines.CoroutineScope
import com.xjtu.toolbox.card.CampusCardSnapshot
import com.xjtu.toolbox.card.CampusCardSource
import com.xjtu.toolbox.data.l10n.DataStrings
import com.xjtu.toolbox.demo.DemoScheduleHost
import com.xjtu.toolbox.fitness.FitnessSource
import com.xjtu.toolbox.home.HomeStat
import com.xjtu.toolbox.jwapp.TermScore
import com.xjtu.toolbox.platform.showFailure
import com.xjtu.toolbox.schedule.JwxtScheduleSource
import com.xjtu.toolbox.schedule.ScheduleCacheStore
import com.xjtu.toolbox.termreport.MusicState
import com.xjtu.toolbox.termreport.ReportExport
import com.xjtu.toolbox.termreport.ReportFiles
import com.xjtu.toolbox.termreport.ReportViewerSurface
import com.xjtu.toolbox.termreport.ReportWebContent
import com.xjtu.toolbox.termreport.ReportWebEvents
import com.xjtu.toolbox.termreport.ReportWebPage
import com.xjtu.toolbox.termreport.StudentYears
import com.xjtu.toolbox.termreport.TermMajorRecord
import com.xjtu.toolbox.termreport.TermReportEnv
import com.xjtu.toolbox.termreport.TermReportHost
import com.xjtu.toolbox.termreport.TermReportScreen
import com.xjtu.toolbox.termreport.playReportMusic
import io.github.dzhz.ui.page.LocalPageVisible
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import androidx.compose.runtime.snapshotFlow

/** 学期手账、年度手账。页面和统计在 `:feature:termreport`，这里接上 iOS、鸿蒙共用的取数。 */
@Composable
internal fun KtorTermReportPage(context: KtorPageContext) {
    val workspace = context.workspace
    val demo = context.demo
    val report = workspace.platform.report
    var logo by remember(workspace) { mutableStateOf<String?>(null) }
    var installDate by remember(workspace) { mutableStateOf<LocalDate?>(null) }
    LaunchedEffect(workspace) {
        installDate = runCatching { report.loadInstallDate() }.getOrNull()
        logo = runCatching { report.loadLogoDataUri() }.getOrNull()
    }
    val env = remember<TermReportEnv?>(workspace, demo) {
        if (demo != null) KtorDemoTermReportEnv(demo) { installDate } else ktorTermReportEnv(workspace) { installDate }
    } ?: return KtorNoDemoPage(DataStrings.current.ktorPageTermReport, context)
    val host = remember(workspace, env) { report.createHost(env, { logo }, workspace::isCurrent) }
    TermReportScreen(host = host, onBack = context.back, onNavigate = context.open)
}

/** 没登录是 null。 */
internal fun ktorTermReportEnv(workspace: KtorWorkspace, installedAt: () -> LocalDate? = { null }): TermReportEnv? =
    if (workspace.isDemo || !workspace.isLoggedIn) null else KtorTermReportEnv(workspace, installedAt)

/** 手账要的数据。联网的几项都静默：密码被拒过、在冷却期、要短信验证时返回 null，那一项就跳过。 */
private class KtorTermReportEnv(
    private val workspace: KtorWorkspace,
    private val installedAt: () -> LocalDate?,
) : TermReportEnv {
    private val accounts get() = workspace.accounts
    private val epoch get() = workspace.epoch

    private fun owns(account: String?) = (account == null || account == workspace.accountId) && workspace.isCurrent()

    override fun cache(account: String?): ScheduleCacheStore {
        if (!owns(account)) throw CancellationException("账号已切换") // l10n-ignore
        return workspace.cache
    }

    override fun reports(account: String?): ReportFiles = workspace.platform.report.files(account ?: workspace.accountId)

    override suspend fun customCourseCount(account: String?, termCode: String): Int =
        if (owns(account)) workspace.schedule.customCourses.getByTerm(workspace.accountId, termCode).size else 0

    /** 体测页看过也算，不只认补齐时存下的。 */
    override fun fitness(account: String?): HomeStat? = if (!owns(account)) null else
        workspace.cache.readAs<HomeStat>(FITNESS_KEY, Long.MAX_VALUE) ?: HomeStatStore(workspace.cache).pushed(AppRoute.Fitness)

    override fun saveFitness(stat: HomeStat, account: String?) {
        if (owns(account)) workspace.cache.writeAs(FITNESS_KEY, stat)
    }

    override fun installDate(): LocalDate? = installedAt()

    override fun majorHistory(account: String?): List<TermMajorRecord> =
        if (!owns(account)) emptyList() else MajorHistoryStore.read(workspace.accountId).map {
            TermMajorRecord(it.at, it.profession, it.department)
        }

    override suspend fun cardSnapshot(account: String?): CampusCardSnapshot? =
        if (owns(account)) workspace.card.homeSnapshot(workspace.accountId) else null

    private suspend fun opened(type: LoginType): Boolean = try {
        accounts.canRefreshSilently(epoch, workspace.accountId) && workspace.isCurrent() && run {
            accounts.withAccount(epoch) { it.loginSite(type, interactive = false) }
            true
        }
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        false
    }

    override suspend fun jwxt(): JwxtScheduleSource? =
        if (opened(LoginType.JWXT)) accounts.timetable(epoch, interactive = false) else null

    override suspend fun cacheSchedule(
        jwxt: JwxtScheduleSource,
        cache: ScheduleCacheStore,
        termCode: String,
        isCurrent: () -> Boolean,
    ) {
        ensureKtorSchedule(workspace, jwxt, termCode, cache = cache) { workspace.isCurrent() && isCurrent() }
    }

    override suspend fun attendance(): AttendanceApi? =
        if (opened(LoginType.ATTENDANCE)) AttendanceApi(accounts.attendanceSite(epoch, interactive = false)) else null

    override suspend fun scores(): List<TermScore>? {
        if (!opened(LoginType.JWAPP)) return null
        val source = accounts.scores(epoch, workspace.accountId, interactive = false, preciseInteractive = false)
        val precise = try {
            source.preciseScores()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            null
        }
        return source.getGrade(null).withPreciseScores(precise)
    }

    override suspend fun campusCard(): CampusCardSource? =
        if (opened(LoginType.CAMPUS_CARD)) workspace.card.homeSource() else null

    override suspend fun fitnessSource(): FitnessSource? =
        if (opened(LoginType.FITNESS)) ktorFitnessSource(accounts, epoch, interactive = false) else null

    override fun studentYears(account: String?): StudentYears? =
        if (owns(account)) accounts.studentYearsFor(epoch, workspace.accountId) else null

    override fun birthday(account: String?): LocalDate? = if (!owns(account)) null else
        accounts.profileFor(epoch, workspace.accountId)?.value?.birthdate?.take(10)
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    override suspend fun refreshStudentYears(account: String?): StudentYears? {
        if (!owns(account)) return null
        if (accounts.canRefreshSilently(epoch, workspace.accountId)) accounts.refreshProfile(epoch)
        return studentYears(account)
    }

    private companion object {
        const val FITNESS_KEY = "term_report_fitness"
    }
}

/** 报告网页由 [viewer] 嵌进页面的几端用这一份；自己有网页控件的端直接实现 [TermReportHost]。 */
internal class KtorTermReportHost(
    override val env: TermReportEnv,
    override val debugTools: Boolean,
    private val logo: () -> String?,
    private val redirect: suspend (String) -> Pair<Int, String?>,
    private val music: () -> MusicOutput,
    private val viewer: (CoroutineScope) -> ReportViewerSurface,
) : TermReportHost {
    override fun logoDataUri(): String? = logo()

    @Composable
    override fun Music(
        songId: Long,
        playing: Boolean,
        onStateChange: (MusicState) -> Unit,
        onFailed: () -> Unit,
    ) {
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        val visible = LocalPageVisible.current
        val currentPlaying by rememberUpdatedState(playing)
        var attempt by remember(songId) { mutableIntStateOf(0) }
        LaunchedEffect(songId, lifecycle, visible, attempt) {
            val enabled = lifecycle.currentStateFlow.combine(snapshotFlow { currentPlaying && visible.value }) { stage, shown ->
                shown && stage.isAtLeast(Lifecycle.State.RESUMED)
            }
            playReportMusic(
                songId = songId,
                enabled = enabled,
                request = redirect,
                create = music,
                state = onStateChange,
                failed = {
                    onFailed()
                    attempt++
                },
            )
        }
    }

    @Composable
    override fun Web(content: ReportWebContent, events: ReportWebEvents, modifier: Modifier) {
        // 渲染进程退出会关掉这次 Web。重新打开时连同原生端令牌一起重建。
        val scope = rememberCoroutineScope()
        val surface = remember(content.html) { viewer(scope) }
        val bridgePage = remember(surface) { KtorReportWebPage(surface, scope) }
        val currentEvents by rememberUpdatedState(events)
        DisposableEffect(surface, bridgePage) {
            surface.setRendererGoneListener { currentEvents.onGone() }
            currentEvents.onPage(bridgePage)
            onDispose {
                surface.setRendererGoneListener(null)
                currentEvents.onPage(null)
            }
        }
        surface.Mount(
            html = remember(content.html) { content.prepared() },
            annual = content.paper,
            modifier = modifier,
            onLoad = { currentEvents.onLoaded(bridgePage) },
        )
    }
}

private class KtorReportWebPage(
    private val surface: ReportViewerSurface,
    private val scope: kotlinx.coroutines.CoroutineScope,
) : ReportWebPage {
    override fun eval(script: String, onResult: ((String?) -> Unit)?) {
        // Keep evaluation isolated to the approved native report surface actions.
        when {
            "__setPrivate" in script && "__slideParts" in script -> {
                if (onResult == null) return
                val modern = surface.modern
                if (modern != null) onResult(modern.toString())
                else scope.launch {
                    val ready = snapshotFlow { surface.modern }.filterNotNull().first()
                    if (surface.isAttached) onResult(ready.toString())
                }
            }
            "__openToc" in script || "openContents" in script || "toc" in script -> {
                surface.openContents()
                onResult?.invoke("true")
            }
            "__setPrivate(" in script || "setPrivacy" in script -> {
                val masked = when {
                    "__setPrivate(true)" in script -> true
                    "__setPrivate(false)" in script -> false
                    else -> "true" in script
                }
                surface.setPrivate(masked) { ok -> onResult?.invoke(ok.toString()) }
            }
            else -> onResult?.invoke(null)
        }
    }

    override suspend fun shareCurrent(title: String) = surface.shareCurrent(title)

    override suspend fun exportAll(album: String, onProgress: (Int, Int) -> Unit): ReportExport {
        val exported = surface.exportAll(album, onProgress)
        return ReportExport(
            saved = exported.savedCount,
            failedPages = exported.failedPages,
            share = { title ->
                scope.launch {
                    try {
                        exported.share(title)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        showFailure(DataStrings.current.ktorSaveFailedRetry)
                    }
                }
            },
        )
    }
}

private class KtorDemoTermReportEnv(
    private val demo: DemoScheduleHost,
    private val installedAt: () -> LocalDate?,
) : TermReportEnv {
    private val rootFiles = KtorMemoryReportFiles()
    private var fitnessStat: HomeStat? = null

    override fun cache(account: String?): ScheduleCacheStore = demo.cache(account)
    override fun reports(account: String?): ReportFiles = rootFiles
    override suspend fun customCourseCount(account: String?, termCode: String): Int =
        demo.customCourses.getByTerm(account.orEmpty(), termCode).size
    override fun fitness(account: String?): HomeStat? = fitnessStat
    override fun saveFitness(stat: HomeStat, account: String?) { fitnessStat = stat }
    override fun installDate(): LocalDate? = installedAt()
    override fun majorHistory(account: String?): List<TermMajorRecord> = emptyList()
    override suspend fun cardSnapshot(account: String?): CampusCardSnapshot? = null
    override suspend fun jwxt(): JwxtScheduleSource? = null
    override suspend fun cacheSchedule(
        jwxt: JwxtScheduleSource,
        cache: ScheduleCacheStore,
        termCode: String,
        isCurrent: () -> Boolean,
    ) = Unit
    override suspend fun attendance(): AttendanceApi? = null
    override suspend fun scores(): List<TermScore>? = demo.student.scores.getGrade(null)
    override suspend fun campusCard(): CampusCardSource? = demo.student.campusCard
    override suspend fun fitnessSource(): FitnessSource? = null
    override fun studentYears(account: String?): StudentYears =
        StudentYears(demo.student.grade, demo.student.schoolingYears)
    override fun birthday(account: String?): LocalDate? = null
    override suspend fun refreshStudentYears(account: String?): StudentYears =
        StudentYears(demo.student.grade, demo.student.schoolingYears)
}

private class KtorMemoryReportFiles(
    private val files: MutableMap<String, String> = mutableMapOf(),
    private val folders: MutableMap<String, KtorMemoryReportFiles> = mutableMapOf(),
) : ReportFiles {
    override fun read(name: String): String? = files[name]

    override fun write(name: String, text: String) {
        files[name] = text
    }

    override fun delete(name: String) {
        files.remove(name)
        if (name.endsWith(".html")) {
            val stem = name.removeSuffix(".html")
            if (stem.isNotEmpty()) files.remove("$stem.meta.json")
        }
    }

    override fun names(): List<String> = files.keys.toList()

    override fun folder(name: String): ReportFiles = folders.getOrPut(name) { KtorMemoryReportFiles() }
}
