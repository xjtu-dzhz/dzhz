package com.xjtu.toolbox.termreport

import android.annotation.SuppressLint
import android.webkit.WebView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.MusicOff
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Share
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.drawToBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.agent.AgentForward
import com.xjtu.toolbox.card.shareImage
import com.xjtu.toolbox.error.FriendlyError
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.nav.appRouteOf
import com.xjtu.toolbox.platform.BackHandler
import com.xjtu.toolbox.platform.showBriefMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.window.WindowDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 正在看的那份总结。[termCode] 非空表示支持随时按最新缓存刷新重算（包括往期补分）。 */
private data class Viewing(
    val html: String,
    val agentSnapshot: String?,
    val term: KnownTerm?,
    val termCode: String? = term?.code,
    val missing: List<Pair<String, AppRoute>>? = emptyList(),
    /** false = 预览模式（期末抢先预览或调试指定学期），刷新时不覆盖存档。 */
    val archive: Boolean = true,
)

/** WebView 的内容只留在导航条目的内存中。 */
private class TermReportViewerState : ViewModel() {
    var viewing by mutableStateOf<Viewing?>(null)
}

/**
 * 学期总结（#282）。
 * - 所有已结束的学期均支持生成、归档与随时刷新重算（晚出成绩或被小学期挤进往期也能补上）；
 * - 当前学期进入最后 2 周时开放「抢先预览」（不存档），正式结束后自动转为可归档总结。
 */
