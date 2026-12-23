package com.xjtu.toolbox.ui.glass.coui

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.xjtu.toolbox.ui.glass.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame

@OptIn(ExperimentalComposeUiApi::class)
class MobileGlassNavigationTest {
    @Test fun skikoPageReusesTheRecordedLayerAndReleasesItsMapping() {
        val wallpaper = mutableStateOf(false)
        lateinit var page: SkikoPageBackdrop
        lateinit var lookup: com.kyant.backdrop.backdrops.LayerBackdrop
        val scene = ImageComposeScene(180, 90, Density(1f)) {
            // Desktop stays on the classic path even though this test can render the shared backend.
            assertEquals(null, rememberCouiPageBackdrop())
            val parent = if (wallpaper.value) rememberSkikoPageBackdrop(null) else null
            page = rememberSkikoPageBackdrop(parent)
            lookup = bindPageGlass(page)
            Box(Modifier.fillMaxSize().glassSource(lookup))
        }
        try {
            scene.render(0L).close()
            val first = page
            assertSame(first.layer, lookup)
            assertSame(first, couiPageBackdropFor(lookup))
            wallpaper.value = true
            scene.render(16_000_000L).close()
            assertNotSame(first, page)
            assertSame(first.layer, lookup)
            assertSame(page, couiPageBackdropFor(lookup))
        } finally { scene.close() }
        assertEquals(null, couiPageBackdropFor(lookup))
    }

    @Test fun sharedBarBindsSlotsAndForwardsCapsuleBoundsAndMaxWidth() {
        var selectedTabs = setOf<Int>()
        var capsule = Rect.Zero
        val tabs = List(3) { index ->
            GlassTab(index) { selected -> if (selected) selectedTabs = selectedTabs + index }
        }
        val scene = ImageComposeScene(400, 200, Density(1f)) {
            val layer = rememberLayerBackdrop()
            val renderer = object : LayerBarRenderer {
                override val layers = listOf(layer)
                override val base = Color.Transparent
                override fun asPageBackdrop(): CouiPageBackdrop? = null
                override fun recordInto(modifier: Modifier) = modifier
            }
            CouiGlassBottomBar(
                backdrop = renderer,
                tabs = tabs,
                selectedIndex = 1,
                onTabSelected = {},
                maxWidth = 240.dp,
                capsuleModifier = Modifier.onGloballyPositioned { capsule = it.boundsInRoot() },
            )
        }
        try {
            scene.render(0L).close()
            assertEquals(setOf(1), selectedTabs)
            assertEquals(Rect(80f, 16f, 320f, 72f), capsule)
        } finally { scene.close() }
    }

    @Test fun mobileMaterialUsesTheOriginalPixelRadiusAndOrderedBlends() {
        val light = NavigationMaterial(false)
        val dark = NavigationMaterial(true)
        for (material in listOf(light, dark)) {
            assertEquals(25f, material.blurRadiusPx)
            assertEquals(BlendMode.Luminosity, material.secondMode)
        }
        assertEquals(Color(0xA3666666), light.firstColor)
        assertEquals(BlendMode.ColorDodge, light.firstMode)
        assertEquals(Color(0x80F0F0F0), light.secondColor)
        assertEquals(Color(0x80666666), dark.firstColor)
        assertEquals(BlendMode.Overlay, dark.firstMode)
        assertEquals(Color(0xB3262626), dark.secondColor)
    }

    @Test fun centeredMenuRespectsMaxWidthWithoutSystemInset() = measure(240.dp, 0, Rect(80f, 16f, 320f, 72f))
    @Test fun standaloneMenuFillsTheRowAboveTheSystemBar() = measure(Dp.Infinity, 32, Rect(20f, 16f, 380f, 72f))

    private fun measure(maxWidth: Dp, inset: Int, expectedMenu: Rect) {
        var menu = Rect.Zero
        var bar = Rect.Zero
        val scene = ImageComposeScene(400, 200, Density(1f)) {
            Box(Modifier.fillMaxSize()) {
                MobileGlassNavigation(
                    modifier = Modifier.onGloballyPositioned { bar = it.boundsInRoot() },
                    insets = WindowInsets(bottom = inset),
                    itemCount = 3,
                    selectedIndex = -1,
                    dark = false,
                    itemContent = { _, _ -> },
                    onSelection = {},
                    menuMaxWidth = maxWidth,
                ) { width, items ->
                    Box(Modifier.width(width).fillMaxHeight().onGloballyPositioned { menu = it.boundsInRoot() }) { items() }
                }
            }
        }
        try {
            scene.render(0L).close()
            assertEquals(expectedMenu, menu)
            assertEquals(if (inset == 0) 96f else 88f + inset, bar.height)
        } finally { scene.close() }
    }
}
