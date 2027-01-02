package com.xjtu.toolbox.ios

import com.xjtu.toolbox.archive.ArchiveZip
import platform.UIKit.UIScreen
import platform.LocalAuthentication.LAPolicyDeviceOwnerAuthentication
import platform.LocalAuthentication.LAContext
import platform.Foundation.NSFileModificationDate
import kotlinx.coroutines.coroutineScope
import io.github.dzhz.ui.theme.DzhzTheme
import io.github.dzhz.ui.feedback.LoadingState
import com.xjtu.toolbox.schedule.ScheduleStorage
import com.xjtu.toolbox.media.DownloadedFilesHost
import com.xjtu.toolbox.campus.textbookDisk
import com.xjtu.toolbox.campus.iosAccountHash
import com.xjtu.toolbox.campus.IOS_TEXTBOOK_PAGES
import com.xjtu.toolbox.account.DEMO_ACCOUNT_ID
import com.xjtu.toolbox.account.AccountsController
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.background
import com.xjtu.toolbox.schedule.CustomCourseDraft
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.update
import com.xjtu.toolbox.termreport.TermReportHost
import com.xjtu.toolbox.termreport.TermReportEnv
import com.xjtu.toolbox.termreport.ReportFiles
import com.xjtu.toolbox.lms.LmsSavedAttachment
import com.xjtu.toolbox.lms.KtorLmsFiles
import com.xjtu.toolbox.error.FriendlyError
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.viewinterop.UIKitView
import androidx.lifecycle.Lifecycle
import com.xjtu.toolbox.account.KtorAccounts
import com.xjtu.toolbox.agent.AcademicQueries
import com.xjtu.toolbox.agent.AgentConfig
import com.xjtu.toolbox.agent.AgentDocReader
import com.xjtu.toolbox.agent.AgentForward
import com.xjtu.toolbox.agent.AgentHost
import com.xjtu.toolbox.agent.AgentMemory
import com.xjtu.toolbox.agent.AgentMfaRequest
import com.xjtu.toolbox.agent.AgentViewModel
import com.xjtu.toolbox.agent.SpeechCapture
import com.xjtu.toolbox.agent.SpeechPermission
import com.xjtu.toolbox.archive.ArchiveImportLedger
import com.xjtu.toolbox.archive.ArchiveImportTarget
import com.xjtu.toolbox.archive.ArchiveManifest
import com.xjtu.toolbox.archive.KeyValueArchiveImportLedger
import com.xjtu.toolbox.archive.SharedArchiveImport
import com.xjtu.toolbox.archive.remote.RemoteBackupHost
import com.xjtu.toolbox.auth.AccountType
import com.xjtu.toolbox.auth.decodeCampusText as sharedDecodeCampusText
import com.xjtu.toolbox.bulletin.MobileUpdates
import com.xjtu.toolbox.calendar.CalendarImageSaveResult
import com.xjtu.toolbox.calendar.CalendarImageSource
import com.xjtu.toolbox.calendar.SchoolCalendarImage
import com.xjtu.toolbox.campus.IosPublicHttp
import com.xjtu.toolbox.campus.iosCachesDirectory
import com.xjtu.toolbox.campus.iosSpeechTranscript
import com.xjtu.toolbox.campus.iosWebVpn
import com.xjtu.toolbox.card.MealReportExport
import com.xjtu.toolbox.community.CommunityActivityKind
import com.xjtu.toolbox.demo.DemoScheduleHost
import com.xjtu.toolbox.demo.LocalDemoAccountSettings
import com.xjtu.toolbox.dzpz.TranscriptSaveSink
import com.xjtu.toolbox.emptyroom.SeatReminderRequest
import com.xjtu.toolbox.feedback.AppFeedbackSource
import com.xjtu.toolbox.feedback.FeedbackDeviceInfo
import com.xjtu.toolbox.feedback.FeedbackSource
import com.xjtu.toolbox.game.MergeDisplay
import com.xjtu.toolbox.game.merge.MergeGameSession
import com.xjtu.toolbox.game.merge.clearMergeGameBestScore
import com.xjtu.toolbox.home.AppService
import com.xjtu.toolbox.ios.l10n.IosStrings
import com.xjtu.toolbox.jiaocai1.Jiaocai1PageDisk
import com.xjtu.toolbox.jiaocai1.Jiaocai1ShelfRecord
import com.xjtu.toolbox.jiaocai1.Jiaocai1ShelfStore
import com.xjtu.toolbox.jiaocai1.LocalPdfBookStore
import com.xjtu.toolbox.library.LibraryBookingTimer
import com.xjtu.toolbox.library.LibrarySeatFact
import com.xjtu.toolbox.library.MyBookingInfo
import com.xjtu.toolbox.library.QuietSeatRefreshTarget
import com.xjtu.toolbox.lms.KtorLmsFileDelegate
import com.xjtu.toolbox.lms.KtorLmsIdentity
import com.xjtu.toolbox.lms.KtorLmsReplayDelegate
import com.xjtu.toolbox.lms.LmsActivity
import com.xjtu.toolbox.lms.LmsDownloadJob
import com.xjtu.toolbox.lms.LmsDownloadResult
import com.xjtu.toolbox.lms.LmsReplayVideo
import com.xjtu.toolbox.main.MobileEmbeddedBrowserPage
import com.xjtu.toolbox.media.DownloadDirInfo
import com.xjtu.toolbox.media.DownloadManager
import com.xjtu.toolbox.media.DownloadTask
import com.xjtu.toolbox.media.DownloadedFile
import com.xjtu.toolbox.media.ExportedFileHistory
import com.xjtu.toolbox.media.VideoPlayRequest
import com.xjtu.toolbox.media.VideoPlayerHost
import com.xjtu.toolbox.mobile.KtorAgentDocReader
import com.xjtu.toolbox.mobile.KtorAgentDocResult
import com.xjtu.toolbox.mobile.KtorArchiveBridge
import com.xjtu.toolbox.mobile.KtorBleTransportHandle
import com.xjtu.toolbox.mobile.KtorBrowserBridge
import com.xjtu.toolbox.mobile.KtorBrowserOpenSpec
import com.xjtu.toolbox.mobile.KtorCalendarBridge
import com.xjtu.toolbox.mobile.KtorCampusSwitchesHandle
import com.xjtu.toolbox.mobile.KtorFaceCheckInBrowserHandle
import com.xjtu.toolbox.mobile.KtorGameBridge
import com.xjtu.toolbox.mobile.KtorGameSurfaceHandle
import com.xjtu.toolbox.mobile.KtorHostSlot
import com.xjtu.toolbox.mobile.KtorLaunchIntent
import com.xjtu.toolbox.mobile.KtorMediaBridge
import com.xjtu.toolbox.mobile.KtorMobileAgentHandle
import com.xjtu.toolbox.mobile.KtorMobilePlatform
import com.xjtu.toolbox.mobile.KtorNoticeDeliveryHandle
import com.xjtu.toolbox.mobile.KtorNotificationsBridge
import com.xjtu.toolbox.mobile.KtorPluginsHandle
import com.xjtu.toolbox.mobile.KtorProfileAvatarHandle
import com.xjtu.toolbox.mobile.KtorProfileBridge
import com.xjtu.toolbox.mobile.KtorReplayDownloadsHandle
import com.xjtu.toolbox.mobile.KtorReportBridge
import com.xjtu.toolbox.mobile.KtorScheduleNotificationsHandle
import com.xjtu.toolbox.mobile.KtorShortcutsBridge
import com.xjtu.toolbox.mobile.KtorStudyHostHandle
import com.xjtu.toolbox.mobile.KtorTextbooksBridge
import com.xjtu.toolbox.mobile.KtorVoiceBridge
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.notification.LmsNoticeAckState
import com.xjtu.toolbox.notification.NoticeHandoff
import com.xjtu.toolbox.notification.NoticeWatchState
import com.xjtu.toolbox.inbox.notificationRoute
import com.xjtu.toolbox.notification.ReminderKind
import com.xjtu.toolbox.notification.ReminderState
import com.xjtu.toolbox.platform.AlbumHandoff
import com.xjtu.toolbox.platform.BleGatt
import com.xjtu.toolbox.platform.SystemPermission
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.platform.showBriefMessage
import com.xjtu.toolbox.platform.showFailure
import com.xjtu.toolbox.plugin.MobilePluginHost
import com.xjtu.toolbox.plugin.PluginArchiveStore
import com.xjtu.toolbox.plugin.VerifiedWebUiScript
import com.xjtu.toolbox.profile.DeviceVerificationResult
import com.xjtu.toolbox.qrlogin.QrCamera
import com.xjtu.toolbox.schedule.ExamItem
import com.xjtu.toolbox.schedule.SystemCalendarEvent
import com.xjtu.toolbox.schedule.SystemCalendarPreferences
import com.xjtu.toolbox.schedule.SystemCalendarWriter
import com.xjtu.toolbox.settings.CalendarReadHost
import com.xjtu.toolbox.settings.CalendarReadPermission
import com.xjtu.toolbox.settings.DynamicScheduleControls
import com.xjtu.toolbox.settings.IcsPicker
import com.xjtu.toolbox.settings.SettingsStore
import com.xjtu.toolbox.sports.MobileSportsRunController
import com.xjtu.toolbox.sports.SportsRunThemeColors
import com.xjtu.toolbox.webvpn.WebVpnCodec
import com.xjtu.toolbox.zyxf.ZyxfApi
import com.xjtu.toolbox.zyxf.ZyxfBrowseHost
import com.xjtu.toolbox.zyxf.ZyxfLocalFile
import com.xjtu.toolbox.zyxf.ZyxfTransfer
import io.github.dzhz.ui.platform.decodeImage
import io.github.dzhz.ui.platform.decodeImageSize
import io.github.dzhz.ui.platform.toPngBytes
import kotlin.coroutines.resume
import kotlin.time.Instant
import kotlinx.cinterop.ObjCSignatureOverride
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSBundle
import platform.Foundation.NSData
import platform.Foundation.NSDate
import platform.Foundation.NSError
import platform.Foundation.NSFileCreationDate
import platform.Foundation.NSFileManager
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSURL
import platform.Foundation.NSURLErrorDomain
import platform.Foundation.NSURLErrorFileDoesNotExist
import platform.Foundation.NSURLRequest
import platform.Foundation.dataWithContentsOfURL
import platform.Foundation.timeIntervalSince1970
import platform.Foundation.writeToFile
import platform.UIKit.UIColor
import platform.UIKit.UIDevice
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIUserInterfaceStyle
import platform.UIKit.endEditing
import platform.UniformTypeIdentifiers.UTTypeCalendarEvent
import platform.UniformTypeIdentifiers.UTTypePlainText
import platform.WebKit.WKNavigation
import platform.WebKit.WKNavigationAction
import platform.WebKit.WKNavigationActionPolicy
import platform.WebKit.WKNavigationDelegateProtocol
import platform.WebKit.WKScriptMessage
import platform.WebKit.WKScriptMessageHandlerProtocol
import platform.WebKit.WKURLSchemeHandlerProtocol
import platform.WebKit.WKURLSchemeTaskProtocol
import platform.WebKit.WKUserContentController
import platform.WebKit.WKUserScript
import platform.WebKit.WKUserScriptInjectionTime
import platform.WebKit.WKWebView
import platform.WebKit.WKWebViewConfiguration
import platform.WebKit.WKWebsiteDataStore
import platform.darwin.NSObject

