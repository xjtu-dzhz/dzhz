package com.xjtu.toolbox.ios

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import com.xjtu.toolbox.agent.AgentForward
import com.xjtu.toolbox.agent.AgentPendingPrompt
import com.xjtu.toolbox.auth.LoginType
import com.xjtu.toolbox.campus.IosCampusSession
import com.xjtu.toolbox.campus.IosPublicHttp
import com.xjtu.toolbox.campus.textbookLibrary
import com.xjtu.toolbox.campus.textbooks
import com.xjtu.toolbox.demo.DEMO_UNAVAILABLE
import com.xjtu.toolbox.demo.DemoScheduleHost
import com.xjtu.toolbox.demo.DemoTextbooks
import com.xjtu.toolbox.jiaocai.JiaocaiTermTextbook
import com.xjtu.toolbox.jiaocai.JiaocaiTermTextbooks
import com.xjtu.toolbox.jiaocai.MobileTextbookPage
import com.xjtu.toolbox.jiaocai.MobileTextbookReader
import com.xjtu.toolbox.jiaocai.TextbookScreen
import com.xjtu.toolbox.jiaocai.currentTermTextbooks
import com.xjtu.toolbox.jiaocai.importShelfPdf
import com.xjtu.toolbox.lms.LmsScreen
import com.xjtu.toolbox.lms.LocalLmsRoute
import com.xjtu.toolbox.lms.StoreLmsCache
import com.xjtu.toolbox.media.DownloadManagerScreen
import com.xjtu.toolbox.media.DownloadedFile
import com.xjtu.toolbox.media.VideoPlayRequest
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.nav.MobileTextbookEntry
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.platform.showBriefMessage
import com.xjtu.toolbox.ui.components.EmptyState
import com.xjtu.toolbox.ui.glass.PageScaffold
import com.xjtu.toolbox.ui.glass.rememberCouiTopAppBarScrollBehavior
import com.xjtu.toolbox.ui.glass.toPaddingValues
import com.xjtu.toolbox.zyxf.ZyxfApi
import com.xjtu.toolbox.zyxf.ZyxfBrowseHost
import com.xjtu.toolbox.zyxf.ZyxfBrowseScreen
import com.xjtu.toolbox.zyxf.ZyxfBrowseViewModel
import com.xjtu.toolbox.zyxf.ZyxfLocalFile
import com.xjtu.toolbox.zyxf.ZyxfSaved
import com.xjtu.toolbox.zyxf.ZyxfSaver
import com.xjtu.toolbox.zyxf.ZyxfTransfer
import com.xjtu.toolbox.zyxf.zyxfTransfer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 演示账号没有数据的页，给一句说明和返回。 */
@Composable
private fun IosStudyUnavailable(title: String, onBack: (() -> Unit)?) {
    PageScaffold(title = title, onBack = onBack) { page ->
        Box(Modifier.fillMaxSize().padding(page.toPaddingValues())) { EmptyState(DEMO_UNAVAILABLE) }
    }
}

// ── 思源学堂 ──────────────────────────────────────────────

@Composable
internal fun IosLmsPage(context: IosPageContext, route: AppRoute.Lms) {
    val demo = context.demo
    if (demo != null) {
        LmsScreen(
            source = demo.lms,
            initialCourseId = route.courseId,
            initialActivityId = route.activityId,
            initialBulletinId = route.bulletinId,
            initialMessages = route.messages,
            onBack = context.back,
        )
        return
    }
    IosSiteGate(context, LoginType.LMS) { session ->
        val workspace = context.workspace
        val study = remember(session) { workspace.study }
        val source = study.lms ?: return@IosSiteGate
        val hints = remember { keyValueStore("feature_hints") }
        // 登录失效后要能回到同一门课、同一个活动
        CompositionLocalProvider(LocalLmsRoute provides route) {
            LmsScreen(
                source = source,
                initialCourseId = route.courseId,
                initialActivityId = route.activityId,
                initialBulletinId = route.bulletinId,
                initialMessages = route.messages,
                onBack = context.back,
                cacheStore = remember(workspace) { StoreLmsCache(workspace.cache, Dispatchers.IO) },
                showFirstUseHint = !hints.getBoolean(LMS_HINT_SHOWN, false),
                onFirstUseHintRead = { hints.putBoolean(LMS_HINT_SHOWN, true) },
                onAskAgent = { forward -> forwardToAgent(context, forward) },
                onOpenUrl = context::openWeb,
                files = study.files,
                videoPlayer = remember(workspace) { IosVideoPlayer(ownsAccount = workspace::isCurrent) },
            )
        }
    }
}

