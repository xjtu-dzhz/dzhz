package com.xjtu.toolbox.mobile

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.EventSeat
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Sync
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.xjtu.toolbox.account.AccountManagerScreen
import com.xjtu.toolbox.account.DEMO_ACCOUNT_ID
import com.xjtu.toolbox.agent.AgentSettingsStandalone
import com.xjtu.toolbox.archive.ArchiveImportDialog
import com.xjtu.toolbox.archive.ArchiveImportMode
import com.xjtu.toolbox.archive.ArchiveImportPrompt
import com.xjtu.toolbox.archive.CourseArchiveExport
import com.xjtu.toolbox.archive.CourseArchiveImport
import com.xjtu.toolbox.archive.PortablePreferences
import com.xjtu.toolbox.archive.SharedArchiveImport
import com.xjtu.toolbox.archive.SharedArchiveImportOutcome
import com.xjtu.toolbox.archive.SharedArchivePlanOutcome
import com.xjtu.toolbox.archive.remote.WebDavBackupPreference
import com.xjtu.toolbox.auth.AccountType
import com.xjtu.toolbox.bulletin.MobileUpdateStatus
import com.xjtu.toolbox.data.l10n.DataStrings
import com.xjtu.toolbox.demo.accounts
import com.xjtu.toolbox.demo.rememberGuestSettingsHost
import com.xjtu.toolbox.demo.withDemoCapabilities
import com.xjtu.toolbox.demo.withDeveloperOptions
import com.xjtu.toolbox.home.BottomBarRules
import com.xjtu.toolbox.home.HomeIcons
import com.xjtu.toolbox.library.LibraryPlanCache
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.notification.ReminderState
import com.xjtu.toolbox.officialservices.OFFICIAL_SERVICE_ICON_CACHE_DIR
import com.xjtu.toolbox.officialservices.visitOfficialServicesCache
import com.xjtu.toolbox.platform.ProcessSnapshotStore
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.platform.readBundledText
import com.xjtu.toolbox.platform.showBriefMessage
import com.xjtu.toolbox.platform.showFailure
import com.xjtu.toolbox.schedule.KeyValueCustomCourseStore
import com.xjtu.toolbox.schedule.ScheduleSource
import com.xjtu.toolbox.settings.BulletinQuietPreference
import com.xjtu.toolbox.settings.CalendarReadPermission
import com.xjtu.toolbox.settings.ChangelogEntry
import com.xjtu.toolbox.settings.ChangelogSource
import com.xjtu.toolbox.settings.DataPrivacySections
import com.xjtu.toolbox.settings.DynamicSchedulePreferenceContent
import com.xjtu.toolbox.settings.LmsReminderFilterPreference
import com.xjtu.toolbox.settings.MobileBackgroundCheckPreferences
import com.xjtu.toolbox.settings.MobileNotificationPreferences
import com.xjtu.toolbox.settings.ScheduleSourceOption
import com.xjtu.toolbox.settings.ScheduleTiming
import com.xjtu.toolbox.settings.SettingsColors
import com.xjtu.toolbox.settings.SettingsHost
import com.xjtu.toolbox.settings.SettingsIcon
import com.xjtu.toolbox.settings.SettingsRow
import com.xjtu.toolbox.settings.SettingsScreen
import com.xjtu.toolbox.settings.SettingsStore
import com.xjtu.toolbox.settings.SystemCalendarReadPreferences
import com.xjtu.toolbox.settings.mobileVersionText
import com.xjtu.toolbox.settings.visitAppCache
import com.xjtu.toolbox.util.formatByteSize
import com.xjtu.toolbox.widget.ScheduleCards
import io.github.dzhz.ui.controls.AppCheckbox
import io.github.dzhz.ui.controls.IconTile
import io.github.dzhz.ui.controls.Text
import io.github.dzhz.ui.lists.ArrowPreference
import io.github.dzhz.ui.lists.ListRow
import io.github.dzhz.ui.lists.SettingsCard
import io.github.dzhz.ui.lists.SmallTitle
import io.github.dzhz.ui.lists.SwitchPreference
import io.github.dzhz.ui.overlay.DialogButtons
import io.github.dzhz.ui.overlay.RoundDialog
import io.github.dzhz.ui.overlay.RoundSheet
import io.github.dzhz.ui.theme.DzhzTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val LAUNCHER_SHORTCUT_LIMIT = 4