@Composable
fun TermReportScreen(onBack: () -> Unit, onAskAgent: (AgentForward) -> Unit, onNavigate: (AppRoute) -> Unit) {
    val context = LocalContext.current
    val env = remember(context) { AndroidTermReportEnv(context) }
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    // 把原生状态栏 + 顶栏按钮高度折算成 CSS 像素传给 HTML，避免顶部内容被原生控件遮挡
    val statusBarDp = with(density) { WindowInsets.statusBars.getTop(density).toDp().value }
    val navBarDp = with(density) { WindowInsets.navigationBars.getBottom(density).toDp().value }
    val htmlTopInset = (statusBarDp + 72f).toInt().coerceAtLeast(80)
    val htmlBottomInset = (navBarDp + 52f).toInt().coerceAtLeast(52)

    var status by remember { mutableStateOf<TermStatus?>(null) }
    var saved by remember { mutableStateOf(TermReportStore.codes(env)) }
    var metas by remember { mutableStateOf<Map<String, TermReportMeta>>(emptyMap()) }
    val account = AccountContext.activeAccountId
    val viewer = viewModel(key = "term-report:${account.orEmpty()}") { TermReportViewerState() }
    val viewing = viewer.viewing
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    /** 结果读到后才清掉待补项，返回较早或重算被打断时仍可重试。 */
    var pendingSourceId by rememberSaveable(account) { mutableStateOf<String?>(null) }
    var viewedCode by rememberSaveable(account) { mutableStateOf<String?>(null) }
    var viewedArchive by rememberSaveable(account) { mutableStateOf(false) }

    fun display(report: Viewing?) {
        viewer.viewing = report
        viewedCode = report?.termCode
        viewedArchive = report?.archive == true
        if (report == null) pendingSourceId = null
    }

    fun openArchived(code: String) {
        val html = TermReportStore.load(env, code) ?: return
        display(
            Viewing(
                html = html,
                agentSnapshot = TermReportStore.agentSnapshot(env, code),
                term = status?.allEnded?.firstOrNull { it.code == code },
                termCode = code,
                missing = null,
            )
        )
    }

    fun reloadSaved() {
        val codes = TermReportStore.codes(env)
        saved = codes
        metas = codes.mapNotNull { c -> TermReportStore.meta(env, c)?.let { c to it } }.toMap()
    }

    LaunchedEffect(Unit) {
        reloadSaved()
        status = termStatus()
    }

    /** 非空 = 正在补数据，盖一层加载窗。 */
    var fillSteps by remember { mutableStateOf<List<FillStep>?>(null) }
    var fillJob by remember { mutableStateOf<Job?>(null) }
    var showJob by remember { mutableStateOf<Job?>(null) }
    var skipping by remember { mutableStateOf(false) }

    /**
     * 先补齐本机不全的数据（加载窗里逐项显示，可跳过），再生成。[archive] 为 false 时不存进往期。
     * 整个过程只有一个协程：返回 / 关闭取消它，finally 里把加载窗和 busy 一并收掉，不会卡住。
     */
    fun show(
        archive: Boolean = true,
        fillMissing: Boolean = true,
        pendingSource: AppRoute? = null,
        resolve: suspend () -> KnownTerm?,
    ) {
        if (busy) return
        busy = true
        error = null
        showJob = scope.launch {
            try {
                val term = resolve() ?: run {
                    if (viewer.viewing == null) display(null)
                    error = "没找到这个学期"
                    // 查看器（刷新路径）里没有错误位，单独提示失败原因。
                    showBriefMessage("没找到这个学期，暂时无法刷新")
                    return@launch
                }
                if (pendingSource != null) {
                    val ready = withTimeoutOrNull(2_500L) {
                        // 子页面可能还在写缓存，只等用户刚去加载的这一项。
                        while (!cachedReportHasBlock(env, term, pendingSource, account)) delay(200)
                        true
                    }
                    if (ready != true || AccountContext.activeAccountId != account) return@launch
                }
                val filler = if (fillMissing) TermDataFill(env, term) else null
                val plan = filler?.plan().orEmpty()
                if (filler != null && plan.isNotEmpty()) {
                    var steps = plan
                    fillSteps = steps
                    val job = launch {
                        for (i in plan.indices) {
                            steps = steps.toMutableList().also { it[i] = it[i].copy(state = FillState.RUNNING) }
                            fillSteps = steps
                            val done = filler.runStep(plan[i])
                            steps = steps.toMutableList().also { it[i] = done }
                            fillSteps = steps
                        }
                        delay(500) // 让最后一项的结果看得见再关
                    }
                    fillJob = job
                    job.join() // 点了「跳过」只取消这个子任务，这里照常往下生成
                    fillJob = null
                    fillSteps = null
                }
                runCatching {
                    val r = loadTermReport(env, term, refreshProjectStory = fillMissing)
                    if (pendingSource != null &&
                        (AccountContext.activeAccountId != account || r.missing.any { it.second == pendingSource })
                    ) return@launch
                    val html = r.toHtml(topInsetPx = htmlTopInset, bottomInsetPx = htmlBottomInset)
                    val snapshot = r.agentSnapshot()
                    // 自动补全仅更新这次查看的报告，避免用不完整的缓存覆盖原存档。
                    if (archive && pendingSource == null) {
                        val meta = TermReportMeta(
                            title = r.mainTitle().name,
                            summary = buildList {
                                r.grades?.let { add("GPA %.2f".format(it.gpa)) }
                                r.courses?.let { add("${it.courses} 门课") }
                                r.card?.let { add("¥%.0f".format(it.spend)) }
                            }.joinToString(" · "),
                            updatedAt = System.currentTimeMillis(),
                        )
                        withContext(Dispatchers.IO) { TermReportStore.save(env, term.code, html, snapshot, meta) }
                    }
                    // 学校那边就没有的那几块，不再提示「去加载」
                    val unavailable = unavailableBlocks(AccountContext.activeAccountId, term.code)
                    Viewing(html, snapshot, term, term.code, r.missing.filterNot { MISSING_LABEL_KEYS[it.first] in unavailable }, archive)
                }.onSuccess {
                    display(it)
                    pendingSourceId = null
                    reloadSaved()
                    if (archive && pendingSource != null) showBriefMessage("已补全当前报告，原存档已保留")
                }.onFailure { e ->
                    if (e is CancellationException) throw e
                    if (archive && viewer.viewing == null) openArchived(term.code)
                    val message = FriendlyError.of(e, "生成学期总结")
                    if (viewer.viewing != null) {
                        showBriefMessage(message)
                    } else {
                        display(null)
                        error = message
                    }
                }
            } finally {
                fillSteps = null
                fillJob = null
                skipping = false
                busy = false
            }
        }
    }

    fun show(term: KnownTerm, archive: Boolean = true) = show(archive) { term }

    fun cancelShow() {
        showJob?.cancel()
        showJob = null
    }

    LaunchedEffect(viewing) {
        val archived = viewing?.takeIf { it.missing == null } ?: return@LaunchedEffect
        val code = archived.termCode ?: return@LaunchedEffect
        val term = archived.term ?: cachedReportTerm(code) ?: resolveTerm(env, code)
        val missing = if (term == null) emptyList() else cachedReportMissing(env, term)
        if (viewer.viewing === archived) viewer.viewing = archived.copy(term = term, missing = missing)
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        val code = viewedCode
        val pending = pendingSourceId?.let(::appRouteOf)
        if (code != null && !busy && (pending != null || viewer.viewing == null)) {
            if (viewedArchive && viewer.viewing == null) openArchived(code)
            if (pending != null || viewer.viewing == null) {
                show(viewedArchive, fillMissing = false, pendingSource = pending) {
                    viewer.viewing?.term ?: cachedReportTerm(code) ?: resolveTerm(env, code)
                }
            }
        }
    }

    fun closeReport() {
        cancelShow()
        display(null)
    }

    BackHandler(enabled = viewing != null || fillSteps != null || viewedCode != null) {
        if (fillSteps != null) cancelShow() else closeReport()
    }
    var viewerMissingBarVisible by remember { mutableStateOf(false) }
    LaunchedEffect(viewing?.html) { if (viewing == null) viewerMissingBarVisible = false }
    com.xjtu.toolbox.ui.components.ReportToPidai(
        "学期总结",
        hint = "要我帮你点评一下这学期的总结吗？",
        orbBottomClearance = { if (viewing != null && viewerMissingBarVisible) 108.dp else 0.dp },
    ) {
        viewing?.let { return@ReportToPidai it.agentSnapshot ?: "正在查看学期总结报告。" }
        val s = status ?: return@ReportToPidai null
        com.xjtu.toolbox.ui.components.pidaiSnapshot {
            s.ended?.let { note("可回顾已结束学期：${it.name}") }
            s.current?.let { (t, w) -> note("进行中学期：${t.name}第 $w/${t.weeks} 周") }
            if (saved.isNotEmpty()) section("已存档的往期总结", saved, max = 12) { termLabel(it) }
        }
    }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF171B42), Color(0xFF221A4C), Color(0xFF120F28))))) {
        val v = viewing
        if (v != null) {
            ReportViewer(
                v,
                busy = busy,
                onRefresh = {
                    val t = v.term
                    val code = v.termCode
                    when {
                        t != null -> show(t, v.archive)
                        code != null -> show(v.archive) { resolveTerm(env, code) }
                    }
                },
                onMissingBarVisibleChange = { viewerMissingBarVisible = it },
                onLoad = { route ->
                    if (!busy && v.termCode != null) {
                        pendingSourceId = route.id
                        onNavigate(route)
                    }
                },
            )
        } else if (viewedCode != null && busy) {
            Column(Modifier.align(Alignment.Center).padding(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Body("正在恢复报告…")
                ReportProgress()
            }
        } else {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 68.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // 顶部视觉徽章，与报告内页插画风呼应
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Brush.linearGradient(listOf(Color(0xFF6366F1), Color(0xFFA855F7)))),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                    Column {
                        Text("学期总结", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Small("纯本机计算 · 数据不上传")
                    }
                }

                val s = status
                val ended = s?.ended
                val current = s?.current
                // 主操作卡片
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.13f), Color.White.copy(alpha = 0.06f))))
                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(24.dp))
                        .padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    when {
                        s == null -> {
                            Body("正在查校历…")
                            ReportProgress()
                        }
                        ended == null -> {
                            Big("还没到时候")
                            Body(current?.let { (t, week) -> "${t.name}现在是第 $week 周，共 ${t.weeks} 周，全部结束后就能生成正式存档。" }
                                ?: "校历里还没有已经结束的学期。")
                        }
                        ended.code in saved -> {
                            val meta = metas[ended.code]
                            Big("${ended.name}\n的总结")
                            if (meta != null) {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Badge("「${meta.title}」", accent = true)
                                    if (meta.summary.isNotBlank()) Badge(meta.summary)
                                }
                            }
                            Body("随时可按最新缓存刷新重算，成绩出得晚也能补上。")
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Pill("查看总结", enabled = !busy) { openArchived(ended.code) }
                                Pill("重新计算", filled = false, enabled = !busy) { show(ended) }
                            }
                        }
                        else -> {
                            Big("${ended.name}\n结束啦")
                            Body("汇总手机里本学期的课表、考勤、成绩、图书馆、作业考试、校园卡、体测与使用记录，生成一份可永久回顾的个人报告。")
                            Pill("开始回顾", enabled = !busy) { show(ended) }
                            Small("没准备好也没关系，想看的时候再来")
                        }
                    }
                    // 期末最后两周开放「抢先预览」（不落盘覆盖存档）
                    if (current != null && current.second >= (current.first.weeks - 1).coerceAtLeast(1)) {
                        val (t, week) = current
                        Spacer(Modifier.height(2.dp))
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color(0xFFA5B4FC).copy(alpha = 0.14f))
                                .clickable(enabled = !busy, role = Role.Button) { show(t, archive = false) }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("抢先预览 · ${t.name}", color = Color(0xFFC7D2FE), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                Small("已到第 $week/${t.weeks} 周，可先看预览版（不存档）")
                            }
                            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = Color(0xFFC7D2FE), modifier = Modifier.size(20.dp))
                        }
                    } else if (current != null && ended != null) {
                        Small("${current.first.name}还在进行中（第 ${current.second}/${current.first.weeks} 周），学期结束后再来揭晓正式总结")
                    }
                }

                if (busy && fillSteps == null) {
                    Body("正在整理报告…")
                    ReportProgress()
                }

                error?.let { Body(it, color = Color(0xFFFFB4A9)) }

                // 调试版专用：示例数据预览 + 指定学期真实数据
                if (com.xjtu.toolbox.BuildConfig.DEBUG) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pill("示例数据预览（调试）", filled = false, enabled = !busy) {
                            val demo = demoTermReport()
                            display(Viewing(demo.toHtml(htmlTopInset, htmlBottomInset), demo.agentSnapshot(), null, null, archive = false))
                        }
                        Pill("$DEBUG_TERM 真实数据（调试）", filled = false, enabled = !busy) {
                            show(archive = false) { resolveTerm(env, DEBUG_TERM) }
                        }
                    }
                }

                // 往期回顾：合并已存档 + 校历中所有已结束的历史学期，支持补生成与随时重算
                val historyCodes = buildList {
                    addAll(saved)
                    status?.allEnded?.forEach { if (it.code !in this) add(it.code) }
                }.filter { it != ended?.code }.sortedDescending()

                if (historyCodes.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Small("往期回顾（支持随时刷新补全）")
                    historyCodes.forEach { code ->
                        val isSaved = code in saved
                        val meta = metas[code]
                        val known = status?.allEnded?.firstOrNull { it.code == code }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(Color.White.copy(alpha = if (isSaved) 0.11f else 0.06f))
                                .border(1.dp, Color.White.copy(alpha = if (isSaved) 0.14f else 0.08f), RoundedCornerShape(18.dp))
                                .clickable(enabled = !busy, role = Role.Button) {
                                    if (isSaved) openArchived(code)
                                    else if (known != null) show(known, archive = true)
                                    else show(archive = true) { resolveTerm(env, code) }
                                }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(termLabel(code), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                when {
                                    meta != null -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text("「${meta.title}」", color = Color(0xFFFDE68A), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                        if (meta.summary.isNotBlank()) Text(meta.summary, color = Color.White.copy(alpha = 0.65f), fontSize = 12.sp)
                                    }
                                    isSaved -> Small("已生成 · 随时回看")
                                    else -> Small("尚未生成 · 整理这学期的记录")
                                }
                            }
                            if (!isSaved) Badge("生成")
                            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = Color.White.copy(alpha = 0.6f), modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
        }
        RoundButton(Icons.Default.Close, "关闭", Modifier.statusBarsPadding().padding(12.dp)) {
            when {
                fillSteps != null -> cancelShow()
                viewing != null || (viewedCode != null && busy) -> closeReport()
                else -> onBack()
            }
        }
        fillSteps?.let { steps ->
            FillOverlay(
                steps,
                skipping = skipping,
                onSkip = { if (!skipping) { skipping = true; fillJob?.cancel() } },
                onCancel = ::cancelShow,
            )
        }
    }
}