private const val LMS_HINT_SHOWN = "lms_hint_shown"

/** 问题填进小岱的输入框，页面内容挂成附带，由用户自己点发送。 */
private fun forwardToAgent(context: IosPageContext, forward: AgentForward) {
    AgentPendingPrompt.set(forward.text, snapshot = forward.snapshot, draftOnly = true, label = forward.label)
    context.open(AppRoute.Agent)
}

// ── 教材 ──────────────────────────────────────────────────

/** 「教材查询」与「教材全文」两个入口，同一页，开场停在不同的标签。 */
@Composable
internal fun IosTextbookPage(context: IosPageContext, route: AppRoute) {
    val demo = context.demo
    if (demo != null) {
        IosDemoTextbooks(context, demo)
        return
    }
    // 进来时没网就不等登录：书架上导入的 PDF 离线也能看。只看进来那一刻，中途来网不换页
    val offline = remember { IosNetwork.online.value == false }
    if (context.session == null || offline) {
        IosTextbooks(context, route, session = null)
    } else {
        IosSiteGate(context, LoginType.JIAOCAI) { session -> IosTextbooks(context, route, session) }
    }
}

@Composable
private fun IosTextbooks(context: IosPageContext, route: AppRoute, session: IosCampusSession?) {
    val entry = remember(route, session) { MobileTextbookEntry(route, hasCredentials = session != null, navigate = context.open) }
    val cache = context.workspace.cache
    MobileTextbookPage(
        catalog = remember(session) { session?.textbooks() },
        library = remember(session) { session?.textbookLibrary() },
        localPdf = remember(session) { IosLocalPdfStore() },
        shelf = iosTextbookShelf,
        cache = cache,
        termTextbooks = remember(cache) {
            object : JiaocaiTermTextbooks {
                override suspend fun currentTerm(): List<JiaocaiTermTextbook> =
                    withContext(Dispatchers.IO) { cache.currentTermTextbooks() }
            }
        },
        libraryKey = session?.let { ":${it.epoch}" }.orEmpty(),
        initialTab = entry.initialTab,
        authExpiredRoute = route,
        onBack = context.back,
        onOpenBook = entry.onOpenBook,
        importPicker = { shelf ->
            val scope = rememberCoroutineScope()
            val launchPicker: () -> Unit = {
                scope.launch { importShelfPdf(errorMessage = { (it as? IosPdfException)?.message }) { importIosPdf(shelf) } }
            }
            launchPicker
        },
    )
}

@Composable
private fun IosDemoTextbooks(context: IosPageContext, demo: DemoScheduleHost) {
    val textbooks = remember(demo) { DemoTextbooks(demo) }
    TextbookScreen(
        source = textbooks,
        termTextbooks = textbooks,
        onBack = context.back,
        onOpenBook = { ssno, title -> context.open(AppRoute.Jiaocai1Reader(ssno, title)) },
        onUnavailableLibrary = { showBriefMessage(DEMO_UNAVAILABLE) },
    )
}

/** 阅读器。本机导入的 PDF 不登录、不联网。 */
@Composable
internal fun IosTextbookReaderPage(context: IosPageContext, route: AppRoute.Jiaocai1Reader) {
    if (context.demo != null) {
        IosStudyUnavailable(route.title.ifBlank { "教材全文" }, context.back)
        return
    }
    MobileTextbookReader(
        route = route,
        localPdf = remember(route.ssno) { IosLocalPdfStore() },
        shelf = iosTextbookShelf,
        onBack = context.back,
    ) { show ->
        IosSiteGate(context, LoginType.JIAOCAI) { session -> show(remember(session) { session.textbookLibrary() }) }
    }
}

