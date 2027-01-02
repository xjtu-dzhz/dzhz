package com.xjtu.toolbox.settings

import io.github.dzhz.ui.overlay.DialogButtons
import io.github.dzhz.ui.overlay.RoundDialog
import com.xjtu.toolbox.util.formatByteSize
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.EventSeat
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import com.xjtu.toolbox.community.CommunityActivityKind
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.core.content.ContextCompat
import com.xjtu.toolbox.BuildConfig
import com.xjtu.toolbox.main.appChannel
import com.xjtu.toolbox.archive.AppArchiveUx
import com.xjtu.toolbox.data.CredentialStore
import com.xjtu.toolbox.notification.CampusCardWatchScheduler
import com.xjtu.toolbox.notification.CommunityWatchScheduler
import com.xjtu.toolbox.notification.GradeWatchScheduler
import com.xjtu.toolbox.notification.LibraryReminderScheduler
import com.xjtu.toolbox.notification.LmsDeadlineScheduler
import com.xjtu.toolbox.notification.NoticeWatchScheduler
import com.xjtu.toolbox.notification.NoticeWatchStore
import com.xjtu.toolbox.notification.NoticeWatchSync
import com.xjtu.toolbox.notification.ReminderKind
import com.xjtu.toolbox.notification.ReminderStore
import com.xjtu.toolbox.notification.ScheduleWatchScheduler
import com.xjtu.toolbox.schedule.ScheduleSource
import io.github.dzhz.ui.lists.ArrowPreference
import io.github.dzhz.ui.lists.SwitchPreference
import com.xjtu.toolbox.update.AppChangelog
import com.xjtu.toolbox.update.AppUpdateInfo
import com.xjtu.toolbox.update.AppUpdater
import com.xjtu.toolbox.update.AutoUpdateDialog
import com.xjtu.toolbox.update.PrBuild
import com.xjtu.toolbox.update.UpdateDownloads
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.xjtu.toolbox.archive.AppArchivePlanOutcome
import com.xjtu.toolbox.archive.ArchiveImportMode
import com.xjtu.toolbox.archive.ArchiveImportOutcome
import com.xjtu.toolbox.archive.ArchiveImportPrompt
import com.xjtu.toolbox.archive.ArchiveImportDialog
import com.xjtu.toolbox.archive.ArchiveIo
import java.io.File
import io.github.dzhz.ui.lists.SmallTitle
import com.xjtu.toolbox.app.l10n.AppStrings
import com.xjtu.toolbox.ui.components.LocalDeviceCapabilities
import com.xjtu.toolbox.ui.l10n.CommonStrings

/** Android 侧的设置页宿主。 */
@Composable
fun rememberAppSettingsHost(
    credentialStore: CredentialStore,
    onNetworkModeChanged: suspend () -> Unit,
    fullName: () -> String = { "" },
    agentSections: AgentSettingsSections? = null,
): SettingsHost {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current
    return remember(credentialStore, context, scope, uriHandler, fullName, agentSections) {
        AppSettingsHost(
            context, credentialStore, scope, onNetworkModeChanged, fullName,
            agentSections,
        ) { uriHandler.openUri(it) }
    }
}

