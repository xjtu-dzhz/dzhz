package com.xjtu.toolbox.mobile

import com.xjtu.toolbox.media.DownloadedFile
import com.xjtu.toolbox.media.DownloadedFilesHost
import com.xjtu.toolbox.account.AccountsController
import com.xjtu.toolbox.schedule.ScheduleStorage
import com.xjtu.toolbox.schedule.PrivateScheduleStorage
import com.xjtu.toolbox.termreport.TermReportHost
import com.xjtu.toolbox.termreport.TermReportEnv
import com.xjtu.toolbox.termreport.ReportFiles
import com.xjtu.toolbox.schedule.CustomCourseDraft
import com.xjtu.toolbox.error.SessionExpiredFailure
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.Lifecycle
import com.xjtu.toolbox.account.BrowserSessionHandoff
import com.xjtu.toolbox.account.KtorAccounts
import com.xjtu.toolbox.account.ProfileCustomAvatar
import com.xjtu.toolbox.agent.AcademicQueries
import com.xjtu.toolbox.agent.AgentConfig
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
import com.xjtu.toolbox.archive.remote.RemoteBackupHost
import com.xjtu.toolbox.auth.AccountType
import com.xjtu.toolbox.bulletin.MobileUpdates
import com.xjtu.toolbox.calendar.CalendarImageSaveResult
import com.xjtu.toolbox.calendar.CalendarImageSource
import com.xjtu.toolbox.calendar.SchoolCalendarImage
import com.xjtu.toolbox.card.MealReportExport
import com.xjtu.toolbox.community.CommunityActivityKind
import com.xjtu.toolbox.data.l10n.DataStrings
import com.xjtu.toolbox.dzpz.TranscriptSaveSink
import com.xjtu.toolbox.emptyroom.SeatReminderRequest
import com.xjtu.toolbox.feedback.FeedbackDeviceInfo
import com.xjtu.toolbox.feedback.FeedbackSource
import com.xjtu.toolbox.game.MergeDisplay
import com.xjtu.toolbox.game.merge.MergeGameSession
import com.xjtu.toolbox.home.AppService
import com.xjtu.toolbox.jiaocai1.Jiaocai1PageDisk
import com.xjtu.toolbox.jiaocai1.Jiaocai1ShelfRecord
import com.xjtu.toolbox.jiaocai1.Jiaocai1ShelfStore
import com.xjtu.toolbox.jiaocai1.LocalPdfBookStore
import com.xjtu.toolbox.library.LibraryBookingTimer
import com.xjtu.toolbox.library.LibrarySeatFact
import com.xjtu.toolbox.library.MyBookingInfo
import com.xjtu.toolbox.library.QuietSeatRefreshTarget
import com.xjtu.toolbox.liveview.CampusLiveActivityPolicy
import com.xjtu.toolbox.lms.KtorLmsFileDelegate
import com.xjtu.toolbox.lms.KtorLmsIdentity
import com.xjtu.toolbox.lms.KtorLmsReplayDelegate
import com.xjtu.toolbox.lms.LmsActivity
import com.xjtu.toolbox.main.MobileEmbeddedBrowserPage
import com.xjtu.toolbox.media.DownloadDirInfo
import com.xjtu.toolbox.media.DownloadManager
import com.xjtu.toolbox.media.DownloadTask
import com.xjtu.toolbox.media.ExportedFileHistory
import com.xjtu.toolbox.media.VideoPlayRequest
import com.xjtu.toolbox.media.VideoPlayerHost
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.notification.NoticeWatchState
import com.xjtu.toolbox.notification.ReminderKind
import com.xjtu.toolbox.platform.AlbumHandoff
import com.xjtu.toolbox.platform.BleGatt
import com.xjtu.toolbox.platform.DeviceCapabilities
import com.xjtu.toolbox.platform.SystemPermission
import com.xjtu.toolbox.plugin.MobilePluginHost
import com.xjtu.toolbox.plugin.PluginArchiveStore
import com.xjtu.toolbox.plugin.PluginJsBridge
import com.xjtu.toolbox.plugin.PluginWebTarget
import com.xjtu.toolbox.plugin.VerifiedWebUiScript
import com.xjtu.toolbox.qrlogin.QrCamera
import com.xjtu.toolbox.schedule.ExamItem
import com.xjtu.toolbox.schedule.SystemCalendarEvent
import com.xjtu.toolbox.schedule.SystemCalendarPreferences
import com.xjtu.toolbox.schedule.SystemCalendarWriter
import com.xjtu.toolbox.settings.CalendarReadHost
import com.xjtu.toolbox.settings.DynamicScheduleControls
import com.xjtu.toolbox.settings.IcsPicker
import com.xjtu.toolbox.settings.mobileBackgroundCheckKinds
import com.xjtu.toolbox.sports.MobileSportsRunController
import com.xjtu.toolbox.sports.SportsRunThemeColors
import com.xjtu.toolbox.zyxf.ZyxfBrowseHost
import kotlin.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate

