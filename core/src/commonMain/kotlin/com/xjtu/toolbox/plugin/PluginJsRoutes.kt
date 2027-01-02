package com.xjtu.toolbox.plugin

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import com.xjtu.toolbox.core.l10n.CoreStrings
import io.github.dzhz.ui.theme.DzhzTheme
import io.github.dzhz.ui.theme.LocalIsDarkTheme
import kotlinx.coroutines.CancellationException

/**
 * 平台提供的 JS 插件页面与工具桥接契约；非 `@Composable`，以便 HarmonyOS `client/src`
 * 保持零 `@Composable`，由共享的 [PluginJsRouteScreen] 负责渲染。
 */
interface PluginJsBridge {
    val runtime: PluginJsRuntime
    val screenUxLeases: PluginScreenUxLeases? get() = null
    val records: List<PluginRecord>
    suspend fun refresh()
    suspend fun ensureLoaded(record: PluginRecord, forceReload: Boolean = false)
    fun updateTheme(dark: Boolean, primaryColor: Int) {}
    fun releasePluginScreenUx(pluginId: String) {
        screenUxLeases?.releasePlugin(pluginId)
    }
}

@Composable
fun PluginJsRouteScreen(
    bridge: PluginJsBridge,
    pluginId: String,
    pageId: String,
    defaultTitle: String,
    onBack: () -> Unit,
) {
    val strings = CoreStrings.current
    val dark = LocalIsDarkTheme.current
    val primary = DzhzTheme.colors.accent.toArgb()
    SideEffect {
        bridge.updateTheme(dark, primary)
    }

    var reloadTick by remember(bridge, pluginId, pageId) { mutableIntStateOf(0) }
    var readyRecord by remember(bridge, pluginId, pageId, reloadTick) { mutableStateOf<PluginRecord?>(null) }
    var loadError by remember(bridge, pluginId, pageId, reloadTick) { mutableStateOf<String?>(null) }

    val snapshot = bridge.records.firstOrNull { it.id == pluginId }
    val fallbackTitle = snapshot?.manifest?.pageTitle(pageId)?.ifBlank { snapshot.manifest.name }
        ?: defaultTitle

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