private const val DEBUG_TERM = "2025-2026-2"

@Composable
internal fun FillOverlay(steps: List<FillStep>, skipping: Boolean, onSkip: () -> Unit, onCancel: () -> Unit) {
    val finished = steps.count { it.state != FillState.WAITING && it.state != FillState.RUNNING }
    val active = steps.firstOrNull { it.state == FillState.RUNNING }
    val status = when {
        skipping || finished == steps.size -> "正在整理报告…"
        active == null -> "正在准备…"
        else -> "正在读取${active.label}…"
    }
    WindowDialog(
        show = true,
        title = "正在补齐学期数据",
        onDismissRequest = onCancel,
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("$status  $finished/${steps.size}", modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            if (skipping || finished == steps.size) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            else LinearProgressIndicator(progress = finished.toFloat() / steps.size.coerceAtLeast(1), modifier = Modifier.fillMaxWidth())
            Column(Modifier.heightIn(max = 200.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            steps.forEach { s ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val colors = MiuixTheme.colorScheme
                    Icon(
                        when (s.state) {
                            FillState.DONE -> Icons.Default.Check
                            FillState.FAILED -> Icons.Default.ErrorOutline
                            FillState.RUNNING -> Icons.Default.ChevronRight
                            else -> Icons.Default.Remove
                        },
                        contentDescription = when (s.state) {
                            FillState.DONE -> "已完成"
                            FillState.FAILED -> "读取失败"
                            FillState.RUNNING -> "正在读取"
                            FillState.WAITING -> "等待"
                            else -> "已跳过"
                        },
                        tint = when (s.state) {
                            FillState.DONE, FillState.RUNNING -> colors.primary
                            FillState.FAILED -> colors.error
                            else -> colors.onSurfaceVariantSummary
                        },
                        modifier = Modifier.size(20.dp),
                    )
                    Column(Modifier.weight(1f)) {
                        Text(s.label, fontSize = 15.sp)
                        if (s.note.isNotBlank()) Text(s.note, color = colors.onSurfaceVariantSummary, fontSize = 12.sp)
                    }
                }
            }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TextButton("取消", onCancel, modifier = Modifier.weight(1f))
                TextButton("跳过补齐", onSkip, enabled = !skipping && finished < steps.size, modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.textButtonColorsPrimary())
            }
        }
    }
}

