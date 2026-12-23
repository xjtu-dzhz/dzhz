package com.xjtu.toolbox.ui.theme

import android.app.Activity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

@Composable
actual fun PlatformSystemBars(darkTheme: Boolean) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = !darkTheme
            insetsController.isAppearanceLightNavigationBars = !darkTheme
        }
    }
}

@Composable
actual fun LightStatusBarIcons(light: Boolean) {
    val view = LocalView.current
    val dark = LocalIsDarkTheme.current
    // 深色主题下图标本来就是浅的
    if (view.isInEditMode || dark) return
    DisposableEffect(view, light) {
        val window = (view.context as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        if (light) controller?.isAppearanceLightStatusBars = false
        onDispose { if (light) controller?.isAppearanceLightStatusBars = true }
    }
}
