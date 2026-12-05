package com.xjtu.toolbox.ui.theme

import android.app.Activity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

@Composable
actual fun PlatformSystemBars(darkTheme: Boolean) {
    val view = LocalView.current
    // 有底雾的页在前台：顶上是压暗的壁纸，状态栏图标用白的
    val veiled = com.xjtu.toolbox.ui.components.StatusBarIcons.lightRequests > 0
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = !darkTheme && !veiled
            insetsController.isAppearanceLightNavigationBars = !darkTheme
        }
    }
}
