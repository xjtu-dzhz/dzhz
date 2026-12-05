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
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import com.xjtu.toolbox.ui.glass.CouiPageBackdrop
import com.xjtu.toolbox.ui.glass.rememberCouiPageBackdrop
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Immutable
data class PageWallpaper(
    val image: String,
    val blur: Int,
    val system: Boolean = false,
    val cardRefraction: Boolean = false,
    val imageOpacity: Int = 100,
)

val LocalSystemWallpaperAvailable = compositionLocalOf { false }

val LocalWallpaperBackdrop = compositionLocalOf<com.xjtu.toolbox.ui.glass.CouiPageBackdrop?> { null }

val LocalLegacyWallpaperTouch = compositionLocalOf { false }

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
    backdrop: CouiPageBackdrop? = rememberWallpaperBackdrop(wallpaper),
    /** 顶栏画在宿主外面时（底栏页）由外面建好传进来，两边用同一份。 */
    veil: WallpaperVeilState = remember { WallpaperVeilState() },
    content: @Composable () -> Unit,
) {
    val sampleCards = frostCards && wallpaper != null && !wallpaper.system &&
        wallpaper.blur < com.xjtu.toolbox.settings.SettingsStore.HOME_WALLPAPER_BLUR_HIDES_GLASS
    val frost = if (sampleCards) {
        val radius = with(LocalDensity.current) { WallpaperGlassBlur.toPx() }
        key(wallpaper?.image, wallpaper?.blur, wallpaper?.imageOpacity) {
            val layer = rememberGraphicsLayer()
            androidx.compose.runtime.SideEffect { layer.renderEffect = BlurEffect(radius, radius, TileMode.Clamp) }
            rememberLayerBackdrop(layer, onDraw = RecordWallpaperCopy)
        }
    } else null
    val clearLayer = if (frostCards && wallpaper != null && !wallpaper.system) {
        key(wallpaper.image, wallpaper.blur, wallpaper.imageOpacity) { rememberGraphicsLayer() }
    } else null
    val glass = if (clearLayer != null) key(wallpaper?.image, wallpaper?.blur, wallpaper?.imageOpacity) {
        // 抓取失败时，只允许复用同一组壁纸参数的旧快照。
        rememberWallpaperGlass(
            clearLayer, enabled = true, frostRadius = if (sampleCards) WallpaperGlassBlur else 0.dp, sampleColors = true,
        )
    } else null
    val clear = if (glass != null && clearLayer != null) rememberLayerBackdrop(clearLayer, onDraw = glass.recordBackground) else null
    CompositionLocalProvider(
        LocalPageWallpaper provides wallpaper,
        LocalWallpaperBackdrop provides backdrop,
        LocalFrostedWallpaper provides frost,
        LocalWallpaperGlass provides glass,
        LocalWallpaperInkSource provides glass,
        LocalWallpaperVeil provides veil.takeIf { wallpaper != null && !wallpaper.system },
    ) {
        if (wallpaper != null && !wallpaper.system) LightStatusBarIcons()
        val surface = MiuixTheme.colorScheme.surface
        // 壁纸原样铺：不自动盖遮罩、不自动加模糊，只认用户调的模糊和遮罩滑条
        val cover = extraCoverOf(wallpaper?.imageOpacity ?: 100)
        Box(modifier.then(if (wallpaper != null) Modifier.clipToBounds().background(if (wallpaper.system) Color.Transparent else surface) else Modifier)) {
            if (wallpaper?.system == true) {
                Box(Modifier.matchParentSize().then(backdrop?.recordInto(Modifier) ?: Modifier).background(surface.copy(alpha = 0.80f)))
            } else if (wallpaper != null) {
                Box(
                    Modifier.matchParentSize()
                        .then(if (clear != null) Modifier.graphicsLayer() else Modifier)
                        .then(backdrop?.recordInto(Modifier) ?: Modifier)
                        .then(if (frost != null) Modifier.layerBackdrop(frost) else Modifier)
                        .then(if (clear != null && glass != null) {
                            Modifier.layerBackdrop(clear).onGloballyPositioned { glass.coordinates = it }
                        } else Modifier)
                        .background(surface),
                ) {
                    HeroCustomBackground(wallpaper.image, Modifier.matchParentSize(), blur = wallpaper.blur)
                    if (cover > 0f) Box(Modifier.matchParentSize().background(surface.copy(alpha = cover)))
                    WallpaperTopVeil(wallpaper.image, veil)
                }
            }
            content()
        }
    }
}

@Composable
fun rememberWallpaperBackdrop(wallpaper: PageWallpaper?): CouiPageBackdrop? =
    if (wallpaper != null) rememberCouiPageBackdrop() else null

// 保留清晰的上屏内容，模糊只应用到采样副本。
private val RecordWallpaperCopy: androidx.compose.ui.graphics.drawscope.ContentDrawScope.() -> Unit = { drawContent() }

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