internal data class KtorAgentDocResult(
    val text: String,
    val images: List<String>,
)

internal interface KtorAgentDocReader {
    suspend fun read(
        name: String,
        bytes: ByteArray,
        pages: String?,
        mode: String,
        textOffset: Int,
        query: String?,
    ): KtorAgentDocResult
}

internal interface KtorMobileAgentHandle {
    val host: AgentHost
    val accountId: String
    var greetingNameProvider: () -> String
    var onPidaiTasksChanged: (() -> Unit)?
    var termWeekProvider: (() -> Int?)?
    var loginKeyValue: String
    var mfaSource: Flow<AgentMfaRequest?>?
    var academicQueries: AcademicQueries?

    fun isCurrentAccount(): Boolean
    fun captureSession(): () -> Boolean
    fun loadConfig(): AgentConfig
    fun voiceAvailable(config: AgentConfig): Boolean
    fun memory(): AgentMemory
    fun imageDataUri(path: String): String?
    suspend fun savePageSnapshot(dataUri: String): String? = null
    fun receiveSharedText(text: String): Boolean
    suspend fun receiveShared(text: String, images: List<ByteArray>): Boolean
    suspend fun pickImages(room: Int, onPicked: (List<String>) -> Unit)
    fun createSession(): AgentViewModel
    fun newDocReader(): KtorAgentDocReader
}

internal interface KtorBrowserOriginRect {
    val x: Float
    val y: Float
    val width: Float
    val height: Float
    val cornerPx: Float
}

internal data class KtorBrowserOpenSpec(
    val startUrl: String,
    val thenUrl: String,
    val staticLink: Boolean,
    val epoch: Long,
    val accountId: String?,
    val target: PluginWebTarget? = null,
    val plugin: PluginArchiveStore.WebSession? = null,
    val pluginVisible: () -> Boolean = { true },
    val handoff: BrowserSessionHandoff? = null,
    val parent: MobileEmbeddedBrowserPage? = null,
    val publicEntry: String? = null,
    val followLinks: Boolean = false,
    val originRect: KtorBrowserOriginRect? = null,
    val pluginCookieHosts: List<String>? = null,
    val faceCheckIn: Boolean = false,
    val canContinue: (String) -> Boolean = { true },
    /** 只许打开这些地址，课堂互动用；null 不限制。 */
    val pageFilter: ((String) -> Boolean)? = null,
    /** 打开移动交大时取一次：校外点开要改走网关的服务。鸿蒙还没有接。 */
    val campusOnlyServices: (suspend () -> com.xjtu.toolbox.officialservices.CampusOnlyServices?)? = null,
)

internal interface KtorFaceCheckInBrowserHandle {
    val url: String
    val failure: String?
    val shown: Boolean
    val progress: Float?
    val cameraConfirming: Boolean
    /** 开了相机，也就是正在核验。鸿蒙不用给：网页开着时，外面来的跳转由宿主留到退出后再交过来。 */
    val cameraOn: Boolean get() = false
    val attempt: Int
    var bounds: Rect
    fun current(): Boolean
    fun setFaceVisible(visible: Boolean)
    suspend fun show(): Boolean
    fun updateArea(darkTheme: Boolean)
    fun decideFaceCamera(allow: Boolean)
    suspend fun evaluateFaceScript(script: String): String?
    fun retry()
    fun close()
}