private class AppSettingsHost(
    private val context: Context,
    private val credentialStore: CredentialStore,
    private val scope: CoroutineScope,
    private val notifyNetworkModeChanged: suspend () -> Unit,
    private val readFullName: () -> String,
    override val agentSections: AgentSettingsSections?,
    private val openUri: (String) -> Unit,
) : SettingsHost {
    override val fullName: String get() = readFullName()

    /** 插件管理整页；只有 Android 端能加载 dex。 */
    override val pluginsPage: (@Composable (onBack: () -> Unit) -> Unit) = { onBack ->
        com.xjtu.toolbox.plugin.PluginsPage(
            onBack = onBack,
            onOpenDetail = { id -> com.xjtu.toolbox.plugin.PluginLauncher.openDetail?.invoke(id) },
        )
    }

    override val projectStoryPage: @Composable () -> Unit = { 
        val storyContext = androidx.compose.ui.platform.LocalContext.current
        com.xjtu.toolbox.termreport.ProjectStoryBody(androidx.compose.runtime.remember(storyContext) { com.xjtu.toolbox.termreport.installDate(storyContext) }, openUri)
    }

    override val joinUsPage = com.xjtu.toolbox.feedback.joinUsPageOf(com.xjtu.toolbox.feedback.AppFeedbackSource)

    override val developerOptionsEnabled: Boolean get() = com.xjtu.toolbox.dev.DemoOptions.enabled

    override val developerPage: @Composable (() -> Unit) -> Unit = { onBack ->
        com.xjtu.toolbox.dev.DeveloperOptionsScreen(onBack)
    }

    override val onDevOptionsUnlocked: (() -> Unit)? = if (com.xjtu.toolbox.dev.DemoOptions.ALWAYS_ON) null else ({
        val message = if (com.xjtu.toolbox.dev.DemoOptions.unlock(context)) AppStrings.current.settingsDevUnlocked else AppStrings.current.profileSaveFailedRetry
        com.xjtu.toolbox.platform.showBriefMessage(message)
    })

    override val versionText: String =
        "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})${if (BuildConfig.IS_PREVIEW) AppStrings.current.settingsPreviewSuffix else ""}"

    /** Android 每一项都有宿主面在读它（见 `SettingsRow` 的 KDoc），所以全列；stable 版没有频道横幅，那一行不列（#723）。 */
    override val honoredRows: Set<SettingsRow> =
        if (appChannel == null) SettingsRow.entries.toSet() - SettingsRow.CHANNEL_BANNER
        else SettingsRow.entries.toSet()

    override val changelog: List<ChangelogEntry> = AppChangelog.ENTRIES.map {
        ChangelogSource.entry(it.version, it.items, it.issues, it.groups)
    }

    override val scheduleSourceOptions: List<ScheduleSourceOption> =
        ScheduleSource.entries.map { ScheduleSourceOption(it.key, it.label) }

    override val noticeSection: @Composable () -> Unit = { NoticeAndReminderSection(context, scope) }
    override val launcherShortcutPreference: @Composable () -> Unit = { com.xjtu.toolbox.shortcuts.LauncherShortcutPreference() }
    override val transitionPreference: @Composable () -> Unit = { com.xjtu.toolbox.sharedview.SeamlessPreference() }

    override val dataPrivacySection: @Composable () -> Unit = { DataPrivacySection(context, scope) }

    override val updateSection: @Composable () -> Unit = {
        UpdateSection(context, scope, credentialStore)
    }

    override val onNetworkModeChanged: () -> Unit = {
        // 开关值同步落到会话管家：通知协程等互斥锁时设置页可能已退出被取消，不能让它决定新值生不生效
        com.xjtu.toolbox.auth.SessionManager.active?.setAllSitesViaWebVpn(credentialStore.allSitesViaWebVpn)
        scope.launch { notifyNetworkModeChanged() }
    }

    /** 打开外链。 */
    override val onOpenUrl: (String) -> Unit = { openUri(it) }
    override val sponsorSource: String = "${BuildConfig.VERSION_NAME}_android"

    override val serviceIcon: (com.xjtu.toolbox.nav.AppRoute) -> androidx.compose.ui.graphics.vector.ImageVector =
        com.xjtu.toolbox.home.HomeIcons::of
}

/** 通知权限已经有了就直接往下走，没有先向系统申请。没给也照样回调，由调用方说明。 */
@Composable
internal fun rememberNotificationRequest(onResult: (Boolean) -> Unit): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission(), onResult)
    return {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (granted) onResult(true) else launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}

