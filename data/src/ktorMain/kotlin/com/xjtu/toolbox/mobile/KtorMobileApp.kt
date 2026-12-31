package com.xjtu.toolbox.mobile

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import com.xjtu.toolbox.account.AccountContext
import com.xjtu.toolbox.account.AccountManagerScreen
import com.xjtu.toolbox.account.DEMO_ACCOUNT_ID
import com.xjtu.toolbox.account.KtorAccounts
import com.xjtu.toolbox.account.ProfileLoginState
import com.xjtu.toolbox.auth.AccountType
import com.xjtu.toolbox.auth.LoginScreen
import com.xjtu.toolbox.auth.LoginUiState
import com.xjtu.toolbox.auth.MfaDialogHost
import com.xjtu.toolbox.auth.PasswordInvalidatedException
import com.xjtu.toolbox.auth.ktorCampusPublicClient
import com.xjtu.toolbox.auth.markLmsRead
import com.xjtu.toolbox.auth.requestLms
import com.xjtu.toolbox.auth.webVpnAesCfb128
import com.xjtu.toolbox.browser.BrowserReturnPositions
import com.xjtu.toolbox.data.l10n.DataStrings
import com.xjtu.toolbox.bulletin.Bulletin
import com.xjtu.toolbox.bulletin.BulletinApi
import com.xjtu.toolbox.bulletin.BulletinHistorySource
import com.xjtu.toolbox.bulletin.MobileUpdates
import com.xjtu.toolbox.bulletin.isAndroidPackageLink
import com.xjtu.toolbox.card.KtorCampusCard
import com.xjtu.toolbox.card.todaySummaryOf
import com.xjtu.toolbox.demo.AccountPageScope
import com.xjtu.toolbox.demo.DemoAccountSettings
import com.xjtu.toolbox.demo.DemoScheduleHost
import com.xjtu.toolbox.demo.LocalDemoAccountSettings
import com.xjtu.toolbox.demo.accounts
import com.xjtu.toolbox.demo.rememberGuestSettingsHost
import com.xjtu.toolbox.demo.withDeveloperOptions
import com.xjtu.toolbox.feedback.FeedbackApi
import com.xjtu.toolbox.feedback.FeedbackStore
import com.xjtu.toolbox.game.board.LeaderboardHost
import com.xjtu.toolbox.inbox.InboxStore
import com.xjtu.toolbox.legal.EulaScreen
import com.xjtu.toolbox.library.KtorLibraryHost
import com.xjtu.toolbox.lms.KtorLmsIdentity
import com.xjtu.toolbox.lms.KtorLmsSource
import com.xjtu.toolbox.lms.KtorLmsTransport
import com.xjtu.toolbox.lms.LmsSource
import com.xjtu.toolbox.lms.readLmsReplay
import com.xjtu.toolbox.main.BriefMessageHost
import com.xjtu.toolbox.main.LaunchBulletins
import com.xjtu.toolbox.main.LaunchUpdateHost
import com.xjtu.toolbox.media.ExportedFileHistory
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.officialservices.KtorDirectory
import com.xjtu.toolbox.platform.keyValueStore
import com.xjtu.toolbox.platform.showFailure
import com.xjtu.toolbox.schedule.KeyValueScheduleCacheStore
import com.xjtu.toolbox.schedule.KtorScheduleHost
import com.xjtu.toolbox.schedule.PrivateScheduleStorage
import com.xjtu.toolbox.schedule.ScheduleCacheStore
import com.xjtu.toolbox.schedule.ScheduleHost
import com.xjtu.toolbox.settings.SettingsScreen
import com.xjtu.toolbox.settings.SettingsStore
import com.xjtu.toolbox.webvpn.CampusWebVpnCodec
import io.github.dzhz.ui.controls.TextLink
import io.github.dzhz.ui.feedback.ErrorState
import io.github.dzhz.ui.feedback.ThemedLoader
import io.github.dzhz.ui.glass.GlassWindow
import io.github.dzhz.ui.glass.glassBarSupported
import io.github.dzhz.ui.platform.BackHandler
import com.xjtu.toolbox.ui.theme.XJTUToolBoxTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Ktor 移动外壳共享的设置存储（进程一份）。 */
internal val ktorSettings: SettingsStore by lazy { SettingsStore(keyValueStore(SettingsStore.APP_SETTINGS_FILE)) }

/**
 * 鸿蒙 / Ktor 移动客户端根入口（零 MIUIX，挂载 `origin/dev` 共享手机外壳）。
 */