internal interface KtorBrowserBridge {
    /** 从网页打开别的页再回来，网页还是原来的样子。为 false 时离开就关。 */
    val keepsPages: Boolean get() = false
    fun openPage(spec: KtorBrowserOpenSpec, lmsIdentity: KtorLmsIdentity): MobileEmbeddedBrowserPage
    fun createSportsRunController(
        entry: String,
        epoch: Long,
        accountId: String,
        webUi: VerifiedWebUiScript?,
        themeSnapshot: () -> SportsRunThemeColors,
        onClose: (Boolean) -> Unit,
    ): MobileSportsRunController
    fun createFaceCheckInController(
        entry: String,
        epoch: Long,
        accountId: String,
    ): KtorFaceCheckInBrowserHandle
}

internal interface KtorVoiceBridge {
    suspend fun requestMicrophonePermission(): SpeechPermission
    val systemSpeechCapture: SpeechCapture
    suspend fun transcribeSpeech(apiKey: String, wav: ByteArray): Result<String>
    suspend fun transcribeOffline(wav: ByteArray): Result<String>

    /** 系统自带的语音识别能用，不用开关就优先用它。 */
    val prefersSystemRecognition: Boolean get() = false
}

internal interface KtorShortcutsBridge {
    fun candidates(): List<AppService>
    fun resolveUri(uri: String): AppRoute?
    fun selectedIds(catalog: List<AppService>): List<String>
    fun saveIds(ids: List<String>, catalog: List<AppService>): List<String>
    fun toCsv(ids: List<String>): String
    suspend fun isSupported(): Boolean
    suspend fun sync(csv: String): String
}

internal interface KtorBleTransportHandle {
    val gatt: BleGatt
    val permission: SystemPermission
    fun close()
}

internal interface KtorGameSurfaceHandle {
    val ready: Boolean
    fun display(bounds: Rect, state: MergeDisplay)
    fun close()
}

internal interface KtorGameBridge {
    fun setAudioForeground(active: Boolean)
    fun acquireAudioPage() = setAudioForeground(true)
    fun releaseAudioPage() = setAudioForeground(false)
    fun setAudioAppForeground(foreground: Boolean) {}
    /** 见 [com.xjtu.toolbox.game.net.MobileOnlineLobby] 的 `grantOnce`。 */
    val bluetoothGrantOnce: Boolean get() = false
    fun createBleGatt(): KtorBleTransportHandle
    fun createNearLink(): KtorBleTransportHandle? = null
    suspend fun hopLandmarks(): List<ImageBitmap>
    fun createSurface(session: MergeGameSession, onLost: () -> Unit): KtorGameSurfaceHandle
    fun onMergeRendererLost(onBack: () -> Unit)
}

internal interface KtorStudyHostHandle {
    val host: ZyxfBrowseHost
    val files: ExportedFileHistory
    fun isCurrent(): Boolean
    suspend fun saveZyxfFile(fileId: Int): String?
}

internal interface KtorReplayDownloadsHandle {
    val delegate: KtorLmsReplayDelegate
    val manager: DownloadManager
    fun canPlayLocal(uri: String): Boolean
    fun playback(task: DownloadTask): VideoPlayRequest?
}

internal interface KtorMediaBridge {
    fun exportedFileHistory(accountId: String): ExportedFileHistory

    /** 下载管理里列的文件。能真的删掉文件的端自己给；默认只管记录。 */
    fun downloadedFiles(epoch: Long, accountId: String): DownloadedFilesHost = exportedFileHistory(accountId)
    fun createVideoPlayer(
        allowLocalReplay: (String) -> Boolean = { false },
        ownsAccount: () -> Boolean,
    ): VideoPlayerHost
    fun createStudyHost(epoch: Long, accountId: String?, scope: CoroutineScope): KtorStudyHostHandle
    fun createLmsFiles(epoch: Long, accountId: String, files: ExportedFileHistory): KtorLmsFileDelegate
    fun createReplayDownloads(
        epoch: Long,
        accountId: String,
        scope: CoroutineScope,
        freshDetail: suspend (Int) -> LmsActivity,
    ): KtorReplayDownloadsHandle
    fun downloadDirInfo(hasReplayDirectory: Boolean): DownloadDirInfo
    fun mealReportExport(isCurrent: () -> Boolean): MealReportExport
    fun transcriptSaver(
        epoch: Long,
        accountId: String?,
        scope: CoroutineScope,
        files: ExportedFileHistory,
        category: String = DownloadedFile.CATEGORY_TRANSCRIPT,
    ): TranscriptSaveSink
}

