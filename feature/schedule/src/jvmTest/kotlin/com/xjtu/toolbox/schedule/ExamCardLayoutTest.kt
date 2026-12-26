package com.xjtu.toolbox.schedule

import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.foundation.layout.Box
import io.github.dzhz.ui.glass.base.recordGlass
import io.github.dzhz.ui.glass.base.rememberGlassLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import com.xjtu.toolbox.settings.SettingsStore
import io.github.dzhz.ui.background.LocalWallpaperFrost
import io.github.dzhz.ui.background.LocalPageWallpaper
import io.github.dzhz.ui.motion.LocalReducedEffects
import io.github.dzhz.ui.background.PageWallpaper
import io.github.dzhz.ui.glass.LocalGlassStyle
import io.github.dzhz.ui.skin.SkinWallpaper
import io.github.dzhz.ui.theme.SemanticColors
import com.xjtu.toolbox.ui.theme.XJTUToolBoxTheme
import io.github.dzhz.ui.theme.contrast
import java.io.File
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime

@OptIn(ExperimentalComposeUiApi::class)
class ExamCardLayoutTest {
    @Test
    fun countdownInkHasEnoughContrastWithoutAFrostSample() {
        val custom = PageWallpaper(image = "test", blur = SettingsStore.HOME_WALLPAPER_BLUR_HIDES_GLASS)
        SwingUtilities.invokeAndWait {
            // 浅色主题下最不利的是黑底，深色主题则是白底。
            for ((mode, background) in listOf("light" to Color.Black, "dark" to Color.White)) {
                for (days in listOf(2, 5)) {
                    val next = ExamCountdown.Next(ExamItem(courseName = "高等数学"), LocalDate(2026, 12, 20), days)
                    var ink = Color.Unspecified
                    val scene = ImageComposeScene(360, 72, Density(1f)) {
                        XJTUToolBoxTheme(darkModeOverride = mode) {
                            val colors = SemanticColors.current
                            ink = if (days <= 3) colors.danger.foreground else colors.info.foreground
                            CompositionLocalProvider(LocalGlassStyle provides true, LocalPageWallpaper provides custom) {
                                ExamCountdownBanner(next, Modifier.fillMaxSize().background(background))
                            }
                        }
                    }
                    try {
                        scene.render(0L).use { image ->
                            org.jetbrains.skia.Bitmap.makeFromImage(image).use { bitmap ->
                                // 在横幅右侧留白处取叠完底色的实际像素。
                                val ratio = contrast(ink, Color(bitmap.getColor(350, 36)))
                                assertTrue(ratio >= 4.5f, "mode=$mode days=$days contrast=$ratio")
                            }
                        }
                    } finally {
                        scene.close()
                    }
                }
            }
        }
    }

    @Test
    fun countdownSamplesOnlyCustomWallpaperInGlassMode() {
        val next = ExamCountdown.Next(ExamItem(courseName = "高等数学"), LocalDate(2026, 12, 20), 2)
        val custom = PageWallpaper(image = "test", blur = 0, cardRefraction = true)
        SwingUtilities.invokeAndWait {
            for (mode in listOf("light", "dark")) {
                val skin = custom.copy(skin = SkinWallpaper(listOf(Color.White, Color.Black)))
                val backgrounds = listOf(custom, custom.copy(cardRefraction = false), custom.copy(system = true), skin, null)
                for (glass in listOf(false, true)) for (reduced in listOf(false, true)) for (wallpaper in backgrounds) {
                    val scene = ImageComposeScene(360, 72, Density(1f)) {
                        XJTUToolBoxTheme(darkModeOverride = mode) {
                            // 壁纸层录成纯绿、再用白底盖住：横幅里看得见绿就是从它取了样
                            val frost = rememberGlassLayer()
                            Box(Modifier.fillMaxSize().recordGlass(frost).background(Color.Green))
                            Box(Modifier.fillMaxSize().background(Color.White))
                            CompositionLocalProvider(
                                LocalGlassStyle provides glass,
                                LocalReducedEffects provides reduced,
                                LocalPageWallpaper provides wallpaper,
                                LocalWallpaperFrost provides frost,
                            ) { ExamCountdownBanner(next) }
                        }
                    }
                    try {
                        scene.render(0L).close()
                        val sampled = scene.render(16_000_000L).toComposeImageBitmap().toPixelMap()[180, 8].let { it.green > it.red + 0.05f && it.green > it.blue + 0.05f }
                        assertEquals(
                            glass && wallpaper != null && !wallpaper.system && wallpaper.skin == null,
                            sampled,
                            "mode=$mode glass=$glass reduced=$reduced wallpaper=$wallpaper",
                        )
                    } finally {
                        scene.close()
                    }
                }
            }
        }
    }

    @Test
    fun classicCountdownKeepsItsOriginalColorsEvenWithWallpaper() {
        val custom = PageWallpaper(image = "test", blur = 0, cardRefraction = true)
        SwingUtilities.invokeAndWait {
            for (days in listOf(2, 5)) {
                val next = ExamCountdown.Next(ExamItem(courseName = "高等数学"), LocalDate(2026, 12, 20), days)
                fun render(wallpaper: PageWallpaper?): ByteArray {
                    val scene = ImageComposeScene(360, 72, Density(1f)) {
                        XJTUToolBoxTheme(darkModeOverride = "light") {
                            CompositionLocalProvider(LocalGlassStyle provides false, LocalPageWallpaper provides wallpaper) {
                                ExamCountdownBanner(next, Modifier.fillMaxSize().background(Color.White))
                            }
                        }
                    }
                    return try {
                        scene.render(0L).use { image -> requireNotNull(image.encodeToData()).use { it.bytes } }
                    } finally {
                        scene.close()
                    }
                }
                val plain = render(null)
                assertTrue(plain.contentEquals(render(custom)))
                assertTrue(plain.contentEquals(render(custom.copy(system = true))))
            }
        }
    }

    @Test
    fun longCourseAndRoomWrapAtPhoneWidthInsteadOfHidingTheRoom() {
        val location = "创新港校区涵英楼一号教学楼东翼二层 2021 多媒体教室（请从东门进入）"
        val course = "电路与电子技术实验以及综合设计期末考试（闭卷）"
        val roomText = "考场 · $location"
        var failure: Throwable? = null
        SwingUtilities.invokeAndWait {
            val scene = ImageComposeScene(360, 440, Density(1f)) {
                XJTUToolBoxTheme(darkModeOverride = "light") {
                    ExamCard(ExamItem(courseName = course, examDate = "2026-10-25", examTime = "14:00-16:00",
                        location = location, seatNumber = "32"), now = LocalDateTime(2026, 10, 21, 12, 0))
                }
            }
            try {
                val image = scene.render(0)
                val root = scene.semanticsOwners.first().rootSemanticsNode
                fun find(node: SemanticsNode, value: String): SemanticsNode? =
                    if (node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == value }) node
                    else node.children.firstNotNullOfOrNull { find(it, value) }
                val room = assertNotNull(find(root, roomText))
                val title = assertNotNull(find(root, course))
                assertTrue(room.boundsInRoot.height > 20, "长教室名应换行显示")
                assertTrue(title.boundsInRoot.height > 25, "长课程名应换行显示")
                assertTrue(room.boundsInRoot.bottom < 440, "考场应在卡片中完整可见")
                val out = File("build/reports/layout/exam-long-text.png")
                out.parentFile.mkdirs()
                out.writeBytes(assertNotNull(image.encodeToData()).bytes)
            } catch (error: Throwable) { failure = error }
            finally { scene.close() }
        }
        failure?.let { throw it }
    }
}