/** iOS 共享的 `KtorMobilePlatform` 实现：把公共 `KtorMobileApp` 接到既有原生桥接与 `#1459` 插件宿主。 */
internal object IosMobilePlatform : KtorMobilePlatform {
    private val lmsNoticeAckState = LmsNoticeAckState()
    private val platformScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var cachedWorkspaceKey: Triple<Long, String, AccountType?>? = null
    private var cachedWorkspace: IosWorkspace? = null
    private var cachedScope: CoroutineScope? = null
    private var lastPluginNavigate: (AppRoute) -> Unit = {}
    private var onAppearanceChanged: () -> Unit = {}

    /** 账号、代次或身份变了就重建，旧的那份连同没跑完的取数一起取消。[accountId] 没登录是空。 */
    fun currentWorkspace(epoch: Long, accountId: String?): IosWorkspace {
        val id = accountId.orEmpty()
        val demo = id == DEMO_ACCOUNT_ID
        // 切账号的空当里页面会把自己当成没登录，别因此拆掉这个账号的工作区
        cachedWorkspace?.takeIf { id.isEmpty() && cachedWorkspaceKey?.first == epoch }?.let { return it }
        val active = if (demo) null else iosAccounts.current().active?.takeIf { it.accountId == id }
        val key = Triple(epoch, id, active?.accountType)
        cachedWorkspace?.takeIf { cachedWorkspaceKey == key }?.let { return it }
        cachedScope?.cancel()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        val workspace = IosWorkspace(
            accounts = iosAccounts,
            options = LocalDemoAccountSettings(),
            session = if (active == null) null else iosAccounts.session(iosAccounts.current()),
            demo = if (demo) DemoScheduleHost() else null,
            scope = scope,
            refreshAppearance = { onAppearanceChanged() },
        )
        cachedWorkspaceKey = key
        cachedScope = scope
        cachedWorkspace = workspace
        return workspace
    }

    override val appVersion: String get() = IOS_VERSION
    override val appVersionCode: Int get() = IOS_BUILD
    override val appPreview: Boolean = false
    override val marketChannelEnabled: Boolean = false
    override val platformTag: String = "ios"
    override val accounts: KtorAccounts get() = iosAccounts.ktor
    override val qrCamera: QrCamera get() = IosQrCamera

    override val canExitApp: Boolean = false
    override val supportsLauncherShortcuts: Boolean = false
    override val supportsLiveSportsRun: Boolean = false
    override val supportsDynamicSchedule: Boolean = false
    override val fitHomeCardGroups: Boolean = true
    override val offersDemoToGuest: Boolean = true

    /** 删账号要先作废同步记录，再放到不随页面结束的作用域里跑，这两步在 [iosAccounts] 里。 */
    override val accountsController: AccountsController get() = iosAccounts

    /** 小组件、提醒、小岱和存档一直读这一份。 */
    override fun scheduleStorage(accountId: String, isCurrent: () -> Boolean): ScheduleStorage =
        IosScheduleStorage(accountId, isCurrent)
    override val openableRouteIdsExtra: Set<String> = setOf(
        AppRoute.Plugin("", "").id,
        AppRoute.PluginTools("").id,
    )

    override val externalPendingLinks: StateFlow<String?> get() = IosLinks.pending
    override fun consumeExternalLink(url: String) = IosLinks.consume(url)
    override fun consumeNoticeLink(uri: String, owner: String?): AppRoute? =
        NoticeHandoff.forOwner(owner).consume(uri)?.batch?.notificationRoute()

    override fun onBeforeNavigateBack() {
        iosKeyWindow?.endEditing(true)
    }

    override fun onAppearanceApplied(darkMode: String) {
        iosKeyWindow?.overrideUserInterfaceStyle = when (darkMode) {
            SettingsStore.DARK_MODE_DARK -> UIUserInterfaceStyle.UIUserInterfaceStyleDark
            SettingsStore.DARK_MODE_LIGHT -> UIUserInterfaceStyle.UIUserInterfaceStyleLight
            else -> UIUserInterfaceStyle.UIUserInterfaceStyleUnspecified
        }
    }

    override fun onDemoModeChanged(demo: Boolean) {
        if (iosAccounts.current().committed) IosNetwork.recheckPath()
    }

    override fun onWorkspaceCreated(epoch: Long, accountId: String, isDemo: Boolean, refreshAppearance: () -> Unit) {
        onAppearanceChanged = refreshAppearance
        currentWorkspace(epoch, accountId)
    }

