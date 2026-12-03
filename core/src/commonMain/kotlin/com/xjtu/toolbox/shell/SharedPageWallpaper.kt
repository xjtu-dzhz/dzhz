package com.xjtu.toolbox.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.xjtu.toolbox.home.HomeLayoutRevision
import com.xjtu.toolbox.home.HomeLayoutStore
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.settings.SettingsStore
import com.xjtu.toolbox.ui.components.PageWallpaper

@Composable
fun rememberSharedPageWallpaper(): PageWallpaper? {
    val settings = remember { SettingsStore() }
    return remember(HomeLayoutRevision.current) {
        if (settings.shareHomeWallpaper && settings.homeBackground == HomeLayoutStore.BACKGROUND_IMAGE) {
            settings.homeWallpaperImage.takeIf { it.isNotEmpty() }?.let { PageWallpaper(it, settings.homeWallpaperBlur) }
        } else null
    }
}

fun AppRoute.usesSharedPageWallpaper(): Boolean = when (this) {
    AppRoute.Main, is AppRoute.Browser, AppRoute.SuperApp, is AppRoute.Jiaocai1Reader,
    AppRoute.QrScan, AppRoute.TermReport, AppRoute.Game2048, AppRoute.GameMerge,
    AppRoute.GameBlocks, AppRoute.GameHop, AppRoute.GameGomoku, AppRoute.GameGo,
    AppRoute.GameXiangqi -> false
    else -> true
}