@Composable
internal fun KtorMobileApp(
    platform: KtorMobilePlatform,
    systemPaletteSeed: () -> Color?,
    bindBack: ((() -> Boolean) -> Unit),
) {
    val owner = remember { object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() } }
    val scope = rememberCoroutineScope()
    val links = remember(platform, scope) {
        object : UriHandler {
            override fun openUri(uri: String) {
                scope.launch { platform.openExternalBrowser(uri) }
            }
        }
    }
    var appearanceTick by remember { mutableIntStateOf(0) }
    val refreshAppearance: () -> Unit = remember { { appearanceTick++ } }
    val look = remember(appearanceTick) { KtorLook() }
    // Keep parameter referenced for host contract compatibility; system seed is supplied via ProvideOhosWindow.
    @Suppress("UNUSED_VARIABLE")
    val seedProvider = systemPaletteSeed

    var rootBackAction by remember { mutableStateOf<(() -> Boolean)?>(null) }
    DisposableEffect(bindBack) {
        bindBack { rootBackAction?.invoke() == true }
        onDispose { bindBack { false } }
    }

    CompositionLocalProvider(LocalViewModelStoreOwner provides owner, LocalUriHandler provides links) {
        XJTUToolBoxTheme(
            useHomeWallpaperSeed = true,
            darkModeOverride = look.darkMode,
            dynamicColor = look.dynamicColor,
            customColorHex = look.colorHex,
            customDarkColorHex = look.darkColorHex,
        ) {
            GlassWindow(glass = glassBarSupported, reducedEffects = look.reducedEffects) {
                KtorWindow(platform, appearanceTick, look, refreshAppearance) { action ->
                    rootBackAction = action
                }
            }
        }
    }
}

/** 一次读齐外观设置，设置页改完整份重读。 */
internal class KtorLook {
    val darkMode = ktorSettings.darkMode
    val dynamicColor = ktorSettings.dynamicColor
    val wideNavigationOnRight = ktorSettings.wideNavigationOnRight
    val reducedEffects = ktorSettings.reducedEffects
    val colorHex = ktorSettings.themeSeedHex(dark = false)
    val darkColorHex = ktorSettings.themeSeedHex(dark = true)
}

/** 跨页面的轻量信号。 */
internal object KtorSignals {
    private val schedule = MutableStateFlow(0)
    val scheduleRevision: StateFlow<Int> = schedule.asStateFlow()
    fun scheduleChanged() = schedule.update { it + 1 }
}

/** 公告与版本历史，复用公共 `LaunchBulletins` 和 `BulletinHistorySource`。 */
internal class KtorBulletins(
    private val platform: KtorMobilePlatform,
    private val scope: CoroutineScope,
) {
    val updates: MobileUpdates = platform.createUpdates { true }
    private val updatePrefs by lazy { keyValueStore(UPDATE_NOTICES_STORE) }

    val launch = LaunchBulletins(
        versionName = platform.appVersion,
        versionCode = platform.appVersionCode,
        scope = scope,
        updates = object : LaunchUpdateHost {
            override fun heroNotice(): Bulletin? = resolveKtorHeroNotice(
                candidate = updates.synthetic(),
                dismissedIds = dismissedUpdateIds(),
            )

            override fun dismissHeroNotice(id: String) {
                val next = dismissedUpdateIds() + id
                updatePrefs.putStringSet(UPDATE_DISMISSED_KEY, next)
            }

            override fun openUpdate(fallbackUrl: String?) {
                scope.launch {
                    val opened = if (platform.marketChannelEnabled) updates.open() else false
                    if (!opened) {
                        val target = resolveKtorUpdateFallbackUrl(
                            fallbackUrl = fallbackUrl,
                            marketChannelEnabled = platform.marketChannelEnabled,
                        )
                        if (target != null) platform.openExternalBrowser(target)
                    }
                }
            }
        },
        fetch = ::fetchFeed,
        vote = { pollId, selected -> FeedbackApi.vote(pollId = pollId, selected = selected, anonId = FeedbackStore.anonId()) },
        openUrl = { url -> scope.launch { platform.openExternalBrowser(url) } },
    )
    val history = BulletinHistorySource(platform.appVersion, platform.appVersionCode, ::fetchFeed)

    suspend fun check() {
        launch.showCached()
        if (platform.marketChannelEnabled) {
            runCatching { updates.check(onlyIfUnchecked = true) }
        }
        launch.present(launch.refresh())
        snapshotFlow { InboxStore.version }.collect { launch.onInboxChanged() }
    }

    private fun dismissedUpdateIds(): Set<String> =
        updatePrefs.getStringSet(UPDATE_DISMISSED_KEY).orEmpty()

    private suspend fun fetchFeed(): String? = BulletinApi.fetch(platform.appVersion)?.rawJson
}