    override suspend fun onWorkspaceSync(epoch: Long, accountId: String, isDemo: Boolean) {
        IosSystem.sync(currentWorkspace(epoch, accountId))
    }

    override suspend fun onWorkspaceResumed(epoch: Long, accountId: String, isDemo: Boolean) {
        if (!isDemo && accountId.isNotEmpty()) {
            IosAutoSync.runIfDue(currentWorkspace(epoch, accountId))
        }
    }

    @Composable
    override fun HostSlot(slot: KtorHostSlot) {
        when (slot) {
            is KtorHostSlot.Browser -> (slot.page as? IosEmbeddedBrowserAdapter)?.render(slot.modifier)
            is KtorHostSlot.FaceCheckIn -> (slot.handle as? IosFaceCheckInHandle)?.render(slot.modifier)
            is KtorHostSlot.GameSurface -> (slot.handle as? IosMergeGameSurface)?.render(slot.modifier)
            is KtorHostSlot.PluginJs -> {
                val ws = cachedWorkspace ?: return
                IosPluginRunPage(ws, slot.pluginId, slot.pageId, slot.onBack, lastPluginNavigate)
            }
            is KtorHostSlot.PluginTools -> {
                val ws = cachedWorkspace ?: return
                IosPluginToolsPage(ws, slot.pluginId, slot.onBack, lastPluginNavigate)
            }
            is KtorHostSlot.NoticeExtra -> IosClassAheadPreference(usable = !slot.isDemo, onChanged = slot.onChanged)
            is KtorHostSlot.DataPrivacyExtra -> {
                val ws = cachedWorkspace?.takeIf {
                    (slot.accountId == null && it.accountId.isEmpty()) ||
                        (it.accountId == slot.accountId && it.demo != null == slot.isDemo)
                }
                IosIndividualArchiveSection(workspace = ws?.takeIf { it.hasAccount }, isCurrent = slot.isCurrent, onChanged = slot.onChanged)
            }
        }
    }

    override val voice: KtorVoiceBridge = object : KtorVoiceBridge {
        override suspend fun requestMicrophonePermission(): SpeechPermission = requestIosSpeech()
        override val systemSpeechCapture: SpeechCapture get() = IosMicrophone
        override suspend fun transcribeSpeech(apiKey: String, wav: ByteArray): Result<String> =
            iosSpeechTranscript(apiKey, wav)
        override suspend fun transcribeOffline(wav: ByteArray): Result<String> = recognizeOnIos(wav)
        override val prefersSystemRecognition: Boolean get() = iosSpeechAvailable()
    }

    override val shortcuts: KtorShortcutsBridge = object : KtorShortcutsBridge {
        override fun candidates(): List<AppService> = emptyList()
        override fun resolveUri(uri: String): AppRoute? = null
        override fun selectedIds(catalog: List<AppService>): List<String> = emptyList()
        override fun saveIds(ids: List<String>, catalog: List<AppService>): List<String> = emptyList()
        override fun toCsv(ids: List<String>): String = ""
        override suspend fun isSupported(): Boolean = false
        override suspend fun sync(csv: String): String = "unsupported"
    }

    override val browser: KtorBrowserBridge = object : KtorBrowserBridge {
        override val keepsPages: Boolean = true
        override fun openPage(spec: KtorBrowserOpenSpec, lmsIdentity: KtorLmsIdentity): MobileEmbeddedBrowserPage {
            val ws = currentWorkspace(spec.epoch, spec.accountId)
            val route = AppRoute.Browser(spec.startUrl, then = spec.thenUrl, external = spec.staticLink)
            val model = IosBrowserModel(ws, route, faceCheckIn = spec.faceCheckIn, campusOnlyServices = spec.campusOnlyServices)
            model.pageFilter = spec.pageFilter
            return IosEmbeddedBrowserAdapter(model, spec.parent)
        }

        override fun createSportsRunController(
            entry: String,
            epoch: Long,
            accountId: String,
            webUi: VerifiedWebUiScript?,
            themeSnapshot: () -> SportsRunThemeColors,
            onClose: (Boolean) -> Unit,
        ): MobileSportsRunController = object : MobileSportsRunController {
            override val running: Boolean = false
            override val failure: String? = IosStrings.current.fallbackUseOtherPlatform
            override val pendingLeave: (() -> Unit)? = null
            override val attempt: Int = 0
            override var bounds: Rect = Rect.Zero
            override var darkCover: Boolean = false
            override var bgLocationBridge: Boolean = false
            override suspend fun show(): Boolean = false
            override fun updateArea(dark: Boolean) = Unit
            override fun syncPageScript() = Unit
            override fun guardedBack() = onClose(false)
            override fun retry() = Unit
            override fun dismissLeave() = Unit
            override fun confirmLeave() = onClose(false)
            override fun leave() = onClose(false)
        }

        override fun createFaceCheckInController(
            entry: String,
            epoch: Long,
            accountId: String,
        ): KtorFaceCheckInBrowserHandle {
            val ws = currentWorkspace(epoch, accountId)
            val model = IosBrowserModel(ws, AppRoute.Browser(entry), faceCheckIn = true)
            return IosFaceCheckInHandle(model)
        }
    }

    override val game: KtorGameBridge = object : KtorGameBridge {
        override fun setAudioForeground(active: Boolean) = Unit
        override fun createBleGatt(): KtorBleTransportHandle {
            val transport = IosBleGatt()
            return object : KtorBleTransportHandle {
                override val gatt: BleGatt get() = transport
                override val permission: SystemPermission get() = transport
                override fun close() = transport.close()
            }
        }
        override fun createNearLink(): KtorBleTransportHandle? = null
        override suspend fun hopLandmarks(): List<ImageBitmap> = withContext(Dispatchers.IO) {
            val names = listOf("library", "gate", "mainhall", "torch", "shell", "monument", "sails", "ihub4", "ihub5")
            val loaded = names.mapNotNull { name ->
                NSBundle.mainBundle.pathForResource("hop_landmark_$name", ofType = "webp")
                    ?.let { NSFileManager.defaultManager.contentsAtPath(it)?.toByteArray() }
                    ?.let { bytes -> decodeImageSize(bytes)?.let { size -> decodeImage(bytes, size, 1024) } }
            }
            if (loaded.size == names.size) loaded else emptyList()
        }
        override fun createSurface(session: MergeGameSession, onLost: () -> Unit): KtorGameSurfaceHandle =
            IosMergeGameSurface(session, onLost)
        override fun onMergeRendererLost(onBack: () -> Unit) {
            showBriefMessage(IosStrings.current.gameStopped)
            onBack()
        }
    }