@Composable
private fun NoticeAndReminderSection(context: Context, scope: CoroutineScope) {
    val enabledKinds = remember {
        mutableStateMapOf<ReminderKind, Boolean>().apply { ReminderKind.entries.forEach { put(it, ReminderStore.isEnabled(it)) } }
    }

    fun commitReminder(kind: ReminderKind, enabled: Boolean) {
        setAndroidReminder(context, kind, enabled)
        enabledKinds[kind] = enabled
    }

    fun kindOf(activity: CommunityActivityKind) = when (activity) {
        CommunityActivityKind.REPLY -> ReminderKind.COMMUNITY_REPLY
        CommunityActivityKind.MENTION -> ReminderKind.COMMUNITY_MENTION
    }

    MobileNotificationPreferences(
        state = NoticeWatchStore.state(),
        configured = { com.xjtu.toolbox.agent.AgentConfigStore().load().isConfigured },
        onApply = { enabled ->
            NoticeWatchScheduler.apply(context)
            if (enabled) scope.launch(Dispatchers.IO) { NoticeWatchSync.sync(context, notify = true, force = true) }
        },
        permissionLauncher = { onResult -> rememberNotificationRequest(onResult) },
        dynamicSchedule = { DynamicSchedulePreference() },
        calendar = {
            com.xjtu.toolbox.schedule.SystemCalendarSection(remember(context) { com.xjtu.toolbox.calendar.SystemCalendar.access(context) })
        },
        subscribed = { enabledKinds[kindOf(it)] == true },
        subscribe = { activity, enabled -> commitReminder(kindOf(activity), enabled) },
        labelsUseIdentity = true,
        backgroundChecks = { permissionLauncher ->
            MobileBackgroundCheckPreferences(
                checked = { enabledKinds[it] == true },
                onCheckedChange = ::commitReminder,
                permissionLauncher = permissionLauncher,
                afterLmsDue = {
                    LmsReminderFilterPreference(read = { ReminderStore.filterCompletedLms }) { ReminderStore.filterCompletedLms = it }
                },
                summaryOf = { kind ->
                    when (kind) {
                        ReminderKind.SCHEDULE -> AppStrings.current.settingsRemindScheduleDesc
                        ReminderKind.SWIPE -> AppStrings.current.settingsRemindSwipeDesc
                        ReminderKind.LMS_MESSAGE -> AppStrings.current.settingsRemindLmsMsgDesc
                        else -> null
                    }
                },
                footer = {
                    if (LocalDeviceCapabilities.current.showBatteryOptimizationSettings) {
                        BatteryPreference(context)
                    }
                },
            )
        },
        communityNote = false,
    )
}

@Composable
private fun BatteryPreference(context: Context) = ArrowPreference(
    title = AppStrings.current.settingsBatteryTitle,
    summary = AppStrings.current.settingsBatteryDesc,
    startAction = { SettingsIcon(Icons.Default.BatteryAlert, SettingsColors.Orange) },
    onClick = {
        // 只跳系统的电池优化列表，不申请 REQUEST_IGNORE_BATTERY_OPTIMIZATIONS
        // 直接弹窗：那个权限要在清单里声明，且上架审核会追问用途。
        val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        val opened = runCatching { context.startActivity(intent) }.isSuccess
        if (!opened) {
            com.xjtu.toolbox.platform.showBriefMessage(AppStrings.current.settingsNoBatteryPage)
        }
    },
)

/** 未登录态设置页复用的「数据与隐私」组，与登录态共用同一实现，默认禁止写入凭据族 store。 */
@Composable
internal fun AppDataPrivacySection(allowCredentials: Boolean = false) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    DataPrivacySection(context, scope, allowCredentials = allowCredentials)
}

