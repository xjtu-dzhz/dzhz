package com.xjtu.toolbox.mobile

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.xjtu.toolbox.attendance.AttendanceApi
import com.xjtu.toolbox.attendance.attendance
import com.xjtu.toolbox.card.CampusCardSnapshot
import com.xjtu.toolbox.card.CampusCardSource
import com.xjtu.toolbox.data.l10n.DataStrings
import com.xjtu.toolbox.fitness.FitnessSource
import com.xjtu.toolbox.home.HomeStat
import com.xjtu.toolbox.jwapp.TermScore
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.schedule.JwxtScheduleSource
import com.xjtu.toolbox.schedule.ScheduleCacheStore
import com.xjtu.toolbox.termreport.MusicState
import com.xjtu.toolbox.termreport.ReportArchive
import com.xjtu.toolbox.termreport.ReportExport
import com.xjtu.toolbox.termreport.ReportFiles
import com.xjtu.toolbox.termreport.ReportPageEnv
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
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import androidx.compose.runtime.snapshotFlow

/**
 * 学期手账 / 年度手账入口。
 * 将 `ReportPageEnv` + `ReportViewerSurface` + `MusicOutput` 适配到 `origin/dev` 的 `TermReportScreen`，
 * 让鸿蒙端 `ReportViewer.ohos.kt` 的 `DzhzReportSurface` 槽位原样保留。
 */
@Composable
internal fun KtorTermReportPage(context: KtorPageContext) {
    if (context.isDemo) {
        KtorNoDemoPage(DataStrings.current.ktorPageTermReport, context)
        return
    }
    val workspace = context.workspace
    val scope = rememberCoroutineScope()
    val schedule = workspace.ktorSchedule ?: return KtorNoDemoPage(DataStrings.current.ktorPageTermReport, context)
    var logo by remember(workspace) { mutableStateOf<String?>(null) }
    var installDate by remember(workspace) { mutableStateOf<LocalDate?>(null) }
    LaunchedEffect(workspace) {
        installDate = runCatching { workspace.platform.report.loadInstallDate() }.getOrNull()
        logo = runCatching { workspace.platform.report.loadLogoDataUri() }.getOrNull()
    }
    val pageEnv = remember(workspace) {
        workspace.platform.report.createEnvironment(
            accountId = workspace.accountId,
            accountType = workspace.accountType,
            schedule = schedule,
            card = workspace.card,
            epoch = workspace.epoch,
            archives = workspace.reportArchives,
            installedAt = { installDate },
        )
    }
    val surface = remember(workspace) {
        workspace.platform.report.createViewer(scope, workspace::isCurrent)
    }
    val host = remember(workspace, pageEnv, surface) {
        KtorTermReportHost(workspace, pageEnv, surface) { logo }
    }
    TermReportScreen(host = host, onBack = context.back, onNavigate = context.open)
}