    override val media: KtorMediaBridge = object : KtorMediaBridge {
        override fun exportedFileHistory(accountId: String): ExportedFileHistory {
            val ws = cachedWorkspace?.takeIf { it.accountId == accountId }
            val store = IosPathStore(iosAccountStore("exported_files", accountId))
            return ExportedFileHistory(
                accountId = accountId,
                store = store,
                available = { uri -> NSFileManager.defaultManager.fileExistsAtPath(iosFilePath(uri)) },
                openFile = { uri -> ws?.study?.files?.openUri(uri) },
            )
        }
        override fun downloadedFiles(epoch: Long, accountId: String): DownloadedFilesHost =
            currentWorkspace(epoch, accountId).study.files
        override fun createVideoPlayer(allowLocalReplay: (String) -> Boolean, ownsAccount: () -> Boolean): VideoPlayerHost =
            IosVideoPlayer(allowLocal = allowLocalReplay, ownsAccount = ownsAccount)
        override fun createStudyHost(epoch: Long, accountId: String?, scope: CoroutineScope): KtorStudyHostHandle {
            val ws = currentWorkspace(epoch, accountId)
            val files = ws.study.files
            val transfer = ZyxfTransfer(IosPublicHttp.client)
            val zyxfHost = object : ZyxfBrowseHost {
                override val io: CoroutineDispatcher = Dispatchers.IO
                override suspend fun list(folderId: Int, sort: ZyxfApi.Sort, desc: Boolean) = transfer.list(folderId, sort, desc)
                override suspend fun search(keyword: String) = transfer.search(keyword)
                override suspend fun download(entry: ZyxfApi.Entry): String =
                    files.download(DownloadedFile.CATEGORY_ZYXF, zyxfFileId = entry.id) { write ->
                        transfer.download(entry.id, write).let { IosReceived(it.name, it.mime, it.size) }
                    }.uri
                override fun downloadedFiles(): List<ZyxfLocalFile> =
                    files.records().filter { it.category == DownloadedFile.CATEGORY_ZYXF }
                        .map { ZyxfLocalFile(id = it.zyxfFileId, name = it.name, size = it.size, ref = it.uri) }
                override fun openDownloaded(ref: String): Boolean = files.openUri(ref)
                override val share: ((entry: ZyxfApi.Entry, ref: String) -> Unit) = { _, ref -> files.shareUri(ref) }
            }
            return object : KtorStudyHostHandle {
                override val host: ZyxfBrowseHost get() = zyxfHost
                override val files: ExportedFileHistory get() = exportedFileHistory(accountId.orEmpty())
                override fun isCurrent(): Boolean = ws.isCurrent()
                override suspend fun saveZyxfFile(fileId: Int): String? = runCatching {
                    files.download(DownloadedFile.CATEGORY_ZYXF, zyxfFileId = fileId) { write ->
                        transfer.download(fileId, write).let { IosReceived(it.name, it.mime, it.size) }
                    }.uri
                }.getOrNull()
            }
        }
        override fun createLmsFiles(epoch: Long, accountId: String, files: ExportedFileHistory): KtorLmsFileDelegate {
            val ws = currentWorkspace(epoch, accountId)
            return object : KtorLmsFiles(iosAccounts.ktor, epoch, accountId) {
                override suspend fun store(
                    job: LmsDownloadJob,
                    fetch: suspend (write: (ByteArray) -> Unit) -> LmsSavedAttachment,
                ): LmsDownloadResult = ws.study.files.saveLms(job, fetch)
            }
        }
        override fun createReplayDownloads(
            epoch: Long,
            accountId: String,
            scope: CoroutineScope,
            freshDetail: suspend (Int) -> LmsActivity,
        ): KtorReplayDownloadsHandle {
            val ws = currentWorkspace(epoch, accountId)
            val replays = checkNotNull(ws.study.replays)
            return object : KtorReplayDownloadsHandle {
                override val delegate: KtorLmsReplayDelegate = object : KtorLmsReplayDelegate {
                    override val changes: Flow<Unit> get() = replays.host.changes
                    override suspend fun enqueue(courseName: String, activityTitle: String, activityId: Int, videos: List<LmsReplayVideo>): Int =
                        replays.enqueue(courseName, activityTitle, activityId, videos)
                    override suspend fun states(activityId: Int): Map<String, String> = replays.states(activityId)
                }
                override val manager: DownloadManager get() = replays.manager
                override fun canPlayLocal(uri: String): Boolean = replays.canPlay(uri)
                override fun playback(task: DownloadTask): VideoPlayRequest? = replays.playback(task)
            }
        }
        override fun downloadDirInfo(hasReplayDirectory: Boolean): DownloadDirInfo = iosDownloadDirInfo
        override fun mealReportExport(isCurrent: () -> Boolean): MealReportExport =
            MealReportExport(IosStrings.current.campusMealReportExport) { image ->
                val png = withContext(Dispatchers.Default) { image.toPngBytes() }
                if (png == null || !shareIosBytes(IosStrings.current.campusMealReportFilename, png)) {
                    showFailure(IosStrings.current.campusImageExportFailed)
                }
            }
        override fun transcriptSaver(
            epoch: Long, accountId: String?, scope: CoroutineScope, files: ExportedFileHistory,
        ): TranscriptSaveSink {
            val ws = currentWorkspace(epoch, accountId)
            // 存进下载管理，再弹系统分享面板：打印、另存、发给别人都在里面
            return object : TranscriptSaveSink {
                override val actionLabel get() = IosStrings.current.academicTranscriptSaveShare
                override val locationLabel get() = IosStrings.current.academicLocationDownloads
                override suspend fun save(filename: String, bytes: ByteArray) {
                    val saved = try {
                        ws.study.files.save(filename, "application/pdf", bytes, DownloadedFile.CATEGORY_TRANSCRIPT)
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (_: Exception) {
                        showFailure(IosStrings.current.academicSaveCheckSpace)
                        return
                    }
                    ws.study.files.shareUri(saved.uri)
                }
            }
        }
    }

    override val report: KtorReportBridge = object : KtorReportBridge {
        override suspend fun loadInstallDate(): LocalDate? = withContext(Dispatchers.IO) {
            val created = NSFileManager.defaultManager.attributesOfItemAtPath(iosDocumentsPath, null)
                ?.get(NSFileCreationDate) as? NSDate
            created?.let { Instant.fromEpochSeconds(it.timeIntervalSince1970.toLong()) }
                ?.let { com.xjtu.toolbox.util.campusDateTimeOf(it.toEpochMilliseconds()).date }
        }
        override suspend fun loadLogoDataUri(): String? = null
        override fun files(accountId: String): ReportFiles = IosReportFiles(iosReportsPath(accountId))
        override fun createHost(env: TermReportEnv, logo: () -> String?, isCurrent: () -> Boolean): TermReportHost =
            IosReportHost(env)
    }

    override val textbooks: KtorTextbooksBridge = object : KtorTextbooksBridge {
        override val shelf: Jiaocai1ShelfStore get() = iosTextbookShelf
        override fun createLocalPdfStore(): LocalPdfBookStore = IosLocalPdfStore()
        override suspend fun importLocalPdf(shelf: Jiaocai1ShelfStore): Jiaocai1ShelfRecord? = importIosPdf(shelf)
        override fun disk(accountId: String): Jiaocai1PageDisk = textbookDisk(accountId)
        override fun partition(accountId: String): String = iosAccountHash(accountId)
        override val textbookPageCacheDir: String = IOS_TEXTBOOK_PAGES
        override val pageTempPrefix: String = "p_"
    }

    override val calendar: KtorCalendarBridge = object : KtorCalendarBridge {
        override val readHost: CalendarReadHost = object : CalendarReadHost {
            override val preferences: SystemCalendarPreferences get() = IosCalendar.preferences
            override val supportsAgentCalendar: Boolean = true
            override suspend fun hasReadPermission(): Boolean = IosCalendar.hasPermission()
            override suspend fun requestRead(): CalendarReadPermission = when {
                IosCalendar.hasPermission() -> CalendarReadPermission.GRANTED
                IosCalendar.isBlocked() -> CalendarReadPermission.OPEN_SETTINGS
                IosCalendar.requestPermission() -> CalendarReadPermission.GRANTED
                else -> CalendarReadPermission.DENIED
            }
            override suspend fun requestAdditionalCalendars(): Boolean = false
            override suspend fun sources() = IosCalendar.sources()
            override fun openAppSettings() = openInSafari(platform.UIKit.UIApplicationOpenSettingsURLString)
        }
        override val changes: StateFlow<Long> by lazy {
            MutableStateFlow(0L).also { version ->
                platformScope.launch { IosCalendar.changes().collect { version.update { it + 1 } } }
            }.asStateFlow()
        }
        override val preferences: SystemCalendarPreferences get() = IosCalendar.preferences
        override val supportsAgentCalendar: Boolean = true
        override val images: CalendarImageSource get() = IosCalendarImages
        override fun icsPicker(onLoaded: (String) -> Unit): IcsPicker = IcsPicker {
            val text = pickIosIcsText() ?: return@IcsPicker
            onLoaded(text)
        }
        override fun createWriter(isCurrent: () -> Boolean): SystemCalendarWriter = IosCalendar.source
        override suspend fun openEvent(event: SystemCalendarEvent, isCurrent: () -> Boolean): Boolean =
            isCurrent() && withContext(Dispatchers.Main) { IosCalendar.open(event) }
        override suspend fun shareIcs(content: String, fileName: String, enqueueWith: ((() -> Unit) -> Unit)?): Boolean =
            shareIosBytes(fileName, content.encodeToByteArray())
        override suspend fun readScope(): String? = if (IosCalendar.preferences.enabled && IosCalendar.preferences.shareWithAgent) "all" else null
        override suspend fun events(from: Instant, to: Instant, accountNamespace: String?): List<SystemCalendarEvent> =
            IosCalendar.events(from, to)
        override fun bumpChanges() = IosSignals.scheduleChanged()
        override suspend fun exportCalendarImage(
            image: SchoolCalendarImage, bytes: ByteArray, files: ExportedFileHistory, isCurrent: () -> Boolean,
        ): CalendarImageSaveResult {
            if (!isCurrent()) return CalendarImageSaveResult.Cancelled
            if (!canAddPhotos()) {
                showFailure(IosStrings.current.commonAllowPhotosSettings)
                return CalendarImageSaveResult.Cancelled
            }
            if (addToPhotos(bytes.toNSData())) return CalendarImageSaveResult.Saved
            showFailure(IosStrings.current.photoAddFailed)
            return CalendarImageSaveResult.Cancelled
        }
    }

    override val notifications: KtorNotificationsBridge = object : KtorNotificationsBridge {
        override fun createScheduleNotifications(): KtorScheduleNotificationsHandle = object : KtorScheduleNotificationsHandle {
            override val settingsRevision: Long = 0L
            override val controls: DynamicScheduleControls = DynamicScheduleControls(
                enabled = false,
                walkHint = false,
                saveEnabled = {},
                saveWalkHint = {},
            )
            override val access: String = "unsupported"
            override suspend fun refreshAccess(): Boolean = IosNotify.refreshStatus()
            override suspend fun requestPermission(): Boolean? = IosNotify.request()
            override suspend fun openSettings() = openInSafari(platform.UIKit.UIApplicationOpenNotificationSettingsURLString)
            override suspend fun openSceneSettings() = openInSafari(platform.UIKit.UIApplicationOpenSettingsURLString)
            override suspend fun syncExamReminders(
                exams: List<ExamItem>,
                nowMs: Long, enabled: Boolean, current: () -> Boolean,
            ): Set<Long> = emptySet()
        }

        override fun createNoticeDelivery(agent: KtorMobileAgentHandle, scope: CoroutineScope): KtorNoticeDeliveryHandle {
            val reminders = ReminderState()
            val switchesFlow = MutableStateFlow<Set<ReminderKind>?>(
                ReminderKind.entries.filterTo(LinkedHashSet()) { reminders.isEnabled(it) },
            )
            val watch = NoticeWatchState()
            val subsFlow = MutableStateFlow(
                CommunityActivityKind.entries.filterTo(LinkedHashSet()) { kind ->
                    reminders.isEnabled(if (kind == CommunityActivityKind.REPLY) ReminderKind.COMMUNITY_REPLY else ReminderKind.COMMUNITY_MENTION)
                },
            )
            return object : KtorNoticeDeliveryHandle {
                override val campus: KtorCampusSwitchesHandle = object : KtorCampusSwitchesHandle {
                    override val switches: StateFlow<Set<ReminderKind>?> get() = switchesFlow.asStateFlow()
                    /** 系统不保证后台何时运行，赶不上开课前那几分钟，没刷卡提醒做不了。 */
                    override val supported get() = super.supported - ReminderKind.SWIPE
                    override suspend fun reconcile(kind: ReminderKind?, enabled: Boolean?) {
                        if (kind != null && enabled != null) {
                            reminders.setEnabled(kind, enabled)
                            if (enabled) IosNotify.request()
                            IosSignals.scheduleChanged()
                        }
                        switchesFlow.value = ReminderKind.entries.filterTo(LinkedHashSet()) { reminders.isEnabled(it) }
                    }
                }
                override val subscriptions: StateFlow<Set<CommunityActivityKind>> get() = subsFlow.asStateFlow()
                override val watchState: NoticeWatchState get() = watch
                override suspend fun observeCommunity() = Unit
                override suspend fun schedule(report: Boolean) = IosSignals.scheduleChanged()
                override fun apply(enabled: Boolean) {
                    watch.enabled = enabled
                    IosSignals.scheduleChanged()
                }
                override suspend fun requestPermission(result: (Boolean) -> Unit) = result(IosNotify.request())
                override suspend fun allowed(): Boolean = IosNotify.refreshStatus()
                override suspend fun fixPermission() {
                    if (IosNotify.denied) openInSafari(platform.UIKit.UIApplicationOpenNotificationSettingsURLString) else IosNotify.request()
                }
                override fun subscribe(kind: CommunityActivityKind, enabled: Boolean) {
                    val rk = if (kind == CommunityActivityKind.REPLY) ReminderKind.COMMUNITY_REPLY else ReminderKind.COMMUNITY_MENTION
                    reminders.setEnabled(rk, enabled)
                    subsFlow.value = CommunityActivityKind.entries.filterTo(LinkedHashSet()) { k ->
                        reminders.isEnabled(if (k == CommunityActivityKind.REPLY) ReminderKind.COMMUNITY_REPLY else ReminderKind.COMMUNITY_MENTION)
                    }
                }
                override fun handleIntent(text: String, open: (AppRoute) -> Unit, forwardToAgent: (AgentForward) -> Unit): Boolean = false
                /** 后台要等系统叫醒，没给通知权限时还不查，所以在前台也查；和后台用同一份间隔，不重复。 */
                override suspend fun refreshHomeNotices(owner: String, isCurrent: () -> Boolean) {
                    if (isCurrent()) IosRefreshRound.schoolNotices(iosAccounts.session())
                }
            }
        }

        override suspend fun bindLocalReminders(lifecycle: Lifecycle, epoch: Long, accountId: String?) = Unit
        override fun installStudySeatHooks() = Unit
        override fun clearStudySeatHooks() = Unit
        override fun seatReminderRequest(scope: CoroutineScope, isCurrent: () -> Boolean): SeatReminderRequest = { onResult ->
            if (!isCurrent()) onResult(false)
            else scope.launch { onResult(IosNotify.request()) }
        }
        override val bulletinQuietChanges: StateFlow<Boolean> = MutableStateFlow(false).asStateFlow()
        override fun bulletinQuietEnabled(): Boolean = false
        override fun setBulletinQuietEnabled(enabled: Boolean) = Unit
        override fun claimQuietSeatRefresh(owner: String, now: Instant): QuietSeatRefreshTarget? = null
        /** 首页、小组件和提醒都从这一份读。查询的先后由公共的图书馆接线排好了。 */
        override fun updateSeatCard(
            owner: String?, booking: MyBookingInfo?, expectedSeat: LibrarySeatFact?,
        ): (suspend (() -> Boolean) -> Unit)? {
            val ws = cachedWorkspace?.takeIf { owner != null && it.accountId == owner } ?: return null
            IosLibraryStatus(ws.accountId).saveSeat(booking)
            IosSystem.onLibraryBooking(ws, booking)
            return null
        }
        override fun confirmQuietSeatAtDesk(owner: String?, booking: MyBookingInfo, confirmedAtMs: Long) = Unit
        override fun loadLibraryTimer(owner: String?): LibraryBookingTimer? =
            owner?.let { IosLibraryStatus(it).timer }
        override fun saveLibraryTimer(owner: String?, timer: LibraryBookingTimer?) {
            owner?.let { IosLibraryStatus(it).saveTimer(timer) }
        }
        override fun librarySeat(owner: String): LibrarySeatFact? = IosLibraryStatus(owner).fact
        override fun publishAttendancePartition(accountId: String, accountType: AccountType) = Unit
        override suspend fun syncWebDavDeferredSchedule(accountId: String?, isCurrent: () -> Boolean) = Unit
        override suspend fun syncPidaiDeferredSchedule(accountId: String, isCurrent: () -> Boolean) = Unit
        override fun onLmsNoticeAcknowledged(route: AppRoute.Lms, owner: String, ids: List<String>) = Unit
        override fun consumeLmsNoticeToken(uri: String, owner: String?): Pair<AppRoute.Lms, List<String>>? = null
        override fun isLmsNoticeResolved(route: AppRoute.Lms, owner: String): Boolean =
            lmsNoticeAckState.isResolved(route, owner)
        override fun markLmsNoticeResolved(route: AppRoute.Lms, owner: String) =
            lmsNoticeAckState.markResolved(route, owner)
        override fun retainLmsNoticeState(current: AppRoute, owner: String?) =
            lmsNoticeAckState.retainOnly(current, owner)
    }

    override val profile: KtorProfileBridge = object : KtorProfileBridge {
        /** iPhone 还没有自选头像，头像点不开。 */
        override fun createAvatarStorage(epoch: Long, accountId: String): KtorProfileAvatarHandle? = null
        override suspend fun cachedAccountAvatar(accountId: String, allowed: () -> Boolean): ImageBitmap? = null
        override val profileAvatarDecodeEdge: Int = 512
        override val deviceDiagnosticsLabel: String get() = "$IOS_VERSION ($IOS_BUILD) ios"
        override fun readFeedbackDevice(): FeedbackDeviceInfo {
            val device = UIDevice.currentDevice
            return FeedbackDeviceInfo(device.model, "${device.systemName} ${device.systemVersion}")
        }
        override val feedbackSource: FeedbackSource get() = AppFeedbackSource
    }

    override val archive: KtorArchiveBridge = object : KtorArchiveBridge {
        override val availableToGuest: Boolean = true
        override fun buildSettingsArchiveZip(): ByteArray? = IosArchive.export()
        override suspend fun pickArchiveEntries(): Map<String, String>? {
            val zip = pickIosZip() ?: return null
            val owner = cachedWorkspace?.accountId?.ifEmpty { null }
            return withContext(Dispatchers.IO) { IosArchive.entriesForImport(zip, owner) }
        }
        override fun importLedger(): ArchiveImportLedger =
            KeyValueArchiveImportLedger(keyValueStore(SharedArchiveImport.LEDGER_STORE))
        override fun importTarget(manifest: ArchiveManifest, isCurrent: () -> Boolean): ArchiveImportTarget =
            IosArchive.targetFor(manifest, cachedWorkspace?.accountId?.ifEmpty { null }, isCurrent)
        override fun beforeReplacingLocal() = IosSync.forgetBaseline()
        override fun onImported() = refreshAfterIosArchive(onAppearanceChanged)
        override fun createRemoteBackupHost(allowCredentials: Boolean, onScheduleChanged: () -> Unit): RemoteBackupHost =
            IosSync.host(cachedWorkspace?.takeIf { it.hasAccount }, onScheduleChanged)
    }

    override fun isOnline(): Boolean? = IosNetwork.online.value
    override fun notify(message: String) = showBriefMessage(message)
    override fun errorMessage(error: Throwable, fallback: String): String =
        FriendlyError.of(error, fallback)
    /** 小组件读的是写好的文件，先按本机现有的数据重写，再请系统重画。 */
    override fun refreshWidgets(target: String) {
        val workspace = cachedWorkspace?.takeIf { it.hasAccount } ?: return
        workspace.scope.launch { IosSystem.sync(workspace) }
    }
    override fun setNetworkChangeListener(listener: (() -> Unit)?): () -> Unit = {}
    override suspend fun openExternalBrowser(url: String): Boolean {
        withContext(Dispatchers.Main) { openInSafari(url) }
        return true
    }

    private val neverIntent = CompletableDeferred<KtorLaunchIntent>()
    override suspend fun nextLaunchIntent(): KtorLaunchIntent = neverIntent.await()
    override fun currentLaunchGeneration(): Long = 0L
    override fun markLaunchRestored(epoch: Long) = Unit
    /** 系统不会替应用恢复亮度；期间用户自己调暗过，就按用户的来。 */
    override fun acquireWindowBrightness(): () -> Unit {
        val screen = UIScreen.mainScreen
        val before = screen.brightness
        screen.brightness = 1.0
        return { if (screen.brightness > 0.95) screen.brightness = before }
    }
    override suspend fun verifyDevice(title: String, description: String): DeviceVerificationResult =
        withContext(Dispatchers.Main) {
            val context = LAContext()
            // 没设锁屏密码时系统直接说不行
            if (!context.canEvaluatePolicy(LAPolicyDeviceOwnerAuthentication, null)) return@withContext DeviceVerificationResult.MISSING
            suspendCancellableCoroutine { waiting ->
                context.evaluatePolicy(LAPolicyDeviceOwnerAuthentication, localizedReason = description.ifBlank { title }) { passed, _ ->
                    if (waiting.isActive) waiting.resume(if (passed) DeviceVerificationResult.VERIFIED else DeviceVerificationResult.DENIED)
                }
                waiting.invokeOnCancellation { context.invalidate() }
            }
        }
    override suspend fun foregroundFix(radius: Int): Pair<Double, Double>? = IosLocation.current()
    override suspend fun pickSystemPhotos(maxCount: Int, maxEdge: Int): List<ByteArray> = pickIosPhotos(maxCount)
    override fun decodeCampusText(bytes: ByteArray): String = sharedDecodeCampusText(bytes)
    override suspend fun savePngToAlbum(image: ImageBitmap, name: String, isCurrent: () -> Boolean): Boolean =
        saveWallpaperToPhotos(image, name)
    override suspend fun saveAndViewPng(image: ImageBitmap, name: String, isCurrent: () -> Boolean): AlbumHandoff =
        if (saveWallpaperToPhotos(image, name)) AlbumHandoff.SAVED else AlbumHandoff.CANCELLED
    override suspend fun saveZip(name: String, bytes: ByteArray, current: () -> Boolean): Boolean =
        shareIosBytes(name, bytes)
    override suspend fun pickZipText(paths: Set<String>): Map<String, String>? {
        val zip = pickIosZip() ?: return null
        return withContext(Dispatchers.IO) {
            ArchiveZip.decode(zip, iosZipCodec).filterKeys { it in paths }.mapValues { it.value.decodeToString() }
        }
    }
    override suspend fun publicRequest(url: String, form: String?): String =
        IosPublicHttp.text(url, form)
    override suspend fun appCacheDirectory(): String = iosCachesDirectory()
    override fun lastModifiedMillis(path: String): Long =
        (NSFileManager.defaultManager.attributesOfItemAtPath(path, null)?.get(NSFileModificationDate) as? NSDate)
            ?.timeIntervalSince1970?.times(1000)?.toLong() ?: 0L
    override fun enrollYearOf(epoch: Long, accountId: String): Int? =
        iosAccounts.session(iosAccounts.current())?.cachedProfile()?.grade?.takeIf { it > 0 }
    override fun createAgent(epoch: Long, accountId: String): KtorMobileAgentHandle {
        val ws = currentWorkspace(epoch, accountId)
        val agent = ws.agent
        return object : KtorMobileAgentHandle {
            override val host: AgentHost get() = agent
            override val accountId: String get() = agent.accountId
            // 称呼由小岱自己按账号取，见 [IosAgentHost]
            override var greetingNameProvider: () -> String = { agent.greetingName }
            override var onPidaiTasksChanged: (() -> Unit)? = null
            override var termWeekProvider: (() -> Int?)? = null
            override var loginKeyValue: String = accountId
            override var mfaSource: Flow<AgentMfaRequest?>? = null
            override var academicQueries: AcademicQueries? = null
            override fun isCurrentAccount(): Boolean = ws.isCurrent()
            override fun captureSession(): () -> Boolean = agent.captureSession()
            override fun loadConfig(): AgentConfig = agent.loadConfig()
            override fun voiceAvailable(config: AgentConfig): Boolean = iosSpeechAvailable() || config.voiceKey.isNotBlank()
            override fun memory(): AgentMemory = agent.memory()
            override fun imageDataUri(path: String): String? = null
            override fun receiveSharedText(text: String): Boolean = false
            override suspend fun receiveShared(text: String, images: List<ByteArray>): Boolean = false
            override suspend fun pickImages(room: Int, onPicked: (List<String>) -> Unit) {
                val picked = pickIosPhotos(room)
                if (picked.isEmpty()) return
                val jpegs = withContext(Dispatchers.Default) { picked.mapNotNull { iosJpeg(it) } }
                if (jpegs.isNotEmpty()) onPicked(IosAgentFiles(accountId, ws::publishIfCurrent).saveImages(jpegs))
            }
            override fun createSession(): AgentViewModel = AgentViewModel(agent)
            override fun newDocReader(): KtorAgentDocReader = object : KtorAgentDocReader {
                override suspend fun read(
                    name: String, bytes: ByteArray, pages: String?, mode: String, textOffset: Int, query: String?,
                ): KtorAgentDocResult {
                    val options = AgentDocReader.Options(pages = pages, mode = mode, textOffset = textOffset, query = query)
                    val doc = AgentDocReader.read(IosAgentDocs, name, bytes, options, ocr = null)
                    return KtorAgentDocResult(doc.text, doc.images)
                }
            }
        }
    }
    override suspend fun capturePageSnapshot(privacyBlocked: Boolean): String? = null
    override fun createPlugins(navigate: (AppRoute) -> Unit, onSitesInvalidated: suspend (String) -> Unit): KtorPluginsHandle {
        lastPluginNavigate = navigate
        val ws = cachedWorkspace ?: currentWorkspace(iosAccounts.current().epoch, iosAccounts.current().active?.accountId)
        val pluginHost = ensureIosPluginHost(ws).also { it.attachNavigator(navigate) }
        return object : KtorPluginsHandle {
            override val host: MobilePluginHost get() = pluginHost
            override val supportsJsPlugins: Boolean = true
            override fun open(route: AppRoute) = navigate(route)
            override suspend fun reconcileInactive() = Unit
            override suspend fun readSportsRunUi(): VerifiedWebUiScript? = null
            override suspend fun webRecord(pluginId: String): PluginArchiveStore.WebSession =
                withContext(Dispatchers.IO) { pluginHost.archiveStore.openWeb(pluginId) }
            override fun onHomePinsEdited(removedIds: Set<String>) = pluginHost.onHomePinsEdited(removedIds)
        }
    }
    override fun consumePluginHandoff(): Boolean = pluginHostOrNull()?.consumePendingAgentHandoff() == true
    override fun consumePluginScheduleDraft(): CustomCourseDraft? = pluginHostOrNull()?.consumePendingScheduleDraft()
    private fun pluginHostOrNull() = cachedWorkspace?.takeIf { it.demo == null && it.accountId.isNotEmpty() }?.let(::ensureIosPluginHost)
    /** 没有接应用市场，检查更新由界面打开发布页。 */
    override fun createUpdates(current: () -> Boolean) = MobileUpdates(appVersion, appVersionCode, channel = null, current)
    override fun sportsBgLocationBridgeEnabled(): Boolean = false
    override fun setSportsBgLocationBridgeEnabled(enabled: Boolean) = Unit
}

private class IosEmbeddedBrowserAdapter(
    private val model: IosBrowserModel,
    override val parent: MobileEmbeddedBrowserPage?,
) : MobileEmbeddedBrowserPage {
    override val url: String get() = model.url
    override val title: String get() = model.title
    override val progress: Float? get() = model.progress
    override val desktop: Boolean get() = model.desktop
    override val siteDark: Boolean get() = model.darkChoice == true
    override val canUseVpn: Boolean get() = model.canUseWebVpn
    override val publicEntry: String? get() = model.currentPublicLink()
    override var menuOpen: Boolean by mutableStateOf(false)
    override val failure: String? get() = model.failure?.message
    override var bounds: Rect by mutableStateOf(Rect.Zero)
    override val attempt: Int = 0
    override val requestedLink: String? get() = null
    override val actionLocation: String get() = model.url

    override fun current(): Boolean = true

    /** 一直看着网页，直到它自己要关闭或已经退到头，返回 true 由页面离开。 */
    override suspend fun show(): Boolean = coroutineScope {
        val closing = CompletableDeferred<Unit>()
        model.onClose = { closing.complete(Unit) }
        val watching = launch { model.monitor() }
        try {
            closing.await()
            true
        } finally {
            watching.cancel()
        }
    }
    override fun release() = model.release()
    override fun failureUrl(vpn: WebVpnCodec): String? = model.failure?.safari
    override val failureVpnUrl: String? get() = model.failure?.webVpn
    override val canRetry: Boolean get() = model.failure?.retryable != false
    override fun takeLink(): String? = null
    override fun updateArea(darkTheme: Boolean) = model.useTheme(darkTheme)
    override fun actionUrl(vpn: WebVpnCodec): String? = model.currentPublicLink()
    override fun shareTitle(url: String): String = model.shareTitle(url)
    override fun retry() = model.refresh()
    override fun load(url: String) {
        if (iosWebVpn.fromVpnUrl(url) != null) model.openInWebVpn(url)
    }
    override fun back(): Boolean = model.back()
    override fun hidden() = model.hidden()
    override fun toggleDesktop() = model.toggleDesktop()
    override fun toggleDark() = model.toggleDark()

    @Composable
    fun render(modifier: Modifier) {
        UIKitView(factory = { model.webView }, modifier = modifier, properties = iosWebInterop)
        when {
            model.shown || model.failure != null -> Unit
            model.downloading -> LoadingState(IosStrings.current.browserDownloading, modifier.background(DzhzTheme.colors.page))
            model.preparing -> LoadingState(IosStrings.current.browserOpening, modifier.background(DzhzTheme.colors.page))
        }
    }
}

private class IosFaceCheckInHandle(
    private val model: IosBrowserModel,
) : KtorFaceCheckInBrowserHandle {
    override val url: String get() = model.webView.URL?.absoluteString.orEmpty()
    override val failure: String? get() = model.failure?.message
    override val shown: Boolean get() = model.shown
    override val progress: Float? get() = model.progress
    override val cameraConfirming: Boolean = false
    override val cameraOn: Boolean get() = model.faceCameraRequested
    override val attempt: Int = 0
    override var bounds: Rect by mutableStateOf(Rect.Zero)

    override fun current(): Boolean = true
    override fun setFaceVisible(visible: Boolean) = model.faceVisibility(visible)
    override suspend fun show(): Boolean {
        model.monitor()
        return model.shown
    }
    override fun updateArea(darkTheme: Boolean) = model.useTheme(darkTheme)
    override fun decideFaceCamera(allow: Boolean) = Unit
    override suspend fun evaluateFaceScript(script: String): String? {
        if (!model.canRequestFaceCamera()) return null
        return suspendCancellableCoroutine { waiting ->
            model.webView.evaluateJavaScript(script) { value, error ->
                if (waiting.isActive) {
                    waiting.resume(if (error == null && model.canRequestFaceCamera()) value as? String else null)
                }
            }
        }
    }
    override fun retry() = model.refresh()
    override fun close() = model.release()

    @Composable
    fun render(modifier: Modifier) {
        UIKitView(factory = { model.webView }, modifier = modifier, properties = iosWebInterop)
    }
}

private class IosReportFiles(private val path: String) : ReportFiles {
    private val files get() = NSFileManager.defaultManager

