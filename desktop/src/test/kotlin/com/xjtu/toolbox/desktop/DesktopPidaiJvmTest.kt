package com.xjtu.toolbox.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.xjtu.toolbox.agent.PidaiStage
import com.xjtu.toolbox.nav.AppRoute
import com.xjtu.toolbox.platform.dataRootOverride
import com.xjtu.toolbox.shell.AppShell
import com.xjtu.toolbox.shell.ShellNavState
import com.xjtu.toolbox.shell.ShellPageHost
import com.xjtu.toolbox.shell.ShellPidaiAccessory
import com.xjtu.toolbox.shell.ShellPidaiHost
import com.xjtu.toolbox.shell.ShellTarget
import com.xjtu.toolbox.shell.rememberShellPidaiStage
import com.xjtu.toolbox.ui.LocalIsWideLayout
import com.xjtu.toolbox.ui.calculateIsWideLayout
import com.xjtu.toolbox.ui.theme.XJTUToolBoxTheme
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import java.io.File
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 小岱在桌面窗口里的站位和手势：窄窗站底栏、宽窗站侧栏底下、栏上没有的页扒边，鼠标能点能拎。 */
@OptIn(ExperimentalComposeUiApi::class, ExperimentalCoroutinesApi::class)
class DesktopPidaiJvmTest {
    @get:Rule
    val temp = TemporaryFolder()

    private class Window(private val width: Int, private val height: Int) {
        private val clock = StandardTestDispatcher()
        private var nanos = 0L
        private var last: Image? = null
        lateinit var stage: PidaiStage
        var target: ShellTarget by mutableStateOf(ShellTarget.App(AppRoute.Main))
        var dialog by mutableStateOf(false)
        private val scene = ImageComposeScene(width, height, Density(1f), coroutineContext = clock) {
            XJTUToolBoxTheme {
                CompositionLocalProvider(LocalIsWideLayout provides calculateIsWideLayout()) {
                    val nav = ShellNavState(tabs = desktopTabs(), target = target, onSelect = {})
                    stage = rememberShellPidaiStage(nav)
                    Box(Modifier.fillMaxSize()) {
                        AppShell(
                            nav = nav,
                            pageHost = ShellPageHost.CURRENT_ONLY,
                            glassStyle = false,
                            bottomInset = 0.dp,
                            contentWindowInsets = WindowInsets(0),
                            barAccessory = { ShellPidaiAccessory(stage, nav, it, demo = false) {} },
                            barAnchor = stage.dockAnchor,
                            page = { _, _ -> Text("当前页") },
                        )
                        ShellPidaiHost(stage, nav, demo = false, open = {}) {
                            Text("对话")
                            OverlayDialog(show = dialog, title = "重命名对话", onDismissRequest = {}) { Text("弹窗里的字") }
                        }
                    }
                }
            }
        }

        fun run(millis: Long) {
            repeat((millis / 16).toInt().coerceAtLeast(1)) {
                clock.scheduler.advanceTimeBy(16)
                clock.scheduler.runCurrent()
                nanos += 16_000_000
                last?.close()
                last = scene.render(nanos)
            }
        }

        fun mouse(type: PointerEventType, at: Offset, down: Boolean) {
            scene.sendPointerEvent(type, at, timeMillis = nanos / 1_000_000, type = PointerType.Mouse, buttons = PointerButtons(isPrimaryPressed = down))
            run(16)
        }

        fun click(at: Offset) {
            mouse(PointerEventType.Move, at, false)
            mouse(PointerEventType.Press, at, true)
            // 手稍微抖了一下，仍然是点
            mouse(PointerEventType.Move, at + Offset(1f, 1f), true)
            mouse(PointerEventType.Release, at + Offset(1f, 1f), false)
        }

        fun shows(label: String): Boolean {
            fun SemanticsNode.has(): Boolean = config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it == label } || children.any { it.has() }
            return scene.semanticsOwners.any { it.rootSemanticsNode.has() }
        }

