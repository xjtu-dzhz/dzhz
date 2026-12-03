package com.xjtu.toolbox.main

import android.graphics.PixelFormat
import android.os.Build
import android.view.Window
import android.view.WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import com.xjtu.toolbox.settings.HomeLayoutRevision
import com.xjtu.toolbox.settings.SettingsStore
import com.xjtu.toolbox.ui.components.LocalLegacyWallpaperTouch
import com.xjtu.toolbox.ui.components.LocalSystemWallpaperAvailable

@Composable
internal fun SystemWallpaperWindow(content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalSystemWallpaperAvailable provides true,
        LocalLegacyWallpaperTouch provides (Build.VERSION.SDK_INT < 34),
        content = content,
    )
}

@Composable
internal fun ApplySystemWallpaper(window: Window, pageUsesWallpaper: Boolean) {
    val settings = remember { SettingsStore() }
    val systemMode = remember(HomeLayoutRevision.current) { settings.homeBackground == "system" }
    val useWallpaper = systemMode && pageUsesWallpaper
    DisposableEffect(window, useWallpaper) {
        val decor = window.decorView
        val background = decor.background
        val format = window.attributes.format
        if (useWallpaper) {
            window.setBackgroundDrawableResource(android.R.color.transparent)
            window.setFormat(PixelFormat.TRANSLUCENT)
            if (Build.VERSION.SDK_INT >= 34) {
                window.attributes = window.attributes.apply { setWallpaperTouchEventsEnabled(false) }
            }
            window.addFlags(FLAG_SHOW_WALLPAPER)
        }
        onDispose {
            if (useWallpaper) {
                window.clearFlags(FLAG_SHOW_WALLPAPER)
                window.setFormat(format)
                window.setBackgroundDrawable(background)
            }
        }
    }
}