    override fun read(name: String): String? = files.contentsAtPath("$path/$name")?.toByteArray()?.decodeToString()

    override fun write(name: String, text: String) {
        files.createDirectoryAtPath(path, withIntermediateDirectories = true, attributes = null, error = null)
        check(text.encodeToByteArray().toNSData().writeToFile("$path/$name", atomically = true)) { IosStrings.current.termReportSaveFailed }
    }

    override fun delete(name: String) {
        files.removeItemAtPath("$path/$name", null)
    }

    override fun names(): List<String> = files.contentsOfDirectoryAtPath(path, null).orEmpty().filterIsInstance<String>()

    override fun folder(name: String): ReportFiles = IosReportFiles("$path/$name")
}

private const val MERGE_SCHEME = "xjtu-game"
private const val MERGE_ENTRY = "$MERGE_SCHEME://merge/index.html"
private const val MERGE_BRIDGE = "xtbGame"

private class IosMergeGameSurface(
    private val session: MergeGameSession,
    private val onLost: () -> Unit,
) : KtorGameSurfaceHandle {
    private var webView: WKWebView? by mutableStateOf(null)
    private var paused = false

    /** 网页创建时就要定深浅，第一次 [display] 才知道。 */
    private var dark: Boolean? by mutableStateOf(null)
    private var lastRestart = -1
    override val ready: Boolean get() = webView != null

    private val navigation = object : NSObject(), WKNavigationDelegateProtocol {
        override fun webView(
            webView: WKWebView,
            decidePolicyForNavigationAction: WKNavigationAction,
            decisionHandler: (WKNavigationActionPolicy) -> Unit,
        ) = decisionHandler(
            if (decidePolicyForNavigationAction.request.URL?.scheme == MERGE_SCHEME) {
                WKNavigationActionPolicy.WKNavigationActionPolicyAllow
            } else {
                WKNavigationActionPolicy.WKNavigationActionPolicyCancel
            },
        )
        override fun webView(webView: WKWebView, didFinishNavigation: WKNavigation?) {
            run(if (paused) "pauseGame" else "resumeGame")
        }
        override fun webViewWebContentProcessDidTerminate(webView: WKWebView) = onLost()
    }

    private fun createView(isDark: Boolean): WKWebView = WKWebView(
        frame = CGRectMake(0.0, 0.0, 0.0, 0.0),
        configuration = WKWebViewConfiguration().apply {
            websiteDataStore = WKWebsiteDataStore.nonPersistentDataStore()
            setURLSchemeHandler(MergeSchemeFiles(), forURLScheme = MERGE_SCHEME)
            userContentController.addUserScript(
                WKUserScript(mergeBridgeScript(session.bestScore()), WKUserScriptInjectionTime.WKUserScriptInjectionTimeAtDocumentStart, true),
            )
            userContentController.addScriptMessageHandler(MergeBridgeHandler(session), MERGE_BRIDGE)
        },
    ).apply {
        scrollView.scrollEnabled = false
        scrollView.bounces = false
        opaque = false
        backgroundColor = if (isDark) {
            UIColor.colorWithRed(0x0E / 255.0, green = 0x14 / 255.0, blue = 0x1D / 255.0, alpha = 1.0)
        } else {
            UIColor.colorWithRed(0xEA / 255.0, green = 0xF1 / 255.0, blue = 1.0, alpha = 1.0)
        }
        navigationDelegate = navigation
        NSURL.URLWithString(if (isDark) "$MERGE_ENTRY?dark=1" else MERGE_ENTRY)?.let {
            loadRequest(NSURLRequest.requestWithURL(it))
        }
    }

    override fun display(bounds: Rect, state: MergeDisplay) {
        if (dark == null) dark = state.dark
        paused = state.paused
        if (lastRestart >= 0 && state.restart != lastRestart) {
            run("restartGame")
        }
        lastRestart = state.restart
        run(if (state.paused) "pauseGame" else "resumeGame")
    }

    private fun run(function: String) {
        webView?.evaluateJavaScript("window.$function && window.$function();", completionHandler = null)
    }

    override fun close() {
        webView?.let {
            it.stopLoading()
            it.navigationDelegate = null
            it.configuration.userContentController.removeAllScriptMessageHandlers()
        }
        webView = null
    }

    @Composable
    fun render(modifier: Modifier) {
        val dark = dark ?: return
        UIKitView(
            factory = { createView(dark).also { webView = it } },
            modifier = modifier.fillMaxSize(),
            properties = iosWebInterop,
        )
    }
}

private fun mergeBridgeScript(best: Int): String = """(function(){var best=$best;
function post(name,body){window.webkit.messageHandlers.$MERGE_BRIDGE.postMessage(name+'\n'+body);}
window.AndroidGameBridge={
playSound:function(name,rate){post('sound',name+'\n'+(rate||1));},
submitScore:function(score){if(score>best)best=score;post('score',score);},
clearBestScore:function(){post('clear','');best=0;},
restoreBestScore:function(score){post('score',score);best=Math.max(best,score);return best;},
finishRun:function(score){post('finish',score);},
progress:function(score,over){post('progress',score+','+over);},
bestScore:function(){return best;}
};})();"""

private class MergeBridgeHandler(private val session: MergeGameSession) : NSObject(), WKScriptMessageHandlerProtocol {
    override fun userContentController(
        userContentController: WKUserContentController,
        didReceiveScriptMessage: WKScriptMessage,
    ) {
        val message = didReceiveScriptMessage.body as? String ?: return
        val body = message.substringAfter('\n', "")
        when (message.substringBefore('\n')) {
            "sound" -> session.playSound(body.substringBefore('\n'), body.substringAfter('\n', "1").toFloatOrNull() ?: 1f)
            "score" -> body.toIntOrNull()?.let(session::submitScore)
            "clear" -> clearMergeGameBestScore()
            "finish" -> body.toIntOrNull()?.let(session::finishRun)
            "progress" -> session.progress(body.substringBefore(',').toIntOrNull() ?: 0, body.substringAfter(',') == "true")
        }
    }
}

private class MergeSchemeFiles : NSObject(), WKURLSchemeHandlerProtocol {
    @ObjCSignatureOverride
    override fun webView(webView: WKWebView, startURLSchemeTask: WKURLSchemeTaskProtocol) {
        val url = startURLSchemeTask.request.URL
        val name = url?.path?.removePrefix("/").orEmpty()
        val type = when (name.substringAfterLast('.')) {
            "html" -> "text/html; charset=utf-8"
            "js" -> "text/javascript; charset=utf-8"
            "webp" -> "image/webp"
            else -> null
        }
        val data = if (type == null || ".." in name) null else {
            NSFileManager.defaultManager.contentsAtPath("${NSBundle.mainBundle.resourcePath}/games/merge/$name")
        }
        if (url == null || data == null) {
            startURLSchemeTask.didFailWithError(NSError(NSURLErrorDomain, NSURLErrorFileDoesNotExist, null))
            return
        }
        val headers = mapOf<Any?, Any?>("Content-Type" to type, "Content-Length" to data.length.toString())
        startURLSchemeTask.didReceiveResponse(NSHTTPURLResponse(url, 200L, "HTTP/1.1", headers))
        startURLSchemeTask.didReceiveData(data)
        startURLSchemeTask.didFinish()
    }

