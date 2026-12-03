package com.xjtu.toolbox.ui.components

import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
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
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Immutable
data class PageWallpaper(val image: String, val blur: Int, val system: Boolean = false)

val LocalSystemWallpaperAvailable = compositionLocalOf { false }

val LocalWallpaperBackdrop = compositionLocalOf<com.xjtu.toolbox.ui.glass.CouiPageBackdrop?> { null }

val LocalFrostedWallpaper = compositionLocalOf<com.kyant.backdrop.Backdrop?> { null }

val LocalPageWallpaper = compositionLocalOf<PageWallpaper?> { null }

/** 只供页面底层使用，卡片和弹窗仍从主题取自己的颜色。 */
val pageBackgroundColor: Color
    @Composable get() = if (LocalPageWallpaper.current == null) MiuixTheme.colorScheme.surface else Color.Transparent

@Composable
fun PageWallpaperHost(
    wallpaper: PageWallpaper?,
    modifier: Modifier = Modifier,
    frostCards: Boolean = false,
    content: @Composable () -> Unit,
) {
    val backdrop = if (wallpaper != null) com.xjtu.toolbox.ui.glass.rememberCouiPageBackdrop() else null
    val frost = if (frostCards && wallpaper != null && !wallpaper.system &&
        wallpaper.blur < com.xjtu.toolbox.settings.SettingsStore.HOME_WALLPAPER_BLUR_HIDES_GLASS
    ) {
        val radius = with(LocalDensity.current) { 10.dp.toPx() }
        val layer = rememberGraphicsLayer()
        androidx.compose.runtime.SideEffect { layer.renderEffect = BlurEffect(radius, radius, TileMode.Clamp) }
        rememberLayerBackdrop(layer)
    } else null
    CompositionLocalProvider(
        LocalPageWallpaper provides wallpaper,
        LocalWallpaperBackdrop provides backdrop,
        LocalFrostedWallpaper provides frost,
    ) {
        val surface = MiuixTheme.colorScheme.surface
        Box(modifier.then(if (wallpaper != null) Modifier.clipToBounds().background(if (wallpaper.system) Color.Transparent else surface) else Modifier)) {
            if (wallpaper?.system == true) {
                Box(Modifier.matchParentSize().then(backdrop?.recordInto(Modifier) ?: Modifier).background(surface.copy(alpha = 0.80f)))
            } else if (wallpaper != null) {
                Box(
                    Modifier.matchParentSize()
                        .then(backdrop?.recordInto(Modifier) ?: Modifier)
                        .then(if (frost != null) Modifier.layerBackdrop(frost, drawOnce = false) else Modifier)
                        .background(surface),
                ) {
                    HeroCustomBackground(wallpaper.image, Modifier.matchParentSize(), blur = wallpaper.blur)
                    Box(Modifier.matchParentSize().background(surface.copy(alpha = 0.80f)))
                }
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

/** 保留退到下层的页面状态，屏蔽被覆盖内容的触摸和无障碍焦点。 */
fun Modifier.coveredPage(covered: Boolean): Modifier = if (!covered) this else this
    .semantics { hideFromAccessibility() }
    .pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
        }
    }