internal fun resolveKtorHeroNotice(candidate: Bulletin?, dismissedIds: Set<String>): Bulletin? =
    candidate?.takeUnless { it.id in dismissedIds }

internal fun resolveKtorUpdateFallbackUrl(
    fallbackUrl: String?,
    marketChannelEnabled: Boolean,
): String? {
    val cleaned = fallbackUrl?.trim()?.takeIf { it.isNotEmpty() && !it.isAndroidPackageLink() }
    return cleaned ?: if (!marketChannelEnabled) KTOR_RELEASES_URL else null
}

private const val UPDATE_NOTICES_STORE = "update_notices"
private const val UPDATE_DISMISSED_KEY = "dismissed_ids"

internal const val KTOR_RELEASES_URL = "https://github.com/xjtu-dzhz/dzhz/releases/latest"

/** 绑定到单个账号会话的共享状态，换账号时整体重建。 */
@Stable
internal class KtorWorkspace(
    val platform: KtorMobilePlatform,
    val accounts: KtorAccounts,
    val options: DemoAccountSettings,
    val accountId: String,
    val accountType: AccountType,
    val epoch: Long,
    val demo: DemoScheduleHost?,
    val scope: CoroutineScope,
    val refreshAppearance: () -> Unit,
    val bulletins: KtorBulletins,
) {
    val isDemo: Boolean get() = demo != null
    val nickname: String?
        get() = accounts.state.value.active?.takeIf { it.accountId == accountId }?.nickname?.ifBlank { null }

    fun isCurrent(): Boolean = demo != null || accounts.ownsSession(epoch, accountId)

    fun publishIfCurrent(block: () -> Unit) {
        if (demo != null) block()
        else accounts.withIdentityLock {
            if (accounts.ownsSession(epoch, accountId)) block()
        }
    }

    val vpn: CampusWebVpnCodec by lazy { CampusWebVpnCodec(::webVpnAesCfb128) }
    val pluginPositions = BrowserReturnPositions()

    internal val privateStorage by lazy { PrivateScheduleStorage(accountId, ::isCurrent) }
    val cache: ScheduleCacheStore by lazy {
        demo?.cache(null) ?: KeyValueScheduleCacheStore(privateStorage.cacheStore())
    }

    val agent: KtorMobileAgentHandle by lazy {
        platform.createAgent(epoch, accountId).apply {
            greetingName = nickname.orEmpty()
        }
    }

    val card: KtorCampusCard by lazy {
        KtorCampusCard(
            accounts = accounts,
            epoch = epoch,
            owner = if (demo != null) null else accountId,
            summarizeToday = ::todaySummaryOf,
            onWidgetUpdated = { platform.refreshWidgets("card") },
        )
    }

    val exportedFiles: ExportedFileHistory by lazy {
        platform.media.exportedFileHistory(accountId)
    }

    val lms: LmsSource? by lazy {
        if (demo != null) demo.lms
        else KtorLmsSource(
            http = KtorLmsTransport { url, form ->
                accounts.withAccount(epoch) { it.requestLms(url, form, interactive = false) }
            },
            identity = KtorLmsIdentity(),
            files = platform.media.createLmsFiles(epoch, accountId, exportedFiles),
            postReceipt = { receipt -> accounts.withAccount(epoch) { it.markLmsRead(receipt) } },
            rmsRequest = { request -> ktorCampusPublicClient.readLmsReplay(request) },
        )
    }

    val ktorSchedule: KtorScheduleHost? by lazy {
        if (demo != null) null
        else KtorScheduleHost(
            accounts = accounts,
            source = accounts.timetable(epoch, interactive = false),
            publicRequest = platform::publicRequest,
            scope = scope,
            epoch = epoch,
            accountId = accountId,
            accountType = accountType,
            lms = checkNotNull(lms),
            online = { platform.isOnline() != false },
            noticesSummary = { cards, current ->
                noticeDelivery.refreshHomeNotices(accountId, cards, current)
            },
            onShareIcs = platform.calendar::shareIcs,
            onScheduleChanged = {
                KtorSignals.scheduleChanged()
                KtorCampusLiveActivity.notifyChanged()
                platform.refreshWidgets("schedule")
            },
            systemCalendarWriter = platform.calendar.createWriter(::isCurrent),
            onOpenSystemCalendar = { event ->
                scope.launch { platform.calendar.openEvent(event, ::isCurrent) }
                true
            },
            readSystemCalendarEvents = { from, to, _ ->
                platform.calendar.events(from, to, accountId)
            },
            onSystemCalendarMutated = { platform.calendar.bumpChanges() },
            enrollYearOf = platform::enrollYearOf,
        )
    }

    val schedule: ScheduleHost get() = demo ?: checkNotNull(ktorSchedule)

    val library: KtorLibraryHost? by lazy {
        if (demo != null) null
        else KtorLibraryHost(
            accounts = accounts,
            epoch = epoch,
            account = accountId,
            scope = scope,
            cacheDirectory = platform::appCacheDirectory,
            lastModifiedMillis = platform::lastModifiedMillis,
            onMyPageSeatCard = platform.notifications::updateSeatCard,
            onDeskBookingConfirmed = platform.notifications::confirmQuietSeatAtDesk,
            bulletinQuietEnabled = platform.notifications::bulletinQuietEnabled,
            claimQuietSeatRefresh = platform.notifications::claimQuietSeatRefresh,
            onQuietSeatRefreshed = { owner, booking, expectedSeat ->
                platform.notifications.updateSeatCard(owner, booking, expectedSeat)
            },
        )
    }

    val directory: KtorDirectory? by lazy {
        if (demo != null) null
        else KtorDirectory(
            accounts = accounts,
            epoch = epoch,
            owner = accountId,
            cache = cache,
            cacheDirectory = platform::appCacheDirectory,
            lastModifiedMillis = platform::lastModifiedMillis,
            isOnline = platform::isOnline,
        )
    }

    val noticeDelivery: KtorNoticeDeliveryHandle by lazy {
        platform.notifications.createNoticeDelivery(agent, scope)
    }

    val scheduleNotifications: KtorScheduleNotificationsHandle by lazy {
        platform.notifications.createScheduleNotifications()
    }

    val reportArchives: KtorReportArchivesHandle by lazy {
        platform.report.createArchives(
            accountId = if (demo != null) null else accountId,
            calendarSource = demo?.schoolCalendar ?: checkNotNull(ktorSchedule).publicFeeds.calendar,
            isCurrent = ::isCurrent,
        )
    }
}