@Composable
internal fun KtorSettingsPage(context: KtorPageContext) {
    val workspace = context.workspace
    if (workspace.isGuest) {
        val platform = workspace.platform
        val host = rememberGuestSettingsHost(
            versionText = mobileVersionText(platform.appVersion, platform.appVersionCode, preview = platform.appPreview),
            onAppearanceChanged = workspace.refreshAppearance,
            dataPrivacySection = remember(platform) { { KtorDataPrivacySection(null, workspace.refreshAppearance, platform) } },
        ).withDeveloperOptions(workspace.options)
        SettingsScreen(store = ktorSettings, host = host, onBack = context.back)
        return
    }
    val changelog = produceState(emptyList<ChangelogEntry>()) { value = loadKtorChangelog() }
    val host = remember(context) {
        KtorSettingsHost(context, changelog)
            .withDeveloperOptions(workspace.options)
            .let { if (workspace.isDemo) it.withDemoCapabilities() else it }
    }
    SettingsScreen(store = ktorSettings, host = host, onBack = context.back)
}

@Composable
internal fun KtorAccountsPage(context: KtorPageContext) {
    val workspace = context.workspace
    val accounts = workspace.accounts
    val state by accounts.state.collectAsState()
    AccountManagerScreen(
        accountManager = remember(accounts, workspace.options) { workspace.options.accounts(accounts) },
        activeAccountId = if (workspace.isDemo) DEMO_ACCOUNT_ID else workspace.accountId.ifEmpty { null },
        accountPhoto = if (workspace.isDemo || workspace.isGuest) null else remember(workspace) {
            com.xjtu.toolbox.account.AccountPhotoSource { id ->
                produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, id, workspace) {
                    value = runCatching { workspace.platform.profile.cachedAccountAvatar(id, workspace::isCurrent) }.getOrNull()
                }.value
            }
        },
        accountsRevision = state to workspace.options.added,
        onOpenSettings = { context.open(AppRoute.Settings) },
        onBack = context.back,
    )
}

private suspend fun loadKtorChangelog(): List<ChangelogEntry> = withContext(Dispatchers.IO) {
    try {
        ChangelogSource.parse(readBundledText("changelog.json"))
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        emptyList()
    }
}

private class KtorSettingsHost(
    private val context: KtorPageContext,
    private val changelogState: State<List<ChangelogEntry>>,
) : SettingsHost {
    private val workspace get() = context.workspace
    private val platform get() = workspace.platform
    override val accountType: AccountType get() = workspace.accountType
    override val versionText: String = mobileVersionText(platform.appVersion, platform.appVersionCode, preview = platform.appPreview)
    override val honoredRows: Set<SettingsRow> = SettingsRow.entries.toSet()
    override val changelog: List<ChangelogEntry> get() = changelogState.value
    override val scheduleSourceOptions: List<ScheduleSourceOption> =
        ScheduleSource.entries.map { ScheduleSourceOption(it.key, it.label) }
    override val bottomBarRules: BottomBarRules = KTOR_BAR_RULES
    override val serviceIcon: (AppRoute) -> ImageVector = HomeIcons::of

    override val noticeSection: (@Composable () -> Unit)? = { KtorNoticeSection(workspace) }
    override val launcherShortcutPreference: (@Composable () -> Unit)? = { KtorLauncherShortcutPreference(workspace) }
    override val dataPrivacySection: (@Composable () -> Unit)? = {
        KtorDataPrivacySection(workspace, workspace.refreshAppearance)
    }
    override val agentPage: (@Composable (onBack: () -> Unit) -> Unit)? = { back -> KtorAgentSettings(workspace, back) }
    override val pluginsPage: (@Composable (onBack: () -> Unit) -> Unit)? = if (workspace.isDemo) null else ({ onBack ->
        val pluginContext = remember(context, onBack) {
            KtorPageContext(context.workspace, onBack, context.open, context.navigator, context.tabs, context.tabId)
        }
        KtorPluginsPage(pluginContext)
    })
    override val projectStoryPage: @Composable () -> Unit = {
        val installed by produceState<kotlinx.datetime.LocalDate?>(null, platform) {
            value = runCatching { platform.report.loadInstallDate() }.getOrNull()
        }
        com.xjtu.toolbox.termreport.ProjectStoryBody(installed, onOpenUrl)
    }

    override val updateSection: (@Composable () -> Unit)? = { KtorUpdateSection(workspace) }

    override val onNetworkModeChanged: (() -> Unit)? = {
        workspace.scope.launch {
            runCatching {
                workspace.accounts.onNetworkChanged(workspace.epoch, platform::isOnline)
            }.onFailure { error ->
                if (error is CancellationException) throw error
                showFailure(platform.errorMessage(error, DataStrings.current.ktorSettingsNetworkModeFailed))
            }
        }
    }

    override fun onAppearanceChanged() = workspace.refreshAppearance()
    override val onOpenUrl: (String) -> Unit = { url -> workspace.scope.launch { platform.openExternalBrowser(url) } }
    override val sponsorSource: String = "${platform.appVersion}_${platform.platformTag}"
}