@Composable
private fun ReportProgress(modifier: Modifier = Modifier) {
    LinearProgressIndicator(
        modifier = modifier.fillMaxWidth(), height = 2.dp,
        colors = ProgressIndicatorDefaults.progressIndicatorColors(
            foregroundColor = Color(0xFFC7D2FE), backgroundColor = Color.White.copy(alpha = 0.12f),
        ),
    )
}

/** 存下来的 HTML 用 WebView 原样展示；右上角收进单个胶囊操作条，小岱问答统一交给悬浮球；缺数据时底部给去加载的入口。 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun ReportViewer(
    v: Viewing,
    busy: Boolean,
    onRefresh: () -> Unit,
    onMissingBarVisibleChange: (Boolean) -> Unit,
    onLoad: (AppRoute) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var webView by remember { mutableStateOf<WebView?>(null) }
    // 背景音乐默认关；第一次打开才去取直链，带加载态与失败回弹提示
    var musicOn by remember { mutableStateOf(false) }
    var musicUsed by remember { mutableStateOf(false) }
    var musicState by remember { mutableStateOf(MusicState.OFF) }
    if (musicUsed) {
        BackgroundMusic(
            playing = musicOn,
            onStateChange = { musicState = it },
            onFailed = {
                if (musicOn) showBriefMessage("背景音乐加载失败，请稍后重试")
                musicOn = false
                musicState = MusicState.OFF
            },
        )
    }
    var hintClosed by remember(v.html) { mutableStateOf(false) }
    var sharing by remember { mutableStateOf(false) }
    val loadingMusic = musicOn && musicState == MusicState.LOADING
    val toolbarStatus = listOfNotNull(
        "正在刷新报告".takeIf { busy },
        "正在加载音乐".takeIf { loadingMusic },
        "正在准备分享".takeIf { sharing },
    ).joinToString(" · ")
    val missing = v.missing.orEmpty()
    val missingVisible = missing.isNotEmpty() && !hintClosed
    LaunchedEffect(missingVisible) { onMissingBarVisibleChange(missingVisible) }
    com.xjtu.toolbox.main.PidaiAvoidWebView()
    // 提示条放在报告下面而不是盖在上面：WebView 让出高度，页面按剩下的空间排，不会被挡住
    Column(Modifier.fillMaxSize().background(Color(0xFF101426))) {
        Box(Modifier.fillMaxWidth().weight(1f)) {
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        // 缺省 WRAP_CONTENT 时页面视口高度为 0，`height:100%` 的滚动容器塌掉，整页空白
                        layoutParams = android.view.ViewGroup.LayoutParams(
                            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        setBackgroundColor(0xFF101426.toInt())
                        settings.javaScriptEnabled = true
                        // 锁定网页文字缩放为 100%，避免系统超大字体把单页排版撑爆
                        settings.textZoom = 100
                        // 报告里的链接（去 GitHub 点星）交给浏览器，不在报告里跳走
                        webViewClient = object : android.webkit.WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, request: android.webkit.WebResourceRequest): Boolean {
                                runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, request.url)) }
                                return true
                            }
                        }
                        webView = this
                    }
                },
                update = {
                    if (it.tag != v.html) {
                        it.tag = v.html
                        it.loadDataWithBaseURL(null, v.html, "text/html", "utf-8", null)
                    }
                },
                onRelease = { it.destroy() },
                modifier = Modifier.fillMaxSize(),
            )
            Column(
                Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(12.dp),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    Modifier.clip(CircleShape)
                        .background(Color(0xFF101426).copy(alpha = 0.56f))
                        .border(1.dp, Color.White.copy(alpha = 0.16f), CircleShape)
                        .padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (v.term != null || v.termCode != null) {
                        ToolbarIconButton(Icons.Default.Refresh, "按最新数据刷新", enabled = !busy && !sharing, onClick = onRefresh)
                    }
                    ToolbarIconButton(
                        icon = if (musicOn) Icons.Default.MusicNote else Icons.Default.MusicOff,
                        label = if (musicOn) "关闭背景音乐" else "打开背景音乐",
                        tint = if (musicState == MusicState.PLAYING) Color(0xFFFDE68A) else Color.White,
                    ) {
                        musicUsed = true
                        musicOn = !musicOn
                    }
                    ToolbarIconButton(Icons.Default.Share, "截这一页分享", enabled = webView != null && !busy && !sharing) {
                        if (sharing || busy) return@ToolbarIconButton
                        val w = webView ?: return@ToolbarIconButton
                        sharing = true
                        scope.launch {
                            try {
                                // 进入纯净分享模式（隐藏页码/进度条、显示品牌水印），截完立即恢复
                                w.evaluateJavascript("window.__setShareMode && window.__setShareMode(true)", null)
                                delay(120)
                                val bmp = w.drawToBitmap().asImageBitmap()
                                w.evaluateJavascript("window.__setShareMode && window.__setShareMode(false)", null)
                                shareImage(context, bmp, "term-report.png", "分享学期总结")
                            } finally {
                                w.evaluateJavascript("window.__setShareMode && window.__setShareMode(false)", null)
                                sharing = false
                            }
                        }
                    }
                }
                if (toolbarStatus.isNotEmpty()) {
                    Text(
                        "$toolbarStatus…", color = Color.White, fontSize = 12.sp,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF101426).copy(alpha = 0.85f))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
        }
        if (missingVisible) {
            Column(
                Modifier.fillMaxWidth().background(Color(0xFF16122E)).navigationBarsPadding()
                    .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.Top) {
                    Text(
                        "还没读到${missing.joinToString("、") { it.first }}：可能没登录或学校系统暂时连不上。也可以打开对应页面加载一次，回来自动补上",
                        color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp, modifier = Modifier.weight(1f).padding(top = 6.dp),
                    )
                    Box(
                        Modifier.size(32.dp).clip(CircleShape).clickable { hintClosed = true },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Default.Close, contentDescription = "关闭提示", tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(18.dp)) }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    missing.forEach { (name, route) -> Pill("去加载$name", filled = false, enabled = !busy) { onLoad(route) } }
                }
            }
        }
    }
}

@Composable
private fun ToolbarIconButton(icon: ImageVector, label: String, tint: Color = Color.White, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = label, tint = tint.copy(alpha = if (enabled) 1f else 0.45f), modifier = Modifier.size(20.dp)) }
}

@Composable
private fun RoundButton(icon: ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.size(40.dp).clip(CircleShape).background(Color(0xFF101426).copy(alpha = 0.56f))
            .border(1.dp, Color.White.copy(alpha = 0.16f), CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = label, tint = Color.White) }
}

@Composable
private fun Badge(text: String, accent: Boolean = false) = Text(
    text,
    color = if (accent) Color(0xFFFDE68A) else Color.White.copy(alpha = 0.85f),
    fontSize = 12.sp,
    fontWeight = FontWeight.Medium,
    modifier = Modifier
        .clip(CircleShape)
        .background(if (accent) Color(0xFFFDE68A).copy(alpha = 0.16f) else Color.White.copy(alpha = 0.12f))
        .padding(horizontal = 10.dp, vertical = 4.dp),
)

@Composable
private fun Big(text: String) = Text(text, color = Color.White, fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold)

@Composable
private fun Body(text: String, color: Color = Color.White.copy(alpha = 0.9f)) =
    Text(text, color = color, fontSize = 15.sp, lineHeight = 22.sp)

@Composable
private fun Small(text: String) = Text(text, color = Color.White.copy(alpha = 0.68f), fontSize = 12.sp)

@Composable
private fun Pill(text: String, filled: Boolean = true, enabled: Boolean = true, onClick: () -> Unit) {
    Text(
        text,
        color = when {
            !enabled -> Color.White.copy(alpha = 0.55f)
            filled -> Color(0xFF1B1F4B)
            else -> Color.White
        },
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(CircleShape)
            .background(if (enabled && filled) Color.White else Color.White.copy(alpha = if (enabled) 0.15f else 0.08f))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 11.dp),
    )
}