@Composable
private fun KtorWindow(
    platform: KtorMobilePlatform,
    appearanceTick: Int,
    look: KtorLook,
    refreshAppearance: () -> Unit,
    setBack: ((() -> Boolean)?) -> Unit,
) {
    var eulaAccepted by remember { mutableStateOf(ktorSettings.eulaAccepted) }
    var telemetryDecisionMade by remember(platform) { mutableStateOf(!KtorTelemetryReporter.needsConsent(platform)) }
    val scope = rememberCoroutineScope()
    Box(Modifier.fillMaxSize()) {
        when {
            !eulaAccepted -> EulaScreen(onAccept = {
                ktorSettings.eulaAccepted = true
                eulaAccepted = true
            })
            !telemetryDecisionMade -> KtorTelemetryConsentDialog { allowed ->
                telemetryDecisionMade = true
                scope.launch { runCatching { KtorTelemetryReporter.onConsentDecided(platform, allowed) } }
            }
            else -> KtorAccountRoot(platform, appearanceTick, look, refreshAppearance, setBack)
        }
    }
}

@Composable
private fun KtorAccountRoot(
    platform: KtorMobilePlatform,
    appearanceTick: Int,
    look: KtorLook,
    refreshAppearance: () -> Unit,
    setBack: ((() -> Boolean)?) -> Unit,
) {
    val accounts = platform.accounts
    val options = remember { LocalDemoAccountSettings() }
    val state by accounts.state.collectAsState()
    val scope = rememberCoroutineScope()
    val bulletins = remember(platform, scope) { KtorBulletins(platform, scope) }

    LaunchedEffect(accounts) {
        withContext(Dispatchers.Default) { accounts.restore() }
    }
    LaunchedEffect(platform) {
        runCatching { KtorTelemetryReporter.onForeground(platform) }
    }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
        scope.launch { runCatching { KtorTelemetryReporter.onForeground(platform) } }
    }
    LaunchedEffect(options.demo) {
        if (!options.demo) bulletins.check()
    }

    val demo = remember(options.demo) { if (options.demo) DemoScheduleHost() else null }
    val active = if (demo == null) state.active else null
    val hasSession = active != null && accounts.ownsSession(state.epoch, active.accountId)

    when {
        demo != null || hasSession -> {
            val id = active?.accountId ?: DEMO_ACCOUNT_ID
            val type = active?.accountType ?: AccountType.UNDERGRADUATE
            val epoch = if (demo != null) AccountContext.switchEpoch else state.epoch
            AccountPageScope(demo ?: active, demo != null) {
                val accountScope = rememberCoroutineScope()
                val workspace = remember(id, epoch, demo != null) {
                    KtorWorkspace(
                        platform = platform,
                        accounts = accounts,
                        options = options,
                        accountId = id,
                        accountType = type,
                        epoch = epoch,
                        demo = demo,
                        scope = accountScope,
                        refreshAppearance = refreshAppearance,
                        bulletins = bulletins,
                    )
                }
                KtorMainShell(workspace, appearanceTick, look, setBack)
            }
        }
        !state.ready -> KtorPageBox {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { ThemedLoader() }
        }
        state.unavailable -> KtorPageBox {
            val s = DataStrings.current
            ErrorState(
                title = s.ktorAccountLoadFailedTitle,
                message = s.ktorCredentialServiceRetry,
                onRetry = { scope.launch { accounts.restore() } },
                modifier = Modifier.fillMaxSize(),
            )
        }
        state.active != null -> KtorPageBox {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { ThemedLoader() }
        }
        else -> KtorGuest(platform, accounts, options, refreshAppearance)
    }

    if (demo == null && !hasSession) BriefMessageHost(dockVisible = false)
    if (demo == null) KtorDialogs(accounts, bulletins)
}