internal interface KtorReportBridge {
    suspend fun loadInstallDate(): LocalDate?
    suspend fun loadLogoDataUri(): String?

    /** 生成过的札记存在哪，按账号分开。不能放在系统会清的缓存目录里。 */
    fun files(accountId: String): ReportFiles

    /** 札记页的网页、背景音乐和截图。 */
    fun createHost(env: TermReportEnv, logo: () -> String?, isCurrent: () -> Boolean): TermReportHost
}

internal interface KtorTextbooksBridge {
    val shelf: Jiaocai1ShelfStore
    fun createLocalPdfStore(): LocalPdfBookStore
    suspend fun importLocalPdf(shelf: Jiaocai1ShelfStore): Jiaocai1ShelfRecord?
    fun disk(accountId: String): Jiaocai1PageDisk
    fun partition(accountId: String): String
    val textbookPageCacheDir: String
    val pageTempPrefix: String
}

internal interface KtorCalendarBridge {
    val readHost: CalendarReadHost
    val changes: StateFlow<Long>
    val preferences: SystemCalendarPreferences
    val supportsAgentCalendar: Boolean
    val images: CalendarImageSource
    fun icsPicker(onLoaded: (String) -> Unit): IcsPicker
    fun createWriter(isCurrent: () -> Boolean): SystemCalendarWriter
    suspend fun openEvent(event: SystemCalendarEvent, isCurrent: () -> Boolean): Boolean
    suspend fun shareIcs(content: String, fileName: String, enqueueWith: ((() -> Unit) -> Unit)?): Boolean
    suspend fun readScope(): String?
    suspend fun events(from: Instant, to: Instant, accountNamespace: String?): List<SystemCalendarEvent>
    fun bumpChanges()
    suspend fun exportCalendarImage(
        image: SchoolCalendarImage,
        bytes: ByteArray,
        files: ExportedFileHistory,
        isCurrent: () -> Boolean,
    ): CalendarImageSaveResult
}

internal interface KtorScheduleNotificationsHandle {
    val settingsRevision: Long
    val controls: DynamicScheduleControls
    val access: String
    suspend fun refreshAccess(): Boolean
    suspend fun requestPermission(): Boolean?
    suspend fun openSettings()
    suspend fun openSceneSettings()
    /** 把到点的考试提醒交给系统，返回系统里现在排着的那些时刻；没问到结果、不归这里排的端返回 null。 */
    suspend fun syncExamReminders(
        exams: List<ExamItem>,
        nowMs: Long,
        enabled: Boolean,
        current: () -> Boolean,
    ): Set<Long>?
}

internal interface KtorCampusSwitchesHandle {
    val switches: StateFlow<Set<ReminderKind>?>
    /** 这一端查得了的几项，查不了的不列出来。 */
    val supported: List<ReminderKind> get() = mobileBackgroundCheckKinds
    suspend fun reconcile(kind: ReminderKind? = null, enabled: Boolean? = null)
}

internal interface KtorNoticeDeliveryHandle {
    val campus: KtorCampusSwitchesHandle
    val subscriptions: StateFlow<Set<CommunityActivityKind>>
    val watchState: NoticeWatchState
    suspend fun observeCommunity()
    suspend fun schedule(report: Boolean)
    fun apply(enabled: Boolean)
    suspend fun requestPermission(result: (Boolean) -> Unit)
    /** 系统没给通知权限时为 false，提醒开着也收不到；由系统页面自己说明的端一直是 true。 */
    suspend fun allowed(): Boolean = true
    /** 申请权限；拒绝过的打开系统设置。 */
    suspend fun fixPermission() {}
    fun subscribe(kind: CommunityActivityKind, enabled: Boolean)
    fun handleIntent(text: String, open: (AppRoute) -> Unit, forwardToAgent: (AgentForward) -> Unit): Boolean
    /** 按关注的来源查一次新通知。结果写进 [watchState]，首页从那里读。 */
    suspend fun refreshHomeNotices(owner: String, isCurrent: () -> Boolean)
}

