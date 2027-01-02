package com.xjtu.toolbox.mobile

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import com.xjtu.toolbox.core.l10n.CoreStrings
import com.xjtu.toolbox.data.l10n.DataStrings
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.platform.showBriefMessage
import com.xjtu.toolbox.plugin.MarketEntry
import com.xjtu.toolbox.plugin.MarketIndex
import com.xjtu.toolbox.plugin.MarketIndexParser
import com.xjtu.toolbox.plugin.MobilePluginDetailScreen
import com.xjtu.toolbox.plugin.MobilePluginHost
import com.xjtu.toolbox.plugin.MobilePluginToolsScreen
import com.xjtu.toolbox.plugin.MobilePluginsPage
import com.xjtu.toolbox.plugin.PluginCatalog
import com.xjtu.toolbox.plugin.PluginInstallReview
import com.xjtu.toolbox.plugin.PluginJsPageScreen
import com.xjtu.toolbox.plugin.PluginJsRuntime
import com.xjtu.toolbox.plugin.PluginRecord
import com.xjtu.toolbox.plugin.PluginScreenUxLeases
import com.xjtu.toolbox.plugin.PluginWebStatusPage
import com.xjtu.toolbox.plugin.demoPluginMarket
import com.xjtu.toolbox.plugin.demoPluginRecords
import com.xjtu.toolbox.plugin.demoPluginTags
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * 平台提供的 JS 插件页面与工具桥接契约；非 `@Composable`，以便 HarmonyOS `client/src`
 * 保持零 `@Composable`，由共享的 [KtorPluginJsRoute] / [KtorPluginToolsRoute] 负责渲染。
 */
internal interface KtorJsPluginBridge {
    val runtime: PluginJsRuntime
    val screenUxLeases: PluginScreenUxLeases? get() = null
    val records: List<PluginRecord>
    suspend fun refresh()
    suspend fun ensureLoaded(record: PluginRecord, forceReload: Boolean = false)
    fun releasePluginScreenUx(pluginId: String) {
        screenUxLeases?.releasePlugin(pluginId)
    }
}

@Composable
internal fun KtorPluginToolsRoute(
    host: MobilePluginHost,
    pluginId: String,
    onBack: () -> Unit,
) {
    MobilePluginToolsScreen(
        host = host,
        pluginId = pluginId,
        onBack = onBack,
    )
}

@Composable
internal fun KtorPluginJsRoute(
    bridge: KtorJsPluginBridge,
    pluginId: String,
    pageId: String,
    onBack: () -> Unit,
) {
    val strings = CoreStrings.current
    var reloadTick by remember(bridge, pluginId, pageId) { mutableIntStateOf(0) }
    var readyRecord by remember(bridge, pluginId, pageId, reloadTick) { mutableStateOf<PluginRecord?>(null) }
    var loadError by remember(bridge, pluginId, pageId, reloadTick) { mutableStateOf<String?>(null) }

    val snapshot = bridge.records.firstOrNull { it.id == pluginId }
    val fallbackTitle = snapshot?.manifest?.pageTitle(pageId)?.ifBlank { snapshot.manifest.name }
        ?: DataStrings.current.ktorWebPluginTitle

    LaunchedEffect(bridge, pluginId, pageId, reloadTick) {
        readyRecord = null
        loadError = null
        try {
            if (bridge.records.isEmpty()) bridge.refresh()
            val record = bridge.records.firstOrNull { it.id == pluginId }
                ?: throw IllegalStateException(strings.pluginJsErrorGeneric)
            bridge.ensureLoaded(record, forceReload = reloadTick > 0)
            readyRecord = record
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Throwable) {
            loadError = failure.message?.takeIf { it.isNotBlank() } ?: strings.pluginJsErrorGeneric
        }
    }

    DisposableEffect(bridge, pluginId) {
        onDispose { bridge.releasePluginScreenUx(pluginId) }
    }

    val loaded = readyRecord
    if (loaded != null && loadError == null) {
        val targetPage = pageId.ifBlank { loaded.manifest.pages.firstOrNull()?.id.orEmpty() }
        PluginJsPageScreen(
            title = loaded.manifest.pageTitle(targetPage),
            runtime = bridge.runtime,
            pluginId = loaded.id,
            pageId = targetPage,
            screenUxLeases = bridge.screenUxLeases,
            onBack = onBack,
            onReload = { reloadTick++ },
        )
    } else {
        PluginWebStatusPage(
            title = fallbackTitle,
            error = loadError,
            onBack = onBack,
        )
    }
}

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
    return remember(workspace) {
        workspace.platform.createPlugins(
            navigate = { open(it) },
            onSitesInvalidated = { pluginId ->
                workspace.accounts.unregisterPluginSites(pluginId)
                KtorPluginsSignal.changed()
            },
        )
    }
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