        fun says(text: String): Boolean {
            fun SemanticsNode.has(): Boolean = config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text } || children.any { it.has() }
            return scene.semanticsOwners.any { it.rootSemanticsNode.has() }
        }

        fun shot(name: String) {
            val dir = File("build/pidai-preview").apply { mkdirs() }
            last?.encodeToData(EncodedImageFormat.PNG)?.let { File(dir, "$name.png").writeBytes(it.bytes) }
        }

        fun close() = scene.close()
    }

    private fun inWindow(width: Int, height: Int, block: Window.() -> Unit) {
        val previous = dataRootOverride
        dataRootOverride = temp.root
        try {
            SwingUtilities.invokeAndWait {
                val window = Window(width, height)
                try {
                    window.run(600)
                    window.block()
                } finally {
                    window.close()
                }
            }
        } finally {
            dataRootOverride = previous
        }
    }

    private fun bar(stage: PidaiStage): Rect = checkNotNull(stage.barAnchor.boundsInWindow) { "栏上没有小岱" }
    private fun edge(stage: PidaiStage): Rect = checkNotNull(stage.edgeAnchor.boundsInWindow) { "屏幕边上没有小岱" }

    @Test
    fun `窄窗口站在底栏右边，点一下踩出输入框，点外面收回`() = inWindow(420, 860) {
        val dock = checkNotNull(stage.dockAnchor.boundsInWindow)
        assertTrue(bar(stage).center.x > 300f && bar(stage).bottom <= dock.top + 20f, "小岱 ${bar(stage)} 底栏 $dock")
        shot("bar")
        click(bar(stage).center)
        run(1200)
        assertTrue(stage.hover && shows("收起小岱"), "点了没打开输入框")
        shot("panel")
        dialog = true
        run(600)
        assertTrue(says("弹窗里的字"), "对话里的弹窗没画出来")
        dialog = false
        run(600)
        click(Offset(200f, 100f))
        run(1200)
        assertFalse(stage.hoverShown, "点外面没收回")
    }

    @Test
    fun `栏上没有的页扒在右边，鼠标拎起来甩到左边就待在左边`() = inWindow(420, 860) {
        target = ShellTarget.App(AppRoute.Library)
        run(1500)
        assertTrue(edge(stage).center.x > 380f, "没扒在右边：${edge(stage)}")
        shot("edge")
        val from = edge(stage).center - Offset(20f, 0f)
        mouse(PointerEventType.Move, from, false)
        mouse(PointerEventType.Press, from, true)
        for (i in 1..12) mouse(PointerEventType.Move, from + Offset(-20f * i, -8f * i), true)
        shot("carried")
        assertFalse(stage.hover, "拎着走不该打开对话")
        mouse(PointerEventType.Release, from + Offset(-240f, -96f), false)
        run(2500)
        assertTrue(edge(stage).center.x < 40f, "没落在左边：${edge(stage)}")
        target = ShellTarget.App(AppRoute.Main)
        run(1500)
        assertTrue(bar(stage).center.x > 300f, "回到栏上的页没站回去")
    }

    @Test
    fun `宽窗口放在侧栏最底下，子页只扒右边`() = inWindow(1100, 800) {
        val rail = bar(stage)
        assertTrue(rail.center.x < 90f && rail.center.y > 400f, "没放在侧栏底下：$rail")
        shot("rail")
        target = ShellTarget.App(AppRoute.Library)
        run(1500)
        assertTrue(edge(stage).center.x > 1060f)
        val from = edge(stage).center - Offset(20f, 0f)
        mouse(PointerEventType.Press, from, true)
        for (i in 1..20) mouse(PointerEventType.Move, from + Offset(-45f * i, 0f), true)
        mouse(PointerEventType.Release, from + Offset(-900f, 0f), false)
        run(2500)
        assertTrue(edge(stage).center.x > 1060f, "左边是侧栏，不该扒过去：${edge(stage)}")
    }

    @Test
    fun `设置和小游戏里不放小岱`() = inWindow(420, 860) {
        for (route in listOf(AppRoute.Settings, AppRoute.Games, AppRoute.Agent)) {
            target = ShellTarget.App(route)
            run(800)
            assertEquals(false, shows("小岱助手"), "${route.id} 里还有小岱")
        }
    }
}
