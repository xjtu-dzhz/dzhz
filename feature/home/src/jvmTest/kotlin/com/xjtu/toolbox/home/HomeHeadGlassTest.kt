package com.xjtu.toolbox.home

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.xjtu.toolbox.settings.SettingsStore
import com.xjtu.toolbox.ui.components.HeroAppearance
import com.xjtu.toolbox.ui.components.rememberLiquidMood
import com.xjtu.toolbox.ui.theme.XJTUToolBoxTheme
import org.jetbrains.skia.Bitmap
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 蓝色头图盖在红色壁纸上，检查玻璃内部和旁边的空隙是否随头图一起渐隐。 */
@OptIn(ExperimentalComposeUiApi::class)
class HomeHeadGlassTest {
    @Test
    fun tilesSampleTheVisibleBackgroundWithAndWithoutRefraction() {
        SwingUtilities.invokeAndWait {
            for (refract in listOf(false, true)) {
                val scroll = ScrollState(0)
                val showHead = mutableStateOf(true)
                val tile = HomeTile("tile", "library", 0f, 0f, 1f, 2f)
                val group = HomeGroup("group", tiles = listOf(tile))
                val slot = HomeBoardGeometry.Slot(group.id, 0f, 0f, 240f, group.tiles)
                val board = HomeBoardGeometry(0f, 320f, 120f, 120f, listOf(slot))
                val drag = HomeDragSession()
                val origin = Offset(200f, 110f)
                drag.beginTile(HomeLayout(listOf(group)), listOf(group.id), tile, group.id, origin, origin)
                val scene = ImageComposeScene(320, 480, Density(1f)) {
                    XJTUToolBoxTheme(darkModeOverride = "dark") {
                        val stage = remember { HeadStage(scroll).apply { widthPx = 320; heightPx = 110 } }
                        val appearance = HeroAppearance(background = if (showHead.value) "solid" else "none", colorHex = "#0000FF")
                        val hero = HeroLook(remember { SettingsStore() }, true, appearance, Color.White, Color.White)
                        val head = HomeHeadState(
                            stage, HeadLook(hero, Color.White, Color.White, false, false),
                            HeadGlass(null, null, Modifier, refract),
                            rememberLiquidMood(null, false), remember { mutableStateOf(false) },
                        )
                        val wallpaper = rememberLayerBackdrop()
                        val overlap = if (hero.none) null else HeadOverlap(Color.White, rememberLayerBackdrop(), stage)
                        Box(Modifier.fillMaxSize()) {
                            CardGroupBackdrop(head, overlap, alpha = { 1f }) {
                                Box(Modifier.matchParentSize().layerBackdrop(wallpaper).background(Color.Red))
                            }
                            val face = HomeServiceRow(tile.routeId, Icons.Default.Add, "图书馆", color = Color.Gray, onClick = {})
                            CompositionLocalProvider(LocalHeadOverlap provides overlap) {
                                HomeTileFaceBox(
                                    face,
                                    1f, 2f, liquid = true, refraction = refract, backdrop = wallpaper,
                                    modifier = Modifier.offset(20.dp, (110 - scroll.value).dp).size(140.dp, 220.dp),
                                )
                            }
                            HomeDragGhost(
                                session = drag, faces = mapOf(tile.routeId to face),
                                liquid = true, refraction = refract, backdrop = wallpaper, headOverlap = overlap,
                                geometry = { board }, settling = false, settleValue = { Offset.Zero },
                                settlePath = arrayOf(Offset.Zero, Offset.Zero), editProgress = { 0f },
                            )
                        }
                    }
                }
                try {
                    var time = 0L
                    fun verify(ghostBelowHead: Boolean = false) {
                        repeat(4) { scene.render(++time * 100_000_000L).close() }
                        scene.render(++time * 100_000_000L).use { image ->
                            Bitmap.makeFromImage(image).use { bitmap ->
                                // 不取卡边的折射带和图标、标题区。
                                fun difference(x: Int, y: Int): Int {
                                    val pixel = bitmap.getColor(x, y - scroll.value)
                                    return (pixel and 255) - (pixel shr 16 and 255)
                                }
                                if (ghostBelowHead) {
                                    assertTrue(difference(264, 340) < -90, "拖出头图后应透出红色壁纸")
                                    return
                                }
                                // 排除预览没有画出来、误测到空隙的情况。
                                assertTrue(difference(264, 150) != difference(180, 150))
                                // 卡片、空隙、拖拽预览应透出同一段渐隐的头图。
                                for (x in listOf(98, 180, 264)) {
                                    val top = difference(x, 150)
                                    val middle = difference(x, 222)
                                    val bottom = difference(x, 290)
                                    val context = "refract=$refract x=$x scroll=${scroll.value} colors=$top,$middle,$bottom"
                                    if (showHead.value) {
                                        assertTrue(top > 90 && top > middle && middle > bottom, context)
                                    } else {
                                        assertTrue(top < -90 && middle < -90, context)
                                    }
                                    assertTrue(bottom < -90, context)
                                }
                            }
                        }
                    }
                    verify()
                    drag.pointer = Offset(origin.x, 300f)
                    verify(ghostBelowHead = true)
                    scroll.dispatchRawDelta(80f)
                    assertEquals(80, scroll.value)
                    drag.pointer = origin - Offset(0f, scroll.value.toFloat())
                    verify()
                    showHead.value = false
                    verify()
                } finally {
                    scene.close()
                }
            }
        }
    }
}
