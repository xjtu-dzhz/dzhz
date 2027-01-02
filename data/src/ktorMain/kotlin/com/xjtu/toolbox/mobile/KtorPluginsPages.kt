package com.xjtu.toolbox.mobile

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.toArgb
import com.xjtu.toolbox.data.l10n.DataStrings
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.platform.showBriefMessage
import com.xjtu.toolbox.plugin.MarketEntry
import com.xjtu.toolbox.plugin.MarketIndex
import com.xjtu.toolbox.plugin.MarketIndexParser
import com.xjtu.toolbox.plugin.MobilePluginDetailScreen
import com.xjtu.toolbox.plugin.MobilePluginHost
import com.xjtu.toolbox.plugin.MobilePluginsPage
import com.xjtu.toolbox.plugin.PluginCatalog
import com.xjtu.toolbox.plugin.PluginInstallReview
import com.xjtu.toolbox.plugin.PluginRecord
import com.xjtu.toolbox.plugin.demoPluginMarket
import com.xjtu.toolbox.plugin.demoPluginRecords
import com.xjtu.toolbox.plugin.demoPluginTags
import io.github.dzhz.ui.theme.DzhzTheme
import io.github.dzhz.ui.theme.LocalIsDarkTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** 通知首页与搜索重新读取插件清单与站点状态。 */
internal object KtorPluginsSignal {
    private val revision = MutableStateFlow(0)
    val state: StateFlow<Int> = revision.asStateFlow()
    fun changed() = revision.update { it + 1 }
}

/** 创建并绑定当前账号会话的插件宿主；停用、安装或卸载插件时会撤销其缓存站点并通知首页刷新。 */
@Composable
internal fun rememberKtorPlugins(context: KtorPageContext): KtorPluginsHandle {
    val workspace = context.workspace
    val open by rememberUpdatedState(context.open)
    val handle = remember(workspace) {
        workspace.platform.createPlugins(
            navigate = { open(it) },
            onSitesInvalidated = { pluginId ->
                workspace.accounts.unregisterPluginSites(pluginId)
                KtorPluginsSignal.changed()
            },
        )
    }
    val dark = LocalIsDarkTheme.current
    val primary = DzhzTheme.colors.accent.toArgb()
    SideEffect {
        handle.updateTheme(dark, primary)
    }
    return handle
}

@Composable
private fun rememberManagementHost(context: KtorPageContext): MobilePluginHost {
    val workspace = context.workspace
    return if (workspace.isDemo) remember(workspace) { DemoPluginHost(workspace.scope) }
    else rememberKtorPlugins(context).host
}

@Composable
internal fun KtorPluginsPage(context: KtorPageContext) {
    MobilePluginsPage(
        host = rememberManagementHost(context),
        onBack = context.back,
        settingsAvailable = !context.workspace.isDemo,
        onOpenDetail = { context.open(AppRoute.PluginDetail(it)) },
    )
}

@Composable
internal fun KtorPluginDetailPage(context: KtorPageContext, route: AppRoute.PluginDetail) {
    MobilePluginDetailScreen(
        host = rememberManagementHost(context),
        pluginId = route.pluginId,
        onBack = context.back,
    )
}

/** 演示用静态清单，不持有真实宿主、文件选择器、订阅或安装权限。 */
private class DemoPluginHost(override val work: CoroutineScope) : MobilePluginHost {
    override val records = demoPluginRecords()
    override val brokenIds = emptySet<String>()
    override val hostVersion = Int.MAX_VALUE
    private val index = MarketIndex(MarketIndexParser.SCHEMA, "", demoPluginTags, demoPluginMarket())
    private val unavailable get() = DataStrings.current.ktorDemoUnsupportedAction
    override fun cached(url: String) = index
    override suspend fun load(force: Boolean) = PluginCatalog.Loaded(index)
    override fun unsupportedReason(entry: MarketEntry) = unavailable
    override fun formatCount(value: Long) = value.toString()
    override fun formatDate(value: Long) = ""
    override fun avatar(record: PluginRecord, path: String) = null
    override suspend fun installedSize(record: PluginRecord) = null
    override fun clearTemporaryPackages() = 0
    override fun open(route: AppRoute) = showBriefMessage(unavailable)
    @Composable
    override fun rememberPicker(selected: (suspend () -> PluginInstallReview) -> Unit): () -> Unit =
        { showBriefMessage(unavailable) }

    override suspend fun inspectMarket(entry: MarketEntry): PluginInstallReview = error(unavailable)
    override suspend fun commit(pending: PluginInstallReview): Unit = error(unavailable)
    override fun cancel(pending: PluginInstallReview) = Unit
    override suspend fun refresh() = Unit
    override suspend fun setEnabled(id: String, enabled: Boolean): Unit = error(unavailable)
    override suspend fun setVpnEnabled(id: String, enabled: Boolean): Unit = error(unavailable)
    override suspend fun uninstall(id: String): Unit = error(unavailable)
}