@Composable
private fun KtorGuest(
    platform: KtorMobilePlatform,
    accounts: KtorAccounts,
    options: DemoAccountSettings,
    onAppearanceChanged: () -> Unit,
) {
    var page by remember { mutableStateOf<AppRoute?>(null) }
    var settingsFromAccounts by remember { mutableStateOf(false) }
    val back = { page = if (page == AppRoute.Settings && settingsFromAccounts) AppRoute.Accounts else null }
    BackHandler(enabled = page != null, onBack = back)
    when (page) {
        AppRoute.Settings -> SettingsScreen(
            store = ktorSettings,
            host = rememberGuestSettingsHost(
                "v${platform.appVersion} (HarmonyOS)",
                onAppearanceChanged,
                dataPrivacySection = remember(platform) { { KtorDataPrivacySection(null, onAppearanceChanged, platform) } },
            ).withDeveloperOptions(options),
            onBack = back,
        )
        AppRoute.Accounts -> {
            val state by accounts.state.collectAsState()
            AccountManagerScreen(
                accountManager = remember(accounts, options) { options.accounts(accounts) },
                activeAccountId = null,
                accountsRevision = state to options.added,
                onOpenSettings = {
                    settingsFromAccounts = true
                    page = AppRoute.Settings
                },
                onBack = back,
            )
        }
        else -> KtorLogin(accounts, options) {
            settingsFromAccounts = false
            page = it
        }
    }
}

@Composable
private fun KtorLogin(accounts: KtorAccounts, options: DemoAccountSettings, open: (AppRoute) -> Unit) {
    val scope = rememberCoroutineScope()
    val login = remember { ProfileLoginState() }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var type by remember { mutableStateOf(AccountType.UNDERGRADUATE) }
    val failure = login.error
    val s = DataStrings.current
    Box(Modifier.fillMaxSize()) {
        LoginScreen(
            title = s.ktorAppName,
            subtitle = s.ktorLoginSubtitle,
            username = username,
            onUsernameChange = {
                username = it
                login.error = null
            },
            password = password,
            onPasswordChange = {
                password = it
                login.error = null
            },
            state = when {
                login.busy -> LoginUiState.Submitting
                failure != null -> LoginUiState.Failed(failure)
                else -> LoginUiState.Idle
            },
            onSubmit = {
                login.submit(scope, enabled = true, rejected = { it is PasswordInvalidatedException }) {
                    accounts.loginFromProfile(username, password, type)
                }
            },
            accountType = type,
            onAccountTypeChange = { type = it },
            onOpenSettings = { open(AppRoute.Settings) },
            onOpenAccounts = { open(AppRoute.Accounts) },
        )
        TextLink(
            text = s.ktorEnterDemoMode,
            onClick = { if (!options.add() || !options.select()) showFailure(s.ktorSaveFailedRetry) },
            enabled = !login.busy,
            modifier = Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp),
        )
    }
}

@Composable
private fun KtorDialogs(accounts: KtorAccounts, bulletins: KtorBulletins) {
    MfaDialogHost(accounts.mfa)
    LeaderboardHost()
    bulletins.launch.Dialog()
}