@Composable
private fun DataPrivacySection(
    context: Context,
    scope: CoroutineScope,
    allowCredentials: Boolean = true,
) {
    var cacheSizeText by remember { mutableStateOf(AppStrings.current.settingsCacheCalculating) }
    var showClearCacheDialog by remember { mutableStateOf(false) }
    var telemetryEnabled by remember { mutableStateOf(com.xjtu.toolbox.telemetry.TelemetryRecorder.isEnabled) }
    var crashReportEnabled by remember { mutableStateOf(com.xjtu.toolbox.error.CrashReporter.isEnabled(context)) }
    var widgetExamPlace by remember { mutableStateOf(com.xjtu.toolbox.widget.ScheduleWidgetUpdater.showExamPlace(context)) }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            cacheSizeText = runCatching { clearableCacheBytes(context) }.map(::formatByteSize).getOrDefault(AppStrings.current.settingsCacheUnavailable)
        }
    }

    var pendingExportArchive by remember { mutableStateOf<Map<String, ByteArray>?>(null) }
    val remoteHost = remember(context, allowCredentials) {
        AppArchiveUx.createAndroidRemoteBackupHost(context, allowCredentials = allowCredentials)
    }

    // 导入两步：选完文件先算合并的差异弹窗说结果；「用备份替换本机」要用户自己点进去才算镜像那一份
    var pendingImportFile by remember { mutableStateOf<File?>(null) }
    var mergeImportPlan by remember { mutableStateOf<AppArchivePlanOutcome.Planned?>(null) }
    var mirrorImportPlan by remember { mutableStateOf<AppArchivePlanOutcome.Planned?>(null) }
    var pendingImportNote by remember { mutableStateOf<String?>(null) }
    var importBusy by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(AppArchiveUx.ARCHIVE_MIME),
    ) { uri ->
        val archive = pendingExportArchive
        pendingExportArchive = null
        if (uri != null && archive != null) {
            scope.launch(Dispatchers.IO) {
                val dir = runCatching { AppArchiveUx.writeExportBytesToUri(context, uri, archive) }.getOrNull()
                withContext(Dispatchers.Main) {
                    val message = if (dir == null) {
                        AppStrings.current.settingsExportFailed
                    } else {
                        val tooBig = ArchiveIo.tooBigToImport(archive.size, archive.values.sumOf { it.size.toLong() })
                        AppStrings.current.settingsExportZipWithDir(dir.path) + if (tooBig) ArchiveIo.TOO_BIG_NOTE else ""
                    }
                    com.xjtu.toolbox.platform.showBriefMessage(message)
                }
            }
        }
    }

    // 选完 zip：复制进预览目录（不写任何数据，启动时也不会导入它），再算合并会发生什么
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val preview = withContext(Dispatchers.IO) {
                    runCatching { AppArchiveUx.copyImportToPreview(context, uri) }.getOrNull()
                }
                if (preview == null) {
                    com.xjtu.toolbox.platform.showFailure(AppStrings.current.settingsReadFileFailed)
                } else {
                    mergeImportPlan = null
                    mirrorImportPlan = null
                    pendingImportNote = null
                    pendingImportFile = preview
                }
            }
        }
    }

    DataPrivacySections(
        localData = {
            ArrowPreference(
                title = AppStrings.current.settingsClearCache,
                summary = cacheSizeText,
                startAction = { SettingsIcon(Icons.Default.Refresh, SettingsColors.BlueGray) },
                onClick = { showClearCacheDialog = true }
            )
            ArrowPreference(
                title = AppStrings.current.settingsExportArchiveTitle,
                summary = AppStrings.current.settingsExportArchiveDesc,
                startAction = { SettingsIcon(Icons.Default.Upload, SettingsColors.Teal) },
                onClick = {
                    scope.launch {
                        val archive = withContext(Dispatchers.IO) { runCatching { AppArchiveUx.exportArchiveBinary(context) }.getOrNull() }
                        if (archive == null) {
                            com.xjtu.toolbox.platform.showFailure(AppStrings.current.settingsExportFailed)
                        } else {
                            // 内存里先握一份完整档案：用户选完目录就把同一份数据写成 zip + 目录副本
                            pendingExportArchive = archive
                            exportLauncher.launch("xjtu-toolbox-archive.zip")
                        }
                    }
                },
            )
            ArrowPreference(
                title = AppStrings.current.settingsImportArchiveTitle,
                summary = AppStrings.current.settingsImportArchiveDesc,
                startAction = { SettingsIcon(Icons.Default.Download, SettingsColors.Blue) },
                onClick = { importLauncher.launch(arrayOf("*/*")) },
            )
        },
        cloudBackup = {
            com.xjtu.toolbox.archive.remote.WebDavBackupPreference(remoteHost, scope)
        },
        privacy = {
            if (com.xjtu.toolbox.telemetry.TelemetryRecorder.isAvailable) {
                SwitchPreference(
                    title = AppStrings.current.settingsTelemetryTitle,
                    summary = if (telemetryEnabled) AppStrings.current.settingsTelemetryOnDesc else AppStrings.current.settingsTelemetryOffDesc,
                    checked = telemetryEnabled,
                    startAction = { SettingsIcon(Icons.Default.CloudSync, SettingsColors.Blue) },
                    onCheckedChange = {
                        telemetryEnabled = it
                        com.xjtu.toolbox.telemetry.TelemetryRecorder.setEnabled(it)
                    }
                )
            }
            SwitchPreference(
                title = AppStrings.current.settingsCrashReportTitle,
                summary = AppStrings.current.settingsCrashReportDesc,
                checked = crashReportEnabled,
                startAction = { SettingsIcon(Icons.Default.BugReport, SettingsColors.Pink) },
                onCheckedChange = {
                    crashReportEnabled = it
                    com.xjtu.toolbox.error.CrashReporter.setEnabled(context, it)
                }
            )
            SwitchPreference(
                title = AppStrings.current.settingsWidgetSensitiveTitle,
                summary = AppStrings.current.settingsWidgetSensitiveDesc,
                checked = widgetExamPlace,
                startAction = { SettingsIcon(Icons.Default.EventSeat, SettingsColors.Teal) },
                onCheckedChange = {
                    widgetExamPlace = it
                    com.xjtu.toolbox.widget.ScheduleWidgetUpdater.setShowExamPlace(context, it)
                }
            )
        },
    )

    val importFile = pendingImportFile
    if (importFile != null) {
        LaunchedEffect(importFile, allowCredentials) {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    AppArchiveUx.planImport(context, importFile, ArchiveImportMode.MERGE, allowCredentials = allowCredentials)
                }.getOrNull()
            }
            when (outcome) {
                is AppArchivePlanOutcome.Planned -> mergeImportPlan = outcome
                is AppArchivePlanOutcome.AlreadyImported -> pendingImportNote = AppStrings.current.settingsImportAlready
                is AppArchivePlanOutcome.Failed -> pendingImportNote = AppStrings.current.settingsImportFailedReason(outcome.reason)
                null -> pendingImportNote = AppStrings.current.settingsImportUnreadable
            }
        }
        // 关掉弹窗（取消或导完）：预览副本删掉，什么都不留
        val closeImport: () -> Unit = {
            pendingImportFile = null
            mergeImportPlan = null
            mirrorImportPlan = null
            pendingImportNote = null
            scope.launch(Dispatchers.IO) { AppArchiveUx.discardPreview(context) }
        }
        ArchiveImportDialog(
            mergeDiff = mergeImportPlan?.plan?.diff,
            mirrorDiff = mirrorImportPlan?.plan?.diff,
            note = pendingImportNote,
            busy = importBusy,
            onNeedMirror = {
                if (mirrorImportPlan == null) scope.launch {
                    mirrorImportPlan = withContext(Dispatchers.IO) {
                        runCatching {
                            AppArchiveUx.planImport(context, importFile, ArchiveImportMode.MIRROR, allowCredentials = allowCredentials)
                        }.getOrNull()
                    } as? AppArchivePlanOutcome.Planned
                }
            },
            onImport = { mode ->
                val planned = if (mode == ArchiveImportMode.MIRROR) mirrorImportPlan else mergeImportPlan
                if (planned != null) {
                    importBusy = true
                    scope.launch {
                        val outcome = withContext(Dispatchers.IO) { runCatching { AppArchiveUx.finishImport(context, planned) }.getOrNull() }
                        importBusy = false
                        closeImport()
                        com.xjtu.toolbox.platform.showBriefMessage(
                            when (outcome) {
                                is ArchiveImportOutcome.Imported -> ArchiveImportPrompt.resultMessage(outcome.result)
                                is ArchiveImportOutcome.AlreadyImported -> AppStrings.current.settingsImportResultAlready
                                is ArchiveImportOutcome.Failed -> AppStrings.current.settingsImportResultFailed(outcome.reason)
                                null -> AppStrings.current.settingsImportResultNone
                            },
                        )
                    }
                }
            },
            onCancel = closeImport,
        )
    }

    if (showClearCacheDialog) {
        RoundDialog(
            show = showClearCacheDialog,
            title = AppStrings.current.settingsClearCache,
            summary = AppStrings.current.settingsClearCacheConfirm(cacheSizeText),
            onDismissRequest = { showClearCacheDialog = false }
        ) {
            DialogButtons(
                AppStrings.current.settingsClearCacheBtn,
                {
                    showClearCacheDialog = false
                    scope.launch(Dispatchers.IO) {
                        val cleared = runCatching { clearableCacheFiles(context).forEach { it.deleteRecursively() } }.isSuccess
                        // 重新计算实际缓存大小，刷新 UI
                        val newSize = runCatching { clearableCacheBytes(context) }.map(::formatByteSize).getOrDefault("0 B")
                        com.xjtu.toolbox.widget.ScheduleWidgetUpdater.requestUpdate(context)
                        com.xjtu.toolbox.notification.DynamicScheduleScheduler.requestRefresh(context)
                        withContext(Dispatchers.Main) {
                            cacheSizeText = newSize
                            if (cleared) com.xjtu.toolbox.platform.showBriefMessage(AppStrings.current.settingsCacheCleared) else com.xjtu.toolbox.platform.showFailure(AppStrings.current.settingsCacheClearFailed)
                        }
                    }
                },
                cancel = CommonStrings.current.cancel,
                onCancel = { showClearCacheDialog = false },
            )
        }
    }
}