@Composable
private fun KtorLauncherShortcutPreference(workspace: KtorWorkspace) {
    val shortcuts = workspace.platform.shortcuts
    val scope = rememberCoroutineScope()
    val s = DataStrings.current
    val candidates = remember(shortcuts) { shortcuts.candidates() }
    var selected by remember(shortcuts, candidates) { mutableStateOf(shortcuts.selectedIds(candidates)) }
    var supported by remember(shortcuts) { mutableStateOf<Boolean?>(null) }
    var show by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var formManagerSupported by remember(workspace.platform) { mutableStateOf(false) }

    LaunchedEffect(shortcuts) {
        supported = runCatching { shortcuts.isSupported() }.getOrDefault(false)
    }
    LaunchedEffect(workspace.platform) {
        formManagerSupported = runCatching { workspace.platform.supportsFormManager() }.getOrDefault(false)
    }

    ArrowPreference(
        title = s.ktorSettingsShortcutsTitle,
        summary = if (supported == false) s.ktorSettingsShortcutsUnsupported
        else s.ktorSettingsShortcutsSummary(LAUNCHER_SHORTCUT_LIMIT),
        startAction = { SettingsIcon(Icons.Default.Apps, SettingsColors.Blue) },
        enabled = supported != false,
        onClick = { show = true },
    )
    if (formManagerSupported) {
        ArrowPreference(
            title = s.ktorSettingsAddCardTitle,
            summary = s.ktorSettingsAddCardSummary,
            startAction = { SettingsIcon(Icons.Default.Apps, SettingsColors.Green) },
            onClick = {
                scope.launch {
                    if (!runCatching { workspace.platform.openFormManager() }.getOrDefault(false)) {
                        showBriefMessage(s.ktorSettingsAddCardFailed)
                    }
                }
            },
        )
    }

    RoundSheet(
        show = show,
        title = s.ktorSettingsShortcutsTitle,
        summary = s.ktorSettingsShortcutsSheetSummary(selected.size, LAUNCHER_SHORTCUT_LIMIT),
        onDismissRequest = { show = false },
    ) {
        LazyColumn(Modifier.fillMaxWidth()) {
            items(candidates, key = { it.route.id }) { service ->
                val id = service.route.id
                val checked = id in selected
                val canToggle = !saving && (checked || selected.size < LAUNCHER_SHORTCUT_LIMIT)
                ListRow(
                    title = service.title,
                    leading = { IconTile(HomeIcons.of(service.route), DzhzTheme.colors.accent, size = 36.dp) },
                    trailing = { AppCheckbox(checked, null, enabled = canToggle) },
                    onClick = {
                        if (!canToggle) return@ListRow
                        val next = if (checked) selected - id else selected + id
                        val saved = shortcuts.saveIds(next, candidates)
                        selected = saved
                        saving = true
                        scope.launch {
                            try {
                                val result = runCatching { shortcuts.sync(shortcuts.toCsv(saved)) }.getOrDefault("failed")
                                if (result != "ok") showBriefMessage(s.ktorSettingsShortcutsSyncFailed)
                            } finally {
                                saving = false
                            }
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun KtorUpdateSection(workspace: KtorWorkspace) {
    val platform = workspace.platform
    val scope = rememberCoroutineScope()
    val s = DataStrings.current
    val updates = workspace.bulletins.updates
    val status by updates.status.collectAsState()
    var checking by remember { mutableStateOf(false) }

    SmallTitle(s.ktorSettingsSectionUpdates)
    SettingsCard {
        if (platform.marketChannelEnabled) {
            val summary = when (val current = status) {
                MobileUpdateStatus.Unavailable -> s.ktorSettingsCurrentVersion(platform.appVersion)
                MobileUpdateStatus.Unchecked -> s.ktorSettingsUpdateUnchecked(platform.appVersion)
                MobileUpdateStatus.Current -> s.ktorSettingsUpdateCurrent(platform.appVersion)
                MobileUpdateStatus.Failed -> s.ktorSettingsUpdateFailed
                is MobileUpdateStatus.Available -> {
                    val base = s.ktorSettingsUpdateAvailable(current.release.version)
                    if (current.forced) "$base\n${s.ktorSettingsUpdateForcedNote}" else base
                }
            }
            ArrowPreference(
                title = s.ktorSettingsUpdateCheck,
                summary = if (checking) s.ktorSettingsUpdateChecking else summary,
                startAction = { SettingsIcon(Icons.Default.Sync, SettingsColors.Green) },
                enabled = !checking,
                onClick = {
                    val current = status
                    if (current is MobileUpdateStatus.Available) {
                        scope.launch {
                            if (!updates.open()) showFailure(s.ktorSettingsUpdateOpenFailed)
                        }
                    } else {
                        checking = true
                        scope.launch {
                            try {
                                updates.check(onlyIfUnchecked = false)
                                workspace.bulletins.launch.refreshHero()
                            } finally {
                                checking = false
                            }
                        }
                    }
                },
            )
        }
        ArrowPreference(
            title = s.ktorSettingsReleaseNotes,
            summary = s.ktorSettingsCurrentVersion(platform.appVersion),
            startAction = { SettingsIcon(Icons.Default.OpenInNew, SettingsColors.Blue) },
            onClick = { workspace.scope.launch { platform.openExternalBrowser(KTOR_RELEASES_URL) } },
        )
    }
}

@Composable
internal fun KtorNoticeSection(workspace: KtorWorkspace) {
    val scope = rememberCoroutineScope()
    val platform = workspace.platform
    val notifications = workspace.scheduleNotifications
    val noticeDelivery = workspace.noticeDelivery
    val s = DataStrings.current
    val enabledKinds by noticeDelivery.campus.switches.collectAsState()
    val subscriptions by noticeDelivery.subscriptions.collectAsState()
    val bulletinQuiet by platform.notifications.bulletinQuietChanges.collectAsState()
    val reminders = remember { ReminderState() }

    LaunchedEffect(noticeDelivery) {
        noticeDelivery.campus.reconcile()
    }
    LaunchedEffect(noticeDelivery) {
        noticeDelivery.observeCommunity()
    }
    LaunchedEffect(notifications, notifications.settingsRevision) {
        notifications.refreshAccess()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        scope.launch { notifications.refreshAccess() }
    }

    MobileNotificationPreferences(
        state = noticeDelivery.watchState,
        configured = { runCatching { workspace.agent.loadConfig().isConfigured }.getOrDefault(false) },
        onApply = { enabled -> noticeDelivery.apply(enabled) },
        permissionLauncher = { onResult ->
            { scope.launch { noticeDelivery.requestPermission(onResult) } }
        },
        dynamicSchedule = {
            val available = notifications.access != "unsupported"
            DynamicSchedulePreferenceContent(
                controls = notifications.controls,
                canPost = notifications.access == "enabled",
                requestPermission = { finish ->
                    scope.launch { finish(notifications.requestPermission()) }
                },
                openNotificationSettings = {
                    scope.launch { notifications.openSettings() }
                },
                timing = ScheduleTiming.PROXY,
                available = available,
                bulletinQuiet = BulletinQuietPreference(
                    checked = bulletinQuiet,
                    available = available,
                    onCheckedChange = { platform.notifications.setBulletinQuietEnabled(it) },
                    openSceneSettings = {
                        scope.launch { notifications.openSceneSettings() }
                    },
                ),
            )
            Text(
                s.ktorSettingsProxyReminderNote,
                style = DzhzTheme.type.small,
                color = DzhzTheme.colors.muted,
                modifier = Modifier.padding(horizontal = 32.dp, vertical = 6.dp),
            )
        },
        calendar = {
            if (!workspace.isDemo) {
                SystemCalendarReadPreferences(host = platform.calendar.readHost)
            }
        },
        subscribed = { kind -> kind in subscriptions },
        subscribe = { kind, enabled -> noticeDelivery.subscribe(kind, enabled) },
        labelsUseIdentity = false,
        backgroundChecks = { permissionLauncher ->
            MobileBackgroundCheckPreferences(
                checked = { kind -> enabledKinds?.contains(kind) == true },
                onCheckedChange = { kind, enabled ->
                    scope.launch { noticeDelivery.campus.reconcile(kind, enabled) }
                },
                permissionLauncher = permissionLauncher,
                ready = enabledKinds != null,
                restoresPermissionResult = false,
                afterLmsDue = {
                    LmsReminderFilterPreference(read = { reminders.filterCompletedLms }) {
                        reminders.filterCompletedLms = it
                    }
                },
            )
        },
    )
}

@Composable
internal fun KtorDataPrivacySection(
    workspace: KtorWorkspace?,
    onAppearanceChanged: () -> Unit,
    guestPlatform: KtorMobilePlatform? = null,
) {
    val scope = rememberCoroutineScope()
    val platform = workspace?.platform ?: guestPlatform
    val archive = platform?.archive
    val s = DataStrings.current

    var cacheSizeText by remember(workspace) { mutableStateOf(s.ktorSettingsCacheCalculating) }
    var showClearCacheDialog by remember { mutableStateOf(false) }
    var widgetExamPlace by remember { mutableStateOf(ScheduleCards.showExamPlace()) }

    val calendarHost = if (workspace != null && !workspace.isDemo) platform?.calendar?.readHost else null
    var calendarEnabled by remember(calendarHost) { mutableStateOf(calendarHost?.preferences?.enabled == true) }
    var calendarGranted by remember(calendarHost) { mutableStateOf(false) }

    var pendingEntries by remember { mutableStateOf<Map<String, String>?>(null) }
    var mergePlan by remember { mutableStateOf<SharedArchivePlanOutcome.Planned?>(null) }
    var mirrorPlan by remember { mutableStateOf<SharedArchivePlanOutcome.Planned?>(null) }
    var importNote by remember { mutableStateOf<String?>(null) }
    var importBusy by remember { mutableStateOf(false) }

    var pendingCourseImport by remember { mutableStateOf<CourseArchiveImport?>(null) }
    var courseImportBusy by remember { mutableStateOf(false) }

    suspend fun refreshCacheSize(): Long? {
        if (workspace == null || platform == null) return null
        return withContext(Dispatchers.IO) {
            runCatching { visitKtorClearableCache(workspace, clear = false) }.getOrNull()
        }
    }

    LaunchedEffect(workspace) {
        if (workspace == null) {
            cacheSizeText = s.ktorSettingsCacheUnavailable
            return@LaunchedEffect
        }
        cacheSizeText = refreshCacheSize()?.let(::formatByteSize) ?: s.ktorSettingsCacheUnavailable
    }

    LaunchedEffect(calendarHost) {
        if (calendarHost == null) return@LaunchedEffect
        calendarEnabled = calendarHost.preferences.enabled
        calendarGranted = runCatching { calendarHost.hasReadPermission() }.getOrDefault(false)
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (calendarHost != null) {
            scope.launch {
                calendarEnabled = calendarHost.preferences.enabled
                calendarGranted = runCatching { calendarHost.hasReadPermission() }.getOrDefault(false)
            }
        }
    }

    fun closeArchiveImport() {
        pendingEntries = null
        mergePlan = null
        mirrorPlan = null
        importNote = null
        importBusy = false
    }

    val customCourseStore = remember(workspace) {
        if (workspace != null && !workspace.isDemo) {
            workspace.privateStorage.customCourses as? KeyValueCustomCourseStore
        } else null
    }

    DataPrivacySections(
        localData = {
            if (workspace != null && platform != null) {
                ArrowPreference(
                    title = s.ktorSettingsCacheTitle,
                    summary = cacheSizeText,
                    startAction = { SettingsIcon(Icons.Default.DeleteOutline, SettingsColors.BlueGray) },
                    onClick = { showClearCacheDialog = true },
                )
            }
            ArrowPreference(
                title = s.ktorSettingsExportArchive,
                summary = if (archive != null) s.ktorSettingsExportArchiveSummary else s.ktorSettingsExportArchiveGuest,
                startAction = { SettingsIcon(Icons.Default.CloudUpload, SettingsColors.Teal) },
                onClick = {
                    val activePlatform = platform ?: return@ArrowPreference
                    scope.launch {
                        val zip = archive?.buildSettingsArchiveZip()
                        if (zip == null) {
                            showFailure(s.ktorSettingsExportArchiveEmpty)
                            return@launch
                        }
                        val ok = activePlatform.saveZip("dzhz-settings.zip", zip, workspace?.let { it::isCurrent } ?: { true })
                        if (ok) showBriefMessage(s.ktorSettingsExportArchiveDone)
                        onAppearanceChanged()
                    }
                },
            )
            if (workspace != null && archive != null) {
                ArrowPreference(
                    title = s.ktorSettingsImportArchive,
                    summary = s.ktorSettingsImportArchiveSummary,
                    startAction = { SettingsIcon(Icons.Default.Download, SettingsColors.Blue) },
                    onClick = {
                        scope.launch {
                            val entries = withContext(Dispatchers.IO) {
                                runCatching { archive.pickArchiveEntries() }.getOrNull()
                            } ?: return@launch
                            mergePlan = null
                            mirrorPlan = null
                            importNote = null
                            pendingEntries = entries
                        }
                    },
                )
            }
        },
        individual = if (workspace == null || platform == null) null else ({
            ArrowPreference(
                title = s.ktorSettingsExportPortable,
                summary = s.ktorSettingsExportPortableSummary,
                startAction = { SettingsIcon(Icons.Default.Palette, SettingsColors.Purple) },
                onClick = {
                    scope.launch {
                        val zip = withContext(Dispatchers.IO) {
                            runCatching {
                                val appearance = keyValueStore(SettingsStore.APP_SETTINGS_FILE) as? ProcessSnapshotStore
                                PortablePreferences.export(
                                    platform = "harmony",
                                    version = platform.appVersion,
                                    appearance = appearance,
                                    store = { name ->
                                        keyValueStore(name) as? ProcessSnapshotStore
                                            ?: error("Store is not a ProcessSnapshotStore: $name")
                                    },
                                )
                            }.getOrNull()
                        }
                        if (zip == null) {
                            showFailure(s.ktorSettingsExportPortableEmpty)
                            return@launch
                        }
                        if (platform.saveZip("dzhz-preferences.zip", zip, workspace::isCurrent)) {
                            showBriefMessage(s.ktorSettingsExportPortableDone)
                        }
                    }
                },
            )
            if (customCourseStore != null) {
                ArrowPreference(
                    title = s.ktorSettingsExportCourses,
                    summary = s.ktorSettingsExportCoursesSummary,
                    startAction = { SettingsIcon(Icons.Default.CalendarMonth, SettingsColors.Teal) },
                    onClick = {
                        scope.launch {
                            val zip = withContext(Dispatchers.IO) {
                                runCatching {
                                    CourseArchiveExport.prepare(
                                        account = workspace.accountId,
                                        type = workspace.accountType.name,
                                        platform = "harmony",
                                        version = platform.appVersion,
                                        store = customCourseStore,
                                        current = workspace::isCurrent,
                                    )
                                }.getOrNull()
                            }
                            if (zip == null) {
                                showFailure(s.ktorSettingsExportCoursesEmpty)
                                return@launch
                            }
                            if (platform.saveZip("dzhz-custom-courses.zip", zip, workspace::isCurrent)) {
                                showBriefMessage(s.ktorSettingsExportCoursesDone)
                            }
                        }
                    },
                )
                ArrowPreference(
                    title = s.ktorSettingsImportCourses,
                    summary = s.ktorSettingsImportCoursesSummary,
                    startAction = { SettingsIcon(Icons.Default.Download, SettingsColors.Indigo) },
                    onClick = {
                        scope.launch {
                            val entries = withContext(Dispatchers.IO) {
                                runCatching { platform.pickZipText(CourseArchiveImport.paths) }.getOrNull()
                            } ?: return@launch
                            val preview = withContext(Dispatchers.IO) {
                                runCatching {
                                    CourseArchiveImport.preview(entries, workspace.accountId, customCourseStore)
                                }.getOrNull()
                            }
                            if (preview == null) {
                                showFailure(s.ktorSettingsImportCoursesEmpty)
                            } else {
                                pendingCourseImport = preview
                            }
                        }
                    },
                )
            }
        }),
        cloudBackup = if (workspace == null || workspace.isDemo) null else ({
            val remoteHost = remember(workspace) {
                workspace.platform.archive.createRemoteBackupHost(
                    allowCredentials = false,
                    onScheduleChanged = {
                        workspace.scope.launch {
                            workspace.platform.notifications.syncWebDavDeferredSchedule(workspace.accountId, workspace::isCurrent)
                        }
                    },
                )
            }
            WebDavBackupPreference(remoteHost, scope) {
                onAppearanceChanged()
            }
        }),
        privacy = {
            if (calendarHost != null) {
                SwitchPreference(
                    title = s.ktorSettingsSyscalReadTitle,
                    summary = s.ktorSettingsSyscalReadSummary,
                    checked = calendarEnabled && calendarGranted,
                    startAction = { SettingsIcon(Icons.Default.Event, SettingsColors.Teal) },
                    onCheckedChange = { enabled ->
                        if (!enabled) {
                            calendarHost.preferences.enabled = false
                            calendarEnabled = false
                        } else if (calendarGranted) {
                            calendarHost.preferences.enabled = true
                            calendarEnabled = true
                        } else {
                            scope.launch {
                                when (calendarHost.requestRead()) {
                                    CalendarReadPermission.GRANTED -> {
                                        calendarGranted = true
                                        calendarHost.preferences.enabled = true
                                        calendarEnabled = true
                                    }
                                    CalendarReadPermission.OPEN_SETTINGS -> {
                                        showBriefMessage(s.ktorSettingsSyscalReadSettings)
                                        calendarHost.openAppSettings()
                                    }
                                    CalendarReadPermission.DENIED -> {
                                        showBriefMessage(s.ktorSettingsSyscalReadDenied)
                                    }
                                }
                            }
                        }
                    },
                )
            }
            SwitchPreference(
                title = s.ktorSettingsWidgetExamTitle,
                summary = s.ktorSettingsWidgetExamSummary,
                checked = widgetExamPlace,
                startAction = { SettingsIcon(Icons.Default.EventSeat, SettingsColors.Orange) },
                onCheckedChange = { enabled ->
                    widgetExamPlace = enabled
                    ScheduleCards.setShowExamPlace(enabled)
                    KtorCampusLiveActivity.notifyChanged()
                    platform?.refreshWidgets("schedule")
                },
            )
            KtorDiagnosticsSection(
                telemetryEndpoint = platform?.telemetryEndpoint,
                telemetryDebug = false,
                telemetryPreview = platform?.appPreview == true,
                onTelemetryOptInChanged = { enabled ->
                    val activePlatform = platform ?: return@KtorDiagnosticsSection
                    scope.launch {
                        runCatching { KtorTelemetryReporter.onOptInChanged(activePlatform, enabled) }
                    }
                },
            )
        },
    )

    if (showClearCacheDialog && workspace != null) {
        RoundDialog(
            show = true,
            onDismissRequest = { showClearCacheDialog = false },
            title = s.ktorSettingsCacheTitle,
            summary = s.ktorSettingsCacheDialogSummary,
        ) {
            DialogButtons(
                confirm = s.ktorConfirm,
                onConfirm = {
                    showClearCacheDialog = false
                    scope.launch {
                        val cleared = withContext(Dispatchers.IO) {
                            runCatching { visitKtorClearableCache(workspace, clear = true) }.getOrNull()
                        }
                        if (cleared != null) {
                            showBriefMessage(s.ktorSettingsCacheCleared(formatByteSize(cleared)))
                        } else {
                            showFailure(s.ktorSettingsCacheClearFailed)
                        }
                        cacheSizeText = refreshCacheSize()?.let(::formatByteSize) ?: s.ktorSettingsCacheUnavailable
                    }
                },
                cancel = s.ktorCancel,
                onCancel = { showClearCacheDialog = false },
                danger = true,
            )
        }
    }

    val entries = pendingEntries
    if (entries != null && workspace != null && archive != null) {
        LaunchedEffect(entries) {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    SharedArchiveImport.plan(
                        entries = entries,
                        mode = ArchiveImportMode.MERGE,
                        ledger = archive.importLedger(),
                        skipCredentialStores = true,
                        skipLocalPdfShelfRows = true,
                        targetOf = { manifest -> archive.importTarget(manifest, workspace::isCurrent) },
                    )
                }.getOrNull()
            }
            when (outcome) {
                is SharedArchivePlanOutcome.Planned -> mergePlan = outcome
                is SharedArchivePlanOutcome.AlreadyImported -> importNote = s.ktorSettingsImportAlready
                is SharedArchivePlanOutcome.Failed -> importNote = s.ktorSettingsImportFailed(outcome.reason)
                null -> importNote = s.ktorSettingsImportUnreadable
            }
        }
        ArchiveImportDialog(
            mergeDiff = mergePlan?.plan?.diff,
            mirrorDiff = mirrorPlan?.plan?.diff,
            note = importNote,
            busy = importBusy,
            onNeedMirror = {
                if (mirrorPlan == null) {
                    scope.launch {
                        val outcome = withContext(Dispatchers.IO) {
                            runCatching {
                                SharedArchiveImport.plan(
                                    entries = entries,
                                    mode = ArchiveImportMode.MIRROR,
                                    ledger = archive.importLedger(),
                                    skipCredentialStores = true,
                                    skipLocalPdfShelfRows = true,
                                    targetOf = { manifest -> archive.importTarget(manifest, workspace::isCurrent) },
                                )
                            }.getOrNull()
                        }
                        when (outcome) {
                            is SharedArchivePlanOutcome.Planned -> mirrorPlan = outcome
                            is SharedArchivePlanOutcome.AlreadyImported -> importNote = s.ktorSettingsImportAlready
                            is SharedArchivePlanOutcome.Failed -> importNote = s.ktorSettingsImportFailed(outcome.reason)
                            null -> importNote = s.ktorSettingsImportUnreadable
                        }
                    }
                }
            },
            onImport = { mode ->
                val chosen = if (mode == ArchiveImportMode.MIRROR) mirrorPlan else mergePlan
                if (chosen == null || importBusy) return@ArchiveImportDialog
                importBusy = true
                scope.launch {
                    val outcome = withContext(Dispatchers.IO) {
                        SharedArchiveImport.apply(chosen, workspace::isCurrent)
                    }
                    when (outcome) {
                        is SharedArchiveImportOutcome.Imported -> {
                            showBriefMessage(ArchiveImportPrompt.resultMessage(outcome.result))
                            KtorSignals.scheduleChanged()
                            workspace.platform.refreshWidgets("schedule")
                            onAppearanceChanged()
                            closeArchiveImport()
                        }
                        is SharedArchiveImportOutcome.AlreadyImported -> {
                            importNote = s.ktorSettingsImportAlready
                            importBusy = false
                        }
                        is SharedArchiveImportOutcome.Failed -> {
                            importNote = s.ktorSettingsImportFailed(outcome.reason)
                            importBusy = false
                        }
                    }
                }
            },
            onCancel = ::closeArchiveImport,
        )
    }

    val coursePreview = pendingCourseImport
    if (coursePreview != null && workspace != null && customCourseStore != null) {
        val summary = coursePreview.summary
        RoundDialog(
            show = true,
            onDismissRequest = { if (!courseImportBusy) pendingCourseImport = null },
            title = s.ktorSettingsImportCoursesTitle,
            summary = summary,
        ) {
            Column(Modifier.fillMaxWidth()) {
                DialogButtons(
                    confirm = s.ktorConfirm,
                    onConfirm = {
                        if (courseImportBusy) return@DialogButtons
                        courseImportBusy = true
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                runCatching {
                                    coursePreview.applyTo(customCourseStore, workspace::isCurrent)
                                }.isSuccess
                            }
                            courseImportBusy = false
                            pendingCourseImport = null
                            if (ok) {
                                showBriefMessage(s.ktorSettingsImportCoursesDone)
                                KtorSignals.scheduleChanged()
                                workspace.platform.refreshWidgets("schedule")
                            } else {
                                showFailure(s.ktorSettingsImportCoursesFailed)
                            }
                        }
                    },
                    cancel = s.ktorCancel,
                    onCancel = { if (!courseImportBusy) pendingCourseImport = null },
                    enabled = !courseImportBusy,
                )
            }
        }
    }
}

private suspend fun visitKtorClearableCache(workspace: KtorWorkspace, clear: Boolean): Long {
    val platform = workspace.platform
    var total = 0L
    if (!workspace.isDemo) {
        total += runCatching {
            visitOfficialServicesCache(workspace.accountId, clear, platform::appCacheDirectory)
        }.getOrDefault(0L)
        total += runCatching {
            workspace.privateStorage.visitCachedEntries(clear)
        }.getOrDefault(0L)
    }
    val root = runCatching { platform.appCacheDirectory() }.getOrNull()
    if (root != null) {
        val disposable = setOf(
            LibraryPlanCache.DIRECTORY,
            platform.textbooks.textbookPageCacheDir,
        ) + if (workspace.isDemo) setOf(OFFICIAL_SERVICE_ICON_CACHE_DIR) else emptySet()
        val tempPrefix = platform.textbooks.pageTempPrefix
        total += runCatching {
            visitAppCache(
                root = root,
                clear = clear,
                directories = disposable,
                include = { path -> !path.last().startsWith(tempPrefix) },
            )
        }.getOrDefault(0L)
    }
    return total
}

@Composable
internal fun KtorAgentSettings(workspace: KtorWorkspace, onBack: () -> Unit) {
    AgentSettingsStandalone(
        host = workspace.agent.host,
        onBack = onBack,
        appearanceSection = if (workspace.isDemo) null else ({
            Column {
                KtorPidaiPushSection(workspace)
                KtorExternalStudySceneSection(workspace.platform)
            }
        }),
    )
}
