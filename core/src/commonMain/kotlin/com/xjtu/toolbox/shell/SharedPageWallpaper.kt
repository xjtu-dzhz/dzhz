package com.xjtu.toolbox.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.xjtu.toolbox.home.HomeLayoutRevision as CardLayoutRevision
import com.xjtu.toolbox.home.HomeLayoutStore
import com.xjtu.toolbox.settings.HomeLayoutRevision
import com.xjtu.toolbox.ui.components.LocalSystemWallpaperAvailable
import com.xjtu.toolbox.ui.components.LocalLegacyWallpaperTouch
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.settings.SettingsStore
import com.xjtu.toolbox.ui.components.PageWallpaper

@Composable
fun rememberSharedPageWallpaper(): PageWallpaper? {
    val settings = remember { SettingsStore() }
    val systemAvailable = LocalSystemWallpaperAvailable.current
    val layout = remember { HomeLayoutStore() }
    return remember(HomeLayoutRevision.current, CardLayoutRevision.current, systemAvailable) {
        if (!settings.shareHomeWallpaper) return@remember null
        when (settings.homeBackground) {
            "image" -> settings.homeWallpaperImage.takeIf { it.isNotEmpty() }?.let {
                PageWallpaper(it, settings.homeWallpaperBlur, cardRefraction = layout.liquidRefraction, imageOpacity = layout.backgroundOpacity)
            }
            "system" -> PageWallpaper(image = "", blur = 0, system = true).takeIf { systemAvailable }
            else -> null
        }
    }
}

@Composable
fun PageWallpaper?.forRoute(route: AppRoute?): PageWallpaper? {
    val legacyTouch = LocalLegacyWallpaperTouch.current
    return takeIf {
        route?.usesSharedPageWallpaper() != false &&
            !(legacyTouch && it?.system == true && route == AppRoute.Accounts)
    }
}

fun AppRoute.usesSharedPageWallpaper(): Boolean = when (this) {
    AppRoute.Main, is AppRoute.Browser, AppRoute.SuperApp, is AppRoute.Jiaocai1Reader,
    AppRoute.QrScan, AppRoute.TermReport, AppRoute.Game2048, AppRoute.GameMerge,
    AppRoute.GameBlocks, AppRoute.GameHop, AppRoute.GameGomoku, AppRoute.GameGo,
    AppRoute.GameXiangqi -> false
    else -> true
}