@Composable
private fun UpdateSection(context: Context, scope: CoroutineScope, credentialStore: CredentialStore) {
    var updateChannel by remember { mutableStateOf(credentialStore.updateChannel) }
    var updateTrack by remember { mutableStateOf(credentialStore.updateTrack) }
    var pendingTrackConfirm by remember { mutableStateOf<com.xjtu.toolbox.update.UpdateTrack?>(null) }
    var pendingUpdate by remember { mutableStateOf<AppUpdateInfo?>(null) }
    // 开发版是独立应用（#926）：Dev 应用固定开发版、只走 GitHub；主应用在正式版 / 测试版之间选，另给「安装开发版」入口
    val isDevApp = BuildConfig.IS_DEV_APP
    val prBuild = PrBuild.current
    var confirmInstallDevApp by remember { mutableStateOf(false) }
    var devAppUpdate by remember { mutableStateOf<AppUpdateInfo?>(null) }
    var fetchingDevApp by remember { mutableStateOf(false) }

    val tracks = com.xjtu.toolbox.update.UpdateTrack.selectable(isDevApp)
    SmallTitle(AppStrings.current.settingsGroupUpdates)
    SettingsCard {
        if (prBuild != null) {
            ArrowPreference(
                title = AppStrings.current.settingsUpdateSource,
                summary = AppStrings.current.settingsUpdateSourcePrDesc(PrBuild.label(prBuild.number, prBuild.sha)),
                startAction = { SettingsIcon(Icons.Default.CloudSync, SettingsColors.Blue) },
                onClick = { PrBuild.open(context, com.xjtu.toolbox.prwatch.PullRequest.pageUrl(prBuild.number)) }
            )
        } else if (!isDevApp) {
            io.github.dzhz.ui.overlay.AppDropdownPreference(
                title = AppStrings.current.settingsUpdateMirror,
                items = AppUpdater.channelLabels,
                selectedIndex = AppUpdater.channelKeys.indexOf(updateChannel).coerceAtLeast(0),
                startAction = { SettingsIcon(Icons.Default.Star, SettingsColors.Green) },
                onSelectedIndexChange = { idx ->
                    val v = AppUpdater.channelKeys[idx]
                    updateChannel = v
                    credentialStore.updateChannel = v
                }
            )
            io.github.dzhz.ui.overlay.AppDropdownPreference(
                title = AppStrings.current.settingsUpdateTrack,
                summary = updateTrack.description,
                items = tracks.map { it.label },
                selectedIndex = tracks.indexOf(updateTrack).coerceAtLeast(0),
                startAction = { SettingsIcon(Icons.Default.CloudSync, SettingsColors.Blue) },
                onSelectedIndexChange = { idx ->
                    val target = tracks[idx]
                    if (target == updateTrack) return@AppDropdownPreference
                    // 往更激进的轨道切（stable → beta）先确认一次，切回更稳定轨道直接生效
                    if (target.ordinal > updateTrack.ordinal) {
                        pendingTrackConfirm = target
                    } else {
                        updateTrack = target
                        credentialStore.updateTrack = target
                    }
                }
            )
            // 每次回到前台都重新看一眼：从安装器装完 Dev 应用回来，入口就变成「打开」
            var devAppState by remember { mutableStateOf(AppUpdater.devAppState(context)) }
            androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
                devAppState = AppUpdater.devAppState(context)
                onPauseOrDispose { }
            }
            val official = devAppState == AppUpdater.DevAppState.OFFICIAL
            ArrowPreference(
                title = if (official) AppStrings.current.settingsDevAppOpen else AppStrings.current.settingsDevAppInstall,
                summary = when {
                    fetchingDevApp -> AppStrings.current.settingsDevAppFetching
                    official -> AppStrings.current.settingsDevAppInstalled
                    devAppState == AppUpdater.DevAppState.FOREIGN -> AppStrings.current.settingsDevAppForeign
                    else -> AppStrings.current.settingsDevAppCoexist
                },
                startAction = { SettingsIcon(Icons.Default.Download, SettingsColors.Blue) },
                onClick = {
                    if (fetchingDevApp) return@ArrowPreference
                    when (AppUpdater.devAppState(context).also { devAppState = it }) {
                        AppUpdater.DevAppState.OFFICIAL -> if (!AppUpdater.openDevApp(context)) confirmInstallDevApp = true
                        // 签名不同的包挡着，装官方包会被系统拒绝；也不替它打开，免得把它当成官方开发版去登录
                        AppUpdater.DevAppState.FOREIGN -> com.xjtu.toolbox.platform.showBriefMessage(
                            AppStrings.current.settingsDevAppUninstallFirst(AppUpdater.DEV_APP_PACKAGE),
                        )
                        AppUpdater.DevAppState.NOT_INSTALLED -> confirmInstallDevApp = true
                    }
                }
            )
        } else {
            ArrowPreference(
                title = AppStrings.current.settingsUpdateTrack,
                summary = AppStrings.current.settingsDevTrackOnly,
                startAction = { SettingsIcon(Icons.Default.CloudSync, SettingsColors.Blue) },
                onClick = {
                    com.xjtu.toolbox.platform.showBriefMessage(AppStrings.current.settingsDevTrackFixedToast)
                }
            )
        }
        var prefetch by remember { mutableStateOf(credentialStore.prefetchUpdateOnWifi) }
        SwitchPreference(
            title = AppStrings.current.settingsWifiPrefetchTitle,
            summary = AppStrings.current.settingsWifiPrefetchDesc,
            checked = prefetch,
            startAction = { SettingsIcon(Icons.Default.Wifi, SettingsColors.Green) },
            onCheckedChange = {
                prefetch = it
                credentialStore.prefetchUpdateOnWifi = it
            }
        )
        var checkingUpdate by remember { mutableStateOf(false) }
        // 提前下的不算：用户没点过下载，这里照常是「检查更新」
        val download = UpdateDownloads.state.collectAsState().value
            ?.takeUnless { it is UpdateDownloads.State.Running && it.quiet }
        ArrowPreference(
            title = AppStrings.current.settingsCheckUpdateNow,
            summary = when {
                checkingUpdate -> AppStrings.current.settingsCheckingUpdate
                download is UpdateDownloads.State.Running -> AppStrings.current.settingsDownloadingProgress(download.info.version, download.percent)
                download is UpdateDownloads.State.Ready -> AppStrings.current.settingsDownloadedTapInstall(download.info.version)
                download is UpdateDownloads.State.Failed -> AppStrings.current.settingsDownloadPausedTap(download.info.version)
                else -> null
            },
            startAction = { SettingsIcon(Icons.Default.Refresh, SettingsColors.Teal) },
            onClick = {
                if (checkingUpdate) return@ArrowPreference
                when (download) {
                    is UpdateDownloads.State.Running -> pendingUpdate = download.info
                    is UpdateDownloads.State.Ready, is UpdateDownloads.State.Failed -> UpdateDownloads.start(context, download.info)
                    null -> Unit
                }
                if (download != null) return@ArrowPreference
                checkingUpdate = true
                scope.launch {
                    val result = runCatching {
                        AppUpdater.check(
                            channel = updateChannel,
                            track = updateTrack,
                        )
                    }
                    checkingUpdate = false
                    result.fold(
                        onSuccess = { update ->
                            if (update != null) {
                                pendingUpdate = update
                            } else {
                                com.xjtu.toolbox.platform.showBriefMessage(
                                    if (prBuild != null) AppStrings.current.settingsPrNoNewer(prBuild.number)
                                    else AppStrings.current.settingsAlreadyLatest(BuildConfig.VERSION_NAME)
                                )
                            }
                        },
                        onFailure = {
                            com.xjtu.toolbox.platform.showFailure(com.xjtu.toolbox.error.FriendlyError.of(it, AppStrings.current.mainCheckUpdateAction))
                        }
                    )
                }
            }
        )
    }

    if (confirmInstallDevApp) {
        RoundDialog(
            show = true,
            title = AppStrings.current.settingsDevAppInstall,
            summary = AppStrings.current.settingsDevInstallDialogBody,
            onDismissRequest = { confirmInstallDevApp = false }
        ) {
            DialogButtons(
                AppStrings.current.settingsContinue,
                {
                    confirmInstallDevApp = false
                    fetchingDevApp = true
                    scope.launch {
                        val result = runCatching {
                            AppUpdater.fetchLatest(updateChannel, com.xjtu.toolbox.update.UpdateTrack.DEV)
                        }
                        fetchingDevApp = false
                        result.fold(
                            onSuccess = { devAppUpdate = it },
                            onFailure = {
                                com.xjtu.toolbox.platform.showFailure(com.xjtu.toolbox.error.FriendlyError.of(it, AppStrings.current.settingsFetchDevAction))
                            }
                        )
                    }
                },
                cancel = CommonStrings.current.cancel,
                onCancel = { confirmInstallDevApp = false },
            )
        }
    }
    devAppUpdate?.let { update ->
        AutoUpdateDialog(
            update,
            onDismiss = { devAppUpdate = null },
            title = AppStrings.current.settingsInstallDevVersion(update.version),
            dismissText = CommonStrings.current.cancel,
        )
    }

    pendingTrackConfirm?.let { target ->
        RoundDialog(
            show = true,
            title = AppStrings.current.settingsSwitchBetaTitle,
            summary = AppStrings.current.settingsSwitchBetaBody,
            onDismissRequest = { pendingTrackConfirm = null }
        ) {
            DialogButtons(
                AppStrings.current.settingsSwitchAction,
                {
                    pendingTrackConfirm = null
                    updateTrack = target
                    credentialStore.updateTrack = target
                },
                cancel = CommonStrings.current.cancel,
                onCancel = { pendingTrackConfirm = null },
            )
        }
    }
    pendingUpdate?.let { update ->
        AutoUpdateDialog(update, onDismiss = { pendingUpdate = null })
    }
}

