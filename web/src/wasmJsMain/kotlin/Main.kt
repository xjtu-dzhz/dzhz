// ⚠️ `main()` 必须留在**根包**（文件不写 package 声明）：Kotlin/Wasm 的 executable 从模块根部找 main()。
// 参考：miuix-ref/example/web 与 J1900 上已跑通的 campus-web。

import io.github.dzhz.ui.glass.glassBarSupported
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport
import com.xjtu.toolbox.agent.PidaiAppearanceHost
import com.xjtu.toolbox.agent.rive.installPidaiRive
import com.xjtu.toolbox.platform.DeviceCapabilities
import com.xjtu.toolbox.settings.SettingsStore
import com.xjtu.toolbox.ui.components.LocalDeviceCapabilities
import io.github.dzhz.ui.glass.GlassWindow
import com.xjtu.toolbox.ui.theme.XJTUToolBoxTheme
import com.xjtu.toolbox.web.ToolboxWebApp

@OptIn(ExperimentalComposeUiApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
fun main() {
    // 避开多列瀑布流滚动时的崩溃（#1628），原因和移除条件见安卓的 XjtuApp.onCreate
    androidx.compose.foundation.ComposeFoundationFlags.isUsingCacheWindowInStaggeredGrids = false
    com.xjtu.toolbox.ui.connectUiStore()
    com.xjtu.toolbox.cache.UpgradeCaches.sweepStores(com.xjtu.toolbox.web.WebBuildConfig.VERSION_NAME)
    com.xjtu.toolbox.cache.SavedPagesHost.open = {
        com.xjtu.toolbox.schedule.KeyValueScheduleCacheStore(com.xjtu.toolbox.platform.keyValueStore("schedule_cache"))
    }
    installPidaiRive()
    PidaiAppearanceHost.load() // 首帧前读入，免得先闪默认形象
    ComposeViewport(viewportContainerId = "composeApp") {
        var appearanceTick by remember { mutableIntStateOf(0) }
        val settings = remember { SettingsStore() }
        CompositionLocalProvider(LocalDeviceCapabilities provides DeviceCapabilities.web()) {
            XJTUToolBoxTheme(
                useHomeWallpaperSeed = true,
                darkModeOverride = remember(appearanceTick) { settings.darkMode },
                dynamicColor = remember(appearanceTick) { settings.dynamicColor },
                customColorHex = remember(appearanceTick) { settings.themeSeedHex(dark = false) },
                customDarkColorHex = remember(appearanceTick) { settings.themeSeedHex(dark = true) },
                content = {
                    GlassWindow(glass = glassBarSupported, reducedEffects = remember(appearanceTick) { settings.reducedEffects }) {
                        ToolboxWebApp(onAppearanceChanged = { appearanceTick++ })
                    }
                },
            )
        }
    }
}