internal interface KtorNotificationsBridge {
    fun createScheduleNotifications(): KtorScheduleNotificationsHandle
    fun createNoticeDelivery(agent: KtorMobileAgentHandle, scope: CoroutineScope): KtorNoticeDeliveryHandle
    suspend fun bindLocalReminders(lifecycle: Lifecycle, epoch: Long, accountId: String?)
    fun installStudySeatHooks()
    fun clearStudySeatHooks()
    fun seatReminderRequest(scope: CoroutineScope, isCurrent: () -> Boolean): SeatReminderRequest
    val bulletinQuietChanges: StateFlow<Boolean>
    fun bulletinQuietEnabled(): Boolean
    fun setBulletinQuietEnabled(enabled: Boolean)
    fun claimQuietSeatRefresh(owner: String, now: Instant): QuietSeatRefreshTarget?
    fun updateSeatCard(
        owner: String?,
        booking: MyBookingInfo?,
        expectedSeat: LibrarySeatFact? = null,
    ): (suspend (() -> Boolean) -> Unit)?
    fun confirmQuietSeatAtDesk(owner: String?, booking: MyBookingInfo, confirmedAtMs: Long)
    fun loadLibraryTimer(owner: String?): LibraryBookingTimer?
    fun saveLibraryTimer(owner: String?, timer: LibraryBookingTimer?)

    /** 最近一次查到的座位。 */
    fun librarySeat(owner: String): LibrarySeatFact?
    fun publishAttendancePartition(accountId: String, accountType: AccountType)
    suspend fun syncWebDavDeferredSchedule(accountId: String?, isCurrent: () -> Boolean)
    /** 后台会不会跑小岱的任务（周报、通知标签）；不会的端不显示对应的开关。 */
    val runsPidaiJobs: Boolean get() = true
    suspend fun syncPidaiDeferredSchedule(accountId: String, isCurrent: () -> Boolean)
    fun onLmsNoticeAcknowledged(route: AppRoute.Lms, owner: String, ids: List<String>)
    fun consumeLmsNoticeToken(uri: String, owner: String?): Pair<AppRoute.Lms, List<String>>?
    fun isLmsNoticeResolved(route: AppRoute.Lms, owner: String): Boolean
    fun markLmsNoticeResolved(route: AppRoute.Lms, owner: String)
    fun retainLmsNoticeState(current: AppRoute, owner: String?)
    suspend fun syncLiveView(
        id: Int,
        event: String,
        sequence: Int,
        title: String,
        content: String,
        capsuleText: String,
        clickUri: String,
        countdownEndMs: Long? = null,
        paused: Boolean = false,
        progress: Int? = null,
    ): String = "unsupported"
    suspend fun stopLiveView(id: Int): String = "unsupported"
    suspend fun syncCampusLiveActivity(
        snapshot: CampusLiveActivityPolicy.Snapshot,
        nowEpochMs: Long = kotlin.time.Clock.System.now().toEpochMilliseconds(),
    ): String = "unsupported"
    suspend fun clearCampusLiveActivity() {}
    fun clearCampusLiveActivityOnExit() {}
}

internal interface KtorPluginsHandle {
    val host: MobilePluginHost
    fun open(route: AppRoute)
    suspend fun reconcileInactive()
    suspend fun readSportsRunUi(): VerifiedWebUiScript?
    suspend fun webRecord(pluginId: String): PluginArchiveStore.WebSession
    val supportsJsPlugins: Boolean get() = false
    val jsBridge: PluginJsBridge? get() = null
    fun updateTheme(dark: Boolean, primaryColor: Int) {}
    fun onHomePinsEdited(removedIds: Set<String>) {}
}