private class KtorTermReportHost(
    private val workspace: KtorWorkspace,
    private val pageEnv: ReportPageEnv,
    private val surface: ReportViewerSurface,
    private val logoProvider: () -> String?,
) : TermReportHost {
    override val env: TermReportEnv = KtorTermReportEnvAdapter(workspace, pageEnv)

    override fun logoDataUri(): String? = logoProvider()

    @Composable
    override fun Music(
        songId: Long,
        playing: Boolean,
        onStateChange: (MusicState) -> Unit,
        onFailed: () -> Unit,
    ) {
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        val visible = LocalPageVisible.current
        var attempt by remember(songId) { mutableIntStateOf(0) }
        LaunchedEffect(songId, lifecycle, visible, attempt) {
            val enabled = lifecycle.currentStateFlow.combine(snapshotFlow { playing && visible.value }) { stage, shown ->
                shown && stage.isAtLeast(Lifecycle.State.RESUMED)
            }
            playReportMusic(
                songId = songId,
                enabled = enabled,
                request = workspace.platform.report::publicRedirect,
                create = { workspace.platform.report.createMusicOutput(workspace::isCurrent) },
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
        val bridgePage = remember(surface, workspace) { KtorReportWebPage(surface, workspace.scope) }
        DisposableEffect(surface, bridgePage) {
            events.onPage(bridgePage)
            onDispose { events.onPage(null) }
        }
        surface.Mount(
            html = content.prepared(),
            annual = content.paper,
            modifier = modifier,
            onLoad = { events.onLoaded(bridgePage) },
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
            "openContents" in script || "toc" in script -> {
                surface.openContents()
                onResult?.invoke("true")
            }
            "setPrivacy" in script -> {
                val masked = "true" in script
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
            share = { title -> scope.launch { exported.share(title) } },
        )
    }
}

private class KtorTermReportEnvAdapter(
    private val workspace: KtorWorkspace,
    private val delegate: ReportPageEnv,
) : TermReportEnv {
    override fun cache(account: String?): ScheduleCacheStore = delegate.cache(account)

    override fun reports(account: String?): ReportFiles = KtorArchiveFiles(
        term = delegate.termArchive(account),
        year = delegate.yearArchive(account),
        isYear = false,
    )

    override suspend fun customCourseCount(account: String?, termCode: String): Int =
        delegate.customCourseCount(account, termCode)

    override fun fitness(account: String?): HomeStat? = delegate.fitness(account)
    override fun saveFitness(stat: HomeStat, account: String?) = delegate.saveFitness(stat, account)
    override fun installDate(): LocalDate? = delegate.installDate()
    override fun majorHistory(account: String?): List<TermMajorRecord> = delegate.majorHistory(account)
    override suspend fun cardSnapshot(account: String?): CampusCardSnapshot? = delegate.cardSnapshot(account)

    override suspend fun jwxt(): JwxtScheduleSource? = delegate.scheduleForReport()

    override suspend fun cacheSchedule(
        jwxt: JwxtScheduleSource,
        cache: ScheduleCacheStore,
        termCode: String,
        isCurrent: () -> Boolean,
    ) {
        delegate.fillReportSchedule(cache, termCode, isCurrent)
    }

    override suspend fun attendance(): AttendanceApi? = try {
        AttendanceApi(com.xjtu.toolbox.attendance.AttendanceSite(workspace.accounts, workspace.epoch, interactive = true))
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        null
    }

    override suspend fun scores(): List<TermScore>? = delegate.gradesForReport()
    override suspend fun campusCard(): CampusCardSource? = delegate.campusCardForReport()
    override suspend fun fitnessSource(): FitnessSource? = delegate.fitnessForReport()
    override fun studentYears(account: String?): StudentYears? = delegate.studentYears(account)
    override fun birthday(account: String?): LocalDate? = delegate.birthday(account)
    override suspend fun refreshStudentYears(account: String?): StudentYears? = delegate.refreshStudentYears(account)
}

private class KtorArchiveFiles(
    private val term: ReportArchive,
    private val year: ReportArchive,
    private val isYear: Boolean,
) : ReportFiles {
    private val target get() = if (isYear) year else term

    override fun read(name: String): String? = when {
        name.endsWith(".html") -> {
            val stem = name.removeSuffix(".html")
            if (isYear) stem.toIntOrNull()?.let(year::loadYear) else term.loadTerm(stem)
        }
        name.endsWith(".meta.json") && !isYear -> {
            term.termMeta(name.removeSuffix(".meta.json"))?.let {
                com.xjtu.toolbox.util.AppJson.encodeToString(it)
            }
        }
        else -> null
    }

    override fun write(name: String, text: String) {
        if (!name.endsWith(".html")) return
        val stem = name.removeSuffix(".html")
        if (isYear) stem.toIntOrNull()?.let { year.saveYear(it, text) }
        else term.saveTerm(stem, text, null)
    }

    override fun delete(name: String) = Unit

    override fun names(): List<String> =
        if (isYear) year.years().map { "$it.html" }
        else term.termCodes().map { "$it.html" }

    override fun folder(name: String): ReportFiles =
        if (name == "year") KtorArchiveFiles(term, year, isYear = true) else this
}