    @ObjCSignatureOverride
    override fun webView(webView: WKWebView, stopURLSchemeTask: WKURLSchemeTaskProtocol) = Unit
}

private var icsPickerDelegate: NSObject? = null

private class IcsPickerDelegate(private val onResult: (NSURL?) -> Unit) : NSObject(), UIDocumentPickerDelegateProtocol {
    override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) =
        finish(didPickDocumentsAtURLs.firstOrNull() as? NSURL)

    override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) = finish(null)

    private fun finish(url: NSURL?) {
        icsPickerDelegate = null
        onResult(url)
    }
}

private suspend fun pickIosIcsText(): String? {
    val url = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine<NSURL?> { waiting ->
            val delegate = IcsPickerDelegate { if (waiting.isActive) waiting.resume(it) }
            icsPickerDelegate = delegate
            val picker = UIDocumentPickerViewController(
                forOpeningContentTypes = listOf(UTTypeCalendarEvent, UTTypePlainText),
                asCopy = true,
            )
            picker.delegate = delegate
            if (!presentIos(picker)) {
                icsPickerDelegate = null
                waiting.resume(null)
            }
        }
    } ?: return null
    return withContext(Dispatchers.IO) {
        val path = url.path ?: return@withContext null
        try {
            NSData.dataWithContentsOfURL(url)?.toByteArray()?.decodeToString()
        } finally {
            NSFileManager.defaultManager.removeItemAtPath(path, null)
        }
    }
}