/** 宿主平台内嵌原生视图或可选设置扩展槽位（默认空实现以保持 HarmonyOS 零 `@Composable` 变更）。 */
internal sealed interface KtorHostSlot {
    class Browser(val page: MobileEmbeddedBrowserPage, val modifier: Modifier) : KtorHostSlot
    class FaceCheckIn(val handle: KtorFaceCheckInBrowserHandle, val modifier: Modifier) : KtorHostSlot
    class GameSurface(val handle: KtorGameSurfaceHandle, val modifier: Modifier) : KtorHostSlot
    class PluginJs(val pluginId: String, val pageId: String, val onBack: () -> Unit) : KtorHostSlot
    class PluginTools(val pluginId: String, val onBack: () -> Unit) : KtorHostSlot
    class NoticeExtra(val isDemo: Boolean, val onChanged: () -> Unit) : KtorHostSlot
    class DataPrivacyExtra(
        val accountId: String?,
        val isDemo: Boolean,
        val isCurrent: () -> Boolean,
        val onChanged: () -> Unit,
    ) : KtorHostSlot
}

internal interface KtorProfileAvatarHandle {
    fun isCurrent(): Boolean
    suspend fun readCustom(): ProfileCustomAvatar?
    suspend fun writeCustom(bitmap: ImageBitmap): Boolean
    suspend fun removeCustom(): Boolean
    suspend fun schoolPortrait(url: String): ImageBitmap?
}

internal interface KtorProfileBridge {
    /** 自选头像和学校证件照；这一端没有就是 null，头像点不开。 */
    fun createAvatarStorage(epoch: Long, accountId: String): KtorProfileAvatarHandle?
    suspend fun cachedAccountAvatar(accountId: String, allowed: () -> Boolean): ImageBitmap?
    val profileAvatarDecodeEdge: Int
    val deviceDiagnosticsLabel: String
    fun readFeedbackDevice(): FeedbackDeviceInfo
    val feedbackSource: FeedbackSource
}

internal interface KtorArchiveBridge {
    /** 登录之前也能恢复存档、连云端备份。 */
    val availableToGuest: Boolean get() = false
    fun buildSettingsArchiveZip(): ByteArray?
    suspend fun pickArchiveEntries(): Map<String, String>?
    fun importLedger(): ArchiveImportLedger
    fun importTarget(manifest: ArchiveManifest, isCurrent: () -> Boolean): ArchiveImportTarget

    /** 要把本机替换成存档里的样子了。同步基线得先作废，不然下次同步会把存档里没有的从云端和其他设备上也删掉。 */
    fun beforeReplacingLocal() {}

    /** 存档已经写进来，让打开着的页面重读。 */
    fun onImported() {}
    fun createRemoteBackupHost(
        allowCredentials: Boolean,
        onScheduleChanged: () -> Unit = {},
    ): RemoteBackupHost
}

internal interface KtorMobilePlatform {
    val appVersion: String
    val appVersionCode: Int
    val appDebug: Boolean get() = false
    val appPreview: Boolean
    val marketChannelEnabled: Boolean
    val accounts: KtorAccounts
    val qrCamera: QrCamera
    val voice: KtorVoiceBridge
    val shortcuts: KtorShortcutsBridge
    val browser: KtorBrowserBridge
    val game: KtorGameBridge
    val media: KtorMediaBridge
    val report: KtorReportBridge
    val textbooks: KtorTextbooksBridge
    val calendar: KtorCalendarBridge
    val notifications: KtorNotificationsBridge
    val profile: KtorProfileBridge
    val archive: KtorArchiveBridge

    fun isOnline(): Boolean?
    fun notify(message: String)
    fun errorMessage(error: Throwable, fallback: String = DataStrings.current.ktorActionFailed): String
    fun isExpiredError(error: Throwable): Boolean = error is SessionExpiredFailure
    fun refreshWidgets(target: String = "")
    fun setNetworkChangeListener(listener: (() -> Unit)?): () -> Unit
    suspend fun openExternalBrowser(url: String): Boolean
    suspend fun nextLaunchIntent(): KtorLaunchIntent
    fun currentLaunchGeneration(): Long
    fun markLaunchRestored(epoch: Long)
    fun acquireWindowBrightness(): () -> Unit
    suspend fun foregroundFix(radius: Int): Pair<Double, Double>?
    suspend fun pickSystemPhotos(maxCount: Int, maxEdge: Int = 0): List<ByteArray>
    fun decodeCampusText(bytes: ByteArray): String
    suspend fun savePngToAlbum(image: ImageBitmap, name: String, isCurrent: () -> Boolean): Boolean
    suspend fun saveAndViewPng(image: ImageBitmap, name: String, isCurrent: () -> Boolean): AlbumHandoff
    suspend fun saveZip(name: String, bytes: ByteArray, current: () -> Boolean): Boolean
    suspend fun pickZipText(paths: Set<String>): Map<String, String>?
    suspend fun publicRequest(url: String, form: String? = null): String
    suspend fun appCacheDirectory(): String
    fun lastModifiedMillis(path: String): Long
    fun enrollYearOf(epoch: Long, accountId: String): Int?
    fun createAgent(epoch: Long, accountId: String): KtorMobileAgentHandle