/** 设置页分组卡片的外壳（与共享屏的私有 `SettingsCard` 一致）。 */
@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    io.github.dzhz.ui.lists.SettingsCard(content = content)
}

/** 清缓存时保留 cacheDir 下的 updates/：已经下载好、等着安装的更新包。 */
private fun clearableCacheFiles(context: Context): List<java.io.File> =
    context.cacheDir.listFiles().orEmpty().filter { it.name != "updates" }

private fun clearableCacheBytes(context: Context): Long =
    clearableCacheFiles(context).sumOf { root -> root.walkTopDown().filter { it.isFile }.sumOf { it.length() } }

/** 设置页和小岱共用的提醒开关提交，改完同步本机后台任务。 */
internal fun setAndroidReminder(context: Context, kind: ReminderKind, enabled: Boolean) {
    ReminderStore.setEnabled(kind, enabled)
    when (kind) {
        ReminderKind.LIBRARY -> if (!enabled) LibraryReminderScheduler.sync(context, null)
        ReminderKind.SCHEDULE -> {
            ScheduleWatchScheduler.apply(context)
            com.xjtu.toolbox.notification.TimedReminderAlarms.requestSync(context)
        }
        ReminderKind.LMS, ReminderKind.LMS_MESSAGE -> LmsDeadlineScheduler.apply(context)
        ReminderKind.GRADE -> GradeWatchScheduler.apply(context)
        ReminderKind.CAMPUS_CARD -> CampusCardWatchScheduler.apply(context)
        ReminderKind.SWIPE -> com.xjtu.toolbox.notification.SwipeReminders.requestSync(context)
        ReminderKind.COMMUNITY_REPLY, ReminderKind.COMMUNITY_MENTION -> CommunityWatchScheduler.apply(context)
        ReminderKind.SELF_TODO -> Unit
    }
}
