package com.xjtu.toolbox.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Immutable
data class PageWallpaper(val image: String, val blur: Int)

private val LocalPageWallpaper = compositionLocalOf<PageWallpaper?> { null }

/** 只供页面底层使用，卡片和弹窗仍从主题取自己的颜色。 */
val pageBackgroundColor: Color
    @Composable get() = if (LocalPageWallpaper.current == null) MiuixTheme.colorScheme.surface else Color.Transparent

@Composable
fun PageWallpaperHost(
    wallpaper: PageWallpaper?,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalPageWallpaper provides wallpaper) {
        val surface = MiuixTheme.colorScheme.surface
        Box(modifier.then(if (wallpaper != null) Modifier.clipToBounds().background(surface) else Modifier)) {
            if (wallpaper != null) {
                HeroCustomBackground(wallpaper.image, Modifier.matchParentSize(), blur = wallpaper.blur)
                // 压低背景图的反差，保留页面原有的字色。
                Box(Modifier.matchParentSize().background(surface.copy(alpha = 0.80f)))
            }
            content()
        }
    }
}

@Composable
fun AppPageScaffold(
    modifier: Modifier = Modifier,
    topBar: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    snackbarHost: @Composable () -> Unit = {},
    contentWindowInsets: WindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout),
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        modifier = modifier,
        topBar = topBar,
        bottomBar = bottomBar,
        floatingActionButton = floatingActionButton,
        snackbarHost = snackbarHost,
        containerColor = pageBackgroundColor,
        contentWindowInsets = contentWindowInsets,
        content = content,
    )
}
