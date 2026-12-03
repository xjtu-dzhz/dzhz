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
import com.xjtu.toolbox.ui.components.LocalSystemWallpaperAvailable

@Composable
internal fun SystemWallpaperWindow(window: Window, content: @Composable () -> Unit) {
    val settings = remember { SettingsStore() }
    val useWallpaper = remember(HomeLayoutRevision.current) { settings.homeBackground == "system" }
    DisposableEffect(window, useWallpaper) {
        val decor = window.decorView
        val background = decor.background
        val format = window.attributes.format
        if (useWallpaper) {
            window.setBackgroundDrawableResource(android.R.color.transparent)
            window.setFormat(PixelFormat.TRANSLUCENT)
            window.addFlags(FLAG_SHOW_WALLPAPER)
            if (Build.VERSION.SDK_INT >= 34) {
                window.attributes = window.attributes.apply { setWallpaperTouchEventsEnabled(false) }
            }
        }
        onDispose {
            if (useWallpaper) {
                window.clearFlags(FLAG_SHOW_WALLPAPER)
                window.setFormat(format)
                window.setBackgroundDrawable(background)
            }
        }
    }
    CompositionLocalProvider(LocalSystemWallpaperAvailable provides true, content = content)
}
