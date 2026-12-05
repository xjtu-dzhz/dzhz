package com.xjtu.toolbox.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.ui.theme.XJTUToolBoxTheme
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.File
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalComposeUiApi::class)
class LandscapeWorkspaceJvmTest {
    private val areas = linkedMapOf(
        "a" to "北楼二楼外文图书阅览区", "b" to "北楼二楼西侧自习区", "c" to "南楼二楼大厅", "d" to "东南侧新书阅览区",
    )

    @Test
    fun areaNamesStayReadableOnPhoneLandscape() {
        for ((w, h) in listOf(640 to 320, 740 to 360, 844 to 390, 1180 to 780)) verify(w, h)
    }

    private fun verify(width: Int, height: Int) = SwingUtilities.invokeAndWait {
        val state = SeatPlanUiState()
        val seats = (0 until 60).map { PlanSeat("A$it", 65f + it % 12 * 72f, 55f + it / 12 * 94f, 28f, 32f, PlanSeat.FREE) }
        var picked: String? = null
        val scene = ImageComposeScene(width, height, Density(1f)) {
            XJTUToolBoxTheme(darkModeOverride = "light") {
                Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface)) {
                    SeatPlanLandscapeWorkspace(
                        state = state,
                        floors = listOf("1" to "北楼二层", "2" to "南楼二层", "3" to "北楼三层", "4" to "四层"),
                        selectedFloorCode = "1", onSelectFloor = {}, floor = null,
                        pickableAreas = areas.keys, areaNames = areas, selectedAreaCode = "a",
                        areaName = areas.getValue("a"), freeText = "空闲 128 / 260", onPickArea = { picked = it },
                        layout = SeatLayout(seats),
                        images = remember { PlanImages(ImageBitmap(960, 540), 960, 540, emptyMap()) },
                        loading = false, error = null, onRetry = {}, onShowList = {}, favorites = emptySet(),
                        onToggleFavorite = {}, canBook = true, hasExistingBooking = false,
                        isBooking = false, onBook = {}, onExitLandscape = {},
                        // 刷新、扫码、菜单三颗 48dp 圆钮
                        sidebarHeaderActions = { repeat(3) { Box(Modifier.size(48.dp).background(Color.LightGray)) } },
                    )
                }
            }
        }
        try {
            var time = 0L
            fun render(name: String? = null) {
                repeat(8) { scene.render(time); time += 60_000_000L }
                if (name != null) File("build/reports/layout/$name").apply { parentFile.mkdirs() }
                    .writeBytes(assertNotNull(scene.render(time).encodeToData()).bytes)
            }
            fun nodes() = scene.semanticsOwners.flatMap { all(it.rootSemanticsNode) }
            fun click(label: String) {
                val node = nodes().first { label in it.labels() && it.config.getOrNull(SemanticsActions.OnClick) != null }
                assertTrue(node.config[SemanticsActions.OnClick].action!!.invoke())
                render()
            }
            fun assertReadable(text: String) {
                val node = assertNotNull(nodes().firstOrNull { text in it.labels() }, "$width×$height 没有「$text」")
                assertTrue(node.boundsInRoot.right <= width && node.boundsInRoot.width > 0, "$width×$height「$text」出界")
                val results = mutableListOf<TextLayoutResult>()
                node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
                results.filter { it.layoutInput.text.text == text }.forEach {
                    assertEquals(text.length, it.getLineEnd(it.lineCount - 1, visibleEnd = true), "$width×$height「$text」被截断")
                }
            }
            render("library-landscape-$width.png")
            assertReadable(areas.getValue("a"))
            assertReadable("空闲\n128 / 260")

            click("换区域")
            render("library-landscape-$width-areas.png")
            areas.values.forEach(::assertReadable)
            click(areas.getValue("c"))
            assertEquals("c", picked)

            state.sidebarCollapsed.value = true
            render("library-landscape-$width-collapsed.png")
            assertReadable(areas.getValue("a"))
        } finally {
            scene.close()
        }
    }

    private fun all(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::all)

    private fun SemanticsNode.labels() =
        config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
            config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
}