// ── 学辅 ──────────────────────────────────────────────────

private const val ZYXF_TITLE = "仲英学辅资料站"

@Composable
internal fun IosZyxfPage(context: IosPageContext) {
    val workspace = context.workspace
    // 放在底栏上时是一格，没有上一页可回
    val onTab = remember(workspace) {
        iosTabs(iosSettings.bottomBar, workspace.accountType).has(IosTarget.App(AppRoute.Zyxf))
    }
    val onBack = context.back.takeUnless { onTab }
    if (context.demo != null) {
        IosStudyUnavailable(ZYXF_TITLE, onBack)
        return
    }
    val study = remember(workspace) { workspace.study }
    val model: ZyxfBrowseViewModel = viewModel(key = "zyxf") {
        if (zyxfTransfer == null) zyxfTransfer = ZyxfTransfer(IosPublicHttp.client)
        ZyxfBrowseViewModel(IosZyxfHost(study.files))
    }
    PageScaffold(
        title = ZYXF_TITLE,
        onBack = onBack,
        // 折叠行为只在这里接一次：骨架已经接了滚动，列表再接一遍顶栏会收两倍
        scrollBehavior = rememberCouiTopAppBarScrollBehavior(),
        // 底部和两侧由外壳让开，列表从浮着的底栏下面滚过去
        contentWindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Top),
    ) { page ->
        ZyxfBrowseScreen(
            vm = model,
            contentPadding = PaddingValues(bottom = context.bottomPadding),
            contentTopPadding = page.top,
            onLocateDownload = { ref -> context.open(AppRoute.DownloadManager(focusFileUri = ref)) },
        )
    }
}

private class IosZyxfHost(private val files: IosFiles) : ZyxfBrowseHost {
    override val saver = ZyxfSaver { fileId ->
        val transfer = ZyxfTransfer(IosPublicHttp.client)
        val saved = files.download(DownloadedFile.CATEGORY_ZYXF, zyxfFileId = fileId) { write ->
            transfer.download(fileId, write).let { IosReceived(it.name, it.mime, it.size) }
        }
        ZyxfSaved(saved.uri)
    }

    override fun downloadedFiles(): List<ZyxfLocalFile> =
        files.records().filter { it.category == DownloadedFile.CATEGORY_ZYXF }
            .map { ZyxfLocalFile(id = it.zyxfFileId, name = it.name, size = it.size, ref = it.uri) }

    override fun openDownloaded(ref: String): Boolean = files.openUri(ref)

    override val share: ((entry: ZyxfApi.Entry, ref: String) -> Unit) = { _, ref -> files.shareUri(ref) }
}

// ── 下载管理 ──────────────────────────────────────────────

@Composable
internal fun IosDownloadsPage(context: IosPageContext, route: AppRoute.DownloadManager) {
    val workspace = context.workspace
    val study = remember(workspace) { workspace.study }
    val replays = study.replays
    if (replays == null) {
        IosStudyUnavailable("下载管理", context.back)
        return
    }
    var playing by remember(replays) { mutableStateOf<VideoPlayRequest?>(null) }
    val player = remember(replays) { IosVideoPlayer(ownsAccount = workspace::isCurrent, allowLocal = replays::canPlay) }
    DownloadManagerScreen(
        host = replays.host,
        onBack = context.back,
        dirInfo = iosDownloadDirInfo,
        files = study.files,
        onPlayTask = { task ->
            val request = replays.playback(task)
            if (request == null) showBriefMessage("文件已不在本机") else playing = request
        },
        focusFileUri = route.focusFileUri,
    )
    playing?.let { request -> player.Play(request) { playing = null } }
}