    /** 课表缓存和自建日程存在哪。小组件、后台提醒读的要是同一份。 */
    fun scheduleStorage(accountId: String, isCurrent: () -> Boolean): ScheduleStorage = PrivateScheduleStorage(accountId, isCurrent)

    /** 账号管理页用的那一份。 */
    val accountsController: AccountsController get() = accounts
    suspend fun capturePageSnapshot(privacyBlocked: Boolean): String?
    fun createPlugins(navigate: (AppRoute) -> Unit, onSitesInvalidated: suspend (String) -> Unit): KtorPluginsHandle

    /** 插件转给小岱的内容，取出来放进输入框；没有返回 false。插件一提请求 [KtorPluginsSignal] 就变。 */
    fun consumePluginHandoff(): Boolean = false

    /** 插件想加进日程的一条草稿，由用户在日程页确认。 */
    fun consumePluginScheduleDraft(): CustomCourseDraft? = null
    fun createUpdates(current: () -> Boolean): MobileUpdates
    fun sportsBgLocationBridgeEnabled(): Boolean
    fun setSportsBgLocationBridgeEnabled(enabled: Boolean)
    val platformTag: String get() = "ktor"
    val telemetryEndpoint: String? get() = null
    fun schoolLinksPlatformNote(): String? = null
    fun externalStudySceneSpec(): ExternalStudySceneSpec? = null
    fun externalStudySceneEnabled(): Boolean = false
    suspend fun setExternalStudySceneEnabled(enabled: Boolean): Boolean = false
    suspend fun supportsFormManager(): Boolean = false
    suspend fun openFormManager(): Boolean = false
    val canExitApp: Boolean get() = true
    fun onBeforeNavigateBack() {}
    val supportsLauncherShortcuts: Boolean get() = true
    val supportsLiveSportsRun: Boolean get() = true
    val supportsDynamicSchedule: Boolean get() = true
    val canAnswerRollcall: Boolean get() = false
    val fitHomeCardGroups: Boolean get() = false

    /** Current platform capabilities; defaults to fail-safe [DeviceCapabilities.Default]. */
    fun currentCapabilities(): DeviceCapabilities = DeviceCapabilities.Default

    /** 没登录时在账号页给出「进入演示账号」。 */
    val offersDemoToGuest: Boolean get() = false
    val openableRouteIdsExtra: Set<String> get() = emptySet()
    fun onAppearanceApplied(darkMode: String) {}
    fun onDemoModeChanged(demo: Boolean) {}
    fun onWorkspaceCreated(epoch: Long, accountId: String, isDemo: Boolean, refreshAppearance: () -> Unit) {}
    suspend fun onWorkspaceSync(epoch: Long, accountId: String, isDemo: Boolean) {}
    suspend fun onWorkspaceResumed(epoch: Long, accountId: String, isDemo: Boolean) {}
    val externalPendingLinks: StateFlow<String?>? get() = null
    fun consumeExternalLink(url: String) {}

    /** [uri] 是本应用刚发的学校通知时，取出要打开的页面（只有一条的直接看原文），只取一次；不是就返回 null。 */
    fun consumeNoticeLink(uri: String, owner: String?): AppRoute? = null
    @Composable
    fun HostSlot(slot: KtorHostSlot) {}
}

internal fun CoroutineScope.platformAction(
    platform: KtorMobilePlatform,
    block: suspend () -> Unit,
) = launch {
    try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        if (platform.isExpiredError(e)) platform.notify(DataStrings.current.ktorSessionIncompleteOrExpired)
        else platform.notify(platform.errorMessage(e, DataStrings.current.ktorActionFailedRetry))
    }
}
