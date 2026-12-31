package com.xjtu.toolbox.mobile

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.vector.ImageVector
import com.xjtu.toolbox.account.AccountManagerScreen
import com.xjtu.toolbox.account.DEMO_ACCOUNT_ID
import com.xjtu.toolbox.agent.AgentSettingsStandalone
import com.xjtu.toolbox.archive.remote.WebDavBackupPreference
import com.xjtu.toolbox.auth.AccountType
import com.xjtu.toolbox.data.l10n.DataStrings
import com.xjtu.toolbox.demo.accounts
import com.xjtu.toolbox.demo.withDemoCapabilities
import com.xjtu.toolbox.demo.withDeveloperOptions
import com.xjtu.toolbox.home.BottomBarRules
import com.xjtu.toolbox.home.HomeIcons
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.platform.readBundledText
import com.xjtu.toolbox.platform.showBriefMessage
import com.xjtu.toolbox.platform.showFailure
import com.xjtu.toolbox.schedule.ScheduleSource
import com.xjtu.toolbox.settings.ChangelogEntry
import com.xjtu.toolbox.settings.ChangelogSource
import com.xjtu.toolbox.settings.DataPrivacySections
import com.xjtu.toolbox.settings.ScheduleSourceOption
import com.xjtu.toolbox.settings.SettingsColors
import com.xjtu.toolbox.settings.SettingsHost
import com.xjtu.toolbox.settings.SettingsIcon
import com.xjtu.toolbox.settings.SettingsRow
import com.xjtu.toolbox.settings.SettingsScreen
import com.xjtu.toolbox.settings.mobileVersionText
import com.xjtu.toolbox.shell.ShellPidaiSettings
import io.github.dzhz.ui.lists.ArrowPreference
import io.github.dzhz.ui.lists.SettingsCard
import io.github.dzhz.ui.lists.SmallTitle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun KtorSettingsPage(context: KtorPageContext) {
    val workspace = context.workspace
    val changelog = produceState(emptyList<ChangelogEntry>()) { value = loadKtorChangelog() }
    val host = remember(workspace) {
        KtorSettingsHost(workspace, changelog)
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
        activeAccountId = if (workspace.isDemo) DEMO_ACCOUNT_ID else workspace.accountId,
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
    private val workspace: KtorWorkspace,
    private val changelogState: State<List<ChangelogEntry>>,
) : SettingsHost {
    private val platform get() = workspace.platform
    override val accountType: AccountType get() = workspace.accountType
    override val versionText: String = mobileVersionText(platform.appVersion, platform.appVersionCode, preview = platform.appPreview)
    override val honoredRows: Set<SettingsRow> = SettingsRow.entries.toSet() - SettingsRow.CHANNEL_BANNER
    override val changelog: List<ChangelogEntry> get() = changelogState.value
    override val scheduleSourceOptions: List<ScheduleSourceOption> =
        ScheduleSource.entries.map { ScheduleSourceOption(it.key, it.label) }
    override val bottomBarRules: BottomBarRules = KTOR_BAR_RULES
    override val serviceIcon: (AppRoute) -> ImageVector = HomeIcons::of

    override val noticeSection: (@Composable () -> Unit)? = { KtorNoticeSection(workspace) }
    override val dataPrivacySection: (@Composable () -> Unit)? = {
        KtorDataPrivacySection(workspace, workspace.refreshAppearance)
    }
    override val agentPage: (@Composable (onBack: () -> Unit) -> Unit)? = { back -> KtorAgentSettings(workspace, back) }

    override val updateSection: (@Composable () -> Unit)? = {
        val s = DataStrings.current
        SmallTitle(s.ktorSettingsSectionUpdates)
        SettingsCard {
            ArrowPreference(
                title = s.ktorSettingsReleaseNotes,
                summary = s.ktorSettingsCurrentVersion(platform.appVersion),
                startAction = { SettingsIcon(Icons.Default.OpenInNew, SettingsColors.Blue) },
                onClick = { workspace.scope.launch { platform.openExternalBrowser(KTOR_RELEASES_URL) } },
            )
        }
    }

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
    override val sponsorSource: String = "${platform.appVersion}_harmony"
}

@Composable
internal fun KtorNoticeSection(workspace: KtorWorkspace) {
    val scope = rememberCoroutineScope()
    val notifications = workspace.scheduleNotifications
    val s = DataStrings.current
    SmallTitle(s.ktorSettingsSectionNotifications)
    SettingsCard {
        ArrowPreference(
            title = s.ktorSettingsNotificationPerms,
            summary = s.ktorSettingsNotificationPermsSummary,
            startAction = { SettingsIcon(Icons.Default.Notifications, SettingsColors.Orange) },
            onClick = {
                scope.launch {
                    notifications.openSettings()
                }
            },
        )
    }
}

@Composable
internal fun KtorDataPrivacySection(
    workspace: KtorWorkspace?,
    onAppearanceChanged: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val archive = workspace?.platform?.archive
    val s = DataStrings.current
    DataPrivacySections(
        localData = {
            ArrowPreference(
                title = s.ktorSettingsExportArchive,
                summary = if (archive != null) s.ktorSettingsExportArchiveSummary else s.ktorSettingsExportArchiveGuest,
                startAction = { SettingsIcon(Icons.Default.CloudUpload, SettingsColors.Teal) },
                onClick = {
                    val platform = workspace?.platform ?: return@ArrowPreference
                    scope.launch {
                        val zip = archive?.buildSettingsArchiveZip()
                        if (zip == null) {
                            showFailure(s.ktorSettingsExportArchiveEmpty)
                            return@launch
                        }
                        val ok = platform.saveZip("dzhz-settings.zip", zip, workspace::isCurrent)
                        if (ok) showBriefMessage(s.ktorSettingsExportArchiveDone)
                        onAppearanceChanged()
                    }
                },
            )
        },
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
    )
}

@Composable
internal fun KtorAgentSettings(workspace: KtorWorkspace, onBack: () -> Unit) {
    AgentSettingsStandalone(
        host = workspace.agent.host,
        onBack = onBack,
        appearanceSection = if (workspace.isDemo) null else ({ ShellPidaiSettings() }),
    )
}
